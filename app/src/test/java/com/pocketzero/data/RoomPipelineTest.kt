package com.pocketzero.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.pocketzero.data.backup.BackupCrypto
import com.pocketzero.data.backup.BackupManager
import com.pocketzero.data.database.PocketZeroDatabase
import com.pocketzero.data.database.RoomLedgerStore
import com.pocketzero.data.repositories.ActivityFilter
import com.pocketzero.data.repositories.ActivityKind
import com.pocketzero.data.repositories.CategoryRepository
import com.pocketzero.data.repositories.DuplicateRepository
import com.pocketzero.data.repositories.TransactionRepository
import com.pocketzero.domain.Pkg
import com.pocketzero.domain.ZONE
import com.pocketzero.domain.at
import com.pocketzero.domain.categorization.Categorizer
import com.pocketzero.domain.categorization.CategoryIds
import com.pocketzero.domain.engine.TransactionProcessor
import com.pocketzero.domain.models.DuplicateResolution
import com.pocketzero.domain.models.EngineSettings
import com.pocketzero.domain.models.ProcessingStatus
import com.pocketzero.domain.models.ReviewStatus
import com.pocketzero.domain.notif
import com.pocketzero.domain.parsers.TransactionParserChain
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The engine against the real Room schema and SQL, not the in-memory fake. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class RoomPipelineTest {
    private lateinit var db: PocketZeroDatabase
    private lateinit var processor: TransactionProcessor
    private lateinit var repo: TransactionRepository
    private var now = at(14, 30)

    @Before fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, PocketZeroDatabase::class.java).allowMainThreadQueries().build()
        processor = TransactionProcessor(RoomLedgerStore(db), TransactionParserChain.default(ZONE), zone = ZONE, clock = { now })
        repo = TransactionRepository(db, Categorizer())
    }

    @After fun tearDown() = db.close()

    private suspend fun post(n: com.pocketzero.domain.models.RawNotification) = run { now = n.postedAt + 500; processor.process(n, EngineSettings()) }

    @Test fun `three sources for one payment give one row and two merge events`() = runTest {
        CategoryRepository(db).seedDefaults()
        post(notif(Pkg.GPAY, "You paid ₹500 to Rahul Kumar", at(14, 30, 0), key = "g1"))
        post(notif(Pkg.SMS, "Sent Rs.500.00 From HDFC Bank A/C *1234 To RAHUL KUMAR On 10/12/26 Ref 412345678901", at(14, 30, 20), title = "AX-HDFCBK", key = "s1"))
        post(notif(Pkg.HDFC, "Rs 500.00 debited from A/c XX1234 for UPI txn Ref 412345678901", at(14, 31), key = "h1"))
        assertThat(db.transactionDao().all()).hasSize(1)
        assertThat(db.duplicateEventDao().observePreventedSince(0).first()).isEqualTo(2)
    }

    @Test fun `same app same amount twice plus bank SMS each stays two rows with real SQL`() = runTest {
        post(notif(Pkg.GPAY, "You paid ₹100 to Chai Point", at(9, 0), key = "g1"))
        post(notif(Pkg.SMS, "Rs 100.00 debited from A/c XX1234 to VPA chaipoint@ybl. UPI Ref 412300000001", at(9, 0, 30), title = "VM-HDFCBK"))
        post(notif(Pkg.GPAY, "You paid ₹100 to Chai Point", at(9, 4), key = "g2"))
        post(notif(Pkg.SMS, "Rs 100.00 debited from A/c XX1234 to VPA chaipoint@ybl. UPI Ref 412300000002", at(9, 4, 30), title = "VM-HDFCBK"))
        assertThat(db.transactionDao().all()).hasSize(2)
    }

    @Test fun `repost of identical notification is ignored using stored fingerprint`() = runTest {
        val n = notif(Pkg.PHONEPE, "Paid ₹349 to Zomato", at(20, 15), key = "p1")
        assertThat(post(n).status).isEqualTo(ProcessingStatus.RECORDED)
        assertThat(post(n).status).isEqualTo(ProcessingStatus.IGNORED_REPOST)
        assertThat(db.transactionDao().all()).hasSize(1)
    }

    @Test fun `activity filter queries return the right rows`() = runTest {
        CategoryRepository(db).seedDefaults()
        post(notif(Pkg.GPAY, "You paid ₹250 to Swiggy", at(9, 0)))
        post(notif(Pkg.GPAY, "Rahul Sharma paid you ₹1,500", at(10, 0)))
        post(notif(Pkg.PAYTM, "Rs.1,000 added to your Paytm Wallet successfully", at(11, 0)))
        val dao = db.transactionDao()
        suspend fun count(f: ActivityFilter): Int {
            val source = dao.pagingSource(f.toQuery())
            val page = source.load(androidx.paging.PagingSource.LoadParams.Refresh(null, 100, false)) as androidx.paging.PagingSource.LoadResult.Page
            return page.data.size
        }
        assertThat(count(ActivityFilter())).isEqualTo(3)
        assertThat(count(ActivityFilter(kind = ActivityKind.EXPENSES))).isEqualTo(1)
        assertThat(count(ActivityFilter(kind = ActivityKind.INCOME))).isEqualTo(1)
        assertThat(count(ActivityFilter(kind = ActivityKind.TRANSFERS))).isEqualTo(1)
        assertThat(count(ActivityFilter(query = "swig"))).isEqualTo(1)
        assertThat(count(ActivityFilter(query = "100%_'\""))).isEqualTo(0)
        assertThat(count(ActivityFilter(minAmountMinor = 100_000))).isEqualTo(2)
        assertThat(count(ActivityFilter(categoryIds = setOf(CategoryIds.FOOD)))).isEqualTo(1)
        assertThat(count(ActivityFilter(sources = setOf(Pkg.PAYTM)))).isEqualTo(1)
    }

    @Test fun `category correction is learned and applied to the next payment`() = runTest {
        CategoryRepository(db).seedDefaults()
        val first = post(notif(Pkg.GPAY, "You paid ₹300 to Ramesh Kirana", at(9, 0))).transaction!!
        repo.changeCategory(first.id, CategoryIds.GROCERIES)
        val second = post(notif(Pkg.GPAY, "You paid ₹420 to Ramesh Kirana", at(18, 0))).transaction!!
        assertThat(second.categoryId).isEqualTo(CategoryIds.GROCERIES)
    }

    @Test fun `resolving a probable duplicate removes the held row`() = runTest {
        post(notif(Pkg.GPAY, "You paid ₹640 to Ramesh Stores", at(9, 0)))
        val held = post(notif(Pkg.HDFC, "Rs 640 has been debited from your account", at(9, 8)))
        assertThat(held.transaction!!.reviewStatus).isEqualTo(ReviewStatus.SUGGESTED)
        val event = db.duplicateEventDao().observePending().first().single()
        DuplicateRepository(db).confirmDuplicate(event.id)
        assertThat(db.transactionDao().all()).hasSize(1)
        assertThat(db.duplicateEventDao().get(event.id)!!.resolutionStatus).isEqualTo(DuplicateResolution.CONFIRMED_DUPLICATE)
    }

    @Test fun `encrypted backup round trips and rejects a wrong password`() = runTest {
        CategoryRepository(db).seedDefaults()
        post(notif(Pkg.GPAY, "You paid ₹250 to Swiggy", at(9, 0)))
        val backup = BackupManager(db)
        val bytes = backup.exportJson("hunter2".toCharArray())
        assertThat(BackupCrypto.isEncrypted(bytes)).isTrue()
        assertThat(String(bytes, Charsets.ISO_8859_1)).doesNotContain("Swiggy")
        val wrong = runCatching { backup.import(bytes, "nope".toCharArray()) }
        assertThat(wrong.exceptionOrNull()).isInstanceOf(BackupCrypto.WrongPasswordException::class.java)
        db.transactionDao().deleteAll()
        assertThat(backup.import(bytes, "hunter2".toCharArray()).transactions).isEqualTo(1)
        val restored = db.transactionDao().all().single()
        assertThat(restored.merchant).isEqualTo("Swiggy")
        assertThat(restored.originalNotificationText).isNull()
    }

    @Test fun `stored reminders and loan offers are moved out of totals once after a rules update`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = com.pocketzero.data.preferences.SettingsRepository(context)
        settings.setDetectorRulesVersion(1)
        val genuine = post(notif(Pkg.GPAY, "You paid ₹250 to Swiggy", at(9, 0))).transaction!!
        val base = db.transactionDao().get(genuine.id)!!
        val bill = base.copy(id = "bill", amountMinor = 53_800, originalNotificationText = "BZ-BSNLBL-S • Dear Customer, Your Bill-no-555780888 For Rs.538 due on23/11/2026.Ignore if already paid. BSNL.")
        val loan = base.copy(id = "loan", amountMinor = 203_900_000, transactionType = com.pocketzero.domain.models.TransactionType.INCOME,
            originalNotificationText = "HDFC BANK LOAN • Get Rs.20,39,000 credited instantly on your Credit Card XX1117. Avail now: hdfcbk.io/k/abc T&C apply")
        db.transactionDao().insert(bill)
        db.transactionDao().insert(loan)
        val maintenance = com.pocketzero.data.repositories.DataMaintenance(db, settings, CategoryRepository(db))
        assertThat(maintenance.recheckCaptures()).isEqualTo(2)
        assertThat(db.transactionDao().get("bill")!!.reviewStatus).isEqualTo(ReviewStatus.SUGGESTED)
        assertThat(db.transactionDao().get("loan")!!.reviewStatus).isEqualTo(ReviewStatus.SUGGESTED)
        assertThat(db.transactionDao().get(genuine.id)!!.reviewStatus).isEqualTo(ReviewStatus.CONFIRMED)
        // Runs only once per rules version.
        assertThat(maintenance.recheckCaptures()).isEqualTo(0)
    }

    @Test fun `retention clears raw text but keeps the transaction`() = runTest {
        post(notif(Pkg.GPAY, "You paid ₹250 to Swiggy", at(9, 0)))
        assertThat(db.transactionDao().all().single().originalNotificationText).isNotNull()
        db.transactionDao().clearRawTextBefore(Long.MAX_VALUE)
        assertThat(db.transactionDao().all().single().originalNotificationText).isNull()
    }

}
