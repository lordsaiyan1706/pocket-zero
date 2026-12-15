package com.pocketzero.domain

import com.google.common.truth.Truth.assertThat
import com.pocketzero.domain.ledger.PendingMatcher
import com.pocketzero.domain.ledger.PendingState
import com.pocketzero.domain.models.EngineSettings
import com.pocketzero.domain.models.ProcessingStatus
import com.pocketzero.sms.SmsMessages
import kotlinx.coroutines.runBlocking
import org.junit.Test

/** Pending and scheduled payments: kept aside, settled by the message that confirms or cancels them, never counted on their own. */
class PendingLifecycleTest {
    private val h = TestHarness()
    private var id = 0L
    private fun sms(text: String, time: Long, sender: String = "VM-HDFCBK") = runBlocking {
        h.now = time + 1_000
        h.processor.process(SmsMessages.toRaw(sender, text, time, ++id), EngineSettings())
    }
    private fun app(pkg: String, text: String, time: Long) = runBlocking {
        h.now = time + 1_000
        h.processor.process(notif(pkg, text, time), EngineSettings())
    }
    private val pending get() = h.store.pending.values.toList()
    private val ledger get() = h.store.transactions.values.toList()

    @Test fun `a pending payment is kept aside and settled by its confirmation`() {
        val r = sms("Your UPI payment of Rs 400.00 to bigbasket@ybl is pending. UPI Ref 412300000028.", at(14, 30))
        assertThat(r.status).isEqualTo(ProcessingStatus.IGNORED_PENDING)
        assertThat(ledger).isEmpty()
        val p = pending.single()
        assertThat(p.state).isEqualTo(PendingState.OPEN)
        assertThat(p.amountMinor).isEqualTo(400_00)
        assertThat(p.reference).isEqualTo("412300000028")

        val done = sms("Rs 400.00 debited from A/c XX1234 to VPA bigbasket@ybl on 10-12-26. UPI Ref 412300000028", at(16, 5))
        assertThat(ledger).hasSize(1)
        assertThat(pending.single().state).isEqualTo(PendingState.COMPLETED)
        assertThat(pending.single().transactionId).isEqualTo(done.transaction!!.id)
    }

    @Test fun `a confirmation without a reference is matched by payee`() {
        sms("Your UPI payment of Rs 650.00 to swiggy@icici is being processed.", at(9, 0))
        sms("Rs 650.00 debited from A/c XX1234 to VPA swiggy@icici on 11-12-26. UPI Ref 412300000041", at(9, 30, day = 11))
        assertThat(pending.single().state).isEqualTo(PendingState.COMPLETED)
    }

    @Test fun `a failure closes it and nothing is counted`() {
        sms("Your UPI payment of Rs 800.00 to zomato@hdfcbank is pending. UPI Ref 412300000020.", at(14, 30))
        sms("Your UPI payment of Rs 800.00 to zomato@hdfcbank has failed. UPI Ref 412300000020.", at(14, 50))
        assertThat(ledger).isEmpty()
        assertThat(pending.single().state).isEqualTo(PendingState.FAILED)
    }

    @Test fun `with no confirmation it stays open, uncounted, and is flagged after three days`() {
        sms("Your UPI payment of Rs 1,250.00 to urbanclap@icici is pending. UPI Ref 412300000050.", at(10, 0, day = 2))
        assertThat(ledger).isEmpty()
        val p = pending.single()
        assertThat(PendingMatcher.isStale(p, at(9, 0, day = 4))).isFalse()
        assertThat(PendingMatcher.isStale(p, at(11, 0, day = 5))).isTrue()
    }

    @Test fun `the same pending payment reported by the bank and the app is kept once`() {
        sms("Your UPI payment of Rs 400.00 to bigbasket@ybl is pending. UPI Ref 412300000028.", at(14, 30))
        app(Pkg.GPAY, "Payment of ₹400 to bigbasket@ybl is pending. UPI Ref 412300000028", at(14, 31))
        assertThat(pending).hasSize(1)
    }

    @Test fun `a confirmation that arrived first settles the pending message straight away`() {
        val done = sms("Rs 400.00 debited from A/c XX1234 to VPA bigbasket@ybl on 10-12-26. UPI Ref 412300000028", at(14, 30))
        sms("Your UPI payment of Rs 400.00 to bigbasket@ybl is pending. UPI Ref 412300000028.", at(14, 32))
        assertThat(ledger).hasSize(1)
        assertThat(pending.single().state).isEqualTo(PendingState.COMPLETED)
        assertThat(pending.single().transactionId).isEqualTo(done.transaction!!.id)
    }

    @Test fun `a different payment of the same amount doesn't settle it`() {
        sms("Your UPI payment of Rs 400.00 to bigbasket@ybl is pending.", at(14, 30))
        sms("Rs 400.00 debited from A/c XX9999 to VPA zepto@ybl on 10-12-26. UPI Ref 412300000077", at(15, 0))
        assertThat(pending.single().state).isEqualTo(PendingState.OPEN)
    }

    @Test fun `a scheduled payment waits until its date`() {
        sms("Rs 499.00 will be debited from your A/c XX1234 on 20-12-26 towards NETFLIX autopay.", at(10, 0))
        val p = pending.single()
        assertThat(p.scheduledFor).isNotNull()
        assertThat(PendingMatcher.isStale(p, at(10, 0, day = 18))).isFalse()
        sms("Rs 499.00 debited from A/c XX1234 for NETFLIX on 20-12-26.", at(8, 0, day = 20))
        assertThat(pending.single().state).isEqualTo(PendingState.COMPLETED)
    }
}
