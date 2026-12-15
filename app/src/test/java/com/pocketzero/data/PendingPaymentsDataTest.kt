package com.pocketzero.data

import android.content.Context
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import com.pocketzero.data.backup.BackupManager
import com.pocketzero.data.database.Migrations
import com.pocketzero.data.database.PocketZeroDatabase
import com.pocketzero.data.database.RoomLedgerStore
import com.pocketzero.data.repositories.CategoryRepository
import com.pocketzero.data.repositories.PendingRepository
import com.pocketzero.data.repositories.TransactionRepository
import com.pocketzero.domain.ZONE
import com.pocketzero.domain.at
import com.pocketzero.domain.categorization.Categorizer
import com.pocketzero.domain.engine.TransactionProcessor
import com.pocketzero.domain.ledger.PendingState
import com.pocketzero.domain.models.DuplicateReason
import com.pocketzero.domain.models.EngineSettings
import com.pocketzero.domain.models.ProcessingStatus
import com.pocketzero.domain.models.ReviewStatus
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

/** Pending payments on the real schema: the list, "it went through", "didn't go through", backup, and the v5 → v6 upgrade. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class PendingPaymentsDataTest {
    @get:Rule val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), PocketZeroDatabase::class.java)

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var db: PocketZeroDatabase
    private lateinit var processor: TransactionProcessor
    private lateinit var pending: PendingRepository
    private var now = at(9, 0)

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, PocketZeroDatabase::class.java).allowMainThreadQueries().build()
        processor = TransactionProcessor(RoomLedgerStore(db), TransactionParserChain.default(ZONE), zone = ZONE, clock = { now })
        pending = PendingRepository(db, Categorizer())
    }

    @After fun tearDown() = db.close()

    private suspend fun sms(text: String, time: Long, id: Long) =
        run { now = time + 500; processor.process(SmsMessages.toRaw("VM-HDFCBK", text, time, id), EngineSettings()) }

    @Test fun `added by the user then confirmed days later gives one entry, not two`() = runTest {
        CategoryRepository(db).seedDefaults()
        sms("Your UPI payment of Rs 1,250.00 to swiggy@icici is pending. UPI Ref 412300000050.", at(10, 0, day = 2), 1)
        val open = pending.observeOpen().first().single()
        assertThat(pending.observeOpenCount().first()).isEqualTo(1)
        assertThat(db.transactionDao().all()).isEmpty()

        val txId = pending.add(open.id, at(9, 0, day = 6))!!
        assertThat(pending.observeOpen().first()).isEmpty()
        val added = TransactionRepository(db, Categorizer()).get(txId)!!
        assertThat(added.amountMinor).isEqualTo(1_250_00)
        assertThat(added.merchant).isEqualTo("Swiggy")
        assertThat(added.reviewStatus).isEqualTo(ReviewStatus.CONFIRMED)
        assertThat(added.occurredAt).isEqualTo(open.observedAt)
        assertThat(TransactionRepository(db, Categorizer()).observeHistory(txId).first().single().field).isEqualTo("lifecycle")

        // The bank's confirmation turns up four days late, with a different time: merged into the added entry.
        val late = sms("Rs 1,250.00 debited from A/c XX1234 to VPA swiggy@icici on 06-12-26. UPI Ref 412300000050", at(18, 0, day = 6), 2)
        assertThat(late.status).isEqualTo(ProcessingStatus.MERGED_DUPLICATE)
        assertThat(db.transactionDao().all()).hasSize(1)
        val settled = db.pendingPaymentDao().all().single()
        assertThat(settled.state).isEqualTo(PendingState.COMPLETED.name)
        assertThat(settled.transactionId).isEqualTo(txId)
        assertThat(pending.observeForTransaction(txId).first()!!.id).isEqualTo(open.id)
    }

    @Test fun `without a reference, a late confirmation still merges into the added entry`() = runTest {
        CategoryRepository(db).seedDefaults()
        sms("Your UPI payment of Rs 650.00 to swiggy@icici is being processed.", at(10, 0, day = 2), 1)
        val txId = pending.add(pending.observeOpen().first().single().id, at(9, 0, day = 6))!!
        val late = sms("Rs 650.00 debited from A/c XX1234 to VPA swiggy@icici on 07-12-26. UPI Ref 412300000051", at(18, 0, day = 7), 2)
        assertThat(late.duplicateReason).isEqualTo(DuplicateReason.CONFIRMS_PENDING)
        assertThat(db.transactionDao().all().map { it.id }).containsExactly(txId)
    }

    @Test fun `didn't go through is kept, closed and never counted`() = runTest {
        sms("Your UPI payment of Rs 800.00 to zomato@hdfcbank is pending. UPI Ref 412300000020.", at(14, 30), 1)
        pending.dismiss(pending.observeOpen().first().single().id, at(9, 0, day = 14))
        assertThat(pending.observeOpen().first()).isEmpty()
        assertThat(db.pendingPaymentDao().all().single().state).isEqualTo(PendingState.DISMISSED.name)
        assertThat(db.transactionDao().all()).isEmpty()
    }

    @Test fun `backup carries pending payments`() = runTest {
        sms("Your UPI payment of Rs 800.00 to zomato@hdfcbank is pending. UPI Ref 412300000020.", at(14, 30), 1)
        val before = db.pendingPaymentDao().all()
        val backup = BackupManager(db)
        val bytes = backup.exportJson(null)
        assertThat(String(bytes)).doesNotContain("is pending")
        db.pendingPaymentDao().deleteAll()
        backup.import(bytes, null)
        assertThat(db.pendingPaymentDao().all()).isEqualTo(before)
    }

    @Test fun `upgrade from v5 adds the table and keeps every row`() {
        helper.createDatabase("migration-6", 5).apply {
            execSQL(
                "INSERT INTO transactions (id, amountMinor, currency, categoryId, transactionType, paymentMethod, transactionTime, timeSource, sourceType, " +
                    "confidenceScore, isManuallyAdded, isVerified, reviewStatus, isRecurring, createdAt, updatedAt, userEdited, direction) " +
                    "VALUES ('e', 45000, 'INR', 'food', 'EXPENSE', 'UPI', 1, 'NOTIFICATION_TIME', 'UPI_APP', 0.9, 0, 1, 'CONFIRMED', 0, 1, 1, 0, 'DEBIT')",
            )
            close()
        }
        val migrated = helper.runMigrationsAndValidate("migration-6", 6, true, Migrations.MIGRATION_5_6)
        migrated.query("SELECT id, amountMinor, direction FROM transactions").use { c ->
            c.moveToFirst()
            assertThat(listOf(c.getString(0), c.getLong(1).toString(), c.getString(2))).containsExactly("e", "45000", "DEBIT").inOrder()
        }
        migrated.query("SELECT COUNT(*) FROM pending_payments").use { c -> c.moveToFirst(); assertThat(c.getInt(0)).isEqualTo(0) }
    }
}
