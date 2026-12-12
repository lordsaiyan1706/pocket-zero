package com.pocketzero.domain.splits

import com.google.common.truth.Truth.assertThat
import com.pocketzero.domain.models.PaymentMethod
import com.pocketzero.domain.models.ReviewStatus
import com.pocketzero.domain.models.SourceType
import com.pocketzero.domain.models.TimeSource
import com.pocketzero.domain.models.Transaction
import com.pocketzero.domain.models.TransactionType
import org.junit.Test
import kotlin.random.Random

class SplitEngineTest {

    private val five = listOf("me", "ankit", "rohan", "manju", "vishnu")

    private fun amounts(r: SplitCalculator.Result) = r.allocations!!.associate { it.personId to it.amountMinor }

    // ---------- SplitCalculator ----------

    @Test fun `equal split of 2400 among 5`() {
        val r = SplitCalculator.split(240_000, five, SplitMethod.EQUAL)
        assertThat(amounts(r).values.toSet()).containsExactly(48_000L)
    }

    @Test fun `equal split hands leftover paise to the first people and sums exactly`() {
        val r = SplitCalculator.split(10_000, listOf("a", "b", "c"), SplitMethod.EQUAL) // ₹100 / 3
        assertThat(amounts(r)).containsExactly("a", 3_334L, "b", 3_333L, "c", 3_333L)
        assertThat(r.allocations!!.sumOf { it.amountMinor }).isEqualTo(10_000)
    }

    @Test fun `exact amounts must add up to the total`() {
        val ok = SplitCalculator.split(1_000, listOf("a", "b"), SplitMethod.EXACT, mapOf("a" to 700, "b" to 300))
        assertThat(amounts(ok)).containsExactly("a", 700L, "b", 300L)
        val short = SplitCalculator.split(1_000, listOf("a", "b"), SplitMethod.EXACT, mapOf("a" to 700, "b" to 200))
        assertThat(short.error).isEqualTo(SplitCalculator.SplitError.ExactMismatch(100))
        val over = SplitCalculator.split(1_000, listOf("a", "b"), SplitMethod.EXACT, mapOf("a" to 900, "b" to 200))
        assertThat(over.error).isEqualTo(SplitCalculator.SplitError.ExactMismatch(-100))
    }

    @Test fun `percentages must total 100 and round to the paise`() {
        val r = SplitCalculator.split(99_99, listOf("a", "b", "c"), SplitMethod.PERCENT, mapOf("a" to 3_333, "b" to 3_333, "c" to 3_334))
        assertThat(r.allocations!!.sumOf { it.amountMinor }).isEqualTo(99_99)
        val bad = SplitCalculator.split(1_000, listOf("a", "b"), SplitMethod.PERCENT, mapOf("a" to 4_000, "b" to 5_000))
        assertThat(bad.error).isEqualTo(SplitCalculator.SplitError.PercentMismatch(9_000))
    }

    @Test fun `shares 2 to 1 to 1 to 1`() {
        val r = SplitCalculator.split(1_000_00, listOf("a", "b", "c", "d"), SplitMethod.SHARES, mapOf("a" to 2, "b" to 1, "c" to 1, "d" to 1))
        assertThat(amounts(r)).containsExactly("a", 40_000L, "b", 20_000L, "c", 20_000L, "d", 20_000L)
    }

    @Test fun `excluding a member by not selecting them`() {
        val r = SplitCalculator.split(90_000, listOf("me", "ankit", "rohan"), SplitMethod.EQUAL)
        assertThat(amounts(r).keys).containsExactly("me", "ankit", "rohan")
        assertThat(amounts(r)).doesNotContainKey("manju")
    }

    @Test fun `invalid inputs are rejected`() {
        assertThat(SplitCalculator.split(0, five, SplitMethod.EQUAL).error).isEqualTo(SplitCalculator.SplitError.NonPositiveTotal)
        assertThat(SplitCalculator.split(100, emptyList(), SplitMethod.EQUAL).error).isEqualTo(SplitCalculator.SplitError.NoParticipants)
        assertThat(SplitCalculator.split(100, listOf("a"), SplitMethod.EXACT, mapOf("a" to -5)).error).isInstanceOf(SplitCalculator.SplitError.Negative::class.java)
        assertThat(SplitCalculator.split(100, listOf("a", "b"), SplitMethod.SHARES, mapOf()).error).isEqualTo(SplitCalculator.SplitError.NoShares)
    }

    // ---------- Balances ----------

    private fun expense(id: String, amount: Long, payers: Map<String, Long>, shares: Map<String, Long>, group: String? = "g") = SplitExpense(
        id, group, id, amount, "INR", "food", 0, SplitMethod.EXACT,
        payers.map { Allocation(it.key, it.value) }, shares.map { Allocation(it.key, it.value) },
    )

    private fun settlement(from: String, to: String, amount: Long, txId: String? = null, at: Long = 0) =
        Settlement("s-$from-$to-$amount", "g", from, to, amount, "INR", SettlementMethod.UPI, at, linkedTransactionId = txId)

