package com.pocketzero.data.database

import androidx.room.withTransaction
import com.pocketzero.domain.engine.LedgerStore
import com.pocketzero.domain.models.DuplicateEvent
import com.pocketzero.domain.models.MerchantRule
import com.pocketzero.domain.models.NotificationEvent
import com.pocketzero.domain.models.Transaction
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RoomLedgerStore @Inject constructor(
    private val db: PocketZeroDatabase,
) : LedgerStore {
    private val tx = db.transactionDao()
    private val events = db.notificationEventDao()
    private val dups = db.duplicateEventDao()
    private val rules = db.merchantRuleDao()

    override suspend fun <R> inTransaction(block: suspend () -> R): R = db.withTransaction { block() }

    override suspend fun findEventByFingerprint(fingerprint: String, since: Long) = events.findByFingerprint(fingerprint, since)?.toDomain()
    override suspend fun findEventsByNotificationKey(key: String, since: Long) = events.findByKey(key, since).map { it.toDomain() }
    override suspend fun insertNotificationEvent(event: NotificationEvent) = events.insert(event.toEntity())

    override suspend fun getTransaction(id: String) = tx.get(id)?.toDomain()
    override suspend fun findByReference(reference: String) = tx.findByReference(reference).map { it.toDomain() }
    override suspend fun findByAmountBetween(amountMinor: Long, currency: String, from: Long, to: Long) =
        tx.findByAmountBetween(amountMinor, currency, from, to).map { it.toDomain() }
    override suspend fun findRefundCandidates(minAmountMinor: Long, currency: String, from: Long, to: Long) =
        tx.findRefundCandidates(minAmountMinor, currency, from, to).map { it.toDomain() }

    override suspend fun reportingSources(transactionIds: List<String>): Map<String, Set<String>> {
        if (transactionIds.isEmpty()) return emptyMap()
        return transactionIds.chunked(500).flatMap { dups.reportsFor(it) }
            .groupBy { it.existingTransactionId }
            .mapValues { (_, v) -> v.mapNotNull { it.incomingSource }.toSet() }
    }

    override suspend fun insertTransaction(transaction: Transaction) = tx.insert(transaction.toEntity())
    override suspend fun updateTransaction(transaction: Transaction) = tx.update(transaction.toEntity())
    override suspend fun insertDuplicateEvent(event: DuplicateEvent) = dups.insert(event.toEntity())
    override suspend fun merchantRules(): List<MerchantRule> = rules.all().map { it.toDomain() }

    private val accountDao = db.accountDao()
    override suspend fun accounts() = accountDao.all().map { it.toDomain() }
    override suspend fun upsertAccount(account: com.pocketzero.domain.accounts.Account) = accountDao.upsert(account.toEntity())
    override suspend fun ownAccountSuffixes(minEntries: Int): Set<String> = accountDao.ownSuffixes(minEntries).toSet()

    private val pendingDao = db.pendingPaymentDao()
    override suspend fun unsettledPending(since: Long) = pendingDao.unsettledSince(since).map { it.toDomain() }
    override suspend fun upsertPending(pending: com.pocketzero.domain.ledger.PendingPayment) = pendingDao.upsert(pending.toEntity())
}
