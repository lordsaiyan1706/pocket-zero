package com.pocketzero.domain

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.pocketzero.domain.classification.TransactionClassifier
import com.pocketzero.domain.models.Direction
import com.pocketzero.domain.models.PaymentMethod
import com.pocketzero.domain.models.SelfIdentity
import com.pocketzero.domain.models.TransactionType
import com.pocketzero.domain.parsers.SourceRegistry
import com.pocketzero.domain.parsers.TransactionDetector
import com.pocketzero.domain.parsers.TransactionParserChain
import org.junit.Test

/** Parses realistic notification samples end-to-end (detect -> parse -> classify) and checks every field. */
class ParsingPipelineTest {

    private val chain = TransactionParserChain.default(ZONE)
    private val classifier = TransactionClassifier()

    data class Expect(
        val amountMinor: Long,
        val type: TransactionType,
        val merchant: String? = null,
        val reference: String? = null,
        val account: String? = null,
        val method: PaymentMethod? = null,
        val currency: String = "INR",
    )

    private fun check(pkg: String, text: String, expect: Expect, title: String? = null, identity: SelfIdentity = SelfIdentity()) {
        val n = notif(pkg, text, title = title)
        val combined = n.combinedText()
        assertThat(TransactionDetector.detect(combined)).isEqualTo(TransactionDetector.Outcome.TRANSACTION)
        val parsed = chain.parse(n, SourceRegistry.identify(pkg), combined)
        assertThat(parsed).isNotNull()
        parsed!!
        assertThat(parsed.amountMinor).isEqualTo(expect.amountMinor)
        assertThat(parsed.currency).isEqualTo(expect.currency)
        assertThat(classifier.classify(parsed, combined, identity)).isEqualTo(expect.type)
        if (expect.merchant != null) assertThat(parsed.merchant?.lowercase()).isEqualTo(expect.merchant.lowercase())
        if (expect.reference != null) assertThat(parsed.reference).isEqualTo(expect.reference)
        if (expect.account != null) assertThat(parsed.accountHint).isEqualTo(expect.account)
        if (expect.method != null) assertThat(parsed.paymentMethod).isEqualTo(expect.method)
    }

    // ---- Spec examples ----

    @Test fun `spec example - payment successful to Starbucks via UPI`() =
        check(Pkg.GPAY, "Payment of Rs. 450.00 successful to Starbucks via UPI.", Expect(45_000, TransactionType.EXPENSE, "Starbucks", method = PaymentMethod.UPI))

    @Test fun `spec example - account credited with INR 12,000`() =
        check(Pkg.HDFC, "Your account has been credited with INR 12,000.", Expect(1_200_000, TransactionType.INCOME))

    // ---- UPI apps ----

    @Test fun `gpay paid to`() =
        check(Pkg.GPAY, "You paid ₹250 to Swiggy", Expect(25_000, TransactionType.EXPENSE, "Swiggy", method = PaymentMethod.UPI))

    @Test fun `gpay paid you`() =
        check(Pkg.GPAY, "Rahul Sharma paid you ₹1,500", Expect(150_000, TransactionType.INCOME, "Rahul Sharma", method = PaymentMethod.UPI))

    @Test fun `phonepe received from`() =
        check(Pkg.PHONEPE, "Received ₹2,000 from Anita Desai", Expect(200_000, TransactionType.INCOME, "Anita Desai"), title = "Money received")

    @Test fun `phonepe paid to with title`() =
        check(Pkg.PHONEPE, "Paid ₹120 to Blinkit", Expect(12_000, TransactionType.EXPENSE, "Blinkit"), title = "Payment successful")

    @Test fun `paytm wallet payment`() =
        check(Pkg.PAYTM, "Paid Rs.75 from Paytm Wallet to Chai Point", Expect(7_500, TransactionType.EXPENSE, "Chai Point", method = PaymentMethod.WALLET))

    @Test fun `paytm wallet top-up is a transfer`() =
        check(Pkg.PAYTM, "Rs.1,000 added to your Paytm Wallet successfully", Expect(100_000, TransactionType.TRANSFER))

