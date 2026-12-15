package com.pocketzero.data.backup

import androidx.room.withTransaction
import com.pocketzero.data.database.PocketZeroDatabase
import com.pocketzero.data.entities.CategoryEntity
import com.pocketzero.data.entities.MerchantRuleEntity
import com.pocketzero.data.entities.TransactionEntity
import com.pocketzero.data.entities.ExpensePayerEntity
import com.pocketzero.data.entities.ExpenseShareEntity
import com.pocketzero.data.entities.GroupMemberEntity
import com.pocketzero.data.entities.PersonEntity
import com.pocketzero.data.entities.SettlementEntity
import com.pocketzero.data.entities.SplitExpenseEntity
import com.pocketzero.data.entities.SplitGroupEntity
import com.pocketzero.domain.splits.GroupKind
import com.pocketzero.domain.splits.SettlementMethod
import com.pocketzero.domain.splits.SplitMethod
import com.pocketzero.domain.models.CategoryType
import com.pocketzero.domain.models.Money
import com.pocketzero.domain.models.PaymentMethod
import com.pocketzero.domain.models.ReviewStatus
import com.pocketzero.domain.models.SourceType
import com.pocketzero.domain.models.TimeSource
import com.pocketzero.domain.models.TransactionType
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class BackupTransaction(
    val id: String,
    val amountMinor: Long,
    val currency: String,
    val merchant: String? = null,
    val merchantKey: String? = null,
    val categoryId: String,
    val type: String,
    val paymentMethod: String,
    val transactionTime: Long,
    val timeSource: String,
    val reference: String? = null,
    val accountHint: String? = null,
    val sourcePackage: String? = null,
    val sourceSender: String? = null,
    val sourceType: String,
    val confidence: Double,
    val isManual: Boolean,
    val isVerified: Boolean,
    val reviewStatus: String,
    val isRecurring: Boolean,
    val linkedTransactionId: String? = null,
    val notes: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
    // Added with the payment app and payee UPI ID (absent in older files).
    val paymentApp: String? = null,
    val counterpartyVpa: String? = null,
    // Added with user corrections and category explanations.
    val userEdited: Boolean = false,
    val decisionMethod: String? = null,
    val decisionDetail: String? = null,
    // Added with accounts.
    val accountId: String? = null,
    val counterAccountId: String? = null,
    val direction: String? = null,
)

@Serializable
data class BackupAccount(
    val id: String, val kind: String, val institution: String? = null, val suffix: String? = null, val name: String? = null, val currency: String,
    val reportedBalanceMinor: Long? = null, val reportedBalanceKind: String? = null, val balanceReportedAt: Long? = null,
    val hidden: Boolean = false, val createdAt: Long, val updatedAt: Long,
)

/** A pending payment: the fields read from its message, never the message. */
@Serializable
data class BackupPending(
    val id: String, val amountMinor: Long, val currency: String, val direction: String, val type: String, val merchant: String? = null,
    val merchantKey: String? = null, val reference: String? = null, val accountHint: String? = null, val paymentMethod: String,
    val counterpartyVpa: String? = null, val sourcePackage: String? = null, val sourceSender: String? = null, val sourceType: String,
    val observedAt: Long, val scheduledFor: Long? = null, val state: String, val transactionId: String? = null, val resolvedAt: Long? = null,
)

@Serializable
data class BackupCategory(val id: String, val name: String, val icon: String, val type: String, val isDefault: Boolean, val sortOrder: Int)

@Serializable
data class BackupRule(val id: String, val pattern: String, val categoryId: String, val userDefined: Boolean, val updatedAt: Long, val displayName: String? = null)

