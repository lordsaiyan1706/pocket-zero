package com.pocketzero.data.repositories

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.map
import androidx.room.withTransaction
import com.pocketzero.data.database.PocketZeroDatabase
import com.pocketzero.data.database.toDomain
import com.pocketzero.data.database.toEntity
import com.pocketzero.data.entities.MerchantRuleEntity
import com.pocketzero.domain.categorization.Categorizer
import com.pocketzero.domain.categorization.CategoryIds
import com.pocketzero.domain.categorization.MerchantNormalizer
import com.pocketzero.domain.ledger.Actor
import com.pocketzero.domain.ledger.EditHistory
import com.pocketzero.domain.ledger.HistoryEntry
import com.pocketzero.domain.ledger.RefundMatcher
import com.pocketzero.domain.models.DuplicateResolution
import com.pocketzero.domain.models.PaymentMethod
import com.pocketzero.domain.models.ReviewStatus
import com.pocketzero.domain.models.SourceType
import com.pocketzero.domain.models.TimeSource
import com.pocketzero.domain.models.Transaction
import com.pocketzero.domain.models.TransactionType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class ManualEntry(
    val amountMinor: Long,
    val currency: String,
    val type: TransactionType,
    val merchant: String?,
    val categoryId: String,
    val occurredAt: Long,
    val paymentMethod: PaymentMethod,
    val notes: String?,
)

data class TransactionEdit(
    val amountMinor: Long,
    val merchant: String?,
    val categoryId: String,
    val type: TransactionType,
    val occurredAt: Long,
    val paymentMethod: PaymentMethod,
    val notes: String?,
)

