package com.pocketzero.domain

import com.google.common.truth.Truth.assertThat
import com.pocketzero.domain.accounts.AccountActivities
import com.pocketzero.domain.accounts.AccountKind
import com.pocketzero.domain.accounts.BalanceExtractor
import com.pocketzero.domain.accounts.BalanceKind
import com.pocketzero.domain.accounts.ReportedBalance
import com.pocketzero.domain.models.Direction
import com.pocketzero.domain.models.EngineSettings
import com.pocketzero.domain.models.RawNotification
import com.pocketzero.domain.models.TransactionType
import com.pocketzero.sms.SmsMessages
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.time.LocalDate

/** Accounts discovered from messages: matching, reported balances, card bills, and money per account. */
class AccountsTest {
    private val h = TestHarness()
    private var n = 0L
    private fun post(r: RawNotification) = runBlocking { h.processor.process(r, EngineSettings()) }
    private fun sms(sender: String, text: String, time: Long = at(14, 30)) = post(SmsMessages.toRaw(sender, text, time, ++n))
    private val accounts get() = h.store.accounts.values.toList()

    @Test fun `a bank message creates the account, links the entry and keeps the balance it reported`() {
        val t = sms("VM-HDFCBK", "Rs 450.00 debited from A/c XX1234 to VPA swiggy@icici on 10-12-26. UPI Ref 412300000071. Avl Bal Rs 20,550.00")
            .transaction!!
        val a = accounts.single()
        assertThat(a.kind).isEqualTo(AccountKind.BANK)
        assertThat(a.institution).isEqualTo("HDFC Bank")
        assertThat(a.suffix).isEqualTo("1234")
        assertThat(a.displayName).isEqualTo("HDFC Bank ••1234")
        assertThat(a.reportedBalanceMinor).isEqualTo(20_550_00)
        assertThat(a.reportedBalanceKind).isEqualTo(BalanceKind.AVAILABLE_BALANCE)
        assertThat(t.accountId).isEqualTo(a.id)
        assertThat(t.direction).isEqualTo(Direction.DEBIT)
        // The balance is never mistaken for the amount.
        assertThat(t.amountMinor).isEqualTo(450_00)
    }

    @Test fun `later messages reuse the account, and only a newer balance replaces the one kept`() {
        sms("VM-HDFCBK", "Rs 100.00 debited from A/c XX1234 to VPA chai@ybl on 10-12-26. UPI Ref 412300000072. Avl Bal Rs 9,900.00", at(10, 0))
        sms("VM-HDFCBK", "Rs 200.00 debited from A/c XX1234 to VPA chai@ybl on 11-12-26. UPI Ref 412300000073. Avl Bal Rs 9,700.00", at(10, 0, day = 11))
        // An older message read later (history scan) doesn't overwrite the newer balance.
        sms("VM-HDFCBK", "Rs 50.00 debited from A/c XX1234 to VPA chai@ybl on 05-12-26. UPI Ref 412300000074. Avl Bal Rs 12,000.00", at(10, 0, day = 5))
        val a = accounts.single()
        assertThat(a.reportedBalanceMinor).isEqualTo(9_700_00)
        assertThat(a.balanceReportedAt).isEqualTo(at(10, 0, day = 11))
        assertThat(h.store.transactions.values.map { it.accountId }.toSet()).containsExactly(a.id)
    }

    @Test fun `the same last digits at two banks are two accounts`() {
        sms("VM-HDFCBK", "Rs 100.00 debited from A/c XX1234 to VPA chai@ybl on 10-12-26. UPI Ref 412300000075")
        sms("VM-ICICIB", "ICICI Bank Acct XX1234 debited for Rs 300.00 on 10-Dec-26; SWIGGY credited. UPI:412300000076.", at(15, 0))
        assertThat(accounts.map { it.institution }).containsExactly("HDFC Bank", "ICICI Bank")
    }

