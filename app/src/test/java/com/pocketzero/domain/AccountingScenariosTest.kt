package com.pocketzero.domain

import com.google.common.truth.Truth.assertWithMessage
import com.pocketzero.domain.categorization.Categorizer
import com.pocketzero.domain.categorization.CategoryIds
import com.pocketzero.domain.insights.InsightsCalculator
import com.pocketzero.domain.insights.PeriodSummary
import com.pocketzero.domain.insights.SpendingRules
import com.pocketzero.domain.models.EngineSettings
import com.pocketzero.domain.models.MerchantRule
import com.pocketzero.domain.models.PaymentMethod
import com.pocketzero.domain.models.ProcessingStatus
import com.pocketzero.domain.models.RawNotification
import com.pocketzero.domain.models.ReviewStatus
import com.pocketzero.domain.models.SelfIdentity
import com.pocketzero.domain.models.SourceType
import com.pocketzero.domain.models.TimeSource
import com.pocketzero.domain.models.Transaction
import com.pocketzero.domain.models.TransactionType
import com.pocketzero.sms.SmsMessages
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth

/**
 * The accounting scenarios from the engine blueprint, run end to end: real message text goes through the
 * production pipeline (detection, parsing, classification, de-duplication, categorisation, refund linking) into a
 * ledger, and the central [InsightsCalculator] turns that ledger into the figures every screen shows.
 *
 * Each scenario states the expected change to net spending, income and consolidated cash flow, in rupees. The test
 * writes an expected-versus-actual report to `app/build/accounting/ACCOUNTING_SCENARIOS.md` and fails on any
 * mismatch. A copy of the report lives in docs/ACCOUNTING_SCENARIOS.md.
 */
class AccountingScenariosTest {

    private data class Figures(val spend: Long, val income: Long, val cash: Long)
    private data class Row(val id: String, val name: String, val expected: Figures, val actual: Figures, val note: String, val extra: String? = null) {
        val passed get() = expected == actual && extra == null
    }

    private val rows = mutableListOf<Row>()

    private class World(identity: SelfIdentity = SelfIdentity(accountSuffixes = setOf("1234", "5678"))) {
        val h = TestHarness()
        val settings = EngineSettings(selfIdentity = identity)
        var sms = 0L
        fun post(n: RawNotification) = runBlocking { h.processor.process(n, settings) }
        fun sms(sender: String, text: String, time: Long = at(14, 30)) = post(SmsMessages.toRaw(sender, text, time, ++sms))
        val ledger get() = h.store.transactions.values.toList()
    }

    private val calc = InsightsCalculator(ZONE)
    private val blueprint = SpendingRules(countCashAsSpending = false)
    private val defaults = SpendingRules()

    private fun summary(w: World, month: YearMonth = YearMonth.of(2026, 12), rules: SpendingRules = defaults): PeriodSummary =
        calc.summarize(w.ledger, month.atDay(1), month.atEndOfMonth(), rules)

    private fun figures(s: PeriodSummary) = Figures(s.spentMinor / 100, s.incomeMinor / 100, s.netCashFlowMinor / 100)

    private fun scenario(id: String, name: String, expected: Figures, note: String = "", rules: SpendingRules = defaults, check: (World) -> String? = { null }, act: World.() -> Unit) {
        val w = World()
        w.act()
        val extra = runCatching { check(w) }.getOrElse { "check threw ${it.message}" }
        rows += Row(id, name, expected, figures(summary(w, rules = rules)), note, extra)
    }

    private fun manual(id: String, amount: Long, type: TransactionType, category: String, method: PaymentMethod, time: Long, linked: String? = null) = Transaction(
        id = id, amountMinor = amount * 100, currency = "INR", merchant = null, merchantKey = null, categoryId = category,
        type = type, paymentMethod = method, occurredAt = time, timeSource = TimeSource.MANUAL, reference = null, accountHint = null,
        sourcePackage = null, sourceSender = null, sourceType = SourceType.MANUAL, originalText = null, confidence = 1.0,
        isManual = true, isVerified = true, reviewStatus = ReviewStatus.CONFIRMED, isRecurring = false, linkedTransactionId = linked,
        notes = null, createdAt = time, updatedAt = time,
    )

