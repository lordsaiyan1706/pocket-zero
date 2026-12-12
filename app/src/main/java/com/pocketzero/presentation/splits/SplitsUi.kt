package com.pocketzero.presentation.splits

import com.pocketzero.data.repositories.SplitsSnapshot
import com.pocketzero.domain.splits.BalanceCalculator
import com.pocketzero.domain.splits.DebtSimplifier
import com.pocketzero.domain.splits.Person
import com.pocketzero.domain.splits.SplitExpense
import com.pocketzero.domain.splits.SplitGroup
import com.pocketzero.domain.splits.Transfer

data class GroupRow(val group: SplitGroup, val memberCount: Int, val totalMinor: Long, val myNet: Long)
data class FriendRow(val person: Person, val net: Long, val groupNames: List<String>)
data class Overview(val youOwe: Long, val youAreOwed: Long) { val net get() = youAreOwed - youOwe }

/** One line in a group's history: an expense or a settlement, newest first. */
sealed interface GroupItem {
    val at: Long
    data class Expense(val expense: SplitExpense, val myNet: Long) : GroupItem { override val at get() = expense.occurredAt }
    data class Payment(val settlement: com.pocketzero.domain.splits.Settlement) : GroupItem { override val at get() = settlement.occurredAt }
}

/** Pure derivations from a snapshot. No Android, no I/O: easy to reason about and to test. */
object SplitsUi {

    fun myNetIn(expense: SplitExpense, me: String?): Long {
        if (me == null) return 0
        return expense.payers.filter { it.personId == me }.sumOf { it.amountMinor } - expense.shares.filter { it.personId == me }.sumOf { it.amountMinor }
    }

    fun groupRows(s: SplitsSnapshot, includeArchived: Boolean): List<GroupRow> = s.groups
        .filter { includeArchived || !it.archived }
        .map { g -> GroupRow(g, s.activeMembers(g.id).size, s.groupExpenses(g.id).sumOf { it.amountMinor }, s.groupNets(g.id)[s.me?.id] ?: 0) }

    /** Friend balances across every group and non-group expense, from your point of view. */
    fun friendRows(s: SplitsSnapshot): List<FriendRow> {
        val me = s.me?.id ?: return s.friends().map { FriendRow(it, 0, emptyList()) }
        val pairs = BalanceCalculator.pairwise(s.expenses, s.settlements)
        return s.friends().map { p ->
            val groups = s.memberships.filter { it.personId == p.id && it.active }.mapNotNull { s.groupsById[it.groupId]?.name }
            FriendRow(p, BalanceCalculator.between(pairs, me, p.id), groups)
        }.sortedWith(compareByDescending<FriendRow> { it.net != 0L }.thenBy { it.person.name.lowercase() })
    }

    fun overview(s: SplitsSnapshot): Overview {
        val rows = friendRows(s)
        return Overview(youOwe = rows.filter { it.net < 0 }.sumOf { -it.net }, youAreOwed = rows.filter { it.net > 0 }.sumOf { it.net })
    }

    fun groupItems(s: SplitsSnapshot, groupId: String): List<GroupItem> =
        (s.groupExpenses(groupId).map { GroupItem.Expense(it, myNetIn(it, s.me?.id)) } + s.groupSettlements(groupId).map { GroupItem.Payment(it) })
            .sortedByDescending { it.at }

    /** Suggested payments for a group: simplified if the group allows it, otherwise pair by pair. */
    fun suggestedTransfers(s: SplitsSnapshot, groupId: String): List<Transfer> {
        val g = s.groupsById[groupId] ?: return emptyList()
        return if (g.simplifyDebts) DebtSimplifier.simplify(s.groupNets(groupId))
        else DebtSimplifier.unsimplified(BalanceCalculator.pairwise(s.groupExpenses(groupId), s.groupSettlements(groupId)))
    }

    /** Shared expenses between you and one friend, and their balance per group. */
    fun friendGroups(s: SplitsSnapshot, friendId: String): List<Pair<String?, Long>> {
        val me = s.me?.id ?: return emptyList()
        val scopes = (s.expenses.map { it.groupId } + s.settlements.map { it.groupId }).distinct()
        return scopes.mapNotNull { gid ->
            val pairs = BalanceCalculator.pairwise(s.expenses.filter { it.groupId == gid }, s.settlements.filter { it.groupId == gid })
            val net = BalanceCalculator.between(pairs, me, friendId)
            if (net == 0L) null else gid to net
        }
    }

    fun sharedWith(s: SplitsSnapshot, friendId: String): List<SplitExpense> {
        val me = s.me?.id ?: return emptyList()
        return s.expenses.filter { e ->
            val people = (e.payers + e.shares).map { it.personId }.toSet()
            me in people && friendId in people
        }.sortedByDescending { it.occurredAt }
    }
}
