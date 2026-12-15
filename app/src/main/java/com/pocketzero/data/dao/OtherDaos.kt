package com.pocketzero.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import com.pocketzero.data.entities.CategoryEntity
import com.pocketzero.data.entities.DuplicateEventEntity
import com.pocketzero.data.entities.MerchantRuleEntity
import com.pocketzero.data.entities.NotificationEventEntity
import kotlinx.coroutines.flow.Flow

data class SourceReport(val existingTransactionId: String, val incomingSource: String?)

@Dao
interface NotificationEventDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(event: NotificationEventEntity)

    @Query("SELECT * FROM notification_events WHERE notificationFingerprint = :fp AND receivedAt >= :since ORDER BY receivedAt DESC LIMIT 1")
    suspend fun findByFingerprint(fp: String, since: Long): NotificationEventEntity?

    @Query("SELECT * FROM notification_events WHERE notificationKey = :key AND receivedAt >= :since ORDER BY receivedAt DESC")
    suspend fun findByKey(key: String, since: Long): List<NotificationEventEntity>

    @Query("SELECT * FROM notification_events ORDER BY receivedAt DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<NotificationEventEntity>>

    @Query("SELECT MAX(receivedAt) FROM notification_events")
    fun observeLastReceived(): Flow<Long?>

    @Query("SELECT DISTINCT sourcePackage FROM notification_events")
    fun observeSeenPackages(): Flow<List<String>>

    @Query("UPDATE notification_events SET linkedTransactionId = NULL WHERE linkedTransactionId = :txId")
    suspend fun unlink(txId: String)

    @Query("DELETE FROM notification_events WHERE receivedAt < :before")
    suspend fun deleteBefore(before: Long): Int

    @Query("DELETE FROM notification_events")
    suspend fun deleteAll()
}

@Dao
interface CategoryDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(categories: List<CategoryEntity>)

    @Upsert
    suspend fun upsert(categories: List<CategoryEntity>)

    @Query("SELECT * FROM categories ORDER BY sortOrder")
    fun observeAll(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories ORDER BY sortOrder")
    suspend fun all(): List<CategoryEntity>
}

@Dao
interface MerchantRuleDao {
    @Upsert
    suspend fun upsert(rule: MerchantRuleEntity)

    @Upsert
    suspend fun upsertAll(rules: List<MerchantRuleEntity>)

    @Query("SELECT * FROM merchant_rules")
    suspend fun all(): List<MerchantRuleEntity>

    @Query("SELECT * FROM merchant_rules WHERE merchantPattern = :pattern")
    suspend fun find(pattern: String): MerchantRuleEntity?

    @Query("SELECT * FROM merchant_rules WHERE userDefined = 1 ORDER BY updatedAt DESC")
    fun observeUserRules(): Flow<List<MerchantRuleEntity>>

    @Query("DELETE FROM merchant_rules WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM merchant_rules")
    suspend fun deleteAll()
}

@Dao
interface DuplicateEventDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(event: DuplicateEventEntity)

    @Query("SELECT * FROM duplicate_events WHERE id = :id")
    suspend fun get(id: String): DuplicateEventEntity?

    @Query(
        "SELECT existingTransactionId, incomingSource FROM duplicate_events WHERE existingTransactionId IN (:ids) " +
            "AND resolutionStatus IN ('AUTO_MERGED', 'CONFIRMED_DUPLICATE') AND matchReason != 'SELF_TRANSFER_SUSPECTED'",
    )
    suspend fun reportsFor(ids: List<String>): List<SourceReport>

    @Query("SELECT * FROM duplicate_events ORDER BY detectedAt DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<DuplicateEventEntity>>

    /** Reports folded into an existing transaction: who else reported each payment. */
    @Query("SELECT * FROM duplicate_events WHERE incomingSource IS NOT NULL AND resolutionStatus IN ('AUTO_MERGED', 'CONFIRMED_DUPLICATE')")
    suspend fun merged(): List<DuplicateEventEntity>

    @Query("SELECT * FROM duplicate_events WHERE resolutionStatus = 'PENDING' ORDER BY detectedAt DESC")
    fun observePending(): Flow<List<DuplicateEventEntity>>

    @Query("SELECT * FROM duplicate_events WHERE (existingTransactionId = :txId OR incomingTransactionId = :txId) ORDER BY detectedAt DESC")
    fun observeForTransaction(txId: String): Flow<List<DuplicateEventEntity>>

    @Query("SELECT * FROM duplicate_events WHERE incomingTransactionId = :txId AND resolutionStatus = 'PENDING'")
    suspend fun pendingForIncoming(txId: String): List<DuplicateEventEntity>

    @Query("SELECT COUNT(*) FROM duplicate_events WHERE resolutionStatus IN ('AUTO_MERGED', 'CONFIRMED_DUPLICATE') AND detectedAt >= :since")
    fun observePreventedSince(since: Long): Flow<Int>

    @Query("UPDATE duplicate_events SET resolutionStatus = :resolution WHERE id = :id")
    suspend fun setResolution(id: String, resolution: String)

    @Query("DELETE FROM duplicate_events WHERE existingTransactionId = :txId OR incomingTransactionId = :txId")
    suspend fun deleteForTransaction(txId: String)

    @Query("DELETE FROM duplicate_events WHERE detectedAt < :before AND resolutionStatus != 'PENDING'")
    suspend fun deleteResolvedBefore(before: Long): Int

    @Query("DELETE FROM duplicate_events")
    suspend fun deleteAll()
}

