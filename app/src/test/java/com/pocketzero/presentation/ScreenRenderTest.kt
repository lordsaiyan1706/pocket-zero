package com.pocketzero.presentation

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.pocketzero.domain.categorization.DefaultCategories
import com.pocketzero.domain.insights.InsightsCalculator
import com.pocketzero.domain.insights.SpendingRules
import com.pocketzero.domain.models.PaymentMethod
import com.pocketzero.domain.models.ReviewStatus
import com.pocketzero.domain.models.SourceType
import com.pocketzero.domain.models.TimeSource
import com.pocketzero.domain.models.Transaction
import com.pocketzero.domain.models.TransactionType
import com.pocketzero.domain.recurring.RecurringDetector
import com.pocketzero.presentation.components.TransactionRow
import com.pocketzero.presentation.components.ScreenHeader
import com.pocketzero.presentation.home.AutomationUi
import com.pocketzero.presentation.home.HomeContent
import com.pocketzero.presentation.home.HomeUiState
import com.pocketzero.presentation.insights.InsightsContent
import com.pocketzero.presentation.insights.InsightsState
import com.pocketzero.presentation.onboarding.slides.OnboardingSlides
import com.pocketzero.presentation.theme.PocketZeroTheme
import com.pocketzero.presentation.theme.Pz
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId

