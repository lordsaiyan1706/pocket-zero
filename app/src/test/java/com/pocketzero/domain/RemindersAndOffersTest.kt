package com.pocketzero.domain

import com.google.common.truth.Truth.assertWithMessage
import com.pocketzero.domain.parsers.TransactionDetector
import com.pocketzero.domain.parsers.TransactionDetector.Outcome
import org.junit.Test

/** Bill reminders and loan/marketing offers must never become transactions; the look-alikes that are real must. */
class RemindersAndOffersTest {

    private fun expect(outcome: Outcome, vararg texts: String) = texts.forEach {
        assertWithMessage(it).that(TransactionDetector.detect(it)).isEqualTo(outcome)
    }

    @Test fun `bill reminders are not expenses`() = expect(
        Outcome.NOT_TRANSACTION,
        // Real BSNL SMS (as received, including the missing space after "on").
        "BZ-BSNLBL-S • Dear Customer, Your Bill-no-555780888 For Rs.538 due on23/11/2026.Ignore if already paid. BSNL.",
        "Dear Customer, Your Bill-no-557261183 For Rs.791 due on26/12/2026.Ignore if already paid. BSNL.",
        "Your Airtel bill of Rs 499 is due on 15-12-2026. Pay now to avoid late fee. Ignore if paid.",
        "Reminder: Electricity bill amount Rs.1,240 for CA 1234567. Please pay by 20/12/2026. Ignore if already paid.",
        "Your Jio Fiber bill of Rs.999 has been generated. Due date 18-12-2026.",
    )

    @Test fun `loan and credit offers are not income`() = expect(
        Outcome.NOT_TRANSACTION,
        "HDFC BANK LOAN • Dear Customer, Rs.20,39,000 Pre-Approved Personal Loan can be credited to your a/c in 10 seconds! Apply: hdfcbk.io/a/xyz T&C",
        "HDFC BANK LOAN • Get Rs.20,39,000 credited instantly on your Credit Card XX1117. Avail now: hdfcbk.io/k/abc T&C apply",
        "HDFC BANK LOAN • Your Insta Loan of Rs 20,39,000 is ready to be credited to your account. Click hdfcbk.io/x to avail",
        "Congratulations! You are eligible for a loan of up to Rs.5,00,000 credited to your account in minutes.",
        "Jumbo Loan on your HDFC Bank Credit Card XX1117: get Rs.2,03,900 credited to your account. Offer valid till 31-12-2026",
    )

    @Test fun `real payments that look similar are still recorded`() = expect(
        Outcome.TRANSACTION,
        "Thank you for payment of Rs.538 towards BSNL Bill-no-555780888. Txn Ref 412355512345.",
        "Rs.5,000.00 debited from A/c XX1234 for EMI of Loan A/c XX9876 on 05-12-26.",
        "Loan amount Rs.2,00,000 has been credited to your A/c XX1234 on 10-12-26. Ref No 412377788899.",
        "Rs.1,299.00 spent on your SBI Credit Card ending 4321 at AMAZON on 10/12/26. Not you? Report at https://sbicard.com/dispute",
        "Rs 349 paid to Airtel for your bill. UPI Ref 412366655544",
    )
}
