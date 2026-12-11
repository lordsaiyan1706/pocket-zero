package com.pocketzero.domain.engine

import com.pocketzero.domain.models.DuplicateEvent
import com.pocketzero.domain.models.MerchantRule
import com.pocketzero.domain.models.NotificationEvent
import com.pocketzero.domain.models.Transaction

/** Storage port used by the processing engine. Implemented by Room in the data layer and by fakes in tests. */
interface LedgerStore {
    suspend fun <R> inTransaction(block: suspend () -> R): R

    suspend fun findEventByFingerprint(fingerprint: String, since: Long): NotificationEvent?
    suspend fun findEventsByNotificationKey(key: String, since: Long): List<NotificationEvent>
    suspend fun insertNotificationEvent(event: NotificationEvent)

    suspend fun getTransaction(id: String): Transaction?
    suspend fun findByReference(reference: String): List<Transaction>
    suspend fun findByAmountBetween(amountMinor: Long, currency: String, from: Long, to: Long): List<Transaction>
    suspend fun findRefundCandidates(minAmountMinor: Long, currency: String, from: Long, to: Long): List<Transaction>
    /** Source packages that reported each transaction: its own source plus merged duplicates. */
    suspend fun reportingSources(transactionIds: List<String>): Map<String, Set<String>>

    suspend fun insertTransaction(transaction: Transaction)
    suspend fun updateTransaction(transaction: Transaction)
    suspend fun insertDuplicateEvent(event: DuplicateEvent)

    suspend fun merchantRules(): List<MerchantRule>
}
