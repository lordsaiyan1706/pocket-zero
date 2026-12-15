package com.pocketzero.data.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

object Migrations {
    /**
     * Pending payments. Additive: one new table. Pending messages seen before this version kept no fields, so
     * nothing is backfilled.
     */
    val MIGRATION_5_6 = object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `pending_payments` (`id` TEXT NOT NULL, `amountMinor` INTEGER NOT NULL, `currency` TEXT NOT NULL, " +
                    "`direction` TEXT NOT NULL, `type` TEXT NOT NULL, `merchant` TEXT, `merchantKey` TEXT, `reference` TEXT, `accountHint` TEXT, " +
                    "`paymentMethod` TEXT NOT NULL, `counterpartyVpa` TEXT, `sourcePackage` TEXT, `sourceSender` TEXT, `sourceType` TEXT NOT NULL, " +
                    "`observedAt` INTEGER NOT NULL, `scheduledFor` INTEGER, `state` TEXT NOT NULL, `transactionId` TEXT, `resolvedAt` INTEGER, " +
                    "PRIMARY KEY(`id`))",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_pending_payments_state` ON `pending_payments` (`state`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_pending_payments_transactionId` ON `pending_payments` (`transactionId`)")
        }
    }

    /**
     * Accounts. Additive: a new table, and three nullable columns on transactions. The direction of entries whose
     * type implies it is filled in here; accounts themselves are linked afterwards from stored evidence
     * (DataMaintenance.linkAccounts), so nothing is guessed in SQL.
     */
    val MIGRATION_4_5 = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `accounts` (`id` TEXT NOT NULL, `kind` TEXT NOT NULL, `institution` TEXT, `suffix` TEXT, `name` TEXT, " +
                    "`currency` TEXT NOT NULL, `reportedBalanceMinor` INTEGER, `reportedBalanceKind` TEXT, `balanceReportedAt` INTEGER, " +
                    "`hidden` INTEGER NOT NULL DEFAULT 0, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_accounts_suffix` ON `accounts` (`suffix`)")
            db.execSQL("ALTER TABLE `transactions` ADD COLUMN `accountId` TEXT")
            db.execSQL("ALTER TABLE `transactions` ADD COLUMN `counterAccountId` TEXT")
            db.execSQL("ALTER TABLE `transactions` ADD COLUMN `direction` TEXT")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_accountId` ON `transactions` (`accountId`)")
            db.execSQL(
                "UPDATE `transactions` SET `direction` = 'DEBIT' WHERE `transactionType` IN " +
                    "('EXPENSE','CASH_WITHDRAWAL','INVESTMENT','INCOME_REVERSAL')",
            )
            db.execSQL(
                "UPDATE `transactions` SET `direction` = 'CREDIT' WHERE `transactionType` IN " +
                    "('INCOME','REFUND','REVERSAL','INVESTMENT_RETURN','LOAN_DISBURSEMENT')",
            )
        }
    }

    /**
     * User corrections and category explanations. Additive only: existing rows keep every value, are marked as not
     * user-edited (manual entries count as the user's own), and gain an empty edit history.
     */
    val MIGRATION_3_4 = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `transactions` ADD COLUMN `userEdited` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE `transactions` ADD COLUMN `decisionMethod` TEXT")
            db.execSQL("ALTER TABLE `transactions` ADD COLUMN `decisionDetail` TEXT")
            db.execSQL("UPDATE `transactions` SET `userEdited` = 1 WHERE `isManuallyAdded` = 1")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `transaction_history` (`id` TEXT NOT NULL, `transactionId` TEXT NOT NULL, `field` TEXT NOT NULL, " +
                    "`oldValue` TEXT, `newValue` TEXT, `actor` TEXT NOT NULL, `changedAt` INTEGER NOT NULL, PRIMARY KEY(`id`), " +
                    "FOREIGN KEY(`transactionId`) REFERENCES `transactions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_transaction_history_transactionId` ON `transaction_history` (`transactionId`)")
        }
    }

    /** Payment app and UPI ID on transactions; learned merchant names on rules. Additive, nullable columns only. */
    val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `transactions` ADD COLUMN `paymentApp` TEXT")
            db.execSQL("ALTER TABLE `transactions` ADD COLUMN `counterpartyVpa` TEXT")
            db.execSQL("ALTER TABLE `merchant_rules` ADD COLUMN `displayName` TEXT")
        }
    }

    /** Adds Splits. Existing tables are untouched. SQL generated from the exported v2 schema. */
    val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            SPLITS_TABLES.forEach(db::execSQL)
        }
    }

    private val SPLITS_TABLES = listOf(
        "CREATE TABLE IF NOT EXISTS `people` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `phone` TEXT, `email` TEXT, `isMe` INTEGER NOT NULL, `archived` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))",
        "CREATE INDEX IF NOT EXISTS `index_people_isMe` ON `people` (`isMe`)",
        "CREATE TABLE IF NOT EXISTS `split_groups` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `kind` TEXT NOT NULL, `icon` TEXT NOT NULL, `description` TEXT, `currency` TEXT NOT NULL, `archived` INTEGER NOT NULL, `simplifyDebts` INTEGER NOT NULL, `deleted` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))",
        "CREATE TABLE IF NOT EXISTS `group_members` (`groupId` TEXT NOT NULL, `personId` TEXT NOT NULL, `joinedAt` INTEGER NOT NULL, `removedAt` INTEGER, PRIMARY KEY(`groupId`, `personId`), FOREIGN KEY(`groupId`) REFERENCES `split_groups`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`personId`) REFERENCES `people`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT )",
        "CREATE INDEX IF NOT EXISTS `index_group_members_personId` ON `group_members` (`personId`)",
        "CREATE TABLE IF NOT EXISTS `split_expenses` (`id` TEXT NOT NULL, `groupId` TEXT, `title` TEXT NOT NULL, `amountMinor` INTEGER NOT NULL, `currency` TEXT NOT NULL, `categoryId` TEXT NOT NULL, `occurredAt` INTEGER NOT NULL, `method` TEXT NOT NULL, `notes` TEXT, `receiptPath` TEXT, `sourceTransactionId` TEXT, `deleted` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`groupId`) REFERENCES `split_groups`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT , FOREIGN KEY(`sourceTransactionId`) REFERENCES `transactions`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )",
        "CREATE INDEX IF NOT EXISTS `index_split_expenses_groupId` ON `split_expenses` (`groupId`)",
        "CREATE INDEX IF NOT EXISTS `index_split_expenses_occurredAt` ON `split_expenses` (`occurredAt`)",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_split_expenses_sourceTransactionId` ON `split_expenses` (`sourceTransactionId`)",
        "CREATE TABLE IF NOT EXISTS `expense_payers` (`expenseId` TEXT NOT NULL, `personId` TEXT NOT NULL, `amountMinor` INTEGER NOT NULL, PRIMARY KEY(`expenseId`, `personId`), FOREIGN KEY(`expenseId`) REFERENCES `split_expenses`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`personId`) REFERENCES `people`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT )",
        "CREATE INDEX IF NOT EXISTS `index_expense_payers_personId` ON `expense_payers` (`personId`)",
        "CREATE TABLE IF NOT EXISTS `expense_shares` (`expenseId` TEXT NOT NULL, `personId` TEXT NOT NULL, `amountMinor` INTEGER NOT NULL, `input` INTEGER, PRIMARY KEY(`expenseId`, `personId`), FOREIGN KEY(`expenseId`) REFERENCES `split_expenses`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`personId`) REFERENCES `people`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT )",
        "CREATE INDEX IF NOT EXISTS `index_expense_shares_personId` ON `expense_shares` (`personId`)",
        "CREATE TABLE IF NOT EXISTS `settlements` (`id` TEXT NOT NULL, `groupId` TEXT, `fromPersonId` TEXT NOT NULL, `toPersonId` TEXT NOT NULL, `amountMinor` INTEGER NOT NULL, `currency` TEXT NOT NULL, `method` TEXT NOT NULL, `occurredAt` INTEGER NOT NULL, `note` TEXT, `linkedTransactionId` TEXT, `deleted` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`groupId`) REFERENCES `split_groups`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT , FOREIGN KEY(`fromPersonId`) REFERENCES `people`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT , FOREIGN KEY(`toPersonId`) REFERENCES `people`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT , FOREIGN KEY(`linkedTransactionId`) REFERENCES `transactions`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )",
        "CREATE INDEX IF NOT EXISTS `index_settlements_groupId` ON `settlements` (`groupId`)",
        "CREATE INDEX IF NOT EXISTS `index_settlements_fromPersonId` ON `settlements` (`fromPersonId`)",
        "CREATE INDEX IF NOT EXISTS `index_settlements_toPersonId` ON `settlements` (`toPersonId`)",
        "CREATE INDEX IF NOT EXISTS `index_settlements_occurredAt` ON `settlements` (`occurredAt`)",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_settlements_linkedTransactionId` ON `settlements` (`linkedTransactionId`)",
    )
}
