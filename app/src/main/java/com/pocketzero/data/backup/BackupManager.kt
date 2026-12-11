package com.pocketzero.data.backup

import androidx.room.withTransaction
import com.pocketzero.data.database.PocketZeroDatabase
import com.pocketzero.data.entities.CategoryEntity
import com.pocketzero.data.entities.MerchantRuleEntity
import com.pocketzero.data.entities.TransactionEntity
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
)

@Serializable
data class BackupCategory(val id: String, val name: String, val icon: String, val type: String, val isDefault: Boolean, val sortOrder: Int)

@Serializable
data class BackupRule(val id: String, val pattern: String, val categoryId: String, val userDefined: Boolean, val updatedAt: Long)

@Serializable
data class BackupFile(
    val format: String = FORMAT,
    val version: Int = 1,
    val exportedAt: Long,
    val transactions: List<BackupTransaction>,
    val categories: List<BackupCategory>,
    val merchantRules: List<BackupRule>,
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
            merchantRules = db.merchantRuleDao().all().map { BackupRule(it.id, it.merchantPattern, it.categoryId, it.userDefined, it.updatedAt) },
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
            db.merchantRuleDao().upsertAll(file.merchantRules.map { MerchantRuleEntity(it.id, it.pattern, it.categoryId, it.userDefined, it.updatedAt) })
            db.transactionDao().upsertAll(file.transactions.map { it.toEntity() })
        }
        return ImportSummary(file.transactions.size, file.merchantRules.size)
    }

    private fun TransactionEntity.toBackup() = BackupTransaction(
        id, amountMinor, currency, merchant, merchantKey, categoryId, transactionType.name, paymentMethod.name, transactionTime, timeSource.name,
        transactionReference, accountHint, sourcePackage, sourceSender, sourceType.name, confidenceScore, isManuallyAdded, isVerified, reviewStatus.name,
        isRecurring, linkedTransactionId, notes, createdAt, updatedAt,
    )

    private fun BackupTransaction.toEntity() = TransactionEntity(
        id = id, amountMinor = amountMinor, currency = currency, merchant = merchant, merchantKey = merchantKey, categoryId = categoryId,
        transactionType = enumOr(type, TransactionType.UNKNOWN), paymentMethod = enumOr(paymentMethod, PaymentMethod.UNKNOWN),
        transactionTime = transactionTime, timeSource = enumOr(timeSource, TimeSource.MANUAL), transactionReference = reference,
        accountHint = accountHint, sourcePackage = sourcePackage, sourceSender = sourceSender, sourceType = enumOr(sourceType, SourceType.UNKNOWN),
        originalNotificationText = null, confidenceScore = confidence, isManuallyAdded = isManual, isVerified = isVerified,
        reviewStatus = enumOr(reviewStatus, ReviewStatus.NEEDS_REVIEW), isRecurring = isRecurring, linkedTransactionId = linkedTransactionId,
        notes = notes, createdAt = createdAt, updatedAt = updatedAt,
    )

    private inline fun <reified E : Enum<E>> enumOr(name: String, default: E): E = enumValues<E>().firstOrNull { it.name == name } ?: default
}