    /** The concept's Goa Trip numbers: Ankit +1480, Rohan +820, You -820, Manju -340, Vishnu -1140. */
    private val goa = listOf(
        expense("dinner", 4_860_00, mapOf("ankit" to 4_860_00), mapOf("me" to 972_00, "ankit" to 972_00, "rohan" to 972_00, "manju" to 972_00, "vishnu" to 972_00)),
        expense("villa", 12_000_00, mapOf("rohan" to 12_000_00), mapOf("me" to 2_400_00, "ankit" to 2_400_00, "rohan" to 2_400_00, "manju" to 2_400_00, "vishnu" to 2_400_00)),
        expense("cabs", 2_000_00, mapOf("me" to 2_000_00), mapOf("me" to 400_00, "ankit" to 400_00, "rohan" to 400_00, "manju" to 400_00, "vishnu" to 400_00)),
    )

    @Test fun `member nets always sum to zero`() {
        val b = BalanceCalculator.memberBalances(goa, listOf(settlement("vishnu", "rohan", 500_00)))
        assertThat(b.values.sumOf { it.netMinor }).isEqualTo(0)
        assertThat(b.getValue("ankit").paidMinor).isEqualTo(4_860_00)
        assertThat(b.getValue("me").shareMinor).isEqualTo(3_772_00)
    }

    @Test fun `simplified debts settle everyone with at most n-1 payments and keep nets`() {
        val nets = mapOf("ankit" to 1_480_00L, "rohan" to 820_00L, "me" to -820_00L, "manju" to -340_00L, "vishnu" to -1_140_00L)
        val transfers = DebtSimplifier.simplify(nets)
        assertThat(transfers.size).isAtMost(nets.size - 1)
        assertThat(applyTransfers(nets, transfers).values.all { it == 0L }).isTrue()
    }

    @Test fun `pairwise debts agree with nets and settlements reduce them`() {
        val pairs = BalanceCalculator.pairwise(goa, emptyList())
        val nets = BalanceCalculator.memberBalances(goa, emptyList()).mapValues { it.value.netMinor }
        for ((person, net) in nets) {
            val owedToMe = pairs.values.sumOf { it[person] ?: 0 }
            val iOwe = pairs[person]?.values?.sum() ?: 0
            assertThat(owedToMe - iOwe).isEqualTo(net)
        }
        val before = BalanceCalculator.between(pairs, "ankit", "me")
        assertThat(before).isGreaterThan(0)
        val after = BalanceCalculator.between(BalanceCalculator.pairwise(goa, listOf(settlement("me", "ankit", before))), "ankit", "me")
        assertThat(after).isEqualTo(0)
    }

    @Test fun `partial settlement leaves the remainder and overpayment flips direction`() {
        val e = listOf(expense("x", 1_000_00, mapOf("a" to 1_000_00), mapOf("a" to 500_00, "b" to 500_00)))
        fun owed(s: List<Settlement>) = BalanceCalculator.between(BalanceCalculator.pairwise(e, s), "a", "b")
        assertThat(owed(emptyList())).isEqualTo(500_00)
        assertThat(owed(listOf(settlement("b", "a", 200_00)))).isEqualTo(300_00)
        assertThat(owed(listOf(settlement("b", "a", 200_00), settlement("b", "a", 300_00)))).isEqualTo(0)
        assertThat(owed(listOf(settlement("b", "a", 600_00)))).isEqualTo(-100_00)
    }

    @Test fun `multiple payers`() {
        // a paid 600, b paid 400; split equally among a, b, c (333.34 / 333.33 / 333.33).
        val shares = SplitCalculator.split(1_000_00, listOf("a", "b", "c"), SplitMethod.EQUAL).allocations!!
        val e = SplitExpense("m", "g", "m", 1_000_00, "INR", "food", 0, SplitMethod.EQUAL, listOf(Allocation("a", 600_00), Allocation("b", 400_00)), shares)
        val nets = BalanceCalculator.memberBalances(listOf(e), emptyList()).mapValues { it.value.netMinor }
        assertThat(nets.values.sum()).isEqualTo(0)
        assertThat(nets.getValue("c")).isEqualTo(-333_33)
    }

