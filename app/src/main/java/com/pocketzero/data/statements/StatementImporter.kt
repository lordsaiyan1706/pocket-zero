package com.pocketzero.data.statements

import androidx.room.withTransaction
import com.pocketzero.data.database.PocketZeroDatabase
import com.pocketzero.data.database.toDomain
import com.pocketzero.data.database.toEntity
import com.pocketzero.data.preferences.SettingsRepository
import com.pocketzero.domain.categorization.Categorizer
import com.pocketzero.domain.categorization.CategoryIds
import com.pocketzero.domain.categorization.MerchantNormalizer
import com.pocketzero.domain.categorization.MerchantResolver
import com.pocketzero.domain.classification.TransactionClassifier
import com.pocketzero.domain.models.Direction
import com.pocketzero.domain.models.ParsedTransaction
import com.pocketzero.domain.models.ParserLayer
import com.pocketzero.domain.models.PaymentMethod
import com.pocketzero.domain.models.ReviewStatus
import com.pocketzero.domain.models.SourceType
import com.pocketzero.domain.models.TimeSource
import com.pocketzero.domain.models.Transaction
import com.pocketzero.domain.models.TransactionType
import com.pocketzero.domain.parsers.SourceRegistry
import com.pocketzero.domain.statements.ColumnMap
import com.pocketzero.domain.statements.Narration
import com.pocketzero.domain.statements.StatementParser
import com.pocketzero.domain.statements.StatementRow
import com.pocketzero.domain.statements.StatementTable
import java.security.MessageDigest
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Turns a parsed statement into transactions, checks them against what's already recorded, and imports the ones
 * the user keeps. Rows get stable ids, so importing the same (or an overlapping) statement again adds nothing twice.
 */