    private fun World.only(type: TransactionType): String? {
        val types = ledger.map { it.type }
        return if (types.all { it == type } && types.isNotEmpty()) null else "ledger holds $types, expected only $type"
    }

    @Test fun `the blueprint's thirty accounting scenarios`() {
        scenario("1", "Posted UPI purchase ₹500", Figures(500, 0, -500), check = { it.only(TransactionType.EXPENSE) }) {
            sms("VM-HDFCBK", "Rs 500.00 debited from A/c XX1234 to VPA swiggy@icici on 10-12-26. UPI Ref 412300000011")
        }
        scenario(
            "2", "UPI payment to a friend ₹500, person filed under Transfers", Figures(0, 0, -500),
            "A payment to a person stays spending until the user files that person under Transfers (or splits it): many shops take payment on a personal UPI ID. Once filed, every later payment to them is money out but not spending.",
            check = { w -> w.ledger.single().categoryId.takeIf { it != CategoryIds.TRANSFERS }?.let { "category $it" } },
        ) {
            h.store.rules += MerchantRule("r1", Categorizer.vpaPattern("rahul.k@okaxis"), CategoryIds.TRANSFERS, true, 0)
            sms("VM-HDFCBK", "Rs 500.00 debited from A/c XX1234 to VPA rahul.k@okaxis on 10-12-26. UPI Ref 412300000012")
        }
        scenario(
            "2b", "UPI payment to a person not yet filed ₹500", Figures(500, 0, -500),
            "Deliberate: counted as spending and shown for review rather than silently dropped.",
        ) {
            sms("VM-HDFCBK", "Rs 500.00 debited from A/c XX1234 to VPA rahul.k@okaxis on 10-12-26. UPI Ref 412300000012")
        }
        scenario("3", "Salary credit ₹50,000", Figures(0, 50_000, 50_000), check = { it.only(TransactionType.INCOME) }) {
            sms("VM-KOTAKB", "Rs.50,000.00 is credited in your Kotak Bank A/c XX5678 on 01-12-26 by NEFT from ACME TECHNOLOGIES. Ref KKBKN12345678")
        }
        scenario("4", "Own account A → B ₹5,000 (both messages)", Figures(0, 0, 0), check = { it.only(TransactionType.TRANSFER) }) {
            sms("VM-HDFCBK", "Rs 5,000.00 debited from A/c XX1234 to your A/c XX5678 on 10-12-26. IMPS Ref 412300000014")
            sms("VM-KOTAKB", "Rs 5,000.00 credited to A/c XX5678 from A/c XX1234 on 10-12-26. IMPS Ref 412300000014", at(14, 31))
        }
        scenario("5", "Credit card purchase ₹2,000", Figures(2_000, 0, -2_000)) {
            sms("AD-SBICRD", "Rs.2,000.00 spent on your SBI Credit Card ending 4321 at AMAZON on 10/12/26.")
        }
        scenario(
            "6", "Card purchase ₹2,000 then card bill ₹2,000 from own bank", Figures(2_000, 0, -2_000),
            "The bill settles the purchase, so neither spending nor consolidated cash flow moves again.",
        ) {
            sms("AD-SBICRD", "Rs.2,000.00 spent on your SBI Credit Card ending 4321 at AMAZON on 10/12/26.")
            sms("VM-HDFCBK", "Rs 2,000.00 debited from A/c XX1234 towards your SBI Credit Card XX4321 on 11-12-26. Ref 412300000016", at(10, 0, day = 11))
        }
        scenario("7", "Partial refund ₹300 against a ₹2,000 card purchase", Figures(1_700, 0, -1_700), check = { w -> linkedCheck(w) }) {
            sms("AD-SBICRD", "Rs.2,000.00 spent on your SBI Credit Card ending 4321 at AMAZON on 10/12/26.")
            sms("AD-SBICRD", "Refund of Rs.300.00 from AMAZON has been credited to your SBI Credit Card ending 4321 on 12/12/26.", at(10, 0, day = 12))
        }
        scenario("8", "Full refund ₹2,000 against the card purchase", Figures(0, 0, 0), check = { w -> linkedCheck(w) }) {
            sms("AD-SBICRD", "Rs.2,000.00 spent on your SBI Credit Card ending 4321 at AMAZON on 10/12/26.")
            sms("AD-SBICRD", "Refund of Rs.2,000.00 from AMAZON has been credited to your SBI Credit Card ending 4321 on 12/12/26.", at(10, 0, day = 12))
        }
        scenario("9", "Purchase ₹700 reversed", Figures(0, 0, 0), check = { w -> linkedCheck(w) }) {
            sms("VM-HDFCBK", "Rs 700.00 debited from A/c XX1234 to VPA zomato@hdfcbank on 10-12-26. UPI Ref 412300000019")
            sms("VM-HDFCBK", "Rs 700.00 has been reversed and credited back to your A/c XX1234 for UPI Ref 412300000019 on 10-12-26.", at(16, 0))
        }
        scenario("10", "Failed payment ₹800", Figures(0, 0, 0), check = { w -> w.ledger.takeIf { it.isNotEmpty() }?.let { "ledger has ${it.size} entries" } }) {
            sms("VM-HDFCBK", "Your UPI payment of Rs 800.00 to zomato@hdfcbank has failed. UPI Ref 412300000020.")
        }
        scenario(
            "11", "ATM withdrawal ₹1,000 (cash not counted as spending)", Figures(0, 0, -1_000),
            "Blueprint policy, Settings → Processing → Count cash withdrawals off. Cash purchases are then entered by hand.",
            rules = blueprint, check = { it.only(TransactionType.CASH_WITHDRAWAL) },
        ) {
            sms("VM-HDFCBK", "Rs 1,000.00 withdrawn at ATM S1AW1234 from A/c XX1234 on 10-12-26. Avl Bal Rs 20,000.00")
        }
        scenario(
            "11b", "ATM withdrawal ₹1,000 (app default)", Figures(1_000, 0, -1_000),
            "Default policy: most people never log cash purchases, so the withdrawal stands in for them. Turn it off to log cash by hand (11, 24).",
        ) {
            sms("VM-HDFCBK", "Rs 1,000.00 withdrawn at ATM S1AW1234 from A/c XX1234 on 10-12-26. Avl Bal Rs 20,000.00")
        }
        scenario("12", "Cash deposit ₹1,000", Figures(0, 0, 0), check = { it.only(TransactionType.TRANSFER) }) {
            sms("VM-HDFCBK", "Rs 1,000.00 credited to A/c XX1234 on 10-12-26 by cash deposit at branch. Avl Bal Rs 21,000.00")
        }
        scenario("13", "EMI payment ₹3,000", Figures(3_000, 0, -3_000), check = { w -> w.ledger.single().categoryId.takeIf { it != CategoryIds.LOANS }?.let { "category $it" } }) {
            sms("VM-HDFCBK", "Rs 3,000.00 debited from A/c XX1234 towards EMI for loan a/c XX9876 on 05-12-26.")
        }
        scenario("14", "Loan disbursement ₹1,00,000", Figures(0, 0, 100_000), check = { it.only(TransactionType.LOAN_DISBURSEMENT) }) {
            sms("VM-HDFCBK", "Your personal loan of Rs 1,00,000.00 has been disbursed. Rs 1,00,000.00 credited to A/c XX1234 on 10-12-26.")
        }
        scenario("15", "Subscription ₹999", Figures(999, 0, -999)) {
            sms("VM-HDFCBK", "Rs 999.00 debited from A/c XX1234 to VPA netflix@hdfcbank on 10-12-26. UPI Ref 412300000025")
        }
        scenario("16", "The same SMS twice", Figures(500, 0, -500), check = { w -> w.ledger.size.takeIf { it != 1 }?.let { "$it entries" } }) {
            val text = "Rs 500.00 debited from A/c XX1234 to VPA swiggy@icici on 10-12-26. UPI Ref 412300000011"
            sms("VM-HDFCBK", text)
            sms("VM-HDFCBK", text, at(14, 30, 20))
        }
        scenario("17", "SMS and Google Pay notification for one payment", Figures(450, 0, -450), check = { w -> w.ledger.size.takeIf { it != 1 }?.let { "$it entries" } }) {
            post(notif(Pkg.GPAY, "You paid ₹450 to Starbucks. UPI transaction ID: 412345678901", at(14, 29, 50), key = "gpay|1"))
            sms("AX-HDFCBK", "Sent Rs.450.00 From HDFC Bank A/C *1234 To STARBUCKS On 10/12/26 Ref 412345678901 Not You? Call 18002586161", at(14, 30, 10))
        }
        scenario(
            "18", "Pending ₹400, then successful", Figures(400, 0, -400),
            "The pending message is kept aside (fields only) and linked to the entry its confirmation creates.",
            check = { w ->
                w.ledger.size.takeIf { it != 1 }?.let { "$it entries" }
                    ?: w.h.store.pending.values.singleOrNull()?.takeIf { it.state != com.pocketzero.domain.ledger.PendingState.COMPLETED || it.transactionId != w.ledger.single().id }
                        ?.let { "pending not linked to the entry" }
            },
        ) {
            val pending = sms("VM-HDFCBK", "Your UPI payment of Rs 400.00 to bigbasket@ybl is pending. UPI Ref 412300000028.")
            check(pending.status == ProcessingStatus.IGNORED_PENDING) { "pending was ${pending.status}" }
            sms("VM-HDFCBK", "Rs 400.00 debited from A/c XX1234 to VPA bigbasket@ybl on 10-12-26. UPI Ref 412300000028", at(14, 40))
        }
        scenario("19", "Unknown merchant ₹250", Figures(250, 0, -250), check = { w -> w.ledger.single().categoryId.takeIf { it != CategoryIds.OTHERS }?.let { "category $it" } }) {
            sms("VM-HDFCBK", "Rs 250.00 debited from A/c XX1234 to VPA q83625172@ybl on 10-12-26. UPI Ref 412300000029")
        }
        scenario("20", "User recategorises #19", Figures(250, 0, -250)) {
            sms("VM-HDFCBK", "Rs 250.00 debited from A/c XX1234 to VPA q83625172@ybl on 10-12-26. UPI Ref 412300000029")
            val t = ledger.single()
            h.store.transactions[t.id] = t.copy(categoryId = CategoryIds.FOOD)
        }
        scenario("21", "Rent ₹20,000", Figures(20_000, 0, -20_000)) {
            sms("VM-HDFCBK", "Rs 20,000.00 debited from A/c XX1234 to VPA landlord.sharma@okhdfcbank on 01-12-26. UPI Ref 412300000031")
        }
        scenario(
            "22", "Investment ₹10,000 (SIP)", Figures(0, 0, -10_000), "Investing isn't spending by default; Settings → Count investments changes that.",
            check = { w -> w.ledger.single().takeIf { it.type != TransactionType.INVESTMENT || summary(w).investedMinor != 10_000_00L }?.let { "type ${it.type}" } },
        ) {
            sms("VM-HDFCBK", "Rs 10,000.00 debited from A/c XX1234 for SIP in HDFC Mutual Fund on 10-12-26.")
        }
        scenario("23", "Investment redemption ₹12,000", Figures(0, 0, 12_000), check = { it.only(TransactionType.INVESTMENT_RETURN) }) {
            sms("VM-HDFCBK", "Rs 12,000.00 credited to A/c XX1234 on 10-12-26 towards redemption of mutual fund units.")
        }
        scenario("24", "Cash food purchase ₹300, entered by hand", Figures(300, 0, -300)) {
            h.store.transactions["m1"] = manual("m1", 300, TransactionType.EXPENSE, CategoryIds.FOOD, PaymentMethod.CASH, at(13, 0))
        }
        scenario(
            "25", "Three purchases on one day ₹10/₹20/₹30", Figures(60, 0, -60),
            check = { w -> summary(w).daily.first { it.date == LocalDate.of(2026, 12, 10) }.amountMinor.takeIf { it != 60_00L }?.let { "day total $it" } },
        ) {
            sms("VM-HDFCBK", "Rs 10.00 debited from A/c XX1234 to VPA chai@ybl on 10-12-26. UPI Ref 412300000041", at(9, 0))
            sms("VM-HDFCBK", "Rs 20.00 debited from A/c XX1234 to VPA chai@ybl on 10-12-26. UPI Ref 412300000042", at(12, 0))
            sms("VM-HDFCBK", "Rs 30.00 debited from A/c XX1234 to VPA chai@ybl on 10-12-26. UPI Ref 412300000043", at(18, 0))
        }
        scenario("28", "Card bill paid from another own account", Figures(0, 0, 0), check = { it.only(TransactionType.CREDIT_CARD_PAYMENT) }) {
            sms("VM-KOTAKB", "Rs 2,000.00 debited from A/c XX5678 towards your SBI Credit Card XX4321 on 11-12-26. Ref 412300000048", at(10, 0, day = 11))
        }
        scenario("29", "Own account transfer ₹750", Figures(0, 0, 0), check = { it.only(TransactionType.TRANSFER) }) {
            sms("VM-HDFCBK", "Rs 750.00 debited from A/c XX1234 (self transfer) to A/c XX5678 on 10-12-26. IMPS Ref 412300000049")
        }
        scenario("30", "Salary ₹5,000 credited by mistake, then reversed", Figures(0, 0, 0)) {
            sms("VM-KOTAKB", "Rs.5,000.00 is credited in your Kotak Bank A/c XX5678 on 10-12-26 by NEFT from ACME TECHNOLOGIES. Ref KKBKN99887766")
            sms("VM-KOTAKB", "Rs.5,000.00 debited from your A/c XX5678 on 11-12-26 towards reversal of NEFT credit (wrongly credited). Ref KKBKN99887766", at(9, 0, day = 11))
        }

        // 26: half-open local-date boundaries.
        run {
            val w = World()
            w.sms("VM-HDFCBK", "Rs 100.00 debited from A/c XX1234 to VPA chai@ybl on 31-12-26. UPI Ref 412300000046", at(23, 59, day = 31))
            val jan = LocalDateTime.of(2027, 1, 1, 0, 1).atZone(ZONE).toInstant().toEpochMilli()
            w.sms("VM-HDFCBK", "Rs 200.00 debited from A/c XX1234 to VPA chai@ybl on 01-01-27. UPI Ref 412300000047", jan)
            val dec = figures(summary(w))
            val janF = figures(summary(w, YearMonth.of(2027, 1)))
            rows += Row("26", "₹100 at 23:59 on 31 Dec, ₹200 at 00:01 on 1 Jan: December", Figures(100, 0, -100), dec, "Local time zone, half-open days.")
            rows += Row("26b", "… and January", Figures(200, 0, -200), janF, "")
        }
        // 27: refund in a later month restates the purchase month; cash moves when the refund arrives.
        run {
            val w = World()
            w.sms("VM-HDFCBK", "Rs 1,000.00 debited from A/c XX1234 to VPA myntra@icici on 15-04-26. UPI Ref 412300000051", at(12, 0, day = 15, month = 4))
            w.h.now = at(12, 0, day = 20, month = 5)
            w.sms("VM-HDFCBK", "Refund of Rs 200.00 from MYNTRA credited to your A/c XX1234 on 20-05-26. UPI Ref 412300000052", at(12, 0, day = 20, month = 5))
            val april = figures(summary(w, YearMonth.of(2026, 4)))
            val may = figures(summary(w, YearMonth.of(2026, 5)))
            val linked = linkedCheck(w)
            rows += Row("27", "April purchase ₹1,000, refunded ₹200 in May: April", Figures(800, 0, -1_000), april, "Net spending is restated in the purchase month.", linked)
            rows += Row("27b", "… and May", Figures(0, 0, 200), may, "The refund is May's cash.")
        }

        // 31+: beyond the blueprint.
        scenario("31", "Investment ₹10,000 with Count investments on", Figures(10_000, 0, -10_000), rules = SpendingRules(countInvestments = true)) {
            sms("VM-HDFCBK", "Rs 10,000.00 debited from A/c XX1234 for SIP in HDFC Mutual Fund on 10-12-26.")
        }
        scenario(
            "32", "Card purchase ₹2,000 and bill ₹2,000 with Count card bills on", Figures(2_000, 0, -2_000),
            "Counting bills switches off card purchases and card refunds, so the money is counted once either way.",
            rules = SpendingRules(countCardBills = true),
        ) {
            sms("AD-SBICRD", "Rs.2,000.00 spent on your SBI Credit Card ending 4321 at AMAZON on 10/12/26.")
            sms("VM-HDFCBK", "Rs 2,000.00 debited from A/c XX1234 towards your SBI Credit Card XX4321 on 11-12-26. Ref 412300000016", at(10, 0, day = 11))
        }
        scenario("33", "Suggested (unconfirmed) entries don't count", Figures(0, 0, 0)) {
            sms("VM-HDFCBK", "Rs 500.00 debited from A/c XX1234 to VPA swiggy@icici on 10-12-26. UPI Ref 412300000011")
            val t = ledger.single()
            h.store.transactions[t.id] = t.copy(reviewStatus = ReviewStatus.SUGGESTED)
        }
        scenario("34", "Foreign-currency purchase isn't added to rupee totals", Figures(0, 0, 0)) {
            sms("AD-SBICRD", "USD 20.00 spent on your SBI Credit Card ending 4321 at STEAM on 10/12/26.")
        }

        scenario(
            "35", "Pending ₹1,250 that no message confirms", Figures(0, 0, 0),
            "Not counted, and not dropped either: listed under Pending payments for the user to add or dismiss.",
            check = { w -> if (w.h.store.pending.values.singleOrNull()?.state == com.pocketzero.domain.ledger.PendingState.OPEN) null else "not listed as pending" },
        ) {
            sms("VM-HDFCBK", "Your UPI payment of Rs 1,250.00 to urbanclap@icici is pending. UPI Ref 412300000050.")
        }
        scenario(
            "36", "Pending ₹800, then failed", Figures(0, 0, 0),
            check = { w -> if (w.h.store.pending.values.singleOrNull()?.state == com.pocketzero.domain.ledger.PendingState.FAILED) null else "pending not closed as failed" },
        ) {
            sms("VM-HDFCBK", "Your UPI payment of Rs 800.00 to zomato@hdfcbank is pending. UPI Ref 412300000020.")
            sms("VM-HDFCBK", "Your UPI payment of Rs 800.00 to zomato@hdfcbank has failed. UPI Ref 412300000020.", at(14, 50))
        }

        writeReport()
        val failed = rows.filter { !it.passed }
        assertWithMessage(failed.joinToString("\n") { "#${it.id} ${it.name}: expected ${it.expected}, got ${it.actual}${it.extra?.let { e -> " — $e" } ?: ""}" })
            .that(failed).isEmpty()
    }