/**
 * Renders real screens with sample data to PNG files (build/screens) for visual review.
 * Also acts as a smoke test that every screen composes without crashing.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi", application = android.app.Application::class)
class ScreenRenderTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val zone = ZoneId.systemDefault()
    private val today = LocalDate.of(2026, 12, 11)
    private val categories = DefaultCategories.all.associateBy { it.id }

    private fun tx(id: String, minor: Long, merchant: String?, cat: String, type: TransactionType, day: Int, h: Int, m: Int, src: String? = "com.google.android.apps.nbu.paisa.user", status: ReviewStatus = ReviewStatus.CONFIRMED, month: Int = 12, recurring: Boolean = false) = Transaction(
        id, minor, "INR", merchant, merchant?.lowercase(), cat, type, PaymentMethod.UPI,
        LocalDateTime.of(2026, month, day, h, m).atZone(zone).toInstant().toEpochMilli(), TimeSource.NOTIFICATION_TIME,
        null, "1234", src, null, if (src == null) SourceType.MANUAL else SourceType.UPI_APP, null, 0.9, src == null, true, status, recurring, null, null, 0, 0,
    )

    private val sample = listOf(
        tx("1", 45_000, "Starbucks", "food", TransactionType.EXPENSE, 11, 9, 12),
        tx("2", 1_29_900, "Amazon", "shopping", TransactionType.EXPENSE, 10, 20, 41, src = "com.google.android.apps.messaging"),
        tx("3", 8_500_000, "Acme Technologies", "income", TransactionType.INCOME, 1, 10, 0),
        tx("4", 64_000, "Ramesh Stores", "groceries", TransactionType.EXPENSE, 10, 18, 5, status = ReviewStatus.NEEDS_REVIEW),
        tx("5", 2_40_000, "Uber", "transport", TransactionType.EXPENSE, 9, 8, 30),
        tx("6", 64_900, "Netflix", "subscriptions", TransactionType.EXPENSE, 5, 0, 1, recurring = true),
        tx("6b", 64_900, "Netflix", "subscriptions", TransactionType.EXPENSE, 5, 0, 1, month = 11),
        tx("6c", 64_900, "Netflix", "subscriptions", TransactionType.EXPENSE, 5, 0, 1, month = 10),
        tx("7", 10_00_000, "Priya Nair", "transfers", TransactionType.TRANSFER, 8, 16, 0),
        tx("8", 4_78_000, "Tata Power", "bills", TransactionType.EXPENSE, 3, 11, 0, src = null),
        tx("9", 3_20_000, "Indian Oil", "fuel", TransactionType.EXPENSE, 7, 19, 20),
        tx("10", 6_20_000, "Swiggy", "food", TransactionType.EXPENSE, 6, 21, 0),
        tx("11", 18_00_000, "Landlord", "rent", TransactionType.EXPENSE, 1, 9, 0, month = 11),
        tx("12", 9_40_000, "Zomato", "food", TransactionType.EXPENSE, 12, 21, 0, month = 11),
    )

    /** Renders [content] in the dark theme ([name].png) and then the light theme ([name]_light.png). */
    private fun capture(name: String, content: @Composable () -> Unit) {
        // Infinite animations (pulse, scanner) never idle, so drive the clock manually.
        compose.mainClock.autoAdvance = false
        val dark = androidx.compose.runtime.mutableStateOf(true)
        compose.setContent {
            PocketZeroTheme(darkTheme = dark.value) { Box(Modifier.fillMaxSize().background(Pz.colors.background)) { content() } }
        }
        for (d in listOf(true, false)) {
            compose.runOnUiThread { dark.value = d }; androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            repeat(20) { compose.mainClock.advanceTimeBy(100) }
            val view = compose.activity.window.decorView
            val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(bmp))
            val dir = File("build/screens").apply { mkdirs() }
            File(dir, if (d) "$name.png" else "${name}_light.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun homeState(): HomeUiState {
        val calc = InsightsCalculator(zone)
        val rules = SpendingRules()
        return HomeUiState(
            loading = false, today = today, currency = "INR",
            month = calc.month(sample, YearMonth.from(today), today, rules),
            previousToDate = calc.previousMonthToDate(sample, today, rules),
            budgetMinor = 40_000_00,
            recent = sample.filter { it.occurredAt >= YearMonth.from(today).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli() }.sortedByDescending { it.occurredAt },
            categories = categories, pendingReview = 1,
            automation = AutomationUi(accessGranted = true, enabled = true, connected = true, processing = false, capturedThisMonth = 23, duplicatesPrevented = 12, lastDetectionAt = System.currentTimeMillis() - 3 * 60_000),
        )
    }

    @Test fun home() = capture("home") { HomeContent(homeState(), {}, {}, {}, {}, {}) }

    /** Home with a cycle that starts on the 28th. */
    @Test fun homeCycle() = capture("home_cycle") {
        val cal = com.pocketzero.domain.insights.FixedDayCycles(28)
        val cycle = cal.cycleOf(today)
        val calc = InsightsCalculator(zone)
        val rules = SpendingRules()
        HomeContent(
            homeState().copy(
                cycle = cycle, month = calc.cycle(sample, cycle, today, rules),
                previousToDate = calc.previousCycleComparable(sample, cycle, cal, today, rules),
            ),
            {}, {}, {}, {}, {},
        )
    }

    @Test fun homeEmpty() = capture("home_empty") {
        HomeContent(HomeUiState(loading = false, today = today, automation = AutomationUi(accessGranted = false)), {}, {}, {}, {}, {})
    }

    @Test fun insightsEmpty() = capture("insights_empty") {
        val month = YearMonth.from(today)
        InsightsContent(
            InsightsState(
                loading = false, month = month, isCurrentMonth = true, categories = categories,
                summary = InsightsCalculator(zone).month(emptyList(), month, today, SpendingRules()),
                trend = (5 downTo 0).map { month.minusMonths(it.toLong()) to 0L },
            ),
            {}, {},
        )
    }

    @Test fun insights() = capture("insights") {
        val calc = InsightsCalculator(zone)
        val rules = SpendingRules()
        val month = YearMonth.from(today)
        val summary = calc.month(sample, month, today, rules)
        val prev = calc.previousMonthToDate(sample, today, rules)
        val recurring = RecurringDetector(zone).detect(sample)
        InsightsContent(
            InsightsState(
                loading = false, month = month, isCurrentMonth = true, summary = summary, previous = prev,
                trend = calc.trend(sample, month, 6, rules).map { it.first to it.second.spentMinor },
                recurring = recurring,
                observations = calc.observations(summary, prev, recurring, categories.mapValues { it.value.name }, month.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()),
                categories = categories,
            ),
            {}, {},
        )
    }

    @Test fun activityRows() = capture("activity_rows") {
        Column {
            ScreenHeader("Activity")
            // Payment apps as recorded from their own notifications.
            val apps = mapOf("1" to "com.google.android.apps.nbu.paisa.user", "5" to "com.phonepe.app", "2" to "in.amazon.mShop.android.shopping")
            val rows = sample.take(8).map { it.copy(paymentApp = apps[it.id]) }
            rows.forEachIndexed { i, tx ->
                val part = when (i) { 0 -> com.pocketzero.presentation.components.SheetPart.FIRST; rows.lastIndex -> com.pocketzero.presentation.components.SheetPart.LAST; else -> com.pocketzero.presentation.components.SheetPart.MIDDLE }
                TransactionRow(tx, categories, {}, showDate = true, sheet = part)
            }
        }
    }

    @Test fun detailReceipt() = capture("detail_receipt") {
        Column {
            ScreenHeader("Transaction")
            com.pocketzero.presentation.detail.PrintedSummary(sample[1].copy(reference = "412345678901"))
        }
    }

    @Test fun settingsPanels() = capture("settings_panels") {
        Column {
            ScreenHeader("Settings")
            com.pocketzero.presentation.components.SettingsPanel("Automation") {
                com.pocketzero.presentation.components.SettingRow("Notification access", icon = "bell", subtitle = "Granted. Pocket Zero can read payment notifications.", value = "ON", onClick = {})
                com.pocketzero.presentation.components.ToggleRow("Automatic capture", true, {}, subtitle = "Record payments from notifications", icon = "spark")
                com.pocketzero.presentation.components.SettingRow("Notification sources", icon = "activity", value = "26", onClick = {})
            }
            com.pocketzero.presentation.components.SettingsPanel("Privacy") {
                com.pocketzero.presentation.components.ToggleRow("App lock", false, {}, icon = "lock", subtitle = "Fingerprint, face or screen lock")
            }
        }
    }

    @Test @Config(qualifiers = "w360dp-h740dp-xhdpi") fun homeNarrow() = capture("home_narrow") {
        HomeContent(homeState().copy(month = null, budgetMinor = null, automation = homeState().automation.copy(lastDetectionAt = System.currentTimeMillis() - 13 * 3_600_000L, capturedThisMonth = 128, duplicatesPrevented = 34)), {}, {}, {}, {}, {})
    }

    /** Regression: a long value used to squeeze the title into one letter per line. */
    @Test fun detailRows() = capture("detail_rows") {
        Column {
            com.pocketzero.presentation.components.SettingRow("Payment method", value = "Credit card")
            com.pocketzero.presentation.components.SettingRow("Account", value = "••1117")
            com.pocketzero.presentation.components.SettingRow(
                "Source", subtitle = "Detected automatically · 60% confidence", value = "Google Messages · HDFC BANK LOAN",
            )
            com.pocketzero.presentation.components.ToggleRow("Recurring", false, {}, subtitle = "Subscriptions, rent, bills")
        }
    }

    private fun account(id: String, kind: com.pocketzero.domain.accounts.AccountKind, inst: String?, suffix: String, bal: Long?, bk: com.pocketzero.domain.accounts.BalanceKind?) =
        com.pocketzero.domain.accounts.Account(id, kind, inst, suffix, null, "INR", bal, bk, bal?.let { System.currentTimeMillis() - 86_400_000L }, false, 0, 0)

    @Test fun accounts() = capture("accounts") {
        com.pocketzero.presentation.accounts.AccountsContent(
            com.pocketzero.presentation.accounts.AccountsState(
                true,
                listOf(
                    com.pocketzero.presentation.accounts.AccountRow(account("a", com.pocketzero.domain.accounts.AccountKind.BANK, "HDFC Bank", "1234", 42_310_55, com.pocketzero.domain.accounts.BalanceKind.AVAILABLE_BALANCE), 128),
                    com.pocketzero.presentation.accounts.AccountRow(account("b", com.pocketzero.domain.accounts.AccountKind.BANK, "Kotak Bank", "5678", null, null), 12),
                    com.pocketzero.presentation.accounts.AccountRow(account("c", com.pocketzero.domain.accounts.AccountKind.CARD, "SBI Card", "4321", 48_000_00, com.pocketzero.domain.accounts.BalanceKind.AVAILABLE_LIMIT), 41),
                ),
            ),
            {}, {},
        )
    }

    @Test fun accountDetail() = capture("account_detail") {
        val a = account("c", com.pocketzero.domain.accounts.AccountKind.CARD, "SBI Card", "4321", 12_500_00, com.pocketzero.domain.accounts.BalanceKind.OUTSTANDING)
        com.pocketzero.presentation.accounts.AccountDetailContent(
            com.pocketzero.presentation.accounts.AccountDetailState(
                true, a, com.pocketzero.domain.accounts.AccountActivity(2_000_00, 14_250_00, 9, cardRefundsMinor = 300_00, cardPaymentsMinor = 1_700_00),
                sample.take(4), categories,
            ),
            {}, {}, {}, {}, {},
        )
    }

    @Test fun pendingPayments() = capture("pending_payments") {
        fun p(id: String, amount: Long, merchant: String?, day: Int, scheduled: Long? = null, sender: String? = "HDFCBK", pkg: String? = null) =
            com.pocketzero.domain.ledger.PendingPayment(
                id, amount, "INR", com.pocketzero.domain.models.Direction.DEBIT, TransactionType.EXPENSE, merchant, merchant?.lowercase(), null, "1234",
                com.pocketzero.domain.models.PaymentMethod.UPI, null, pkg ?: "com.google.android.apps.messaging", sender,
                com.pocketzero.domain.models.SourceType.SMS_NOTIFICATION, com.pocketzero.domain.at(10, 15, day = day), scheduled,
                com.pocketzero.domain.ledger.PendingState.OPEN, null, null,
            )
        com.pocketzero.presentation.review.PendingPaymentsContent(
            com.pocketzero.presentation.review.PendingPaymentsState(
                true,
                listOf(
                    p("a", 1_250_00, "Urban Company", 10),
                    p("b", 499_00, "Netflix", 12, scheduled = com.pocketzero.domain.at(12, 0, day = 20)),
                    p("c", 650_00, "Swiggy", 14),
                ),
                com.pocketzero.domain.at(16, 0, day = 14),
            ),
            {}, {}, {},
        )
    }

    @Test fun refundsReview() = capture("refunds_review") {
        val purchase = tx("p1", 1_500_00, "Myntra", com.pocketzero.domain.categorization.CategoryIds.SHOPPING, TransactionType.EXPENSE, 4, 10, 0)
        val refund = tx("r1", 400_00, "Myntra", com.pocketzero.domain.categorization.CategoryIds.SHOPPING, TransactionType.REFUND, 8, 10, 0)
        val other = tx("r2", 250_00, "Nykaa", com.pocketzero.domain.categorization.CategoryIds.PERSONAL_CARE, TransactionType.REFUND, 9, 11, 0)
        com.pocketzero.presentation.review.RefundsReviewContent(
            com.pocketzero.presentation.review.RefundsReviewState(
                true,
                listOf(
                    com.pocketzero.presentation.review.RefundItem(
                        refund,
                        listOf(
                            RefundMatcherCandidate(purchase, listOf(com.pocketzero.domain.ledger.RefundMatcher.Reason.SAME_MERCHANT, com.pocketzero.domain.ledger.RefundMatcher.Reason.SAME_ACCOUNT)),
                            RefundMatcherCandidate(purchase.copy(id = "p2", amountMinor = 1_000_00, occurredAt = purchase.occurredAt - 2 * 86_400_000L), listOf(com.pocketzero.domain.ledger.RefundMatcher.Reason.SAME_MERCHANT)),
                        ),
                    ),
                    com.pocketzero.presentation.review.RefundItem(other, emptyList()),
                ),
                categories,
            ),
            {}, {}, { _, _ -> }, {},
        )
    }

    private fun RefundMatcherCandidate(p: Transaction, r: List<com.pocketzero.domain.ledger.RefundMatcher.Reason>) =
        com.pocketzero.domain.ledger.RefundMatcher.Candidate(p, r, p.amountMinor, 0)

    /** "Why this category?" under the category row. */
    @Test fun detailWhy() = capture("detail_why") {
        Column {
            val t = tx("w", 450_00, "Sharma Pharmacy", com.pocketzero.domain.categorization.CategoryIds.HEALTHCARE, TransactionType.EXPENSE, 10, 12, 0)
                .copy(decisionMethod = "MERCHANT_KEYWORD", decisionDetail = "pharmacy")
            com.pocketzero.presentation.components.SettingRow("Category", value = "Healthcare")
            com.pocketzero.presentation.detail.WhyThis(t, "Healthcare")
            val r = t.copy(type = com.pocketzero.domain.models.TransactionType.REFUND, decisionMethod = "USER", linkedTransactionId = null)
            com.pocketzero.presentation.components.SettingRow("Category", value = "Healthcare")
            com.pocketzero.presentation.detail.WhyThis(r, "Healthcare")
        }
    }

    @Test fun onboarding() = capture("onboarding") { OnboardingSlides(onDone = {}) }
}