    // ---- Bank SMS (via messaging app notifications) ----

    @Test fun `hdfc upi debit sms`() = check(
        Pkg.SMS,
        "Sent Rs.450.00 From HDFC Bank A/C *1234 To STARBUCKS On 10/12/26 Ref 412345678901 Not You? Call 18002586161/SMS BLOCK UPI to 7308080808",
        Expect(45_000, TransactionType.EXPENSE, "Starbucks", "412345678901", "1234", PaymentMethod.UPI),
        title = "AX-HDFCBK",
    )

    @Test fun `hdfc upi credit sms`() = check(
        Pkg.SMS,
        "Credit Alert! Rs.500.00 credited to HDFC Bank A/c XX1234 on 10-12-26 from VPA rahul@okicici (UPI 412345678902)",
        Expect(50_000, TransactionType.INCOME, "rahul@okicici", "412345678902", "1234", PaymentMethod.UPI),
    )

    @Test fun `icici debit with merchant credited`() = check(
        Pkg.SMS,
        "ICICI Bank Acct XX123 debited for Rs 450.00 on 10-Dec-26; STARBUCKS credited. UPI:412345678903. Call 18002662 for dispute. SMS BLOCK 123 to 9215676766.",
        Expect(45_000, TransactionType.EXPENSE, "Starbucks", "412345678903", "123", PaymentMethod.UPI),
    )

    @Test fun `axis upi p2m info line`() = check(
        Pkg.SMS,
        "INR 299.00 debited A/c no. XX5678 10-12-26, 14:22:10 UPI/P2M/412345678904/NETFLIX Not you? SMS BLOCKUPI Cust ID to 919951860002 Axis Bank",
        Expect(29_900, TransactionType.EXPENSE, "Netflix", "412345678904", "5678", PaymentMethod.UPI),
    )

    @Test fun `sbi upi debit trf to`() = check(
        Pkg.SMS,
        "Dear UPI user A/C X9012 debited by 1200.0 on date 10Dec26 trf to ZOMATO Refno 412345678905. If not u? call 1800111109. -SBI",
        Expect(120_000, TransactionType.EXPENSE, "Zomato", "412345678905", "9012"),
    )

    @Test fun `balance is never taken as the amount`() = check(
        Pkg.SMS,
        "Rs 2,340.50 debited from a/c XX1234 on 10-12-26 to VPA uber@axisbank. Avl Bal Rs 45,000.00",
        Expect(234_050, TransactionType.EXPENSE, reference = null, account = "1234"),
    )

    // ---- Cards ----

    @Test fun `credit card spend`() = check(
        Pkg.SMS,
        "Rs.1,299.00 spent on your SBI Credit Card ending 4321 at AMAZON on 10/12/26. Trxn. not done by you? Report at sbicard.com. Avl limit: Rs 85,000",
        Expect(129_900, TransactionType.EXPENSE, "Amazon", account = "4321", method = PaymentMethod.CREDIT_CARD),
    )

    @Test fun `debit card pos purchase`() = check(
        Pkg.SMS,
        "Your Debit Card XX8765 has been used for a purchase of INR 3,450.00 at DMART on 10-12-2026 14:05.",
        Expect(345_000, TransactionType.EXPENSE, "Dmart", account = "8765", method = PaymentMethod.DEBIT_CARD),
    )

    @Test fun `credit card bill payment received`() = check(
        Pkg.SBI_CARD,
        "Payment of Rs. 25,000.00 received towards your SBI Credit Card ending 4321 on 10/12/26. Thank you.",
        Expect(2_500_000, TransactionType.CREDIT_CARD_PAYMENT, account = "4321"),
    )

    @Test fun `cred card bill payment`() = check(
        Pkg.CRED,
        "Payment of ₹25,000 for your HDFC Bank credit card was successful",
        Expect(2_500_000, TransactionType.CREDIT_CARD_PAYMENT),
    )

