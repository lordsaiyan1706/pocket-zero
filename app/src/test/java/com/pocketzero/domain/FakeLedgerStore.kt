package com.pocketzero.domain

import com.pocketzero.domain.engine.LedgerStore
import com.pocketzero.domain.models.DuplicateEvent
import com.pocketzero.domain.models.MerchantRule
import com.pocketzero.domain.models.NotificationEvent
import com.pocketzero.domain.models.Transaction
import com.pocketzero.domain.models.TransactionType

class FakeLedgerStore : LedgerStore {
    val transactions = linkedMapOf<String, Transaction>()
    val events = mutableListOf<NotificationEvent>()
    val duplicates = mutableListOf<DuplicateEvent>()
    val rules = mutableListOf<MerchantRule>()

    override suspend fun <R> inTransaction(block: suspend () -> R): R = block()
    override suspend fun findEventByFingerprint(fingerprint: String, since: Long) =
        events.lastOrNull { it.fingerprint == fingerprint && it.receivedAt >= since }
    override suspend fun findEventsByNotificationKey(key: String, since: Long) =
        events.filter { it.notificationKey == key && it.receivedAt >= since }
    override suspend fun insertNotificationEvent(event: NotificationEvent) { events += event }
    override suspend fun getTransaction(id: String) = transactions[id]
    override suspend fun findByReference(reference: String) = transactions.values.filter { it.reference == reference }
    override suspend fun findByAmountBetween(amountMinor: Long, currency: String, from: Long, to: Long) =
        transactions.values.filter { it.amountMinor == amountMinor && it.currency == currency && it.occurredAt in from..to }
    override suspend fun findRefundCandidates(minAmountMinor: Long, currency: String, from: Long, to: Long) =
        transactions.values.filter { it.type == TransactionType.EXPENSE && it.amountMinor >= minAmountMinor && it.currency == currency && it.occurredAt in from..to }
    override suspend fun reportingSources(transactionIds: List<String>): Map<String, Set<String>> =
        transactionIds.associateWith { id -> duplicates.filter { it.existingTransactionId == id && it.incomingTransactionId == null }.mapNotNull { it.incomingSource }.toSet() }
    override suspend fun insertTransaction(transaction: Transaction) { transactions[transaction.id] = transaction }
    override suspend fun updateTransaction(transaction: Transaction) { transactions[transaction.id] = transaction }
    override suspend fun insertDuplicateEvent(event: DuplicateEvent) { duplicates += event }
    override suspend fun merchantRules(): List<MerchantRule> = rules

    val accounts = linkedMapOf<String, com.pocketzero.domain.accounts.Account>()
    override suspend fun accounts() = accounts.values.toList()
    override suspend fun upsertAccount(account: com.pocketzero.domain.accounts.Account) { accounts[account.id] = account }
    override suspend fun ownAccountSuffixes(minEntries: Int): Set<String> =
        accounts.values.filter { a -> !a.hidden && a.suffix != null && transactions.values.count { it.accountId == a.id } >= minEntries }.mapNotNull { it.suffix }.toSet()

    val pending = linkedMapOf<String, com.pocketzero.domain.ledger.PendingPayment>()
    override suspend fun unsettledPending(since: Long) = pending.values.filter {
        (it.state == com.pocketzero.domain.ledger.PendingState.OPEN || it.state == com.pocketzero.domain.ledger.PendingState.ADDED) && it.observedAt >= since
    }
    override suspend fun upsertPending(pending: com.pocketzero.domain.ledger.PendingPayment) { this.pending[pending.id] = pending }
}
