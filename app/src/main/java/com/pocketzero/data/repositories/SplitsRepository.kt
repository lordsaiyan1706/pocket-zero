package com.pocketzero.data.repositories

import androidx.room.withTransaction
import com.pocketzero.data.database.PocketZeroDatabase
import com.pocketzero.data.entities.ExpensePayerEntity
import com.pocketzero.data.entities.ExpenseShareEntity
import com.pocketzero.data.entities.ExpenseWithParts
import com.pocketzero.data.entities.GroupMemberEntity
import com.pocketzero.data.entities.PersonEntity
import com.pocketzero.data.entities.SettlementEntity
import com.pocketzero.data.entities.SplitExpenseEntity
import com.pocketzero.data.entities.SplitGroupEntity
import com.pocketzero.domain.splits.Allocation
import com.pocketzero.domain.splits.BalanceCalculator
import com.pocketzero.domain.splits.GroupKind
import com.pocketzero.domain.splits.Person
import com.pocketzero.domain.splits.Settlement
import com.pocketzero.domain.splits.SplitExpense
import com.pocketzero.domain.splits.SplitGroup
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class Membership(val groupId: String, val personId: String, val active: Boolean)

/** Everything in Splits, loaded together. Data is small (people, groups and their expenses), so views derive from this. */
data class SplitsSnapshot(
    val me: Person?,
    val people: List<Person>,
    val groups: List<SplitGroup>,
    val memberships: List<Membership>,
    val expenses: List<SplitExpense>,
    val settlements: List<Settlement>,
) {
    val peopleById: Map<String, Person> = people.associateBy { it.id }
    val groupsById: Map<String, SplitGroup> = groups.associateBy { it.id }

    fun activeMembers(groupId: String): List<Person> =
        memberships.filter { it.groupId == groupId && it.active }.mapNotNull { peopleById[it.personId] }
            .sortedWith(compareByDescending<Person> { it.isMe }.thenBy { it.name.lowercase() })

    fun groupExpenses(groupId: String) = expenses.filter { it.groupId == groupId }
    fun groupSettlements(groupId: String) = settlements.filter { it.groupId == groupId }
    fun friends(): List<Person> = people.filter { !it.isMe }
    fun name(personId: String): String = if (personId == me?.id) "You" else peopleById[personId]?.name ?: "Removed person"

    fun groupNets(groupId: String): Map<String, Long> =
        BalanceCalculator.memberBalances(groupExpenses(groupId), groupSettlements(groupId), activeMembers(groupId).map { it.id })
            .mapValues { it.value.netMinor }

    companion object {
        val EMPTY = SplitsSnapshot(null, emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
    }
}

class SplitValidationException(message: String) : IllegalArgumentException(message)

@Singleton
class SplitsRepository @Inject constructor(private val db: PocketZeroDatabase) {
    private val dao = db.splitDao()

    val snapshot: Flow<SplitsSnapshot> = combine(
        dao.observePeople(), dao.observeGroups(), dao.observeMembers(), dao.observeExpenses(), dao.observeSettlements(),
    ) { people, groups, members, expenses, settlements ->
        val domainPeople = people.map { it.toDomain() }
        SplitsSnapshot(
            me = domainPeople.firstOrNull { it.isMe },
            people = domainPeople,
            groups = groups.map { it.toDomain() },
            memberships = members.map { Membership(it.groupId, it.personId, it.removedAt == null) },
            expenses = expenses.map { it.toDomain() },
            settlements = settlements.map { it.toDomain() },
        )
    }

    /** The "You" person. Created on first use. */
    suspend fun ensureMe(now: Long = System.currentTimeMillis()): Person = db.withTransaction {
        dao.me()?.toDomain() ?: PersonEntity(UUID.randomUUID().toString(), "You", null, null, true, false, now, now)
            .also { dao.insertPerson(it) }.toDomain()
    }

    suspend fun addPerson(name: String, phone: String?, email: String?, now: Long = System.currentTimeMillis()): Person {
        val clean = name.trim()
        if (clean.isEmpty()) throw SplitValidationException("Enter a name")
        val p = PersonEntity(UUID.randomUUID().toString(), clean, phone?.trim()?.ifEmpty { null }, email?.trim()?.ifEmpty { null }, false, false, now, now)
        dao.insertPerson(p)
        return p.toDomain()
    }

    suspend fun updatePerson(id: String, name: String, phone: String?, email: String?, now: Long = System.currentTimeMillis()) {
        val p = dao.person(id) ?: return
        if (name.isBlank()) throw SplitValidationException("Enter a name")
        dao.updatePerson(p.copy(name = name.trim(), phone = phone?.trim()?.ifEmpty { null }, email = email?.trim()?.ifEmpty { null }, updatedAt = now))
    }

    // ---------------- Groups ----------------

    suspend fun createGroup(name: String, kind: GroupKind, icon: String, description: String?, currency: String, memberIds: List<String>, now: Long = System.currentTimeMillis()): String =
        db.withTransaction {
            if (name.isBlank()) throw SplitValidationException("Give the group a name")
            val me = ensureMe(now)
            val id = UUID.randomUUID().toString()
            dao.upsertGroup(SplitGroupEntity(id, name.trim(), kind, icon, description?.trim()?.ifEmpty { null }, currency, false, true, false, now, now))
            (listOf(me.id) + memberIds).distinct().forEach { dao.upsertMember(GroupMemberEntity(id, it, now, null)) }
            id
        }

    suspend fun updateGroup(
        id: String, name: String, kind: GroupKind, icon: String, description: String?, simplify: Boolean,
        currency: String? = null, now: Long = System.currentTimeMillis(),
    ) = db.withTransaction {
        val g = dao.group(id) ?: return@withTransaction
        if (name.isBlank()) throw SplitValidationException("Give the group a name")
        val newCurrency = currency ?: g.currency
        // Changing currency would relabel existing amounts, so it's only allowed while the group is empty.
        if (newCurrency != g.currency && (dao.groupExpenses(id).isNotEmpty() || dao.groupSettlements(id).isNotEmpty())) {
            throw SplitValidationException("The currency can't change once the group has expenses or payments")
        }
        dao.upsertGroup(g.copy(name = name.trim(), kind = kind, icon = icon, description = description?.trim()?.ifEmpty { null }, simplifyDebts = simplify, currency = newCurrency, updatedAt = now))
    }

    /** True while a group has no expenses or payments (its currency can still change). */
    suspend fun isGroupEmpty(id: String): Boolean = dao.groupExpenses(id).isEmpty() && dao.groupSettlements(id).isEmpty()

    suspend fun setArchived(id: String, archived: Boolean, now: Long = System.currentTimeMillis()) {
        val g = dao.group(id) ?: return
        dao.upsertGroup(g.copy(archived = archived, updatedAt = now))
    }

    /** Only a settled group can be deleted; otherwise archive it. History rows are kept, hidden. */
    suspend fun deleteGroup(id: String, now: Long = System.currentTimeMillis()) = db.withTransaction {
        val g = dao.group(id) ?: return@withTransaction
        if (groupNets(id).any { it.value != 0L }) throw SplitValidationException("Settle all balances before deleting, or archive the group instead")
        dao.upsertGroup(g.copy(deleted = true, updatedAt = now))
    }

    suspend fun addMember(groupId: String, personId: String, now: Long = System.currentTimeMillis()) =
        dao.upsertMember(GroupMemberEntity(groupId, personId, now, null))

    /** A member with an open balance stays; once settled they can be removed and their history keeps their name. */
    suspend fun removeMember(groupId: String, personId: String, now: Long = System.currentTimeMillis()) = db.withTransaction {
        val me = dao.me()
        if (personId == me?.id) throw SplitValidationException("You can't remove yourself; archive the group instead")
        if ((groupNets(groupId)[personId] ?: 0L) != 0L) throw SplitValidationException("Settle this person's balance first")
        val m = dao.members(groupId).firstOrNull { it.personId == personId } ?: return@withTransaction
        dao.upsertMember(m.copy(removedAt = now))
    }

    private suspend fun groupNets(groupId: String): Map<String, Long> {
        val expenses = dao.groupExpenses(groupId).map { it.toDomain() }
        val settlements = dao.groupSettlements(groupId).map { it.toDomain() }
        return BalanceCalculator.memberBalances(expenses, settlements).mapValues { it.value.netMinor }
    }

    // ---------------- Expenses ----------------

    /** Inserts or replaces an expense (with its payers and shares) atomically after validating it. */
    suspend fun saveExpense(e: SplitExpense, now: Long = System.currentTimeMillis()): String = db.withTransaction {
        validate(e)
        val id = e.id.ifEmpty { UUID.randomUUID().toString() }
        val existing = dao.expense(id)?.expense
        e.sourceTransactionId?.let { tx ->
            val other = dao.expenseForTransaction(tx)
            if (other != null && other.id != id && !other.deleted) throw SplitValidationException("This payment has already been split")
        }
        dao.upsertExpense(
            SplitExpenseEntity(
                id, e.groupId, e.title.trim(), e.amountMinor, e.currency, e.categoryId, e.occurredAt, e.method, e.notes?.trim()?.ifEmpty { null },
                e.receiptPath, e.sourceTransactionId, false, existing?.createdAt ?: now, now,
            ),
        )
        dao.clearPayers(id)
        dao.clearShares(id)
        dao.insertPayers(e.payers.filter { it.amountMinor > 0 }.map { ExpensePayerEntity(id, it.personId, it.amountMinor) })
        dao.insertShares(e.shares.map { ExpenseShareEntity(id, it.personId, it.amountMinor, it.input) })
        e.groupId?.let { dao.touchGroup(it, now) }
        id
    }

    private suspend fun validate(e: SplitExpense) {
        if (e.title.isBlank()) throw SplitValidationException("Add a description")
        e.groupId?.let { gid ->
            val g = dao.group(gid) ?: throw SplitValidationException("This group no longer exists")
            if (g.currency != e.currency) throw SplitValidationException("Expenses in ${g.name} are in ${g.currency}")
        }
        if (!com.pocketzero.utils.Formatters.hasDecimals(e.currency) && e.amountMinor % 100 != 0L) {
            throw SplitValidationException("${e.currency} amounts have no decimals")
        }
        if (e.amountMinor <= 0) throw SplitValidationException("Enter an amount above zero")
        if (e.payers.isEmpty() || e.payers.any { it.amountMinor < 0 }) throw SplitValidationException("Choose who paid")
        if (e.payers.sumOf { it.amountMinor } != e.amountMinor) throw SplitValidationException("What people paid must add up to the total")
        if (e.shares.isEmpty() || e.shares.any { it.amountMinor < 0 }) throw SplitValidationException("Choose who it's split between")
        if (e.shares.sumOf { it.amountMinor } != e.amountMinor) throw SplitValidationException("Shares must add up to the total")
    }

    /** Soft delete: the record stays for history, balances recalculate, and the source payment can be split again. */
    suspend fun deleteExpense(id: String, now: Long = System.currentTimeMillis()) = db.withTransaction {
        val e = dao.expense(id)?.expense ?: return@withTransaction
        dao.upsertExpense(e.copy(deleted = true, sourceTransactionId = null, updatedAt = now))
        e.groupId?.let { dao.touchGroup(it, now) }
    }

    suspend fun expenseForTransaction(txId: String): SplitExpense? = dao.expenseForTransaction(txId)?.takeIf { !it.deleted }?.let { dao.expense(it.id)?.toDomain() }
    suspend fun expense(id: String): SplitExpense? = dao.expense(id)?.toDomain()

    // ---------------- Settlements ----------------

    suspend fun recordSettlement(s: Settlement, now: Long = System.currentTimeMillis()): String = db.withTransaction {
        if (s.amountMinor <= 0) throw SplitValidationException("Enter an amount above zero")
        if (s.fromPersonId == s.toPersonId) throw SplitValidationException("Choose two different people")
        s.groupId?.let { gid ->
            val g = dao.group(gid) ?: throw SplitValidationException("This group no longer exists")
            if (g.currency != s.currency) throw SplitValidationException("Payments in ${g.name} are in ${g.currency}")
        }
        s.linkedTransactionId?.let { tx ->
            val other = dao.settlementForTransaction(tx)
            if (other != null && other.id != s.id && !other.deleted) throw SplitValidationException("This payment is already recorded as a settlement")
        }
        val id = s.id.ifEmpty { UUID.randomUUID().toString() }
        val existing = dao.settlement(id)
        dao.upsertSettlement(
            SettlementEntity(id, s.groupId, s.fromPersonId, s.toPersonId, s.amountMinor, s.currency, s.method, s.occurredAt, s.note?.trim()?.ifEmpty { null },
                s.linkedTransactionId, false, existing?.createdAt ?: now, now),
        )
        s.groupId?.let { dao.touchGroup(it, now) }
        id
    }

    /** Several settlements that belong together (one payment spread over groups): all or nothing. */
    suspend fun recordSettlements(list: List<Settlement>, now: Long = System.currentTimeMillis()): List<String> = db.withTransaction {
        list.map { recordSettlement(it, now) }
    }

    /** Undo: the settlement is marked deleted (kept for history) and balances return to what they were. */
    suspend fun undoSettlement(id: String, now: Long = System.currentTimeMillis()) = db.withTransaction {
        val s = dao.settlement(id) ?: return@withTransaction
        dao.upsertSettlement(s.copy(deleted = true, linkedTransactionId = null, updatedAt = now))
    }

    suspend fun settlementForTransaction(txId: String): Settlement? = dao.settlementForTransaction(txId)?.takeIf { !it.deleted }?.toDomain()

    suspend fun deleteAll() = db.withTransaction {
        dao.deleteAllExpenses(); dao.deleteAllSettlements(); dao.deleteAllMembers(); dao.deleteAllGroups(); dao.deleteAllPeople()
    }
}

private fun PersonEntity.toDomain() = Person(id, name, phone, email, isMe)
private fun SplitGroupEntity.toDomain() = SplitGroup(id, name, kind, icon, description, currency, archived, simplifyDebts, createdAt, updatedAt)
private fun SettlementEntity.toDomain() = Settlement(id, groupId, fromPersonId, toPersonId, amountMinor, currency, method, occurredAt, note, linkedTransactionId, createdAt)
private fun ExpenseWithParts.toDomain() = SplitExpense(
    expense.id, expense.groupId, expense.title, expense.amountMinor, expense.currency, expense.categoryId, expense.occurredAt, expense.method,
    payers.map { Allocation(it.personId, it.amountMinor) }, shares.map { Allocation(it.personId, it.amountMinor, it.input) },
    expense.notes, expense.receiptPath, expense.sourceTransactionId, expense.createdAt, expense.updatedAt,
)

