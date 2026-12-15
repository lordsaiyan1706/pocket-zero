package com.pocketzero.domain

import com.google.common.truth.Truth.assertThat
import com.pocketzero.domain.models.DuplicateReason
import com.pocketzero.domain.models.EngineSettings
import com.pocketzero.domain.models.PaymentMethod
import com.pocketzero.domain.models.ProcessingStatus
import com.pocketzero.domain.models.RawNotification
import com.pocketzero.domain.models.TransactionType
import com.pocketzero.domain.parsers.TransactionDetector
import com.pocketzero.sms.SmsMessages
import kotlinx.coroutines.runBlocking
import org.junit.Test

/** SMS read from the inbox (history scan or live) going through the same engine as notifications. */
class SmsPipelineTest {
    private val h = TestHarness()
    private val settings = EngineSettings()
    private fun post(n: RawNotification, dryRun: Boolean = false) = runBlocking { h.processor.process(n, settings, dryRun) }

    private val hdfc = "Sent Rs.450.00 From HDFC Bank A/C *1234 To STARBUCKS On 10/12/26 Ref 412345678901 Not You? Call 18002586161/SMS BLOCK UPI to 7308080808"

    @Test fun `the same SMS from the messaging app and from the inbox is one transaction`() {
        val viaNotification = post(notif(Pkg.SMS, hdfc, at(14, 30, 5), title = "AX-HDFCBK-S", key = "msg|1"))
        assertThat(viaNotification.status).isEqualTo(ProcessingStatus.RECORDED)
        val viaInbox = post(SmsMessages.toRaw("AX-HDFCBK-S", hdfc, at(14, 30, 2), id = 991))
        assertThat(viaInbox.status).isEqualTo(ProcessingStatus.MERGED_DUPLICATE)
        assertThat(viaInbox.duplicateReason).isEqualTo(DuplicateReason.SAME_NOTIFICATION)
        assertThat(h.store.transactions).hasSize(1)
    }

    @Test fun `live SMS first, messaging app notification second`() {
        post(SmsMessages.toRaw("AX-HDFCBK-S", hdfc, at(14, 30)))
        val later = post(notif(Pkg.SMS, hdfc, at(14, 30, 40), title = "AX-HDFCBK-S"))
        assertThat(later.status).isEqualTo(ProcessingStatus.MERGED_DUPLICATE)
        assertThat(h.store.transactions).hasSize(1)
    }

    @Test fun `a history scan recognises messages processed long ago, without writing in preview`() {
        val old = at(9, 0, day = 2)
        post(notif(Pkg.SMS, hdfc, old, title = "AX-HDFCBK"))
        h.now = at(9, 0, day = 2) + 200L * 24 * 60 * 60 * 1000 // months later
        val preview = post(SmsMessages.toRaw("AX-HDFCBK", hdfc, old + 3_000, id = 5), dryRun = true)
        assertThat(preview.status).isEqualTo(ProcessingStatus.MERGED_DUPLICATE)
        assertThat(preview.matchedExisting).isNotNull()
        assertThat(h.store.events).hasSize(1) // the preview wrote nothing
    }

    @Test fun `an inbox SMS for a payment captured from Google Pay merges with it`() {
        post(notif(Pkg.GPAY, "You paid ₹450 to Starbucks. UPI transaction ID: 412345678901", at(14, 29, 50), key = "gpay|1"))
        val sms = post(SmsMessages.toRaw("AX-HDFCBK", hdfc, at(14, 30, 10), id = 7))
        assertThat(sms.status).isEqualTo(ProcessingStatus.MERGED_DUPLICATE)
        assertThat(h.store.transactions).hasSize(1)
        val tx = h.store.transactions.values.single()
        assertThat(tx.accountHint).isEqualTo("1234") // filled in from the SMS
    }

    @Test fun `two separate payments of the same amount stay separate`() {
        post(SmsMessages.toRaw("VM-HDFCBK", "Rs 100.00 debited from A/c XX1234 to VPA chaipoint@ybl on 10-12-26. UPI Ref 412300000001", at(9, 0), id = 1))
        post(SmsMessages.toRaw("VM-HDFCBK", "Rs 100.00 debited from A/c XX1234 to VPA chaipoint@ybl on 10-12-26. UPI Ref 412300000002", at(9, 3), id = 2))
        assertThat(h.store.transactions).hasSize(2)
    }