    @Test fun `international card spend in USD`() = check(
        Pkg.SMS,
        "USD 12.99 spent on your HDFC Bank Credit Card XX4321 at SPOTIFY on 10-12-26.",
        Expect(1_299, TransactionType.EXPENSE, "Spotify", account = "4321", currency = "USD"),
    )

    // ---- Money back, cash, transfers ----

    @Test fun `refund`() = check(
        Pkg.AMAZON,
        "Refund of ₹1,299 for your order has been credited to your account.",
        Expect(129_900, TransactionType.REFUND),
    )

    @Test fun `reversal of failed transaction`() = check(
        Pkg.SMS,
        "Rs 450.00 has been reversed to your A/c XX1234 for failed UPI txn Ref 412345678906.",
        Expect(45_000, TransactionType.REVERSAL, reference = "412345678906", account = "1234"),
    )

    @Test fun `atm cash withdrawal`() = check(
        Pkg.SMS,
        "Rs.5,000.00 withdrawn at ATM S1AW0123 from A/c XX1234 on 10-12-26. Avl Bal Rs 12,000",
        Expect(500_000, TransactionType.CASH_WITHDRAWAL, account = "1234"),
    )

    @Test fun `self transfer by own name`() = check(
        Pkg.GPAY,
        "You paid ₹10,000 to Priya Nair",
        Expect(1_000_000, TransactionType.TRANSFER),
        identity = SelfIdentity(names = setOf("Priya Nair")),
    )

    @Test fun `neft salary credit`() = check(
        Pkg.SMS,
        "INR 85,000.00 credited to A/c XX1234 on 01-12-26 by NEFT from ACME TECHNOLOGIES PVT LTD. Avl Bal INR 1,20,000.00",
        Expect(8_500_000, TransactionType.INCOME, account = "1234", method = PaymentMethod.BANK_TRANSFER),
    )

    @Test fun `indian digit grouping`() = check(
        Pkg.SMS,
        "Rs.1,20,000.50 debited from A/c XX1234 to VPA landlord@okhdfcbank on 10-12-26",
        Expect(12_000_050, TransactionType.EXPENSE),
    )

    // ---- Things that must NOT become transactions ----

    @Test fun `non transactions are ignored`() {
        val cases = mapOf(
            "OTP for txn of Rs 500 at AMAZON is 123456. Do not share it with anyone." to TransactionDetector.Outcome.NOT_TRANSACTION,
            "Rahul has requested ₹500 from you on Google Pay" to TransactionDetector.Outcome.REQUEST,
            "Payment of ₹450 to Starbucks failed. Any amount debited will be refunded." to TransactionDetector.Outcome.FAILED,
            "Your payment of ₹450 is pending. We'll update you shortly." to TransactionDetector.Outcome.PENDING,
            "Get flat ₹100 cashback on your next recharge! Offer valid till Sunday." to TransactionDetector.Outcome.NOT_TRANSACTION,
            "Your credit card statement is generated. Total due Rs 12,345. Minimum due Rs 600. Due date 20-12-26." to TransactionDetector.Outcome.NOT_TRANSACTION,
            "Rs 499 will be debited on 15-12-26 for your Netflix mandate" to TransactionDetector.Outcome.PENDING,
            "You have a new message from Mom" to TransactionDetector.Outcome.NOT_TRANSACTION,
            "Your available balance is Rs 10,000" to TransactionDetector.Outcome.NOT_TRANSACTION,
        )
        cases.forEach { (text, expected) ->
            assertWithMessage(text).that(TransactionDetector.detect(text)).isEqualTo(expected)
        }
    }

    @Test fun `direction of credit card word is not credit`() {
        val n = notif(Pkg.SMS, "Rs 899 spent on Credit Card XX1111 at MYNTRA on 10-12-26")
        val parsed = chain.parse(n, SourceRegistry.identify(Pkg.SMS), n.combinedText())!!
        assertThat(parsed.direction).isEqualTo(Direction.DEBIT)
    }
}
