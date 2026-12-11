package com.pocketzero.data.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import com.pocketzero.data.dao.CategoryDao
import com.pocketzero.data.dao.DuplicateEventDao
import com.pocketzero.data.dao.MerchantRuleDao
import com.pocketzero.data.dao.NotificationEventDao
import com.pocketzero.data.dao.TransactionDao
import com.pocketzero.data.entities.CategoryEntity
import com.pocketzero.data.entities.DuplicateEventEntity
import com.pocketzero.data.entities.MerchantRuleEntity
import com.pocketzero.data.entities.NotificationEventEntity
import com.pocketzero.data.entities.TransactionEntity

@Database(
    entities = [
        TransactionEntity::class,
        NotificationEventEntity::class,
        CategoryEntity::class,
        MerchantRuleEntity::class,
        DuplicateEventEntity::class,
    ],
    version = PocketZeroDatabase.VERSION,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class PocketZeroDatabase : RoomDatabase() {
    abstract fun transactionDao(): TransactionDao
    abstract fun notificationEventDao(): NotificationEventDao
    abstract fun categoryDao(): CategoryDao
    abstract fun merchantRuleDao(): MerchantRuleDao
    abstract fun duplicateEventDao(): DuplicateEventDao

    companion object {
        const val VERSION = 1
        const val NAME = "pocketzero.db"

        /**
         * Explicit migrations only: destructive fallback is never enabled, so an upgrade can never silently wipe
         * the user's ledger. Add `Migration(n, n + 1)` objects here and a test in DatabaseMigrationTest.
         */
        val MIGRATIONS: Array<Migration> = arrayOf()
    }
}