    @Test fun `debits, credits, refunds, card spends and ATM withdrawals are understood`() {
        val upi = post(SmsMessages.toRaw("JD-ICICIB", "ICICI Bank Acct XX123 debited for Rs 450.00 on 10-Dec-26; SWIGGY credited. UPI:412345678903. Call 18002662 for dispute.", at(13, 0), 1)).transaction!!
        assertThat(upi.type).isEqualTo(TransactionType.EXPENSE)
        assertThat(upi.amountMinor).isEqualTo(450_00)
        assertThat(upi.paymentMethod).isEqualTo(PaymentMethod.UPI)
        assertThat(upi.reference).isEqualTo("412345678903")
        assertThat(upi.sourceSender).isEqualTo("ICICIB")

        val card = post(SmsMessages.toRaw("AD-SBICRD", "Rs.1,299.00 spent on your SBI Credit Card ending 4321 at AMAZON on 10/12/26.", at(15, 0), 2)).transaction!!
        assertThat(card.paymentMethod).isEqualTo(PaymentMethod.CREDIT_CARD)
        assertThat(card.merchant).isEqualTo("Amazon")

        val refund = post(SmsMessages.toRaw("AD-SBICRD", "Refund of Rs.1,299.00 from AMAZON has been credited to your SBI Credit Card ending 4321 on 12/12/26.", at(10, 0, day = 12), 3)).transaction!!
        assertThat(refund.type).isEqualTo(TransactionType.REFUND)
        assertThat(refund.linkedTransactionId).isEqualTo(card.id)

        val salary = post(SmsMessages.toRaw("VM-KOTAKB", "Rs.85,000.00 is credited in your Kotak Bank A/c XX5678 on 01-12-26 by NEFT from ACME TECHNOLOGIES. Ref KKBKN12345678", at(10, 0, day = 1), 4)).transaction!!
        assertThat(salary.type).isEqualTo(TransactionType.INCOME)

        val atm = post(SmsMessages.toRaw("VM-SBIINB", "Rs.2000 withdrawn at ATM S1ANMU23 from A/c XX9012 on 10Dec26. Avl Bal Rs.12000", at(19, 0), 5)).transaction!!
        assertThat(atm.type).isEqualTo(TransactionType.CASH_WITHDRAWAL)
    }

    @Test fun `OTPs, offers, balance alerts, reminders and failed payments are ignored`() {
        val ignored = listOf(
            "123456 is your OTP for a transaction of Rs.4,999 at AMAZON. Do not share it with anyone.",
            "Get a pre-approved personal loan of Rs.5,00,000 credited in 10 mins! Apply now: http://x.co T&C",
            "Available balance in A/c XX1234 is Rs.12,345.67 as on 10-Dec-26.",
            "Your BSNL bill of Rs.499 is due on 15-12-26. Pay now to avoid late fee. Ignore if already paid.",
            "Your UPI payment of Rs.300 to ZOMATO failed. Amount if debited will be refunded.",
        )
        ignored.forEach { body -> assertThat(TransactionDetector.detect(body)).isNotEqualTo(TransactionDetector.Outcome.TRANSACTION) }
        ignored.forEachIndexed { i, body -> post(SmsMessages.toRaw("VM-HDFCBK", body, at(12, i), i.toLong())) }
        assertThat(h.store.transactions).isEmpty()
    }

    @Test fun `only business senders are read`() {
        assertThat(SmsMessages.isBusinessSender("AX-HDFCBK-S")).isTrue()
        assertThat(SmsMessages.isBusinessSender("VM-ICICIT")).isTrue()
        assertThat(SmsMessages.isBusinessSender("JD-SBIUPI-T")).isTrue()
        assertThat(SmsMessages.isBusinessSender("+919812345678")).isFalse()
        assertThat(SmsMessages.isBusinessSender("9812345678")).isFalse()
        assertThat(SmsMessages.isBusinessSender("someone@example.com")).isFalse()
    }
}
