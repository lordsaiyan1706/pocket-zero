package com.pocketzero.data

import android.content.Context
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import com.pocketzero.data.database.Migrations
import com.pocketzero.data.database.PocketZeroDatabase
import com.pocketzero.data.database.RoomLedgerStore
import com.pocketzero.data.repositories.CategoryRepository
import com.pocketzero.data.repositories.TransactionRepository
import com.pocketzero.domain.ZONE
import com.pocketzero.domain.at
import com.pocketzero.domain.categorization.Categorizer
import com.pocketzero.domain.categorization.CategoryIds
import com.pocketzero.domain.categorization.DecisionMethod
import com.pocketzero.domain.engine.TransactionProcessor
import com.pocketzero.domain.ledger.Actor
import com.pocketzero.domain.ledger.Explanations
import com.pocketzero.domain.models.EngineSettings
import com.pocketzero.domain.models.RawNotification
import com.pocketzero.domain.parsers.TransactionParserChain
import com.pocketzero.sms.SmsMessages
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** User corrections are kept, explained and audited; automatic updates never overwrite them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class CorrectionsTest {
    @get:Rule val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), PocketZeroDatabase::class.java)

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var db: PocketZeroDatabase
    private lateinit var processor: TransactionProcessor
    private lateinit var repo: TransactionRepository
    private var now = at(9, 0)

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, PocketZeroDatabase::class.java).allowMainThreadQueries().build()
        processor = TransactionProcessor(RoomLedgerStore(db), TransactionParserChain.default(ZONE), zone = ZONE, clock = { now })
        repo = TransactionRepository(db, Categorizer())
    }

    @After fun tearDown() = db.close()

    private suspend fun post(n: RawNotification) = run { now = n.postedAt + 500; processor.process(n, EngineSettings()) }
    private fun upi(amount: String, payee: String, ref: String, day: Int, id: Long) = SmsMessages.toRaw(
        "VM-HDFCBK", "Rs $amount debited from A/c XX1234 to $payee on $day-12-26. UPI Ref $ref", at(9, 0, day = day), id,
    )

    @Test fun `a category the user set survives a later correction of the same merchant`() = runTest {
        CategoryRepository(db).seedDefaults()
        val a = post(upi("120.00", "BLUE TOKAI", "412300000061", 2, 1)).transaction!!
        val b = post(upi("90.00", "BLUE TOKAI", "412300000062", 3, 2)).transaction!!
        val c = post(upi("150.00", "BLUE TOKAI", "412300000063", 4, 3)).transaction!!
        // All three start in the same category. The user files A under Groceries (beans to take home)...
        repo.changeCategory(a.id, CategoryIds.GROCERIES)
        // ...and B under Food. B's merchant correction carries to C, which the user never touched...
        repo.changeCategory(b.id, CategoryIds.FOOD)
        val after = repo.get(c.id)!!
        // ...but A, the user's own choice, stays where they put it.
        assertThat(repo.get(a.id)!!.categoryId).isEqualTo(CategoryIds.GROCERIES)
        assertThat(repo.get(a.id)!!.userEdited).isTrue()
        assertThat(after.userEdited).isFalse()
        assertThat(after.decisionMethod).isEqualTo(DecisionMethod.USER_MERCHANT_RULE.name)
    }

    @Test fun `corrections are recorded in the entry's history and explained`() = runTest {
        CategoryRepository(db).seedDefaults()
        val t = post(upi("250.00", "VPA q83625172@ybl", "412300000064", 2, 1)).transaction!!
        assertThat(t.decisionMethod).isEqualTo(DecisionMethod.FALLBACK.name)
        assertThat(Explanations.category(t, "Others")).contains("Nothing identified the merchant")

        repo.changeCategory(t.id, CategoryIds.FOOD)
        repo.setRecurring(t.id, true)
        val history = repo.observeHistory(t.id).first()
        assertThat(history.map { it.field }).containsExactly("category", "recurring")
        assertThat(history.all { it.actor == Actor.USER }).isTrue()
        val category = history.first { it.field == "category" }
        assertThat(category.oldValue).isEqualTo(CategoryIds.OTHERS)
        assertThat(category.newValue).isEqualTo(CategoryIds.FOOD)

        val saved = repo.get(t.id)!!
        assertThat(saved.decisionMethod).isEqualTo(DecisionMethod.USER.name)
        assertThat(Explanations.category(saved, "Food & Dining")).isEqualTo("You chose Food & Dining.")
    }

    @Test fun `a merchant-keyword decision names what matched`() = runTest {
        CategoryRepository(db).seedDefaults()
        val t = post(upi("300.00", "SHARMA PHARMACY", "412300000065", 2, 1)).transaction!!
        assertThat(t.categoryId).isEqualTo(CategoryIds.HEALTHCARE)
        assertThat(t.decisionDetail).isNotNull()
        assertThat(Explanations.category(t, "Healthcare")).contains(t.decisionDetail!!)
    }

    @Test fun `deleting an entry deletes its history`() = runTest {
        CategoryRepository(db).seedDefaults()
        val t = post(upi("250.00", "VPA q83625172@ybl", "412300000066", 2, 1)).transaction!!
        repo.changeCategory(t.id, CategoryIds.FOOD)
        repo.delete(t.id)
        db.query("SELECT COUNT(*) FROM transaction_history", null).use { c -> c.moveToFirst(); assertThat(c.getInt(0)).isEqualTo(0) }
    }

    @Test fun `upgrade from v3 keeps every row, marks manual entries as the user's, and adds history`() {
        helper.createDatabase("migration-4", 3).apply {
            execSQL(
                "INSERT INTO transactions (id, amountMinor, currency, categoryId, transactionType, paymentMethod, transactionTime, timeSource, sourceType, " +
                    "confidenceScore, isManuallyAdded, isVerified, reviewStatus, isRecurring, createdAt, updatedAt, counterpartyVpa) " +
                    "VALUES ('auto', 45000, 'INR', 'food', 'EXPENSE', 'UPI', 1, 'NOTIFICATION_TIME', 'UPI_APP', 0.9, 0, 1, 'CONFIRMED', 0, 1, 1, 'a@ybl')",
            )
            execSQL(
                "INSERT INTO transactions (id, amountMinor, currency, categoryId, transactionType, paymentMethod, transactionTime, timeSource, sourceType, " +
                    "confidenceScore, isManuallyAdded, isVerified, reviewStatus, isRecurring, createdAt, updatedAt) " +
                    "VALUES ('manual', 30000, 'INR', 'food', 'EXPENSE', 'CASH', 2, 'MANUAL', 'MANUAL', 1.0, 1, 1, 'CONFIRMED', 0, 2, 2)",
            )
            close()
        }
        val migrated = helper.runMigrationsAndValidate("migration-4", 4, true, Migrations.MIGRATION_3_4)
        migrated.query("SELECT id, amountMinor, counterpartyVpa, userEdited, decisionMethod FROM transactions ORDER BY id").use { c ->
            assertThat(c.count).isEqualTo(2)
            c.moveToFirst()
            assertThat(c.getString(0)).isEqualTo("auto")
            assertThat(c.getLong(1)).isEqualTo(45000)
            assertThat(c.getString(2)).isEqualTo("a@ybl")
            assertThat(c.getInt(3)).isEqualTo(0)
            assertThat(c.isNull(4)).isTrue()
            c.moveToNext()
            assertThat(c.getString(0)).isEqualTo("manual")
            assertThat(c.getInt(3)).isEqualTo(1)
        }
        migrated.query("SELECT COUNT(*) FROM transaction_history").use { c -> c.moveToFirst(); assertThat(c.getInt(0)).isEqualTo(0) }
    }
}