@Singleton
class StatementImporter @Inject constructor(
    private val db: PocketZeroDatabase,
    private val categorizer: Categorizer,
    private val settings: SettingsRepository,
) {
    enum class Status {
        /** Not recorded yet. */
        NEW,
        /** Probably the same payment as one already captured from a notification or added by hand. */
        LIKELY_DUPLICATE,
        /** This exact statement line was imported before. */
        ALREADY_IMPORTED,
    }

    data class Candidate(val row: StatementRow, val transaction: Transaction, val status: Status, val match: Transaction?)

    data class Preview(val candidates: List<Candidate>, val skipped: Int)

    private val classifier = TransactionClassifier()
    private val cardBill = Regex("""(?i)\bcredit\s*card\b|\bcc\s*(?:payment|pmt|bill)\b|\bcard\s*(?:bill|dues)\b|\bpayment\s+on\s+cred\b""")
    private val dao get() = db.transactionDao()

    suspend fun preview(table: StatementTable, map: ColumnMap, zone: ZoneId = ZoneId.systemDefault(), now: Long = System.currentTimeMillis()): Preview {
        val parsed = StatementParser.parse(table, map)
        val s = settings.current()
        val engine = s.engineSettings()
        val rules = db.merchantRuleDao().all().map { it.toDomain() }
        val occurrences = HashMap<String, Int>()

        val built = parsed.rows.map { row ->
            val details = Narration.details(row.narration)
            val reference = row.reference ?: details.reference
            val direction = row.direction
            val parsedTx = ParsedTransaction(
                amountMinor = row.amountMinor, currency = s.currency, direction = direction, merchant = details.merchant,
                counterpartyVpa = details.vpa, reference = reference, paymentMethod = details.method, parserId = "statement", layer = ParserLayer.GENERIC,
            )
            val classified = classifier.classify(parsedTx, row.narration, engine.selfIdentity).takeIf { it != TransactionType.UNKNOWN }
                ?: if (direction == Direction.CREDIT) TransactionType.INCOME else TransactionType.EXPENSE
            // Statement narrations name card bills tersely ("BILLPAY … CREDIT CARD", "CC PAYMENT").
            val type = if (direction == Direction.DEBIT && classified == TransactionType.EXPENSE && cardBill.containsMatchIn(row.narration)) {
                TransactionType.CREDIT_CARD_PAYMENT
            } else classified
            val vpa = details.vpa?.lowercase()?.takeIf { type != TransactionType.CASH_WITHDRAWAL }
            val learnedName = vpa?.let { v -> rules.firstOrNull { it.userDefined && it.merchantPattern == Categorizer.vpaPattern(v) }?.displayName }
            val merchant = learnedName ?: MerchantResolver.resolve(details.merchant, vpa).takeIf { type != TransactionType.CASH_WITHDRAWAL } ?: details.merchant
            val learnedCategory = vpa?.let { v -> rules.firstOrNull { it.userDefined && it.merchantPattern == Categorizer.vpaPattern(v) }?.categoryId }
            val category = when {
                learnedCategory != null && s.autoCategorize -> learnedCategory
                type != TransactionType.INCOME && Categorizer.typeCategory(type) != null -> Categorizer.typeCategory(type)!!
                !s.autoCategorize -> if (direction == Direction.CREDIT) CategoryIds.INCOME else CategoryIds.OTHERS
                else -> merchant?.let { categorizer.suggest(it, rules) }
                    ?: categorizer.suggest(row.narration, rules)
                    ?: if (direction == Direction.CREDIT) CategoryIds.INCOME else CategoryIds.OTHERS
            }
            // Same line twice in one statement (two identical coffees) stays two transactions.
            val key = listOf(row.date, direction, row.amountMinor, row.narration.lowercase().replace(Regex("\\s+"), " "), reference.orEmpty()).joinToString("|")
            val occurrence = occurrences.merge(key, 1, Int::plus)!!
            val time = row.time ?: LocalTime.NOON
            Transaction(
                id = "stmt-" + sha256("$key#$occurrence").take(24),
                amountMinor = row.amountMinor,
                currency = s.currency,
                merchant = merchant,
                merchantKey = MerchantNormalizer.key(merchant),
                categoryId = category,
                type = type,
                paymentMethod = details.method,
                occurredAt = row.date.atTime(time).atZone(zone).toInstant().toEpochMilli(),
                timeSource = if (row.time != null) TimeSource.PARSED_DATE_TIME else TimeSource.PARSED_DATE_ONLY,
                reference = reference,
                accountHint = null,
                sourcePackage = SourceRegistry.STATEMENT_PACKAGE,
                sourceSender = null,
                sourceType = SourceType.STATEMENT,
                originalText = row.narration.takeIf { s.storeRawText && it.isNotEmpty() },
                confidence = 1.0,
                counterpartyVpa = vpa,
                isManual = false,
                isVerified = true,
                reviewStatus = ReviewStatus.CONFIRMED,
                isRecurring = false,
                linkedTransactionId = null,
                notes = null,
                createdAt = now,
                updatedAt = now,
            ) to row
        }
        if (built.isEmpty()) return Preview(emptyList(), parsed.skipped)

        val imported = built.map { it.first.id }.chunked(500).flatMap { dao.existingIds(it) }.toSet()
        val from = built.minOf { it.first.occurredAt } - 3 * DAY
        val to = built.maxOf { it.first.occurredAt } + 3 * DAY
        val existing = dao.between(from, to).map { it.toDomain() }.filter { it.sourceType != SourceType.STATEMENT }
        val used = HashSet<String>()

        val candidates = built.map { (tx, row) ->
            if (tx.id in imported) return@map Candidate(row, tx, Status.ALREADY_IMPORTED, null)
            val match = findMatch(tx, row, existing.filter { it.id !in used }, zone)
            if (match != null) {
                used += match.id
                Candidate(row, tx, Status.LIKELY_DUPLICATE, match)
            } else Candidate(row, tx, Status.NEW, null)
        }
        return Preview(candidates, parsed.skipped)
    }

    /**
     * An existing transaction for the same payment: same amount, currency and direction, on the same day or the day
     * before/after (banks post a day late sometimes), or anywhere within 3 days when the bank reference matches.
     */
    private fun findMatch(tx: Transaction, row: StatementRow, pool: List<Transaction>, zone: ZoneId): Transaction? {
        val credit = row.direction == Direction.CREDIT
        return pool.asSequence()
            .filter { it.amountMinor == tx.amountMinor && it.currency == tx.currency && directionFits(it.type, credit) }
            .map { e ->
                val days = kotlin.math.abs(ChronoUnit.DAYS.between(row.date, java.time.Instant.ofEpochMilli(e.occurredAt).atZone(zone).toLocalDate()))
                val sameRef = tx.reference != null && e.reference != null && refsMatch(tx.reference, e.reference)
                Triple(e, days, sameRef)
            }
            .filter { (_, days, sameRef) -> days <= 1 || (sameRef && days <= 3) }
            .sortedWith(compareByDescending<Triple<Transaction, Long, Boolean>> { it.third }.thenBy { it.second })
            .firstOrNull()?.first
    }

    private fun refsMatch(a: String, b: String): Boolean {
        val x = a.filter(Char::isLetterOrDigit); val y = b.filter(Char::isLetterOrDigit)
        return x.length >= 6 && y.length >= 6 && (x.endsWith(y) || y.endsWith(x))
    }

    private fun directionFits(type: TransactionType, credit: Boolean): Boolean = when (type) {
        TransactionType.INCOME, TransactionType.REFUND, TransactionType.REVERSAL,
        TransactionType.INVESTMENT_RETURN, TransactionType.LOAN_DISBURSEMENT -> credit
        TransactionType.TRANSFER, TransactionType.UNKNOWN -> true
        else -> !credit
    }

    /** Inserts the chosen transactions. Ids already present are skipped. Returns how many were added. */
    suspend fun import(transactions: List<Transaction>): Int = db.withTransaction {
        transactions.chunked(300).sumOf { chunk -> dao.insertNew(chunk.map { it.toEntity() }).count { it != -1L } }
    }

    private fun sha256(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    private companion object {
        const val DAY = 24 * 60 * 60 * 1000L
    }
}