    private fun linkedCheck(w: World): String? {
        val refund = w.ledger.firstOrNull { it.type == TransactionType.REFUND || it.type == TransactionType.REVERSAL } ?: return "no refund recorded"
        return if (refund.linkedTransactionId == null) "refund not linked to its purchase" else null
    }

    private fun rupees(v: Long) = if (v == 0L) "0" else (if (v > 0) "+" else "−") + "%,d".format(kotlin.math.abs(v))

    private fun writeReport() {
        val out = StringBuilder()
        out.appendLine("# Accounting scenarios: expected vs actual")
        out.appendLine()
        out.appendLine("Generated by `AccountingScenariosTest` from real message text run through the production pipeline and the central")
        out.appendLine("calculator. Figures are the change in net spending, income and consolidated cash flow, in rupees, for the period.")
        out.appendLine("Rows ending in a letter, and rows 31 onwards, go beyond the blueprint's table.")
        out.appendLine()
        out.appendLine("| # | Scenario | Expected spend / income / cash | Actual | Result | Notes |")
        out.appendLine("|---|---|---|---|---|---|")
        for (r in rows) {
            fun f(x: Figures) = "${rupees(x.spend)} / ${rupees(x.income)} / ${rupees(x.cash)}"
            val note = listOfNotNull(r.note.takeIf { it.isNotBlank() }, r.extra).joinToString(" ")
            out.appendLine("| ${r.id} | ${r.name} | ${f(r.expected)} | ${f(r.actual)} | ${if (r.passed) "Pass" else "**Fail**"} | $note |")
        }
        out.appendLine()
        out.appendLine("${rows.count { it.passed }} of ${rows.size} pass.")
        File("build/accounting").apply { mkdirs() }.resolve("ACCOUNTING_SCENARIOS.md").writeText(out.toString())
    }
}