@Dao
interface AccountDao {
    @Query("SELECT * FROM accounts ORDER BY kind, institution, suffix")
    suspend fun all(): List<com.pocketzero.data.entities.AccountEntity>

    @Query("SELECT * FROM accounts ORDER BY kind, institution, suffix")
    fun observeAll(): Flow<List<com.pocketzero.data.entities.AccountEntity>>

    @Query("SELECT * FROM accounts WHERE id = :id")
    fun observe(id: String): Flow<com.pocketzero.data.entities.AccountEntity?>

    @Query("SELECT * FROM accounts WHERE id = :id")
    suspend fun get(id: String): com.pocketzero.data.entities.AccountEntity?

    @Upsert
    suspend fun upsert(account: com.pocketzero.data.entities.AccountEntity)

    @Upsert
    suspend fun upsertAll(accounts: List<com.pocketzero.data.entities.AccountEntity>)

    @Query("DELETE FROM accounts")
    suspend fun deleteAll()

    @Query(
        "SELECT a.suffix FROM accounts a JOIN transactions t ON t.accountId = a.id WHERE a.hidden = 0 AND a.suffix IS NOT NULL " +
            "GROUP BY a.id HAVING COUNT(t.id) >= :minEntries",
    )
    suspend fun ownSuffixes(minEntries: Int): List<String>

    /** Entries that belong to the account, either as its own or as the other side (a card's bill payments). */
    @Query("SELECT * FROM transactions WHERE accountId = :id OR counterAccountId = :id ORDER BY transactionTime DESC")
    fun observeEntries(id: String): Flow<List<com.pocketzero.data.entities.TransactionEntity>>

    @Query("SELECT accountId AS id, COUNT(*) AS n FROM transactions WHERE accountId IS NOT NULL GROUP BY accountId")
    fun observeEntryCounts(): Flow<List<AccountCount>>

    @Query("SELECT * FROM transactions WHERE accountId IS NULL AND accountHint IS NOT NULL")
    suspend fun unlinked(): List<com.pocketzero.data.entities.TransactionEntity>

    @Query("SELECT * FROM transactions WHERE direction IS NULL AND originalNotificationText IS NOT NULL")
    suspend fun withoutDirection(): List<com.pocketzero.data.entities.TransactionEntity>
}

data class AccountCount(val id: String, val n: Int)

@Dao
interface PendingPaymentDao {
    @Query("SELECT * FROM pending_payments WHERE state IN ('OPEN','ADDED') AND observedAt >= :since ORDER BY observedAt")
    suspend fun unsettledSince(since: Long): List<com.pocketzero.data.entities.PendingPaymentEntity>

    @Query("SELECT * FROM pending_payments WHERE state = 'OPEN' ORDER BY observedAt DESC")
    fun observeOpen(): Flow<List<com.pocketzero.data.entities.PendingPaymentEntity>>

    @Query("SELECT COUNT(*) FROM pending_payments WHERE state = 'OPEN'")
    fun observeOpenCount(): Flow<Int>

    @Query("SELECT * FROM pending_payments WHERE transactionId = :transactionId ORDER BY observedAt LIMIT 1")
    fun observeForTransaction(transactionId: String): Flow<com.pocketzero.data.entities.PendingPaymentEntity?>

    @Query("SELECT * FROM pending_payments WHERE id = :id")
    suspend fun get(id: String): com.pocketzero.data.entities.PendingPaymentEntity?

    @Query("SELECT * FROM pending_payments")
    suspend fun all(): List<com.pocketzero.data.entities.PendingPaymentEntity>

    @Upsert
    suspend fun upsert(entity: com.pocketzero.data.entities.PendingPaymentEntity)

    @Upsert
    suspend fun upsertAll(entities: List<com.pocketzero.data.entities.PendingPaymentEntity>)

    @Query("DELETE FROM pending_payments")
    suspend fun deleteAll()
}
