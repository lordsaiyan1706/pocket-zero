package com.pocketzero.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.pocketzero.data.database.PocketZeroDatabase
import com.pocketzero.data.repositories.SplitValidationException
import com.pocketzero.data.repositories.SplitsRepository
import com.pocketzero.domain.splits.Allocation
import com.pocketzero.domain.splits.GroupKind
import com.pocketzero.domain.splits.Settlement
import com.pocketzero.domain.splits.SettlementMethod
import com.pocketzero.domain.splits.SplitCalculator
import com.pocketzero.domain.splits.SplitExpense
import com.pocketzero.domain.splits.SplitMethod
import com.pocketzero.presentation.splits.SplitsUi
import com.pocketzero.utils.Formatters
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Per-group currencies: amounts in different currencies are never mixed. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class CurrencySplitsTest {
    private val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), PocketZeroDatabase::class.java).allowMainThreadQueries().build()
    private val repo = SplitsRepository(db)

    @After fun close() = db.close()

    private fun equal(total: Long, people: List<String>, currency: String) =
        SplitCalculator.split(total, people, SplitMethod.EQUAL, unit = Formatters.splitUnit(currency)).allocations!!

    private fun expense(group: String?, currency: String, payer: String, total: Long, people: List<String>) =
        SplitExpense("", group, "Dinner", total, currency, "food", 1_000, SplitMethod.EQUAL, listOf(Allocation(payer, total)), equal(total, people, currency))

    @Test fun `yen splits in whole yen`() {
        val shares = equal(1_000_00, listOf("a", "b", "c"), "JPY") // ¥1,000 three ways
        assertThat(shares.map { it.amountMinor }).containsExactly(334_00L, 333_00L, 333_00L).inOrder()
        assertThat(Formatters.money(334_00, "JPY")).isEqualTo("¥334")
    }

    @Test fun `a group's expenses and payments must use its currency, which locks once used`() = runTest {
        val me = repo.ensureMe().id
        val ana = repo.addPerson("Ana", null, null).id
        val g = repo.createGroup("Lisbon", GroupKind.TRIP, "plane", null, "EUR", listOf(ana))
        // Empty group: currency can still change.
        repo.updateGroup(g, "Lisbon", GroupKind.TRIP, "plane", null, true, "USD")
        repo.updateGroup(g, "Lisbon", GroupKind.TRIP, "plane", null, true, "EUR")
        assertThat(runCatching { repo.saveExpense(expense(g, "INR", me, 100_00, listOf(me, ana))) }.exceptionOrNull())
            .isInstanceOf(SplitValidationException::class.java)
        repo.saveExpense(expense(g, "EUR", me, 100_00, listOf(me, ana)))
        assertThat(runCatching { repo.recordSettlement(Settlement("", g, ana, me, 50_00, "INR", SettlementMethod.CASH, 1)) }.exceptionOrNull())
            .isInstanceOf(SplitValidationException::class.java)
        assertThat(runCatching { repo.updateGroup(g, "Lisbon", GroupKind.TRIP, "plane", null, true, "INR") }.exceptionOrNull())
            .isInstanceOf(SplitValidationException::class.java)
        assertThat(repo.snapshot.first().groups.single().currency).isEqualTo("EUR")
    }

    @Test fun `friend balances are kept per currency and never netted across currencies`() = runTest {
        val me = repo.ensureMe().id
        val ana = repo.addPerson("Ana", null, null).id
        val home = repo.createGroup("Flat", GroupKind.HOME, "rent", null, "INR", listOf(ana))
        val trip = repo.createGroup("Lisbon", GroupKind.TRIP, "plane", null, "EUR", listOf(ana))
        repo.saveExpense(expense(home, "INR", me, 1_000_00, listOf(me, ana)))   // Ana owes me ₹500
        repo.saveExpense(expense(trip, "EUR", ana, 40_00, listOf(me, ana)))     // I owe Ana €20
        val snap = repo.snapshot.first()
        val row = SplitsUi.friendRows(snap).single()
        assertThat(row.nets).containsExactly("INR", 500_00L, "EUR", -20_00L)
        val overview = SplitsUi.overview(snap)
        assertThat(overview.getValue("INR").youAreOwed).isEqualTo(500_00)
        assertThat(overview.getValue("INR").youOwe).isEqualTo(0)
        assertThat(overview.getValue("EUR").youOwe).isEqualTo(20_00)
        // Paying Ana back in EUR clears only the EUR balance.
        repo.recordSettlement(Settlement("", trip, me, ana, 20_00, "EUR", SettlementMethod.CASH, 2_000))
        assertThat(SplitsUi.friendRows(repo.snapshot.first()).single().nets).containsExactly("INR", 500_00L)
    }

    @Test fun `friend-level settlement only spreads over groups in its currency`() {
        val owed = mapOf<String?, Long>("lisbon" to 30_00)
        assertThat(com.pocketzero.domain.splits.SettlementAllocator.allocate(30_00, owed)).containsExactly("lisbon" to 30_00L)
    }
}
