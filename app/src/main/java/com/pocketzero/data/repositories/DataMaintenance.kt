package com.pocketzero.data.repositories

import androidx.room.withTransaction
import com.pocketzero.data.database.PocketZeroDatabase
import com.pocketzero.data.preferences.SettingsRepository
import com.pocketzero.data.database.toDomain
import com.pocketzero.domain.categorization.Categorizer
import com.pocketzero.domain.categorization.CategoryIds
import com.pocketzero.domain.categorization.MerchantNormalizer
import com.pocketzero.domain.categorization.MerchantResolver
import com.pocketzero.domain.categorization.PaymentApps
import com.pocketzero.domain.models.ReviewStatus
import com.pocketzero.domain.models.TransactionType
import com.pocketzero.domain.parsers.VpaExtractor
import com.pocketzero.domain.parsers.TransactionDetector
import javax.inject.Inject
import javax.inject.Singleton

/** Retention and deletion controls. */
@Singleton
class DataMaintenance @Inject constructor(
    private val db: PocketZeroDatabase,
    private val settings: SettingsRepository,
    private val categories: CategoryRepository,
) {
    /** Receipt photos attached to split expenses (set by the app; null in tests). */
    var receiptsDir: java.io.File? = null
    /** Applies the user's retention settings. Runs daily in the background and when settings change. */
    suspend fun applyRetention(now: Long = System.currentTimeMillis()) {
        val s = settings.current()
        val tx = db.transactionDao()
        if (!s.storeRawText) tx.clearAllRawText() else tx.clearRawTextBefore(now - s.rawTextRetentionDays * DAY)
        db.notificationEventDao().deleteBefore(now - EVENT_RETENTION_DAYS * DAY)
        db.duplicateEventDao().deleteResolvedBefore(now - DUPLICATE_LOG_RETENTION_DAYS * DAY)
    }

    suspend fun clearRawTextNow() = db.transactionDao().clearAllRawText()

    /**
     * After the detection rules improve, re-run them once over stored automatic captures that still have their
     * notification text. Entries that no longer qualify (bill reminders, loan offers, ...) are moved to review and
     * leave the totals. Nothing is deleted; the user decides. Returns how many were moved.
     */
    suspend fun recheckCaptures(now: Long = System.currentTimeMillis()): Int {
        if (settings.detectorRulesVersion() >= TransactionDetector.RULES_VERSION) return 0
        var moved = 0
        db.withTransaction {
            db.transactionDao().autoCapturesWithText().forEach { t ->
                if (t.userEdited) return@forEach // the user has already looked at it
                val text = t.originalNotificationText ?: return@forEach
                if (TransactionDetector.detect(text) != TransactionDetector.Outcome.TRANSACTION) {
                    db.transactionDao().update(t.copy(reviewStatus = ReviewStatus.SUGGESTED, isVerified = false, updatedAt = now))
                    moved++
                }
            }
        }
        settings.setDetectorRulesVersion(TransactionDetector.RULES_VERSION)
        return moved
    }

    /**
     * Once, after payment apps, payee UPI IDs and brand names were added: fills them into automatic captures
     * recorded before. Only from evidence already stored (the reporting app, merged reports, the kept notification
     * text); nothing is guessed, and names the user typed are kept unless they already name a known brand.
     * Returns how many transactions changed.
     */
    suspend fun enrichHistory(now: Long = System.currentTimeMillis()): Int {
        if (settings.enrichmentVersion() >= ENRICHMENT_VERSION) return 0
        var changed = 0
        db.withTransaction {
            val reportedBy = db.duplicateEventDao().merged()
                .groupBy { it.existingTransactionId }
                .mapValues { (_, events) -> events.firstNotNullOfOrNull { PaymentApps.fromPackage(it.incomingSource?.substringBefore('#')) } }
            val rules = db.merchantRuleDao().all().map { it.toDomain() }
            val categorizer = Categorizer()
            db.transactionDao().all().filter { !it.isManuallyAdded && !it.userEdited }.forEach { t ->
                val cash = t.transactionType == TransactionType.CASH_WITHDRAWAL
                val app = t.paymentApp ?: PaymentApps.fromPackage(t.sourcePackage) ?: reportedBy[t.id]
                val vpa = t.counterpartyVpa ?: t.originalNotificationText?.takeUnless { cash }?.let(VpaExtractor::extract)
                // The payee's ID only names the business when the name shown may still be the bank's own wording.
                val untouched = t.merchant == null || '@' in t.merchant || t.updatedAt == t.createdAt
                val brand = if (cash) null else MerchantResolver.resolve(t.merchant, vpa?.takeIf { untouched })
                val key = brand?.let { MerchantNormalizer.key(it) } ?: t.merchantKey
                val category = if (brand != null && t.categoryId == CategoryIds.OTHERS && t.transactionType == TransactionType.EXPENSE) {
                    categorizer.categorize(t.transactionType, key, null, rules, vpa)
                } else t.categoryId
                val updated = t.copy(paymentApp = app, counterpartyVpa = vpa, merchant = brand ?: t.merchant, merchantKey = key, categoryId = category)
                if (updated != t) {
                    db.transactionDao().update(updated.copy(updatedAt = now))
                    changed++
                }
            }
        }
        settings.setEnrichmentVersion(ENRICHMENT_VERSION)
        return changed
    }

    /** Deletes every transaction, log and learned rule, and resets settings. */
    suspend fun deleteEverything() {
        db.withTransaction {
            // Splits first: its rows reference people and transactions.
            db.splitDao().deleteAllExpenses()
            db.splitDao().deleteAllSettlements()
            db.splitDao().deleteAllMembers()
            db.splitDao().deleteAllGroups()
            db.splitDao().deleteAllPeople()
            db.transactionDao().deleteAll()
            db.notificationEventDao().deleteAll()
            db.duplicateEventDao().deleteAll()
            db.merchantRuleDao().deleteAll()
        }
        settings.clear()
        receiptsDir?.deleteRecursively()
        categories.seedDefaults()
    }

    companion object {
        private const val DAY = 24 * 60 * 60 * 1000L
        /** Fingerprints only need to outlive late or re-delivered notifications. */
        const val EVENT_RETENTION_DAYS = 60L
        const val DUPLICATE_LOG_RETENTION_DAYS = 365L
        /** Bump when [enrichHistory] learns something new to fill in. */
        const val ENRICHMENT_VERSION = 1
    }
}
