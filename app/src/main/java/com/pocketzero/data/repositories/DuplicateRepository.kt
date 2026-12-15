package com.pocketzero.data.repositories

import androidx.room.withTransaction
import com.pocketzero.data.database.PocketZeroDatabase
import com.pocketzero.data.database.toDomain
import com.pocketzero.data.database.toEntity
import com.pocketzero.domain.categorization.CategoryIds
import com.pocketzero.domain.models.DuplicateEvent
import com.pocketzero.domain.models.DuplicateReason
import com.pocketzero.domain.models.DuplicateResolution
import com.pocketzero.domain.models.ReviewStatus
import com.pocketzero.domain.models.Transaction
import com.pocketzero.domain.models.TransactionType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

data class DuplicateLogItem(
    val event: DuplicateEvent,
    val existing: Transaction?,
    val incoming: Transaction?,
)

@Singleton
class DuplicateRepository @Inject constructor(
    private val db: PocketZeroDatabase,
) {
    private val dao = db.duplicateEventDao()
    private val tx = db.transactionDao()

    fun observePreventedSince(since: Long): Flow<Int> = dao.observePreventedSince(since)

    fun observeLog(limit: Int = 200): Flow<List<DuplicateLogItem>> = dao.observeRecent(limit).map { list -> list.map { resolve(it.toDomain()) } }
    fun observePending(): Flow<List<DuplicateLogItem>> = dao.observePending().map { list -> list.map { resolve(it.toDomain()) } }
    fun observeForTransaction(id: String): Flow<List<DuplicateLogItem>> = dao.observeForTransaction(id).map { list -> list.map { resolve(it.toDomain()) } }

    private suspend fun resolve(e: DuplicateEvent) = DuplicateLogItem(
        e,
        tx.get(e.existingTransactionId)?.toDomain(),
        e.incomingTransactionId?.let { tx.get(it)?.toDomain() },
    )

    /** The held entry is the same payment: remove it, keep the original (filling any gaps). */
    suspend fun confirmDuplicate(eventId: String, now: Long = System.currentTimeMillis()) = db.withTransaction {
        val e = dao.get(eventId)?.toDomain() ?: return@withTransaction
        val incoming = e.incomingTransactionId?.let { tx.get(it)?.toDomain() }
        val existing = tx.get(e.existingTransactionId)?.toDomain()
        if (existing != null && incoming != null) {
            val enriched = existing.copy(
                reference = existing.reference ?: incoming.reference,
                accountHint = existing.accountHint ?: incoming.accountHint,
                merchant = existing.merchant ?: incoming.merchant,
                merchantKey = existing.merchantKey ?: incoming.merchantKey,
                paymentApp = existing.paymentApp ?: incoming.paymentApp,
                counterpartyVpa = existing.counterpartyVpa ?: incoming.counterpartyVpa,
            )
            if (enriched != existing) tx.update(enriched.copy(updatedAt = now).toEntity())
        }
        if (incoming != null) {
            tx.clearLinksTo(incoming.id, now)
            db.notificationEventDao().unlink(incoming.id)
            tx.delete(incoming.id)
        }
        dao.insert(e.copy(incomingTransactionId = null, resolution = DuplicateResolution.CONFIRMED_DUPLICATE).toEntity())
    }

    /** Both entries are real, separate payments. */
    suspend fun keepBoth(eventId: String, now: Long = System.currentTimeMillis()) = db.withTransaction {
        val e = dao.get(eventId)?.toDomain() ?: return@withTransaction
        e.incomingTransactionId?.let { id ->
            tx.get(id)?.toDomain()?.let { t ->
                if (t.reviewStatus != ReviewStatus.CONFIRMED) tx.update(t.copy(reviewStatus = ReviewStatus.CONFIRMED, isVerified = true, updatedAt = now).toEntity())
            }
        }
        dao.setResolution(e.id, DuplicateResolution.KEPT_SEPARATE.name)
    }

    /** Debit and credit were the user moving their own money: both become one linked transfer pair. */
    suspend fun confirmSelfTransfer(eventId: String, now: Long = System.currentTimeMillis()) = db.withTransaction {
        val e = dao.get(eventId)?.toDomain() ?: return@withTransaction
        if (e.matchReason != DuplicateReason.SELF_TRANSFER_SUSPECTED) return@withTransaction
        val existing = tx.get(e.existingTransactionId)?.toDomain()
        existing?.let {
            tx.update(it.copy(type = TransactionType.TRANSFER, categoryId = CategoryIds.TRANSFERS, reviewStatus = ReviewStatus.CONFIRMED, isVerified = true, updatedAt = now).toEntity())
        }
        e.incomingTransactionId?.let { id ->
            tx.get(id)?.toDomain()?.let {
                tx.update(
                    it.copy(type = TransactionType.TRANSFER, categoryId = CategoryIds.TRANSFERS, reviewStatus = ReviewStatus.CONFIRMED, isVerified = true, linkedTransactionId = existing?.id, updatedAt = now).toEntity(),
                )
            }
        }
        dao.setResolution(e.id, DuplicateResolution.CONFIRMED_DUPLICATE.name)
    }
}
