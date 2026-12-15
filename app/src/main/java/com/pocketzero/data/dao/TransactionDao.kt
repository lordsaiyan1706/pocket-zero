package com.pocketzero.data.dao

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Update
import androidx.room.Upsert
import androidx.sqlite.db.SupportSQLiteQuery
import com.pocketzero.data.entities.TransactionEntity
import kotlinx.coroutines.flow.Flow

data class SourceCount(val sourcePackage: String?, val count: Int)

@Dao
interface TransactionDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: TransactionEntity)

    /** Inserts rows whose id isn't taken yet; returns -1 for each one skipped. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertNew(entities: List<TransactionEntity>): List<Long>

    @Query("SELECT * FROM transactions WHERE transactionTime BETWEEN :from AND :to")
    suspend fun between(from: Long, to: Long): List<TransactionEntity>

    @Query("SELECT * FROM transactions WHERE merchantKey = :merchantKey ORDER BY transactionTime DESC")
    fun observeByMerchant(merchantKey: String): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE transactionType = :type")
    suspend fun byType(type: String): List<TransactionEntity>

    @Query("SELECT id FROM transactions WHERE id IN (:ids)")
    suspend fun existingIds(ids: List<String>): List<String>

    @Upsert
    suspend fun upsertAll(entities: List<TransactionEntity>)

    @Update
    suspend fun update(entity: TransactionEntity)

    @Query("DELETE FROM transactions WHERE id = :id")
    suspend fun delete(id: String)

    @Query("UPDATE transactions SET linkedTransactionId = NULL, updatedAt = :now WHERE linkedTransactionId = :id")
    suspend fun clearLinksTo(id: String, now: Long)

    @Query("SELECT * FROM transactions WHERE id = :id")
    suspend fun get(id: String): TransactionEntity?

    @Query("SELECT * FROM transactions WHERE id = :id")
    fun observe(id: String): Flow<TransactionEntity?>

    @Query("SELECT * FROM transactions WHERE transactionReference = :reference")
    suspend fun findByReference(reference: String): List<TransactionEntity>

    @Query("SELECT * FROM transactions WHERE amountMinor = :amount AND currency = :currency AND transactionTime BETWEEN :from AND :to")
    suspend fun findByAmountBetween(amount: Long, currency: String, from: Long, to: Long): List<TransactionEntity>

    @Query(
        "SELECT * FROM transactions WHERE transactionType = 'EXPENSE' AND amountMinor >= :minAmount AND currency = :currency " +
            "AND transactionTime BETWEEN :from AND :to ORDER BY transactionTime DESC LIMIT 200",
    )
    suspend fun findRefundCandidates(minAmount: Long, currency: String, from: Long, to: Long): List<TransactionEntity>

    @Query("SELECT * FROM transactions WHERE transactionTime BETWEEN :from AND :to ORDER BY transactionTime DESC")
    fun observeBetween(from: Long, to: Long): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE transactionTime >= :from ORDER BY transactionTime DESC")
    fun observeSince(from: Long): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions ORDER BY transactionTime DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE reviewStatus != 'CONFIRMED' ORDER BY transactionTime DESC")
    fun observeNeedingReview(): Flow<List<TransactionEntity>>

    @Query("SELECT COUNT(*) FROM transactions WHERE reviewStatus != 'CONFIRMED'")
    fun observeReviewCount(): Flow<Int>

    /** Refunds not linked to a purchase, that the user hasn't already kept unlinked. */
    @Query("SELECT * FROM transactions t WHERE t.transactionType IN ('REFUND','REVERSAL') AND t.linkedTransactionId IS NULL " +
            "AND t.reviewStatus != 'SUGGESTED' AND NOT EXISTS (SELECT 1 FROM transaction_history h WHERE h.transactionId = t.id AND h.field = 'refund_review') " +
            "ORDER BY t.transactionTime DESC")
    fun observeUnmatchedRefunds(): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE transactionType IN ('REFUND','REVERSAL') AND linkedTransactionId IS NOT NULL")
    suspend fun linkedRefunds(): List<TransactionEntity>

    @Query("SELECT * FROM transactions WHERE linkedTransactionId = :id")
    fun observeLinkedTo(id: String): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE merchantKey = :merchantKey AND id != :excludeId ORDER BY transactionTime DESC LIMIT 20")
    fun observeSameMerchant(merchantKey: String, excludeId: String): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE transactionType = 'EXPENSE' AND transactionTime BETWEEN :from AND :to ORDER BY transactionTime DESC")
    suspend fun expensesBetween(from: Long, to: Long): List<TransactionEntity>

    @Query("SELECT COUNT(*) FROM transactions WHERE isManuallyAdded = 0 AND sourceType != 'STATEMENT' AND createdAt >= :from")
    fun observeAutoCapturedSince(from: Long): Flow<Int>

    @Query("SELECT MAX(createdAt) FROM transactions WHERE isManuallyAdded = 0 AND sourceType != 'STATEMENT'")
    fun observeLastAutoCapture(): Flow<Long?>

    @Query("SELECT sourcePackage, COUNT(*) AS count FROM transactions WHERE isManuallyAdded = 0 AND sourceType != 'STATEMENT' GROUP BY sourcePackage")
    fun observeSourceCounts(): Flow<List<SourceCount>>

    @Query("SELECT DISTINCT merchant FROM transactions WHERE merchant IS NOT NULL AND merchant LIKE :prefix || '%' ORDER BY transactionTime DESC LIMIT 6")
    suspend fun merchantSuggestions(prefix: String): List<String>

    @Query("SELECT * FROM transactions ORDER BY transactionTime ASC")
    suspend fun all(): List<TransactionEntity>

    /** Earlier automatic entries from the same merchant follow a category correction, except ones the user set themself. */
    @Query("UPDATE transactions SET categoryId = :categoryId, decisionMethod = 'USER_MERCHANT_RULE', decisionDetail = :merchantKey, updatedAt = :now WHERE merchantKey = :merchantKey AND isManuallyAdded = 0 AND userEdited = 0 AND id != :exceptId AND categoryId = :fromCategory")
    suspend fun recategorizeMerchant(merchantKey: String, fromCategory: String, categoryId: String, exceptId: String, now: Long): Int

    /** Earlier automatic payments to the same UPI ID follow a category correction. */
    @Query("UPDATE transactions SET categoryId = :categoryId, decisionMethod = 'USER_UPI_RULE', decisionDetail = :vpa, updatedAt = :now WHERE counterpartyVpa = :vpa AND isManuallyAdded = 0 AND userEdited = 0 AND id != :exceptId AND categoryId = :fromCategory")
    suspend fun recategorizeVpa(vpa: String, fromCategory: String, categoryId: String, exceptId: String, now: Long): Int

    /** Earlier automatic payments to the same UPI ID, still under the old name, take the name the user gave. */
    @Query("UPDATE transactions SET merchant = :merchant, merchantKey = :merchantKey, updatedAt = :now WHERE counterpartyVpa = :vpa AND isManuallyAdded = 0 AND userEdited = 0 AND id != :exceptId AND merchant IS :fromMerchant")
    suspend fun renameVpa(vpa: String, fromMerchant: String?, merchant: String, merchantKey: String?, exceptId: String, now: Long): Int

    @Query("SELECT DISTINCT paymentApp FROM transactions WHERE paymentApp IS NOT NULL ORDER BY paymentApp")
    fun observePaymentApps(): Flow<List<String>>

    @Query("UPDATE transactions SET originalNotificationText = NULL WHERE originalNotificationText IS NOT NULL AND createdAt < :before")
    suspend fun clearRawTextBefore(before: Long): Int

    @Query("UPDATE transactions SET originalNotificationText = NULL WHERE originalNotificationText IS NOT NULL")
    suspend fun clearAllRawText(): Int

    @Query("DELETE FROM transactions")
    suspend fun deleteAll()

    @Query("SELECT * FROM transactions WHERE isManuallyAdded = 0 AND originalNotificationText IS NOT NULL AND reviewStatus != 'SUGGESTED'")
    suspend fun autoCapturesWithText(): List<TransactionEntity>

    @RawQuery(observedEntities = [TransactionEntity::class])
    fun pagingSource(query: SupportSQLiteQuery): PagingSource<Int, TransactionEntity>

    /** Net change of money held since a point in time. Transfers and card bill payments are neutral. */
    @Query(
        "SELECT COALESCE(SUM(CASE WHEN transactionType IN ('INCOME','REFUND','REVERSAL','INVESTMENT_RETURN','LOAN_DISBURSEMENT') THEN amountMinor " +
            "WHEN transactionType IN ('EXPENSE','CASH_WITHDRAWAL','INVESTMENT','INCOME_REVERSAL') THEN -amountMinor ELSE 0 END), 0) " +
            "FROM transactions WHERE reviewStatus != 'SUGGESTED' AND currency = :currency AND transactionTime >= :since",
    )
    fun observeNetFlowSince(currency: String, since: Long): Flow<Long>

    @androidx.room.Insert
    suspend fun insertHistory(entries: List<com.pocketzero.data.entities.TransactionHistoryEntity>)

    @Query("SELECT * FROM transaction_history WHERE transactionId = :id ORDER BY changedAt DESC")
    fun observeHistory(id: String): Flow<List<com.pocketzero.data.entities.TransactionHistoryEntity>>
}
