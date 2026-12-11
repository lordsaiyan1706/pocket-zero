package com.pocketzero.data.repositories

import androidx.room.withTransaction
import com.pocketzero.data.database.PocketZeroDatabase
import com.pocketzero.data.preferences.SettingsRepository
import javax.inject.Inject
import javax.inject.Singleton

/** Retention and deletion controls. */
@Singleton
class DataMaintenance @Inject constructor(
    private val db: PocketZeroDatabase,
    private val settings: SettingsRepository,
    private val categories: CategoryRepository,
) {
    /** Applies the user's retention settings. Runs daily in the background and when settings change. */
    suspend fun applyRetention(now: Long = System.currentTimeMillis()) {
        val s = settings.current()
        val tx = db.transactionDao()
        if (!s.storeRawText) tx.clearAllRawText() else tx.clearRawTextBefore(now - s.rawTextRetentionDays * DAY)
        db.notificationEventDao().deleteBefore(now - EVENT_RETENTION_DAYS * DAY)
        db.duplicateEventDao().deleteResolvedBefore(now - DUPLICATE_LOG_RETENTION_DAYS * DAY)
    }

    suspend fun clearRawTextNow() = db.transactionDao().clearAllRawText()

    /** Deletes every transaction, log and learned rule, and resets settings. */
    suspend fun deleteEverything() {
        db.withTransaction {
            db.transactionDao().deleteAll()
            db.notificationEventDao().deleteAll()
            db.duplicateEventDao().deleteAll()
            db.merchantRuleDao().deleteAll()
        }
        settings.clear()
        categories.seedDefaults()
    }

    companion object {
        private const val DAY = 24 * 60 * 60 * 1000L
        /** Fingerprints only need to outlive late or re-delivered notifications. */
        const val EVENT_RETENTION_DAYS = 60L
        const val DUPLICATE_LOG_RETENTION_DAYS = 365L
    }
}
