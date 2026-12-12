package com.pocketzero.data

import android.content.Context
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import com.pocketzero.data.database.Migrations
import com.pocketzero.data.database.PocketZeroDatabase
import com.pocketzero.data.database.toEntity
import com.pocketzero.data.repositories.SplitValidationException
import com.pocketzero.data.repositories.SplitsRepository
import com.pocketzero.data.repositories.TransactionRepository
import com.pocketzero.domain.categorization.Categorizer
import com.pocketzero.domain.models.PaymentMethod
import com.pocketzero.domain.models.ReviewStatus
import com.pocketzero.domain.models.SourceType
import com.pocketzero.domain.models.TimeSource
import com.pocketzero.domain.models.Transaction
import com.pocketzero.domain.models.TransactionType
import com.pocketzero.domain.splits.Allocation
import com.pocketzero.domain.splits.GroupKind
import com.pocketzero.domain.splits.Settlement
import com.pocketzero.domain.splits.SettlementMethod
import com.pocketzero.domain.splits.SplitCalculator
import com.pocketzero.domain.splits.SplitExpense
import com.pocketzero.domain.splits.SplitMethod
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class SplitsDataTest {

    @get:Rule val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), PocketZeroDatabase::class.java)

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(context, PocketZeroDatabase::class.java).allowMainThreadQueries().build()
    private val repo = SplitsRepository(db)

    @After fun close() = db.close()

    @Test fun `upgrade from v1 keeps the ledger and creates the splits schema`() {
        helper.createDatabase("migration-test", 1).apply {
            execSQL(
                "INSERT INTO transactions (id, amountMinor, currency, categoryId, transactionType, paymentMethod, transactionTime, timeSource, sourceType, " +
                    "confidenceScore, isManuallyAdded, isVerified, reviewStatus, isRecurring, createdAt, updatedAt) " +
                    "VALUES ('t1', 45000, 'INR', 'food', 'EXPENSE', 'UPI', 1, 'NOTIFICATION_TIME', 'UPI_APP', 0.9, 0, 1, 'CONFIRMED', 0, 1, 1)",
            )
            close()
        }
        // Validates every table, column, index and foreign key against the v2 schema Room expects.
        val migrated = helper.runMigrationsAndValidate("migration-test", 2, true, Migrations.MIGRATION_1_2)
        migrated.query("SELECT amountMinor FROM transactions WHERE id = 't1'").use { c ->
            assertThat(c.moveToFirst()).isTrue()
            assertThat(c.getLong(0)).isEqualTo(45000)
        }
        migrated.query("SELECT COUNT(*) FROM split_groups").use { c -> c.moveToFirst(); assertThat(c.getInt(0)).isEqualTo(0) }
    }

    private fun equal(total: Long, people: List<String>) = SplitCalculator.split(total, people, SplitMethod.EQUAL).allocations!!

    private suspend fun goaGroup(): Triple<String, String, List<String>> {
        val me = repo.ensureMe().id
        val ankit = repo.addPerson("Ankit", null, null).id
        val rohan = repo.addPerson("Rohan", null, null).id
        val g = repo.createGroup("Goa Trip", GroupKind.TRIP, "plane", null, "INR", listOf(ankit, rohan))
        return Triple(g, me, listOf(ankit, rohan))
    }

    private fun expense(group: String, payer: String, total: Long, people: List<String>, id: String = "", source: String? = null) =
        SplitExpense(id, group, "Dinner", total, "INR", "food", 1_000, SplitMethod.EQUAL, listOf(Allocation(payer, total)), equal(total, people), sourceTransactionId = source)

    @Test fun `editing and deleting an expense recalculates balances`() = runTest {
        val (g, me, others) = goaGroup()
        val id = repo.saveExpense(expense(g, me, 3_000_00, listOf(me) + others))
        assertThat(repo.snapshot.first().groupNets(g)[me]).isEqualTo(2_000_00)
        repo.saveExpense(expense(g, me, 6_000_00, listOf(me) + others, id = id))
        assertThat(repo.snapshot.first().groupNets(g)[me]).isEqualTo(4_000_00)
        assertThat(repo.snapshot.first().expenses).hasSize(1)
        repo.deleteExpense(id)
        assertThat(repo.snapshot.first().groupNets(g).values.all { it == 0L }).isTrue()
        assertThat(repo.expense(id)).isNotNull() // kept for history
    }

    @Test fun `partial and full settlement, then undo`() = runTest {
        val (g, me, others) = goaGroup()
        val ankit = others[0]
        repo.saveExpense(expense(g, me, 3_000_00, listOf(me) + others)) // Ankit owes me 1000
        val s1 = repo.recordSettlement(Settlement("", g, ankit, me, 400_00, "INR", SettlementMethod.CASH, 2_000))
        assertThat(repo.snapshot.first().groupNets(g)[ankit]).isEqualTo(-600_00)
        repo.recordSettlement(Settlement("", g, ankit, me, 600_00, "INR", SettlementMethod.UPI, 3_000))
        assertThat(repo.snapshot.first().groupNets(g)[ankit]).isEqualTo(0)
        repo.undoSettlement(s1)
        assertThat(repo.snapshot.first().groupNets(g)[ankit]).isEqualTo(-400_00)
        assertThat(repo.snapshot.first().expenses.single().amountMinor).isEqualTo(3_000_00) // expenses untouched
    }

    @Test fun `invalid expenses are rejected`() = runTest {
        val (g, me, others) = goaGroup()
        val bad = expense(g, me, 3_000_00, listOf(me) + others).let { it.copy(shares = it.shares.dropLast(1)) }
        val err = runCatching { repo.saveExpense(bad) }.exceptionOrNull()
        assertThat(err).isInstanceOf(SplitValidationException::class.java)
        assertThat(repo.snapshot.first().expenses).isEmpty()
    }

    @Test fun `a personal payment can be split once and a payment can settle once`() = runTest {
        val tx = TransactionRepository(db, Categorizer())
        val (g, me, others) = goaGroup()
        db.transactionDao().insert(personal("t1", 2_400_00).toEntity())
        db.transactionDao().insert(personal("t2", 500_00).toEntity())
        repo.saveExpense(expense(g, me, 2_400_00, listOf(me) + others, source = "t1"))
        assertThat(runCatching { repo.saveExpense(expense(g, me, 2_400_00, listOf(me) + others, source = "t1")) }.exceptionOrNull())
            .isInstanceOf(SplitValidationException::class.java)
        repo.recordSettlement(Settlement("", g, me, others[0], 500_00, "INR", SettlementMethod.UPI, 1, linkedTransactionId = "t2"))
        assertThat(runCatching { repo.recordSettlement(Settlement("", g, me, others[1], 500_00, "INR", SettlementMethod.UPI, 1, linkedTransactionId = "t2")) }.exceptionOrNull())
            .isInstanceOf(SplitValidationException::class.java)
        // Deleting the personal payment keeps the group expense and just drops the link.
        tx.delete("t1")
        assertThat(repo.snapshot.first().expenses.single().sourceTransactionId).isNull()
    }

    @Test fun `members with open balances can't be removed and groups with balances can't be deleted`() = runTest {
        val (g, me, others) = goaGroup()
        repo.saveExpense(expense(g, me, 3_000_00, listOf(me) + others))
        assertThat(runCatching { repo.removeMember(g, others[0]) }.exceptionOrNull()).isInstanceOf(SplitValidationException::class.java)
        assertThat(runCatching { repo.deleteGroup(g) }.exceptionOrNull()).isInstanceOf(SplitValidationException::class.java)
        repo.recordSettlement(Settlement("", g, others[0], me, 1_000_00, "INR", SettlementMethod.CASH, 1))
        repo.removeMember(g, others[0])
        val snap = repo.snapshot.first()
        assertThat(snap.activeMembers(g).map { it.id }).doesNotContain(others[0])
        assertThat(snap.name(others[0])).isEqualTo("Ankit") // history still names them
    }

    @Test fun `backup restores groups, expenses and settlements with balances intact`() = runTest {
        val (g, me, others) = goaGroup()
        repo.saveExpense(expense(g, me, 3_000_00, listOf(me) + others))
        repo.recordSettlement(Settlement("", g, others[0], me, 400_00, "INR", SettlementMethod.CASH, 2_000))
        val before = repo.snapshot.first().groupNets(g)
        val bytes = com.pocketzero.data.backup.BackupManager(db).exportJson("pw".toCharArray())
        repo.deleteAll()
        assertThat(repo.snapshot.first().groups).isEmpty()
        com.pocketzero.data.backup.BackupManager(db).import(bytes, "pw".toCharArray())
        val after = repo.snapshot.first()
        assertThat(after.groups.single().name).isEqualTo("Goa Trip")
        assertThat(after.groupNets(g)).isEqualTo(before)
    }

    private fun personal(id: String, amount: Long) = Transaction(
        id, amount, "INR", "Artjuna", "artjuna", "food", TransactionType.EXPENSE, PaymentMethod.UPI, 1_000, TimeSource.NOTIFICATION_TIME, null, null,
        "gpay", null, SourceType.UPI_APP, null, 0.9, false, true, ReviewStatus.CONFIRMED, false, null, null, 0, 0,
    )
}