    @Test fun `random groups always reconcile`() {
        val rnd = Random(42)
        repeat(500) {
            val people = (0 until rnd.nextInt(2, 8)).map { "p$it" }
            val expenses = (0 until rnd.nextInt(1, 15)).map { i ->
                val total = rnd.nextLong(1, 5_000_000)
                val participants = people.shuffled(rnd).take(rnd.nextInt(1, people.size + 1))
                val method = SplitMethod.entries.random(rnd)
                val inputs: Map<String, Long> = when (method) {
                    SplitMethod.EQUAL -> emptyMap()
                    SplitMethod.SHARES -> participants.associateWith { rnd.nextLong(1, 5) }
                    SplitMethod.PERCENT -> SplitCalculator.byWeights(10_000, participants.associateWith { rnd.nextLong(1, 10) }).associate { it.personId to it.amountMinor }
                    SplitMethod.EXACT -> SplitCalculator.byWeights(total, participants.associateWith { rnd.nextLong(1, 10) }).associate { it.personId to it.amountMinor }
                }
                val r = SplitCalculator.split(total, participants, method, inputs)
                assertThat(r.allocations!!.sumOf { it.amountMinor }).isEqualTo(total)
                val payers = SplitCalculator.byWeights(total, people.shuffled(rnd).take(rnd.nextInt(1, 3)).associateWith { rnd.nextLong(1, 4) })
                SplitExpense("e$i", "g", "e", total, "INR", "food", 0, method, payers, r.allocations!!)
            }
            val settlements = (0 until rnd.nextInt(0, 5)).map {
                val (a, b) = people.shuffled(rnd).take(2)
                settlement(a, b, rnd.nextLong(1, 100_000))
            }
            val nets = BalanceCalculator.memberBalances(expenses, settlements).mapValues { it.value.netMinor }
            assertThat(nets.values.sum()).isEqualTo(0)
            val pairs = BalanceCalculator.pairwise(expenses, settlements)
            nets.forEach { (p, n) -> assertThat(pairs.values.sumOf { it[p] ?: 0 } - (pairs[p]?.values?.sum() ?: 0)).isEqualTo(n) }
            val transfers = DebtSimplifier.simplify(nets)
            assertThat(transfers.size).isAtMost((nets.count { it.value != 0L } - 1).coerceAtLeast(0))
            assertThat(applyTransfers(nets, transfers).values.all { it == 0L }).isTrue()
        }
    }

    private fun applyTransfers(nets: Map<String, Long>, transfers: List<Transfer>): Map<String, Long> {
        val m = nets.toMutableMap()
        transfers.forEach { t -> m.merge(t.fromPersonId, t.amountMinor, Long::plus); m.merge(t.toPersonId, -t.amountMinor, Long::plus) }
        return m
    }

    // ---------- Personal accounting ----------

    private fun tx(id: String, amount: Long, type: TransactionType = TransactionType.EXPENSE) = Transaction(
        id, amount, "INR", "Artjuna", "artjuna", "food", type, PaymentMethod.UPI, 1_000, TimeSource.NOTIFICATION_TIME, null, null,
        "gpay", null, SourceType.UPI_APP, null, 0.9, false, true, ReviewStatus.CONFIRMED, false, null, null, 0, 0,
    )

    @Test fun `paying 2400 for a lunch where my share is 480 counts 480 as my spending`() {
        val lunch = SplitExpense("lunch", "g", "Lunch at Artjuna", 2_400_00, "INR", "food", 1_000, SplitMethod.EQUAL,
            listOf(Allocation("me", 2_400_00)), five.map { Allocation(it, 480_00) }, sourceTransactionId = "t1")
        val eff = PersonalAccounting.effectiveTransactions(listOf(tx("t1", 2_400_00)), listOf(lunch), emptyList(), "me")
        assertThat(eff.single().amountMinor).isEqualTo(480_00)
        val sum = PersonalAccounting.summary(listOf(lunch), emptyList(), "me", PersonalAccounting.Period(0, 10_000), "INR")
        assertThat(sum.paidForOthersMinor).isEqualTo(1_920_00)
        assertThat(sum.othersPaidForYouMinor).isEqualTo(0)
    }

    @Test fun `my share of an expense someone else paid counts once and the settlement payment is not spending`() {
        val dinner = goa[0] // Ankit paid; my share 972
        val upi = tx("t9", 972_00)
        val eff = PersonalAccounting.effectiveTransactions(listOf(upi), listOf(dinner), listOf(settlement("me", "ankit", 972_00, txId = "t9")), "me")
        val spending = eff.filter { it.type == TransactionType.EXPENSE }.sumOf { it.amountMinor }
        assertThat(spending).isEqualTo(972_00)
        assertThat(eff.first { it.id == "t9" }.type).isEqualTo(TransactionType.TRANSFER)
    }

    @Test fun `nothing changes without splits`() {
        val list = listOf(tx("a", 100), tx("b", 200))
        assertThat(PersonalAccounting.effectiveTransactions(list, emptyList(), emptyList(), "me")).isEqualTo(list)
    }
}

class SettlementAllocatorTest {
    @Test fun `friend payment clears group debts largest first and keeps any extra outside groups`() {
        val owed = mapOf<String?, Long>("goa" to 1_000_00, "flat" to 300_00, "office" to -200_00)
        assertThat(SettlementAllocator.allocate(1_100_00, owed)).containsExactly("goa" to 1_000_00L, "flat" to 100_00L).inOrder()
        assertThat(SettlementAllocator.allocate(1_500_00, owed)).containsExactly("goa" to 1_000_00L, "flat" to 300_00L, null to 200_00L).inOrder()
        assertThat(SettlementAllocator.allocate(50_00, emptyMap())).containsExactly(null to 50_00L)
    }
}
