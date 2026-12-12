package com.pocketzero.domain.splits

/** Per-person totals within a scope (a group, or everything with one friend). */
data class MemberBalance(
    val personId: String,
    val paidMinor: Long,
    val shareMinor: Long,
    val settlementsPaidMinor: Long,
    val settlementsReceivedMinor: Long,
) {
    /** Positive: others owe this person. Negative: this person owes. */
    val netMinor: Long get() = paidMinor - shareMinor + settlementsPaidMinor - settlementsReceivedMinor
}

/**
 * Balance maths. All functions are pure and every result reconciles: the nets of a scope always sum to zero.
 */
object BalanceCalculator {

    fun memberBalances(expenses: List<SplitExpense>, settlements: List<Settlement>, members: Collection<String> = emptyList()): Map<String, MemberBalance> {
        val paid = HashMap<String, Long>()
        val share = HashMap<String, Long>()
        val sPaid = HashMap<String, Long>()
        val sRecv = HashMap<String, Long>()
        expenses.forEach { e ->
            e.payers.forEach { paid.merge(it.personId, it.amountMinor, Long::plus) }
            e.shares.forEach { share.merge(it.personId, it.amountMinor, Long::plus) }
        }
        settlements.forEach { s ->
            sPaid.merge(s.fromPersonId, s.amountMinor, Long::plus)
            sRecv.merge(s.toPersonId, s.amountMinor, Long::plus)
        }
        val ids = LinkedHashSet<String>().apply { addAll(members); addAll(paid.keys); addAll(share.keys); addAll(sPaid.keys); addAll(sRecv.keys) }
        return ids.associateWith { MemberBalance(it, paid[it] ?: 0, share[it] ?: 0, sPaid[it] ?: 0, sRecv[it] ?: 0) }
    }

    /**
     * Who owes whom, pair by pair, without simplification. Within each expense, people who paid less than their share
     * owe the people who paid more (with one payer, everyone simply owes the payer their share). Settlements then reduce
     * the pair directly. Returned as `debtor -> creditor -> amount`, with only positive amounts kept.
     */
    fun pairwise(expenses: List<SplitExpense>, settlements: List<Settlement>): Map<String, Map<String, Long>> {
        // owes[a][b] = how much a owes b (may go negative before netting).
        val owes = HashMap<String, HashMap<String, Long>>()
        fun add(debtor: String, creditor: String, amount: Long) {
            if (amount == 0L || debtor == creditor) return
            owes.getOrPut(debtor) { HashMap() }.merge(creditor, amount, Long::plus)
        }
        expenses.forEach { e ->
            val net = HashMap<String, Long>()
            e.payers.forEach { net.merge(it.personId, it.amountMinor, Long::plus) }
            e.shares.forEach { net.merge(it.personId, -it.amountMinor, Long::plus) }
            // Exact matching (no rounding): walk debtors and creditors in order, so every paisa is accounted for.
            val creditors = net.filter { it.value > 0 }.map { it.key to it.value }.toMutableList()
            val debtors = net.filter { it.value < 0 }.map { it.key to -it.value }.toMutableList()
            var ci = 0
            var di = 0
            while (ci < creditors.size && di < debtors.size) {
                val (c, cAmt) = creditors[ci]
                val (d, dAmt) = debtors[di]
                val pay = minOf(cAmt, dAmt)
                add(d, c, pay)
                creditors[ci] = c to (cAmt - pay)
                debtors[di] = d to (dAmt - pay)
                if (creditors[ci].second == 0L) ci++
                if (debtors[di].second == 0L) di++
            }
        }
        settlements.forEach { s -> add(s.fromPersonId, s.toPersonId, -s.amountMinor) }

        // Net each pair: a owes b minus b owes a.
        val result = HashMap<String, HashMap<String, Long>>()
        val people = owes.keys + owes.values.flatMap { it.keys }
        for (a in people) for (b in people) {
            if (a >= b) continue
            val ab = (owes[a]?.get(b) ?: 0) - (owes[b]?.get(a) ?: 0)
            when {
                ab > 0 -> result.getOrPut(a) { HashMap() }[b] = ab
                ab < 0 -> result.getOrPut(b) { HashMap() }[a] = -ab
            }
        }
        return result
    }

    /** Positive: [other] owes [me]. Negative: [me] owes [other]. */
    fun between(pairs: Map<String, Map<String, Long>>, me: String, other: String): Long =
        (pairs[other]?.get(me) ?: 0) - (pairs[me]?.get(other) ?: 0)
}

/**
 * Debt simplification: settles a scope with at most n-1 payments while leaving everyone's net balance unchanged.
 * Repeatedly matches the largest debtor with the largest creditor. Deterministic (ties broken by id).
 */
object DebtSimplifier {
    fun simplify(nets: Map<String, Long>): List<Transfer> {
        val creditors = nets.filter { it.value > 0 }.map { it.key to it.value }.toMutableList()
        val debtors = nets.filter { it.value < 0 }.map { it.key to -it.value }.toMutableList()
        val out = mutableListOf<Transfer>()
        while (creditors.isNotEmpty() && debtors.isNotEmpty()) {
            creditors.sortWith(compareByDescending<Pair<String, Long>> { it.second }.thenBy { it.first })
            debtors.sortWith(compareByDescending<Pair<String, Long>> { it.second }.thenBy { it.first })
            val (c, cAmt) = creditors[0]
            val (d, dAmt) = debtors[0]
            val pay = minOf(cAmt, dAmt)
            out += Transfer(d, c, pay)
            if (cAmt == pay) creditors.removeAt(0) else creditors[0] = c to (cAmt - pay)
            if (dAmt == pay) debtors.removeAt(0) else debtors[0] = d to (dAmt - pay)
        }
        return out
    }

    /** Transfers implied by pairwise debts (no simplification), for comparison in the UI. */
    fun unsimplified(pairs: Map<String, Map<String, Long>>): List<Transfer> =
        pairs.flatMap { (d, m) -> m.map { (c, amt) -> Transfer(d, c, amt) } }.sortedByDescending { it.amountMinor }
}

/** Spreads a payment between two people across the groups (scopes) where [from] owes [to]. */
object SettlementAllocator {
    /**
     * @param owedByScope how much [from] owes [to] in each scope (group id, or null for outside groups); non-positive
     *   entries are ignored. Scopes are filled largest debt first; anything left over is returned under the null scope.
     */
    fun allocate(amountMinor: Long, owedByScope: Map<String?, Long>): List<Pair<String?, Long>> {
        var left = amountMinor
        val out = mutableListOf<Pair<String?, Long>>()
        owedByScope.filter { it.value > 0 }.entries.sortedWith(compareByDescending<Map.Entry<String?, Long>> { it.value }.thenBy { it.key ?: "" }).forEach { (scope, owed) ->
            if (left <= 0) return@forEach
            val pay = minOf(owed, left)
            out += scope to pay
            left -= pay
        }
        if (left > 0) {
            val i = out.indexOfFirst { it.first == null }
            if (i >= 0) out[i] = null to (out[i].second + left) else out += null to left
        }
        return out
    }
}
