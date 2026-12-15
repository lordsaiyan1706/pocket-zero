package com.pocketzero.data.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import com.pocketzero.data.dao.CategoryDao
import com.pocketzero.data.dao.DuplicateEventDao
import com.pocketzero.data.dao.MerchantRuleDao
import com.pocketzero.data.dao.NotificationEventDao
import com.pocketzero.data.dao.SplitDao
import com.pocketzero.data.dao.TransactionDao
import com.pocketzero.data.entities.CategoryEntity
import com.pocketzero.data.entities.DuplicateEventEntity
import com.pocketzero.data.entities.MerchantRuleEntity
import com.pocketzero.data.entities.NotificationEventEntity
import com.pocketzero.data.entities.TransactionEntity
import com.pocketzero.data.entities.ExpensePayerEntity
import com.pocketzero.data.entities.ExpenseShareEntity
import com.pocketzero.data.entities.GroupMemberEntity
import com.pocketzero.data.entities.PersonEntity
import com.pocketzero.data.entities.SettlementEntity
import com.pocketzero.data.entities.SplitExpenseEntity
import com.pocketzero.data.entities.SplitGroupEntity

@Database(
    entities = [
        TransactionEntity::class,
        NotificationEventEntity::class,
        CategoryEntity::class,
        MerchantRuleEntity::class,
        DuplicateEventEntity::class,
        PersonEntity::class,
        SplitGroupEntity::class,
        GroupMemberEntity::class,
        SplitExpenseEntity::class,
        ExpensePayerEntity::class,
        ExpenseShareEntity::class,
        SettlementEntity::class,
        com.pocketzero.data.entities.TransactionHistoryEntity::class,
        com.pocketzero.data.entities.AccountEntity::class,
        com.pocketzero.data.entities.PendingPaymentEntity::class,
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
    abstract fun splitDao(): SplitDao
    abstract fun accountDao(): com.pocketzero.data.dao.AccountDao
    abstract fun pendingPaymentDao(): com.pocketzero.data.dao.PendingPaymentDao

    companion object {
        const val VERSION = 6
        const val NAME = "pocketzero.db"

        /**
         * Explicit migrations only: destructive fallback is never enabled, so an upgrade can never silently wipe
         * the user's ledger. Add `Migration(n, n + 1)` objects here and a test in DatabaseMigrationTest.
         */
        val MIGRATIONS: Array<Migration> = arrayOf(Migrations.MIGRATION_1_2, Migrations.MIGRATION_2_3, Migrations.MIGRATION_3_4, Migrations.MIGRATION_4_5, Migrations.MIGRATION_5_6)
    }
}
