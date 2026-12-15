package com.pocketzero.data.repositories

import com.pocketzero.data.database.PocketZeroDatabase
import com.pocketzero.data.database.toDomain
import com.pocketzero.data.database.toEntity
import com.pocketzero.domain.accounts.Account
import com.pocketzero.domain.accounts.AccountKind
import com.pocketzero.domain.models.Transaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AccountRepository @Inject constructor(private val db: PocketZeroDatabase) {
    private val dao = db.accountDao()

    fun observeAll(): Flow<List<Account>> = dao.observeAll().map { l -> l.map { it.toDomain() } }
    fun observe(id: String): Flow<Account?> = dao.observe(id).map { it?.toDomain() }
    fun observeEntries(id: String): Flow<List<Transaction>> = dao.observeEntries(id).map { l -> l.map { it.toDomain() } }
    fun observeEntryCounts(): Flow<Map<String, Int>> = dao.observeEntryCounts().map { l -> l.associate { it.id to it.n } }

    suspend fun rename(id: String, name: String?, now: Long = System.currentTimeMillis()) =
        update(id, now) { it.copy(name = name?.trim()?.takeIf(String::isNotEmpty)) }

    suspend fun setKind(id: String, kind: AccountKind, now: Long = System.currentTimeMillis()) = update(id, now) { it.copy(kind = kind) }

    /** Hidden accounts leave the list and aren't used to recognise transfers; their entries are unchanged. */
    suspend fun setHidden(id: String, hidden: Boolean, now: Long = System.currentTimeMillis()) = update(id, now) { it.copy(hidden = hidden) }

    private suspend fun update(id: String, now: Long, block: (Account) -> Account) {
        val current = dao.get(id)?.toDomain() ?: return
        val updated = block(current)
        if (updated != current) dao.upsert(updated.copy(updatedAt = now).toEntity())
    }
}