@Singleton
class TransactionRepository @Inject constructor(
    private val db: PocketZeroDatabase,
    private val categorizer: Categorizer,
) {
    private val dao = db.transactionDao()
    private val rules = db.merchantRuleDao()
    private val dups = db.duplicateEventDao()
    private val events = db.notificationEventDao()

    fun observeBetween(from: Long, to: Long): Flow<List<Transaction>> = dao.observeBetween(from, to).map { l -> l.map { it.toDomain() } }
    fun observeSince(from: Long): Flow<List<Transaction>> = dao.observeSince(from).map { l -> l.map { it.toDomain() } }
    fun observeRecent(limit: Int): Flow<List<Transaction>> = dao.observeRecent(limit).map { l -> l.map { it.toDomain() } }
    fun observe(id: String): Flow<Transaction?> = dao.observe(id).map { it?.toDomain() }
    fun observeLinkedTo(id: String): Flow<List<Transaction>> = dao.observeLinkedTo(id).map { l -> l.map { it.toDomain() } }
    fun observeSameMerchant(key: String, excludeId: String) = dao.observeSameMerchant(key, excludeId).map { l -> l.map { it.toDomain() } }
    fun observeByMerchant(key: String): Flow<List<Transaction>> = dao.observeByMerchant(key).map { l -> l.map { it.toDomain() } }
    fun observeReviewCount(): Flow<Int> = dao.observeReviewCount()
    fun observeAutoCapturedSince(from: Long) = dao.observeAutoCapturedSince(from)
    fun observeLastAutoCapture() = dao.observeLastAutoCapture()
    fun observeSourceCounts() = dao.observeSourceCounts()
    fun observePaymentApps() = dao.observePaymentApps()
    fun observeNetFlowSince(currency: String, since: Long) = dao.observeNetFlowSince(currency, since)

    suspend fun get(id: String): Transaction? = dao.get(id)?.toDomain()

    /** Detected payments of exactly this amount near a date: candidates to link a split or settlement to. */
    suspend fun paymentsNear(amountMinor: Long, currency: String, at: Long, days: Int = 3): List<Transaction> =
        dao.findByAmountBetween(amountMinor, currency, at - days * DAY, at + days * DAY).map { it.toDomain() }

    fun paged(filter: ActivityFilter): Flow<PagingData<Transaction>> =
        Pager(PagingConfig(pageSize = 40, prefetchDistance = 20, enablePlaceholders = false)) { dao.pagingSource(filter.toQuery()) }
            .flow.map { page -> page.map { it.toDomain() } }

    suspend fun merchantSuggestions(prefix: String): List<String> =
        if (prefix.isBlank()) emptyList() else dao.merchantSuggestions(prefix.trim())

    suspend fun suggestCategory(merchant: String): String? =
        categorizer.suggest(merchant, rules.all().map { it.toDomain() })

    suspend fun refundCandidates(refund: Transaction): List<Transaction> =
        dao.expensesBetween(refund.occurredAt - 180L * DAY, refund.occurredAt).map { it.toDomain() }
            .filter { it.currency == refund.currency && it.amountMinor >= refund.amountMinor }
            .sortedWith(compareByDescending<Transaction> { it.merchantKey != null && it.merchantKey == refund.merchantKey }.thenByDescending { it.occurredAt })
            .take(50)

    fun observeUnmatchedRefunds(): Flow<List<Transaction>> = dao.observeUnmatchedRefunds().map { l -> l.map { it.toDomain() } }

    /** Ranked suggestions for the purchase a refund returns ([RefundMatcher]). */
    suspend fun refundSuggestions(refund: Transaction): List<RefundMatcher.Candidate> = RefundMatcher.candidates(
        refund,
        dao.expensesBetween(refund.occurredAt - RefundMatcher.LOOKBACK_DAYS * DAY, refund.occurredAt).map { it.toDomain() },
        dao.linkedRefunds().map { it.toDomain() },
    )

    /** The user says this refund isn't for a purchase in the ledger: it stays counted where it is and leaves the list. */
    suspend fun keepRefundUnlinked(id: String, now: Long = System.currentTimeMillis()) = db.withTransaction {
        dao.get(id) ?: return@withTransaction
        dao.insertHistory(listOf(com.pocketzero.data.entities.TransactionHistoryEntity(UUID.randomUUID().toString(), id, "refund_review", null, "kept_unlinked", Actor.USER.name, now)))
    }

    suspend fun addManual(entry: ManualEntry, now: Long = System.currentTimeMillis()): Transaction {
        val merchant = entry.merchant?.trim()?.takeIf { it.isNotEmpty() }
        val tx = Transaction(
            id = UUID.randomUUID().toString(),
            amountMinor = entry.amountMinor,
            currency = entry.currency,
            merchant = merchant,
            merchantKey = MerchantNormalizer.key(merchant),
            categoryId = entry.categoryId,
            type = entry.type,
            paymentMethod = entry.paymentMethod,
            occurredAt = entry.occurredAt,
            timeSource = TimeSource.MANUAL,
            reference = null,
            accountHint = null,
            sourcePackage = null,
            sourceSender = null,
            sourceType = SourceType.MANUAL,
            originalText = null,
            confidence = 1.0,
            isManual = true,
            isVerified = true,
            reviewStatus = ReviewStatus.CONFIRMED,
            isRecurring = false,
            linkedTransactionId = null,
            notes = entry.notes?.trim()?.takeIf { it.isNotEmpty() },
            createdAt = now,
            updatedAt = now,
            userEdited = true,
            decisionMethod = com.pocketzero.domain.categorization.DecisionMethod.USER.name,
        )
        db.withTransaction {
            dao.insert(tx.toEntity())
            if (merchant != null) learnCategory(tx.merchantKey, entry.categoryId, now)
        }
        return tx
    }

    /** Applies an edit. A category change teaches the categoriser about this merchant. */
    suspend fun edit(id: String, edit: TransactionEdit, now: Long = System.currentTimeMillis()) = db.withTransaction {
        val current = dao.get(id)?.toDomain() ?: return@withTransaction
        val merchant = edit.merchant?.trim()?.takeIf { it.isNotEmpty() }
        val key = if (merchant == current.merchant) current.merchantKey else MerchantNormalizer.key(merchant)
        val updated = current.copy(
            amountMinor = edit.amountMinor,
            merchant = merchant,
            merchantKey = key,
            categoryId = edit.categoryId,
            type = edit.type,
            occurredAt = edit.occurredAt,
            timeSource = if (edit.occurredAt != current.occurredAt) TimeSource.MANUAL else current.timeSource,
            paymentMethod = edit.paymentMethod,
            notes = edit.notes?.trim()?.takeIf { it.isNotEmpty() },
            reviewStatus = ReviewStatus.CONFIRMED,
            isVerified = true,
        )
        save(current, updated, Actor.USER, now)
        val vpa = current.counterpartyVpa
        if (edit.categoryId != current.categoryId) {
            learnCategory(key, edit.categoryId, now)
            if (key != null) dao.recategorizeMerchant(key, current.categoryId, edit.categoryId, id, now)
            if (vpa != null) dao.recategorizeVpa(vpa, current.categoryId, edit.categoryId, id, now)
        }
        // Naming an automatic payment's payee teaches that name for its UPI ID.
        if (vpa != null && !current.isManual && merchant != null && merchant != current.merchant) {
            dao.renameVpa(vpa, current.merchant, merchant, key, id, now)
        }
        if (vpa != null && !current.isManual && (edit.categoryId != current.categoryId || merchant != current.merchant)) {
            learnVpa(vpa, edit.categoryId, merchant?.takeIf { it != current.merchant }, now)
        }
        resolvePendingFor(id)
    }

    suspend fun changeCategory(id: String, categoryId: String, now: Long = System.currentTimeMillis()) = db.withTransaction {
        val current = dao.get(id)?.toDomain() ?: return@withTransaction
        if (current.categoryId == categoryId) return@withTransaction
        save(current, current.copy(categoryId = categoryId), Actor.USER, now)
        learnCategory(current.merchantKey, categoryId, now)
        // Earlier automatic entries from the same merchant still in the old category follow the correction.
        if (current.merchantKey != null) dao.recategorizeMerchant(current.merchantKey, current.categoryId, categoryId, id, now)
        current.counterpartyVpa?.let { vpa ->
            dao.recategorizeVpa(vpa, current.categoryId, categoryId, id, now)
            learnVpa(vpa, categoryId, null, now)
        }
    }

    /**
     * Remembers a correction for a payee's UPI ID: a person's ID prints a different name at every bank, so the ID is
     * what identifies them. Keeps a name learned before when this correction gives none.
     */
    private suspend fun learnVpa(vpa: String, categoryId: String, name: String?, now: Long) {
        val pattern = Categorizer.vpaPattern(vpa)
        val existing = rules.find(pattern)
        rules.upsert(MerchantRuleEntity(existing?.id ?: UUID.randomUUID().toString(), pattern, categoryId, true, now, name ?: existing?.displayName))
    }

    private suspend fun learnCategory(merchantKey: String?, categoryId: String, now: Long) {
        if (merchantKey == null) return
        if (categoryId == CategoryIds.INCOME || categoryId == CategoryIds.TRANSFERS) return
        val existing = rules.find(merchantKey)
        rules.upsert(MerchantRuleEntity(existing?.id ?: UUID.randomUUID().toString(), merchantKey, categoryId, true, now))
    }

    suspend fun setRecurring(id: String, recurring: Boolean) = update(id) { it.copy(isRecurring = recurring) }

    suspend fun markAsTransfer(id: String) = update(id) {
        it.copy(type = TransactionType.TRANSFER, categoryId = CategoryIds.TRANSFERS, reviewStatus = ReviewStatus.CONFIRMED, isVerified = true)
    }

    /** Past outgoing payments a card bill rule would match. */
    suspend fun cardBillRuleMatches(rule: String): Int =
        dao.expensesBetween(0, Long.MAX_VALUE).map { it.toDomain() }.count { com.pocketzero.domain.classification.CardBillRules.applies(rule, it) }

    /** Turns past payments matching [rule] into card bill payments. Returns how many changed. */
    suspend fun applyCardBillRule(rule: String, now: Long = System.currentTimeMillis()): Int = db.withTransaction {
        // Entries the user corrected themself are left as they are.
        val matches = dao.expensesBetween(0, Long.MAX_VALUE).map { it.toDomain() }
            .filter { !it.userEdited && com.pocketzero.domain.classification.CardBillRules.applies(rule, it) }
        matches.forEach { save(it, it.copy(type = TransactionType.CREDIT_CARD_PAYMENT, categoryId = CategoryIds.TRANSFERS, decisionMethod = "TRANSACTION_TYPE", decisionDetail = rule), Actor.APP, now) }
        matches.size
    }

    /**
     * Card bill payments that only [rule] explains (no other rule of the user's matches them): candidates to change back
     * when the rule is removed.
     */
    suspend fun cardBillsOnlyFrom(rule: String, otherRules: Set<String>): List<Transaction> =
        dao.byType(TransactionType.CREDIT_CARD_PAYMENT.name).map { it.toDomain() }.filter { t ->
            com.pocketzero.domain.classification.CardBillRules.matches(rule, t.merchant, t.merchantKey, t.originalText) &&
                !com.pocketzero.domain.classification.CardBillRules.matchesAny(otherRules, t.merchant, t.merchantKey, t.originalText)
        }

    /** Changes the given card bill payments back to ordinary expenses (category "Others", or a learned one). */
    suspend fun revertCardBills(ids: List<String>, now: Long = System.currentTimeMillis()) = db.withTransaction {
        val learned = rules.all().map { it.toDomain() }
        ids.forEach { id ->
            val t = dao.get(id)?.toDomain()?.takeIf { !it.userEdited } ?: return@forEach
            val category = t.merchant?.let { categorizer.suggest(it, learned) } ?: CategoryIds.OTHERS
            save(t, t.copy(type = TransactionType.EXPENSE, categoryId = category, decisionMethod = null, decisionDetail = null), Actor.APP, now)
        }
    }

    suspend fun setType(id: String, type: TransactionType) = update(id) { tx ->
        val implied = setOf(CategoryIds.INCOME, CategoryIds.TRANSFERS, CategoryIds.CASH, CategoryIds.INVESTMENTS)
        val category = Categorizer.typeCategory(type) ?: if (tx.categoryId in implied) CategoryIds.OTHERS else tx.categoryId
        tx.copy(type = type, categoryId = category)
    }

    suspend fun linkRefund(refundId: String, originalId: String?) = update(refundId) { refund ->
        if (originalId == null) refund.copy(linkedTransactionId = null)
        else {
            val type = if (refund.type == TransactionType.REVERSAL) TransactionType.REVERSAL else TransactionType.REFUND
            val original = dao.get(originalId)?.toDomain()
            refund.copy(linkedTransactionId = originalId, type = type, categoryId = original?.categoryId ?: refund.categoryId)
        }
    }

    /** User confirms an entry that was flagged or suggested. */
    suspend fun approve(id: String) = db.withTransaction {
        update(id) { it.copy(reviewStatus = ReviewStatus.CONFIRMED, isVerified = true) }
        resolvePendingFor(id)
    }

    private suspend fun resolvePendingFor(id: String) {
        dups.pendingForIncoming(id).forEach { dups.setResolution(it.id, DuplicateResolution.KEPT_SEPARATE.name) }
    }

    suspend fun delete(id: String, now: Long = System.currentTimeMillis()) = db.withTransaction {
        dao.clearLinksTo(id, now)
        dups.deleteForTransaction(id)
        events.unlink(id)
        dao.delete(id)
    }

    /** A change the user made from the app. */
    private suspend fun update(id: String, now: Long = System.currentTimeMillis(), block: suspend (Transaction) -> Transaction) {
        val current = dao.get(id)?.toDomain() ?: return
        save(current, block(current), Actor.USER, now)
    }

    /** Saves a change with its history; see [EditHistory]. */
    private suspend fun save(current: Transaction, updated: Transaction, actor: Actor, now: Long) {
        val (saved, changes) = EditHistory.apply(current, updated, actor, now)
        if (changes.isEmpty()) return
        dao.update(saved.toEntity())
        dao.insertHistory(changes.map { com.pocketzero.data.entities.TransactionHistoryEntity(UUID.randomUUID().toString(), it.transactionId, it.field, it.oldValue, it.newValue, it.actor.name, it.changedAt) })
    }

    fun observeHistory(id: String): Flow<List<HistoryEntry>> = dao.observeHistory(id).map { l ->
        l.map { HistoryEntry(it.transactionId, it.field, it.oldValue, it.newValue, if (it.actor == Actor.APP.name) Actor.APP else Actor.USER, it.changedAt) }
    }

    companion object {
        private const val DAY = 24 * 60 * 60 * 1000L
    }
}
