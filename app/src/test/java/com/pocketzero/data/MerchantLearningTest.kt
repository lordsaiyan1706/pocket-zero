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
import com.pocketzero.data.entities.DuplicateEventEntity
import com.pocketzero.data.preferences.SettingsRepository
import com.pocketzero.data.repositories.ActivityFilter
import com.pocketzero.data.repositories.CategoryRepository
import com.pocketzero.data.repositories.DataMaintenance
import com.pocketzero.data.repositories.MethodFilter
import com.pocketzero.data.repositories.TransactionEdit
import com.pocketzero.data.repositories.TransactionRepository
import com.pocketzero.domain.Pkg
import com.pocketzero.domain.ZONE
import com.pocketzero.domain.at
import com.pocketzero.domain.categorization.Categorizer
import com.pocketzero.domain.categorization.CategoryIds
import com.pocketzero.domain.engine.TransactionProcessor
import com.pocketzero.domain.models.DuplicateReason
import com.pocketzero.domain.models.DuplicateResolution
import com.pocketzero.domain.models.EngineSettings
import com.pocketzero.domain.models.RawNotification
import com.pocketzero.domain.notif
import com.pocketzero.domain.parsers.TransactionParserChain
import com.pocketzero.sms.SmsMessages
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Corrections that follow a payee's UPI ID, the payment filters, and the history backfill, on the real schema. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class MerchantLearningTest {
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
    private fun upi(amount: String, vpa: String, ref: String, day: Int, id: Long) = SmsMessages.toRaw(
        "VM-HDFCBK", "Rs $amount debited from A/c XX1234 to VPA $vpa on $day-12-26. UPI Ref $ref", at(9, 0, day = day), id,
    )

    @Test fun `naming and categorising a UPI payee teaches every payment to that ID`() = runTest {
        CategoryRepository(db).seedDefaults()
        val first = post(upi("80.00", "9876543210@ybl", "412300000031", 2, 1)).transaction!!
        val second = post(upi("95.00", "9876543210@ybl", "412300000032", 3, 2)).transaction!!
        assertThat(first.categoryId).isEqualTo(CategoryIds.OTHERS)

        repo.edit(first.id, TransactionEdit(first.amountMinor, "Dosa corner", CategoryIds.FOOD, first.type, first.occurredAt, first.paymentMethod, null))

        val earlier = repo.get(second.id)!!
        assertThat(earlier.merchant).isEqualTo("Dosa corner")
        assertThat(earlier.categoryId).isEqualTo(CategoryIds.FOOD)

        val later = post(upi("60.00", "9876543210@ybl", "412300000033", 5, 3)).transaction!!
        assertThat(later.merchant).isEqualTo("Dosa corner")
        assertThat(later.categoryId).isEqualTo(CategoryIds.FOOD)

        // Someone else's ID is not affected.
        val other = post(upi("60.00", "1112223334@ybl", "412300000034", 5, 4)).transaction!!
        assertThat(other.categoryId).isEqualTo(CategoryIds.OTHERS)
    }

    @Test fun `filters by payment method and by the app paid with`() = runTest {
        CategoryRepository(db).seedDefaults()
        post(notif(Pkg.GPAY, "You paid ₹450 to Swiggy. UPI transaction ID: 412345678901", at(13, 0), key = "g1"))
        post(com.pocketzero.sms.SmsMessages.toRaw("AD-SBICRD", "Rs.1,299.00 spent on your SBI Credit Card ending 4321 at AMAZON on 10/12/26.", at(15, 0), 9))
        fun count(f: ActivityFilter) = db.query(f.toQuery()).use { it.count }
        assertThat(count(ActivityFilter(methods = setOf(MethodFilter.UPI)))).isEqualTo(1)
        assertThat(count(ActivityFilter(methods = setOf(MethodFilter.CARD)))).isEqualTo(1)
        assertThat(count(ActivityFilter(paymentApps = setOf(Pkg.GPAY)))).isEqualTo(1)
        assertThat(count(ActivityFilter(paymentApps = setOf(Pkg.PHONEPE)))).isEqualTo(0)
    }

    @Test fun `history backfill fills the app, UPI ID and brand from stored evidence only`() = runTest {
        CategoryRepository(db).seedDefaults()
        val sms = post(upi("349.00", "bundl.rzp@hdfcbank", "412300000041", 2, 1)).transaction!!
        val plain = post(upi("120.00", "9876543210@ybl", "412300000042", 3, 2)).transaction!!
        // As stored by an older version: no app, no UPI ID, the bank's wording for the payee.
        db.transactionDao().update(db.transactionDao().get(sms.id)!!.copy(paymentApp = null, counterpartyVpa = null, merchant = "BUNDL TECHNOLOGIES", merchantKey = "bundl technologies", categoryId = CategoryIds.OTHERS))
        db.transactionDao().update(db.transactionDao().get(plain.id)!!.copy(paymentApp = null, counterpartyVpa = null))
        // Google Pay reported the first payment too, and was merged into it.
        db.duplicateEventDao().insert(DuplicateEventEntity("d1", sms.id, null, "fp", Pkg.GPAY + "#", DuplicateReason.SAME_REFERENCE, 1.0, now, DuplicateResolution.AUTO_MERGED))

        val maintenance = DataMaintenance(db, SettingsRepository(context), CategoryRepository(db))
        assertThat(maintenance.enrichHistory(now)).isEqualTo(2)
        val a = repo.get(sms.id)!!
        assertThat(a.paymentApp).isEqualTo(Pkg.GPAY)
        assertThat(a.counterpartyVpa).isEqualTo("bundl.rzp@hdfcbank")
        assertThat(a.merchant).isEqualTo("Swiggy")
        assertThat(a.categoryId).isEqualTo(CategoryIds.FOOD)
        val b = repo.get(plain.id)!!
        assertThat(b.paymentApp).isNull() // the SMS alone doesn't say which app was used
        assertThat(b.counterpartyVpa).isEqualTo("9876543210@ybl")
        // Runs once.
        assertThat(maintenance.enrichHistory(now)).isEqualTo(0)
    }

    @Test fun `upgrade from v2 keeps transactions and adds the new columns`() {
        helper.createDatabase("migration-3", 2).apply {
            execSQL(
                "INSERT INTO transactions (id, amountMinor, currency, categoryId, transactionType, paymentMethod, transactionTime, timeSource, sourceType, " +
                    "confidenceScore, isManuallyAdded, isVerified, reviewStatus, isRecurring, createdAt, updatedAt) " +
                    "VALUES ('t1', 45000, 'INR', 'food', 'EXPENSE', 'UPI', 1, 'NOTIFICATION_TIME', 'UPI_APP', 0.9, 0, 1, 'CONFIRMED', 0, 1, 1)",
            )
            execSQL("INSERT INTO merchant_rules (id, merchantPattern, categoryId, userDefined, updatedAt) VALUES ('r1', 'swiggy', 'food', 1, 1)")
            close()
        }
        val migrated = helper.runMigrationsAndValidate("migration-3", 3, true, Migrations.MIGRATION_2_3)
        migrated.query("SELECT amountMinor, paymentApp, counterpartyVpa FROM transactions WHERE id = 't1'").use { c ->
            assertThat(c.moveToFirst()).isTrue()
            assertThat(c.getLong(0)).isEqualTo(45000)
            assertThat(c.isNull(1)).isTrue()
            assertThat(c.isNull(2)).isTrue()
        }
        migrated.query("SELECT displayName FROM merchant_rules WHERE id = 'r1'").use { c -> c.moveToFirst(); assertThat(c.isNull(0)).isTrue() }
    }
}
