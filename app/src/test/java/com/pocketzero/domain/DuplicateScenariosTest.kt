package com.pocketzero.domain

import com.google.common.truth.Truth.assertThat
import com.pocketzero.domain.insights.InsightsCalculator
import com.pocketzero.domain.insights.SpendingRules
import com.pocketzero.domain.models.DuplicateReason
import com.pocketzero.domain.models.DuplicateResolution
import com.pocketzero.domain.models.EngineSettings
import com.pocketzero.domain.models.ProcessingStatus
import com.pocketzero.domain.models.RawNotification
import com.pocketzero.domain.models.ReviewStatus
import com.pocketzero.domain.models.SelfIdentity
import com.pocketzero.domain.models.TransactionType
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class DuplicateScenariosTest {

    private val h = TestHarness()
    private val settings = EngineSettings()

    private suspend fun post(n: RawNotification, s: EngineSettings = settings) = run {
        h.now = n.postedAt + 500
        h.processor.process(n, s)
    }

    private fun counted() = h.store.transactions.values.filter { it.reviewStatus.countsInTotals }

    private fun monthSpent(): Long = InsightsCalculator(ZONE)
        .month(h.store.transactions.values.toList(), YearMonth.of(2026, 12), LocalDate.of(2026, 12, 31), SpendingRules())
        .spentMinor

    // 1. Same transaction received from three applications.
    @Test fun `same payment from UPI app, bank SMS and bank app is recorded once`() = runTest {
        val r1 = post(notif(Pkg.GPAY, "You paid ₹500 to Rahul Kumar", at(14, 30, 0), key = "gpay|1"))
        val r2 = post(notif(Pkg.SMS, "Sent Rs.500.00 From HDFC Bank A/C *1234 To RAHUL KUMAR On 10/12/26 Ref 412345678901 Not You? Call 18002586161", at(14, 30, 20), title = "AX-HDFCBK", key = "sms|1"))
        val r3 = post(notif(Pkg.HDFC, "Rs 500.00 debited from A/c XX1234 for UPI txn Ref 412345678901", at(14, 31, 5), key = "hdfc|1"))

        assertThat(r1.status).isEqualTo(ProcessingStatus.RECORDED)
        assertThat(r2.status).isEqualTo(ProcessingStatus.MERGED_DUPLICATE)
        assertThat(r3.status).isEqualTo(ProcessingStatus.MERGED_DUPLICATE)
        assertThat(r3.duplicateReason).isEqualTo(DuplicateReason.SAME_REFERENCE)
        assertThat(h.store.transactions).hasSize(1)
        val tx = h.store.transactions.values.single()
        // The bank SMS enriched the UPI app's entry with facts it did not have.
        assertThat(tx.reference).isEqualTo("412345678901")
        assertThat(tx.accountHint).isEqualTo("1234")
        assertThat(tx.merchant).isEqualTo("Rahul Kumar")
        assertThat(h.store.duplicates.count { it.resolution == DuplicateResolution.AUTO_MERGED }).isEqualTo(2)
        assertThat(monthSpent()).isEqualTo(50_000)
    }

    // 2. Same amount paid twice at the same merchant.
    @Test fun `two genuine payments of the same amount at the same merchant are both kept`() = runTest {
        post(notif(Pkg.GPAY, "You paid ₹100 to Chai Point", at(9, 0), key = "gpay|1"))
        post(notif(Pkg.GPAY, "You paid ₹100 to Chai Point", at(9, 10), key = "gpay|2"))
        assertThat(counted()).hasSize(2)
        assertThat(monthSpent()).isEqualTo(20_000)
    }

    @Test fun `two payments plus their two bank SMS give exactly two transactions`() = runTest {
        post(notif(Pkg.GPAY, "You paid ₹100 to Chai Point", at(9, 0), key = "gpay|1"))
        post(notif(Pkg.SMS, "Rs 100.00 debited from A/c XX1234 to VPA chaipoint@ybl on 10-12-26. UPI Ref 412300000001", at(9, 0, 30), title = "VM-HDFCBK"))
        post(notif(Pkg.GPAY, "You paid ₹100 to Chai Point", at(9, 4), key = "gpay|2"))
        post(notif(Pkg.SMS, "Rs 100.00 debited from A/c XX1234 to VPA chaipoint@ybl on 10-12-26. UPI Ref 412300000002", at(9, 4, 30), title = "VM-HDFCBK"))
        assertThat(counted()).hasSize(2)
        assertThat(counted().mapNotNull { it.reference }.toSet()).containsExactly("412300000001", "412300000002")
        assertThat(monthSpent()).isEqualTo(20_000)
    }

    // 3. Same transaction notification received twice.
    @Test fun `the same notification delivered twice is recorded once`() = runTest {
        val n = notif(Pkg.PHONEPE, "Paid ₹349 to Zomato", at(20, 15), key = "pp|7")
        post(n)
        val again = post(n.copy())
        assertThat(again.status).isEqualTo(ProcessingStatus.IGNORED_REPOST)
        // Posted again by the app under a new id a few seconds later.
        val dup = post(n.copy(key = "pp|8", postedAt = n.postedAt + 4_000))
        assertThat(dup.status).isEqualTo(ProcessingStatus.MERGED_DUPLICATE)
        assertThat(h.store.transactions).hasSize(1)
        assertThat(h.store.duplicates.single().matchReason).isEqualTo(DuplicateReason.SAME_NOTIFICATION)
    }

    @Test fun `edited notification for the same payment is not a second transaction`() = runTest {
        post(notif(Pkg.GPAY, "You paid ₹250 to Swiggy", at(13, 0), key = "gpay|42"))
        val edited = post(notif(Pkg.GPAY, "You paid ₹250 to Swiggy • UPI transaction ID 412399999999", at(13, 1), key = "gpay|42"))
        assertThat(edited.status).isEqualTo(ProcessingStatus.MERGED_DUPLICATE)
        assertThat(h.store.transactions.values.single().reference).isEqualTo("412399999999")
    }

    // 4. Same UTR appearing in a bank notification and a payment notification.
    @Test fun `same UTR in bank and payment notifications merges even when the bank is late`() = runTest {
        post(notif(Pkg.PHONEPE, "Paid ₹1,250 to Decathlon. UPI Ref No. 412355555555", at(11, 0)))
        // Bank notification arrives 3 hours later, far outside the proximity window.
        val r = post(notif(Pkg.SMS, "Your A/c XX1234 is debited with INR 1,250.00 on 10-12-26. Info: UPI/P2M/412355555555/DECATHLON SPORTS", at(14, 0), title = "JD-ICICIB"))
        assertThat(r.status).isEqualTo(ProcessingStatus.MERGED_DUPLICATE)
        assertThat(r.duplicateReason).isEqualTo(DuplicateReason.SAME_REFERENCE)
        assertThat(h.store.transactions).hasSize(1)
    }

    // 5. Refund received for an existing transaction.
    @Test fun `refund is linked to the original expense and offsets spending`() = runTest {
        post(notif(Pkg.SMS, "Rs.1,299.00 spent on your SBI Credit Card ending 4321 at AMAZON on 02/12/26.", at(18, 0, day = 2), title = "AD-SBICRD"))
        val refund = post(notif(Pkg.SMS, "Refund of Rs.1,299.00 from AMAZON has been credited to your SBI Credit Card ending 4321 on 08/12/26.", at(10, 0, day = 8), title = "AD-SBICRD"))
        assertThat(refund.transaction!!.type).isEqualTo(TransactionType.REFUND)
        val original = h.store.transactions.values.first { it.type == TransactionType.EXPENSE }
        assertThat(refund.transaction!!.linkedTransactionId).isEqualTo(original.id)
        assertThat(h.store.transactions).hasSize(2)
        assertThat(monthSpent()).isEqualTo(0)
    }

    @Test fun `refund that quotes the original reference is not mistaken for a duplicate`() = runTest {
        post(notif(Pkg.GPAY, "You paid ₹799 to Myntra. UPI transaction ID 412366666666", at(10, 0)))
        val refund = post(notif(Pkg.SMS, "Rs 799.00 refund credited to A/c XX1234 for UPI Ref 412366666666 (MYNTRA)", at(10, 30), title = "VM-HDFCBK"))
        assertThat(refund.status).isEqualTo(ProcessingStatus.RECORDED)
        assertThat(refund.transaction!!.type).isEqualTo(TransactionType.REFUND)
        assertThat(refund.transaction!!.linkedTransactionId).isNotNull()
        assertThat(h.store.transactions).hasSize(2)
    }

    // 6. Credit card payment after card purchases were recorded.
    @Test fun `credit card bill payment is not counted as spending again`() = runTest {
        post(notif(Pkg.SMS, "Rs.1,299.00 spent on your SBI Credit Card ending 4321 at AMAZON on 03/12/26.", at(18, 0, day = 3), title = "AD-SBICRD"))
        post(notif(Pkg.SMS, "Rs.701.00 spent on your SBI Credit Card ending 4321 at SWIGGY on 05/12/26.", at(20, 0, day = 5), title = "AD-SBICRD"))
        val bankLeg = post(notif(Pkg.SMS, "Rs 2,000.00 debited from A/c XX1234 on 10-12-26 towards SBI Credit Card payment. Ref 412377777777", at(12, 0), title = "VM-HDFCBK"))
        val cardLeg = post(notif(Pkg.SBI_CARD, "Payment of Rs. 2,000.00 received towards your SBI Credit Card ending 4321 on 10/12/26. Thank you.", at(12, 3)))
        assertThat(bankLeg.transaction!!.type).isEqualTo(TransactionType.CREDIT_CARD_PAYMENT)
        assertThat(cardLeg.status).isEqualTo(ProcessingStatus.MERGED_DUPLICATE)
        assertThat(monthSpent()).isEqualTo(200_000)
    }

    // 7. Self-transfer between accounts.
    @Test fun `self transfer naming two of the user's accounts is a transfer and counted once`() = runTest {
        val s = settings.copy(selfIdentity = SelfIdentity(accountSuffixes = setOf("1234", "5678")))
        post(notif(Pkg.SMS, "Rs 10,000.00 debited from A/c XX1234 and credited to A/c XX5678 on 10-12-26. Ref 412388888888", at(16, 0), title = "VM-HDFCBK"), s)
        assertThat(h.store.transactions.values.single().type).isEqualTo(TransactionType.TRANSFER)
        assertThat(monthSpent()).isEqualTo(0)
    }

    @Test fun `self transfer legs from two banks merge into one transfer when the user's name is known`() = runTest {
        val s = settings.copy(selfIdentity = SelfIdentity(names = setOf("Priya Nair")))
        post(notif(Pkg.GPAY, "You paid ₹10,000 to Priya Nair", at(16, 0)), s)
        post(notif(Pkg.SMS, "Sent Rs.10000.00 From HDFC Bank A/C *1234 To PRIYA NAIR On 10/12/26 Ref 412311111111", at(16, 0, 15), title = "AX-HDFCBK"), s)
        post(notif(Pkg.SMS, "Dear Customer, Acct XX5678 is credited with Rs 10000.00 on 10-Dec-26 from PRIYA NAIR. UPI:412311111111-ICICI Bank.", at(16, 0, 40), title = "AX-ICICIB"), s)
        assertThat(counted()).hasSize(1)
        assertThat(counted().single().type).isEqualTo(TransactionType.TRANSFER)
        assertThat(monthSpent()).isEqualTo(0)
    }

    @Test fun `unrecognised debit and credit between two accounts is flagged as a possible self transfer`() = runTest {
        post(notif(Pkg.SMS, "Rs 5,000.00 debited from A/c XX1234 on 10-12-26 to VPA priya.n@okaxis. Ref 412322222222", at(16, 0), title = "VM-HDFCBK"))
        val credit = post(notif(Pkg.SMS, "Rs 5,000.00 credited to A/c XX5678 on 10-12-26 from VPA priya.n@okaxis. Ref 412322222222", at(16, 1), title = "VM-AXISBK"))
        assertThat(credit.duplicateReason).isEqualTo(DuplicateReason.SELF_TRANSFER_SUSPECTED)
        assertThat(credit.transaction!!.reviewStatus).isEqualTo(ReviewStatus.NEEDS_REVIEW)
        assertThat(h.store.duplicates.single { it.matchReason == DuplicateReason.SELF_TRANSFER_SUSPECTED }.resolution).isEqualTo(DuplicateResolution.PENDING)
    }

    // Additional safety nets.
    @Test fun `equal amounts at different merchants from different apps are not merged`() = runTest {
        post(notif(Pkg.GPAY, "You paid ₹200 to Uber", at(9, 0)))
        post(notif(Pkg.PHONEPE, "Paid ₹200 to Blinkit", at(9, 1)))
        assertThat(counted()).hasSize(2)
    }

    @Test fun `equal amounts with conflicting references are not merged`() = runTest {
        post(notif(Pkg.SMS, "Rs 300.00 debited from A/c XX1234 to VPA a@ybl. UPI Ref 412300000011", at(9, 0), title = "VM-HDFCBK"))
        post(notif(Pkg.SMS, "Rs 300.00 debited from A/c XX9999 to VPA a@ybl. UPI Ref 412300000012", at(9, 1), title = "VM-SBIINB"))
        assertThat(counted()).hasSize(2)
    }

    @Test fun `ambiguous cross-source match without merchant is held for review, not merged`() = runTest {
        post(notif(Pkg.GPAY, "You paid ₹640 to Ramesh Stores", at(9, 0)))
        // A bank app message 8 minutes later with no merchant, no reference, no method.
        val r = post(notif(Pkg.HDFC, "Rs 640 has been debited from your account", at(9, 8)))
        assertThat(r.status).isEqualTo(ProcessingStatus.HELD_PROBABLE_DUPLICATE)
        assertThat(r.transaction!!.reviewStatus).isEqualTo(ReviewStatus.SUGGESTED)
        assertThat(counted()).hasSize(1)
        assertThat(monthSpent()).isEqualTo(64_000)
    }

    @Test fun `low confidence capture is suggested and excluded from totals`() = runTest {
        val r = post(notif(Pkg.HDFC, "Transaction alert: INR 1,000 on your account", at(9, 0)))
        assertThat(r.status).isAnyOf(ProcessingStatus.SUGGESTED_LOW_CONFIDENCE, ProcessingStatus.IGNORED_NOT_TRANSACTION)
        assertThat(monthSpent()).isEqualTo(0)
    }

    @Test fun `failed payment then successful retry records only the success`() = runTest {
        post(notif(Pkg.GPAY, "Payment of ₹450 to Starbucks failed", at(9, 0)))
        post(notif(Pkg.GPAY, "You paid ₹450 to Starbucks", at(9, 1)))
        assertThat(counted()).hasSize(1)
    }
}
