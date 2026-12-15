package com.pocketzero.data.repositories

import androidx.room.withTransaction
import com.pocketzero.data.database.PocketZeroDatabase
import com.pocketzero.data.database.toDomain
import com.pocketzero.data.database.toEntity
import com.pocketzero.data.entities.TransactionHistoryEntity
import com.pocketzero.domain.categorization.Categorizer
import com.pocketzero.domain.categorization.PaymentApps
import com.pocketzero.domain.ledger.Actor
import com.pocketzero.domain.ledger.PendingPayment
import com.pocketzero.domain.ledger.PendingState
import com.pocketzero.domain.models.Direction
import com.pocketzero.domain.models.ReviewStatus
import com.pocketzero.domain.models.TimeSource
import com.pocketzero.domain.models.Transaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** Payments reported as pending or scheduled that no message has confirmed or cancelled yet. */
@Singleton
class PendingRepository @Inject constructor(private val db: PocketZeroDatabase, private val categorizer: Categorizer) {
    private val dao = db.pendingPaymentDao()

    fun observeOpen(): Flow<List<PendingPayment>> = dao.observeOpen().map { l -> l.map { it.toDomain() } }
    fun observeOpenCount(): Flow<Int> = dao.observeOpenCount()
    fun observeForTransaction(transactionId: String): Flow<PendingPayment?> = dao.observeForTransaction(transactionId).map { it?.toDomain() }

    /**
     * The user says it went through: it becomes an entry built only from what the pending message said, dated when
     * it was due. A confirmation that arrives later merges into this entry rather than adding a second one.
     * Returns the new entry's id, or null if the payment was already settled.
     */
    suspend fun add(id: String, now: Long = System.currentTimeMillis()): String? = db.withTransaction {
        val p = dao.get(id)?.toDomain()?.takeIf { it.state == PendingState.OPEN } ?: return@withTransaction null
        val rules = db.merchantRuleDao().all().map { it.toDomain() }
        val decision = categorizer.decide(p.type, p.merchantKey, null, rules, p.counterpartyVpa)
        val tx = Transaction(
            id = UUID.randomUUID().toString(),
            amountMinor = p.amountMinor, currency = p.currency, merchant = p.merchant, merchantKey = p.merchantKey,
            categoryId = decision.categoryId, type = p.type, paymentMethod = p.paymentMethod, occurredAt = p.dueAt,
            timeSource = if (p.scheduledFor != null) TimeSource.PARSED_DATE_ONLY else TimeSource.NOTIFICATION_TIME,
            reference = p.reference, accountHint = p.accountHint, sourcePackage = p.sourcePackage, sourceSender = p.sourceSender,
            sourceType = p.sourceType, originalText = null, confidence = CONFIDENCE, isManual = false, isVerified = true,
            reviewStatus = ReviewStatus.CONFIRMED, isRecurring = false, linkedTransactionId = null, notes = null,
            createdAt = now, updatedAt = now,
            paymentApp = PaymentApps.fromPackage(p.sourcePackage), counterpartyVpa = p.counterpartyVpa,
            decisionMethod = decision.method.name, decisionDetail = decision.matched,
            direction = p.direction.takeIf { it != Direction.NONE },
        )
        db.transactionDao().insert(tx.toEntity())
        db.transactionDao().insertHistory(listOf(TransactionHistoryEntity(UUID.randomUUID().toString(), tx.id, FIELD, "pending", "added", Actor.USER.name, now)))
        dao.upsert(p.copy(state = PendingState.ADDED, transactionId = tx.id, resolvedAt = now).toEntity())
        tx.id
    }

    /** The user says it didn't go through. Kept, marked as dismissed, and never counted. */
    suspend fun dismiss(id: String, now: Long = System.currentTimeMillis()) = db.withTransaction {
        val p = dao.get(id)?.toDomain()?.takeIf { it.state == PendingState.OPEN } ?: return@withTransaction
        dao.upsert(p.copy(state = PendingState.DISMISSED, resolvedAt = now).toEntity())
    }

    companion object {
        const val FIELD = "lifecycle"
        /** Below a confirmed message's: the amount and payee come from a message that didn't say it was done. */
        const val CONFIDENCE = 0.7
    }
}
