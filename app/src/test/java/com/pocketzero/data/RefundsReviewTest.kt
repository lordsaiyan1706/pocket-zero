package com.pocketzero.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.pocketzero.data.database.PocketZeroDatabase
import com.pocketzero.data.database.RoomLedgerStore
import com.pocketzero.data.repositories.CategoryRepository
import com.pocketzero.data.repositories.TransactionRepository
import com.pocketzero.domain.ZONE
import com.pocketzero.domain.at
import com.pocketzero.domain.categorization.Categorizer
import com.pocketzero.domain.engine.TransactionProcessor
import com.pocketzero.domain.ledger.RefundMatcher
import com.pocketzero.domain.models.EngineSettings
import com.pocketzero.domain.models.TransactionType
import com.pocketzero.domain.parsers.TransactionParserChain
import com.pocketzero.sms.SmsMessages
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The list of refunds not linked to a purchase: suggestions, linking, and keeping one unlinked. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class RefundsReviewTest {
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

    private suspend fun sms(text: String, time: Long, id: Long) =
        run { now = time + 500; processor.process(SmsMessages.toRaw("VM-HDFCBK", text, time, id), EngineSettings()) }.transaction!!

    @Test fun `unlinked refunds are listed with suggestions until linked or kept`() = runTest {
        CategoryRepository(db).seedDefaults()
        // Two purchases from Myntra make the automatic link ambiguous, so the refund arrives unlinked.
        val a = sms("Rs 1,000.00 debited from A/c XX1234 to VPA myntra@icici on 02-12-26. UPI Ref 412300000101", at(10, 0, day = 2), 1)
        sms("Rs 1,500.00 debited from A/c XX1234 to VPA myntra@icici on 04-12-26. UPI Ref 412300000102", at(10, 0, day = 4), 2)
        val refund = sms("Refund of Rs 400.00 from MYNTRA credited to your A/c XX1234 on 08-12-26. UPI Ref 412300000103", at(10, 0, day = 8), 3)
        assertThat(refund.type).isEqualTo(TransactionType.REFUND)
        assertThat(refund.linkedTransactionId).isNull()

        assertThat(repo.observeUnmatchedRefunds().first().map { it.id }).containsExactly(refund.id)
        val suggestions = repo.refundSuggestions(refund)
        assertThat(suggestions).hasSize(2)
        assertThat(suggestions.all { RefundMatcher.Reason.SAME_MERCHANT in it.reasons }).isTrue()

        repo.linkRefund(refund.id, a.id)
        assertThat(repo.observeUnmatchedRefunds().first()).isEmpty()
        assertThat(repo.get(refund.id)!!.linkedTransactionId).isEqualTo(a.id)
        assertThat(repo.observeHistory(refund.id).first().map { it.field }).contains("link")
    }

    @Test fun `a refund kept unlinked leaves the list and the decision is recorded`() = runTest {
        CategoryRepository(db).seedDefaults()
        val refund = sms("Refund of Rs 250.00 from NYKAA credited to your A/c XX1234 on 08-12-26. UPI Ref 412300000104", at(10, 0, day = 8), 1)
        assertThat(repo.observeUnmatchedRefunds().first()).hasSize(1)
        assertThat(repo.refundSuggestions(refund)).isEmpty()
        repo.keepRefundUnlinked(refund.id)
        assertThat(repo.observeUnmatchedRefunds().first()).isEmpty()
        assertThat(repo.observeHistory(refund.id).first().single().field).isEqualTo("refund_review")
        // Still counted: keeping it unlinked doesn't remove it.
        assertThat(repo.get(refund.id)!!.reviewStatus.countsInTotals).isTrue()
    }
}