@Serializable data class BackupPerson(val id: String, val name: String, val phone: String? = null, val email: String? = null, val isMe: Boolean, val archived: Boolean = false, val createdAt: Long, val updatedAt: Long)
@Serializable data class BackupGroup(val id: String, val name: String, val kind: String, val icon: String, val description: String? = null, val currency: String, val archived: Boolean, val simplifyDebts: Boolean, val deleted: Boolean, val createdAt: Long, val updatedAt: Long)
@Serializable data class BackupMember(val groupId: String, val personId: String, val joinedAt: Long, val removedAt: Long? = null)
@Serializable data class BackupPart(val personId: String, val amountMinor: Long, val input: Long? = null)
@Serializable data class BackupSplitExpense(
    val id: String, val groupId: String? = null, val title: String, val amountMinor: Long, val currency: String, val categoryId: String, val occurredAt: Long,
    val method: String, val notes: String? = null, val sourceTransactionId: String? = null, val deleted: Boolean, val createdAt: Long, val updatedAt: Long,
    val payers: List<BackupPart>, val shares: List<BackupPart>,
)
@Serializable data class BackupSettlement(
    val id: String, val groupId: String? = null, val fromPersonId: String, val toPersonId: String, val amountMinor: Long, val currency: String, val method: String,
    val occurredAt: Long, val note: String? = null, val linkedTransactionId: String? = null, val deleted: Boolean, val createdAt: Long, val updatedAt: Long,
)

@Serializable
data class BackupFile(
    val format: String = FORMAT,
    val version: Int = 2,
    val exportedAt: Long,
    val transactions: List<BackupTransaction>,
    val categories: List<BackupCategory>,
    val merchantRules: List<BackupRule>,
    // Splits (added in backup version 2; absent in older files).
    val people: List<BackupPerson> = emptyList(),
    val groups: List<BackupGroup> = emptyList(),
    val members: List<BackupMember> = emptyList(),
    val splitExpenses: List<BackupSplitExpense> = emptyList(),
    val settlements: List<BackupSettlement> = emptyList(),
    // Accounts (absent in older files).
    val accounts: List<BackupAccount> = emptyList(),
    // Pending payments (absent in older files).
    val pendingPayments: List<BackupPending> = emptyList(),
) {
    companion object { const val FORMAT = "pocketzero-backup" }
}

data class ImportSummary(val transactions: Int, val rules: Int)

/**
 * Export/import of the ledger. Raw notification text is deliberately never exported.
 */
