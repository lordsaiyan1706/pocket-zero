package com.pocketzero.presentation.splits

import com.pocketzero.data.repositories.SplitsSnapshot
import com.pocketzero.domain.splits.BalanceCalculator
import com.pocketzero.domain.splits.DebtSimplifier
import com.pocketzero.domain.splits.Person
import com.pocketzero.domain.splits.SplitExpense
import com.pocketzero.domain.splits.SplitGroup
import com.pocketzero.domain.splits.Transfer

data class GroupRow(val group: SplitGroup, val memberCount: Int, val totalMinor: Long, val myNet: Long)
/** A friend's balance with you, kept separately per currency (non-zero entries only). */
data class FriendRow(val person: Person, val nets: Map<String, Long>, val groupNames: List<String>) {
    fun net(currency: String): Long = nets[currency] ?: 0L
    val settled: Boolean get() = nets.isEmpty()
}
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

    /** Currencies that appear anywhere in Splits. */
    fun currencies(s: SplitsSnapshot): List<String> = (s.expenses.map { it.currency } + s.settlements.map { it.currency }).distinct()

    /** Pairwise debts for one currency. Amounts in different currencies are never added together. */
    fun pairwise(s: SplitsSnapshot, currency: String, groupId: String? = null, anyGroup: Boolean = true) =
        BalanceCalculator.pairwise(
            s.expenses.filter { it.currency == currency && (anyGroup || it.groupId == groupId) },
            s.settlements.filter { it.currency == currency && (anyGroup || it.groupId == groupId) },
        )

    /** Friend balances across every group and non-group expense, per currency, from your point of view. */
    fun friendRows(s: SplitsSnapshot): List<FriendRow> {
        val me = s.me?.id
        val byCurrency = currencies(s).associateWith { pairwise(s, it) }
        return s.friends().map { p ->
            val groups = s.memberships.filter { it.personId == p.id && it.active }.mapNotNull { s.groupsById[it.groupId]?.name }
            val nets = if (me == null) emptyMap() else byCurrency.mapValues { (_, pairs) -> BalanceCalculator.between(pairs, me, p.id) }.filterValues { it != 0L }
            FriendRow(p, nets, groups)
        }.sortedWith(compareByDescending<FriendRow> { !it.settled }.thenBy { it.person.name.lowercase() })
    }

    /** Totals per currency: what you owe and are owed, summed over friends. */
    fun overview(s: SplitsSnapshot): Map<String, Overview> {
        val rows = friendRows(s)
        return currencies(s).associateWith { c ->
            Overview(youOwe = rows.sumOf { (-it.net(c)).coerceAtLeast(0) }, youAreOwed = rows.sumOf { it.net(c).coerceAtLeast(0) })
        }.filterValues { it.youOwe != 0L || it.youAreOwed != 0L }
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

    /** Your balance with one friend in each group (or outside groups), with that scope's currency. */
    data class ScopeBalance(val groupId: String?, val currency: String, val net: Long)

    fun friendGroups(s: SplitsSnapshot, friendId: String): List<ScopeBalance> {
        val me = s.me?.id ?: return emptyList()
        val scopes = (s.expenses.map { it.groupId to it.currency } + s.settlements.map { it.groupId to it.currency }).distinct()
        return scopes.mapNotNull { (gid, cur) ->
            val pairs = BalanceCalculator.pairwise(
                s.expenses.filter { it.groupId == gid && it.currency == cur },
                s.settlements.filter { it.groupId == gid && it.currency == cur },
            )
            val net = BalanceCalculator.between(pairs, me, friendId)
            if (net == 0L) null else ScopeBalance(gid, cur, net)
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