    @Test fun `card spends go to the card, with its available limit, and a bank-side bill payment is linked to the card`() {
        val spend = sms("AD-SBICRD", "Rs.2,000.00 spent on your SBI Credit Card ending 4321 at AMAZON on 10/12/26. Avl Lmt: Rs 48,000.00").transaction!!
        val card = accounts.single()
        assertThat(card.kind).isEqualTo(AccountKind.CARD)
        assertThat(card.institution).isEqualTo("SBI Card")
        assertThat(card.reportedBalanceKind).isEqualTo(BalanceKind.AVAILABLE_LIMIT)
        assertThat(card.reportedBalanceMinor).isEqualTo(48_000_00)
        assertThat(spend.accountId).isEqualTo(card.id)

        val bill = sms("VM-HDFCBK", "Rs 2,000.00 debited from A/c XX1234 towards your SBI Credit Card XX4321 on 11-12-26. Ref 412300000077", at(10, 0, day = 11))
            .transaction!!
        assertThat(bill.type).isEqualTo(TransactionType.CREDIT_CARD_PAYMENT)
        val bank = accounts.single { it.kind == AccountKind.BANK }
        assertThat(bill.accountId).isEqualTo(bank.id)
        assertThat(bill.counterAccountId).isEqualTo(card.id) // the existing card, not a new one
        assertThat(accounts).hasSize(2)

        val month = AccountActivities.of(h.store.accounts[card.id]!!, h.store.transactions.values.toList(), LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31), ZONE)
        assertThat(month.moneyOutMinor).isEqualTo(2_000_00)
        assertThat(month.cardPaymentsMinor).isEqualTo(2_000_00)
        val bankMonth = AccountActivities.of(bank, h.store.transactions.values.toList(), LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31), ZONE)
        assertThat(bankMonth.moneyOutMinor).isEqualTo(2_000_00)
        assertThat(bankMonth.moneyInMinor).isEqualTo(0)
    }

    @Test fun `a payment app reports no account, and the bank SMS for the same payment adds it`() {
        val gpay = post(notif(Pkg.GPAY, "You paid ₹450 to Starbucks. UPI transaction ID: 412345678901", at(14, 29, 50), key = "gpay|1")).transaction!!
        assertThat(gpay.accountId).isNull()
        assertThat(accounts).isEmpty()
        sms("AX-HDFCBK", "Sent Rs.450.00 From HDFC Bank A/C *1234 To STARBUCKS On 10/12/26 Ref 412345678901 Not You? Call 18002586161", at(14, 30, 10))
        val merged = h.store.transactions.values.single()
        assertThat(merged.accountId).isEqualTo(accounts.single().id)
    }

    @Test fun `accounts established as the user's own recognise a transfer between them`() {
        repeat(3) { i ->
            sms("VM-HDFCBK", "Rs 10${i}.00 debited from A/c XX1234 to VPA chai@ybl on 0${i + 1}-12-26. UPI Ref 41230000081$i", at(9, 0, day = i + 1))
            sms("VM-KOTAKB", "Rs 20${i}.00 debited from A/c XX5678 to VPA dosa@ybl on 0${i + 1}-12-26. UPI Ref 41230000082$i", at(10, 0, day = i + 1))
        }
        val t = sms("VM-HDFCBK", "Rs 5,000.00 debited from A/c XX1234 to A/c XX5678 on 10-12-26. IMPS Ref 412300000830").transaction!!
        assertThat(t.type).isEqualTo(TransactionType.TRANSFER)
        assertThat(t.counterAccountId).isEqualTo(accounts.single { it.suffix == "5678" }.id)
    }

    @Test fun `a number seen once isn't assumed to be the user's`() {
        sms("VM-KOTAKB", "Rs 200.00 debited from A/c XX5678 to VPA dosa@ybl on 01-12-26. UPI Ref 412300000840", at(10, 0, day = 1))
        val t = sms("VM-HDFCBK", "Rs 5,000.00 debited from A/c XX1234 to A/c XX5678 on 10-12-26. IMPS Ref 412300000841").transaction!!
        assertThat(t.type).isEqualTo(TransactionType.EXPENSE)
    }

    @Test fun `balances are read only from wording that says what they are`() {
        fun b(text: String) = BalanceExtractor.extract(text)
        assertThat(b("Avl Bal: INR 1,23,456.78")).containsExactly(ReportedBalance(123_456_78, BalanceKind.AVAILABLE_BALANCE))
        assertThat(b("Available balance is Rs. 5000")).containsExactly(ReportedBalance(5_000_00, BalanceKind.AVAILABLE_BALANCE))
        assertThat(b("Avl Bal Rs -250.00")).containsExactly(ReportedBalance(-250_00, BalanceKind.AVAILABLE_BALANCE))
        assertThat(b("Total outstanding Rs 12,500.00. Avl limit Rs 37,500")).containsExactly(
            ReportedBalance(37_500_00, BalanceKind.AVAILABLE_LIMIT), ReportedBalance(12_500_00, BalanceKind.OUTSTANDING),
        )
        assertThat(b("Rs 450 debited from A/c XX1234")).isEmpty()
        assertThat(b("Minimum balance charges of Rs 100 apply")).isEmpty()
        // Two different balances in one message: neither is trusted.
        assertThat(b("Avl Bal Rs 100.00 ... Avl Bal Rs 900.00")).isEmpty()
    }
}