@Singleton
class BackupManager @Inject constructor(private val db: PocketZeroDatabase) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = false }

    suspend fun exportJson(password: CharArray?): ByteArray {
        val file = BackupFile(
            exportedAt = System.currentTimeMillis(),
            transactions = db.transactionDao().all().map { it.toBackup() },
            categories = db.categoryDao().all().map { BackupCategory(it.id, it.name, it.icon, it.categoryType.name, it.isDefault, it.sortOrder) },
            merchantRules = db.merchantRuleDao().all().map { BackupRule(it.id, it.merchantPattern, it.categoryId, it.userDefined, it.updatedAt, it.displayName) },
            accounts = db.accountDao().all().map {
                BackupAccount(it.id, it.kind, it.institution, it.suffix, it.name, it.currency, it.reportedBalanceMinor, it.reportedBalanceKind, it.balanceReportedAt, it.hidden, it.createdAt, it.updatedAt)
            },
            pendingPayments = db.pendingPaymentDao().all().map {
                BackupPending(
                    it.id, it.amountMinor, it.currency, it.direction, it.type, it.merchant, it.merchantKey, it.reference, it.accountHint, it.paymentMethod,
                    it.counterpartyVpa, it.sourcePackage, it.sourceSender, it.sourceType, it.observedAt, it.scheduledFor, it.state, it.transactionId, it.resolvedAt,
                )
            },
            people = db.splitDao().allPeople().map { BackupPerson(it.id, it.name, it.phone, it.email, it.isMe, it.archived, it.createdAt, it.updatedAt) },
            groups = db.splitDao().allGroups().map { BackupGroup(it.id, it.name, it.kind.name, it.icon, it.description, it.currency, it.archived, it.simplifyDebts, it.deleted, it.createdAt, it.updatedAt) },
            members = db.splitDao().allMembers().map { BackupMember(it.groupId, it.personId, it.joinedAt, it.removedAt) },
            splitExpenses = db.splitDao().allExpenses().map { w ->
                val e = w.expense
                BackupSplitExpense(e.id, e.groupId, e.title, e.amountMinor, e.currency, e.categoryId, e.occurredAt, e.method.name, e.notes, e.sourceTransactionId, e.deleted, e.createdAt, e.updatedAt,
                    w.payers.map { BackupPart(it.personId, it.amountMinor) }, w.shares.map { BackupPart(it.personId, it.amountMinor, it.input) })
            },
            settlements = db.splitDao().allSettlements().map {
                BackupSettlement(it.id, it.groupId, it.fromPersonId, it.toPersonId, it.amountMinor, it.currency, it.method.name, it.occurredAt, it.note, it.linkedTransactionId, it.deleted, it.createdAt, it.updatedAt)
            },
        )
        val bytes = json.encodeToString(BackupFile.serializer(), file).toByteArray(Charsets.UTF_8)
        return if (password != null && password.isNotEmpty()) BackupCrypto.encrypt(bytes, password) else bytes
    }

    suspend fun exportCsv(zone: ZoneId = ZoneId.systemDefault()): ByteArray {
        val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(zone)
        val sb = StringBuilder("date,type,amount,currency,merchant,category,payment_method,source,reference,notes\n")
        db.transactionDao().all().forEach { t ->
            sb.append(listOf(
                fmt.format(Instant.ofEpochMilli(t.transactionTime)), t.transactionType.name, Money.toDecimal(t.amountMinor).toPlainString(), t.currency,
                t.merchant.orEmpty(), t.categoryId, t.paymentMethod.name, if (t.isManuallyAdded) "manual" else t.sourcePackage.orEmpty(),
                t.transactionReference.orEmpty(), t.notes.orEmpty(),
            ).joinToString(",") { csv(it) }).append('\n')
        }
        return sb.toString().toByteArray(Charsets.UTF_8)
    }

    private fun csv(v: String): String {
        // Neutralise spreadsheet formula injection and quote as needed.
        val safe = if (v.isNotEmpty() && v.first() in "=+-@") "'$v" else v
        return if (safe.any { it == ',' || it == '"' || it == '\n' }) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
    }

    fun needsPassword(bytes: ByteArray) = BackupCrypto.isEncrypted(bytes)

    /** Restores a backup. Existing entries with the same id are replaced; others are kept. */
    suspend fun import(bytes: ByteArray, password: CharArray?): ImportSummary {
        val plain = if (BackupCrypto.isEncrypted(bytes)) {
            requireNotNull(password) { "Password required" }
            BackupCrypto.decrypt(bytes, password)
        } else bytes
        val file = try {
            json.decodeFromString(BackupFile.serializer(), plain.toString(Charsets.UTF_8))
        } catch (e: Exception) {
            throw IllegalArgumentException("This file is not a Pocket Zero backup.")
        }
        require(file.format == BackupFile.FORMAT) { "This file is not a Pocket Zero backup." }
        db.withTransaction {
            db.categoryDao().upsert(file.categories.map {
                CategoryEntity(it.id, it.name, it.icon, enumOr(it.type, CategoryType.EXPENSE), it.isDefault, it.sortOrder)
            })
            db.merchantRuleDao().upsertAll(file.merchantRules.map { MerchantRuleEntity(it.id, it.pattern, it.categoryId, it.userDefined, it.updatedAt, it.displayName) })
            db.accountDao().upsertAll(
                file.accounts.map {
                    com.pocketzero.data.entities.AccountEntity(
                        it.id, it.kind, it.institution, it.suffix, it.name, it.currency, it.reportedBalanceMinor, it.reportedBalanceKind, it.balanceReportedAt,
                        it.hidden, it.createdAt, it.updatedAt,
                    )
                },
            )
            db.transactionDao().upsertAll(file.transactions.map { it.toEntity() })
            db.pendingPaymentDao().upsertAll(
                file.pendingPayments.map {
                    com.pocketzero.data.entities.PendingPaymentEntity(
                        it.id, it.amountMinor, it.currency, it.direction, it.type, it.merchant, it.merchantKey, it.reference, it.accountHint, it.paymentMethod,
                        it.counterpartyVpa, it.sourcePackage, it.sourceSender, it.sourceType, it.observedAt, it.scheduledFor, it.state, it.transactionId, it.resolvedAt,
                    )
                },
            )
            restoreSplits(file)
        }
        return ImportSummary(file.transactions.size, file.merchantRules.size)
    }

    private suspend fun restoreSplits(file: BackupFile) {
        val dao = db.splitDao()
        val existingMe = dao.me()
        // A backup's "me" becomes this device's "me" so balances keep their point of view.
        val meRemap = file.people.firstOrNull { it.isMe }?.id?.let { old -> if (existingMe != null && existingMe.id != old) old to existingMe.id else null }
        fun pid(id: String) = if (meRemap != null && id == meRemap.first) meRemap.second else id
        val txIds = db.transactionDao().all().map { it.id }.toSet()
        file.people.filter { !(it.isMe && existingMe != null) }.forEach {
            dao.upsertPerson(PersonEntity(it.id, it.name, it.phone, it.email, it.isMe, it.archived, it.createdAt, it.updatedAt))
        }
        file.groups.forEach {
            dao.upsertGroup(SplitGroupEntity(it.id, it.name, enumOr(it.kind, GroupKind.OTHER), it.icon, it.description, it.currency, it.archived, it.simplifyDebts, it.deleted, it.createdAt, it.updatedAt))
        }
        file.members.forEach { dao.upsertMember(GroupMemberEntity(it.groupId, pid(it.personId), it.joinedAt, it.removedAt)) }
        file.splitExpenses.forEach { e ->
            dao.upsertExpense(
                SplitExpenseEntity(e.id, e.groupId, e.title, e.amountMinor, e.currency, e.categoryId, e.occurredAt, enumOr(e.method, SplitMethod.EXACT), e.notes, null,
                    e.sourceTransactionId?.takeIf { it in txIds }, e.deleted, e.createdAt, e.updatedAt),
            )
            dao.clearPayers(e.id); dao.clearShares(e.id)
            dao.insertPayers(e.payers.map { ExpensePayerEntity(e.id, pid(it.personId), it.amountMinor) })
            dao.insertShares(e.shares.map { ExpenseShareEntity(e.id, pid(it.personId), it.amountMinor, it.input) })
        }
        file.settlements.forEach {
            dao.upsertSettlement(
                SettlementEntity(it.id, it.groupId, pid(it.fromPersonId), pid(it.toPersonId), it.amountMinor, it.currency, enumOr(it.method, SettlementMethod.OTHER), it.occurredAt,
                    it.note, it.linkedTransactionId?.takeIf { t -> t in txIds }, it.deleted, it.createdAt, it.updatedAt),
            )
        }
    }

    private fun TransactionEntity.toBackup() = BackupTransaction(
        id, amountMinor, currency, merchant, merchantKey, categoryId, transactionType.name, paymentMethod.name, transactionTime, timeSource.name,
        transactionReference, accountHint, sourcePackage, sourceSender, sourceType.name, confidenceScore, isManuallyAdded, isVerified, reviewStatus.name,
        isRecurring, linkedTransactionId, notes, createdAt, updatedAt, paymentApp, counterpartyVpa, userEdited, decisionMethod, decisionDetail,
        accountId, counterAccountId, direction?.name,
    )

    private fun BackupTransaction.toEntity() = TransactionEntity(
        id = id, amountMinor = amountMinor, currency = currency, merchant = merchant, merchantKey = merchantKey, categoryId = categoryId,
        transactionType = enumOr(type, TransactionType.UNKNOWN), paymentMethod = enumOr(paymentMethod, PaymentMethod.UNKNOWN),
        transactionTime = transactionTime, timeSource = enumOr(timeSource, TimeSource.MANUAL), transactionReference = reference,
        accountHint = accountHint, sourcePackage = sourcePackage, sourceSender = sourceSender, sourceType = enumOr(sourceType, SourceType.UNKNOWN),
        originalNotificationText = null, confidenceScore = confidence, isManuallyAdded = isManual, isVerified = isVerified,
        reviewStatus = enumOr(reviewStatus, ReviewStatus.NEEDS_REVIEW), isRecurring = isRecurring, linkedTransactionId = linkedTransactionId,
        notes = notes, createdAt = createdAt, updatedAt = updatedAt, paymentApp = paymentApp, counterpartyVpa = counterpartyVpa,
        userEdited = userEdited, decisionMethod = decisionMethod, decisionDetail = decisionDetail,
        accountId = accountId, counterAccountId = counterAccountId,
        direction = com.pocketzero.domain.models.Direction.entries.firstOrNull { it.name == direction },
    )

    private inline fun <reified E : Enum<E>> enumOr(name: String, default: E): E = enumValues<E>().firstOrNull { it.name == name } ?: default
}
