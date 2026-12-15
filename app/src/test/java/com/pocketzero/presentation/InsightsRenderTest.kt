package com.pocketzero.presentation

import com.pocketzero.presentation.insights.SpendingCalendarView
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.pocketzero.domain.categorization.DefaultCategories
import com.pocketzero.domain.insights.InsightsCalculator
import com.pocketzero.domain.insights.SpendingAnalytics
import com.pocketzero.domain.insights.SpendingRules
import com.pocketzero.domain.models.PaymentMethod
import com.pocketzero.domain.models.ReviewStatus
import com.pocketzero.domain.models.SourceType
import com.pocketzero.domain.models.TimeSource
import com.pocketzero.domain.models.Transaction
import com.pocketzero.domain.models.TransactionType
import com.pocketzero.domain.recurring.RecurringDetector
import com.pocketzero.presentation.insights.BehaviourSection
import com.pocketzero.presentation.insights.InsightsContent
import com.pocketzero.presentation.insights.InsightsState
import com.pocketzero.presentation.insights.OverviewDetails
import com.pocketzero.presentation.insights.SmartInsights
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
import java.time.YearMonth
import java.time.ZoneId

/** Renders the upgraded Insights with three months of history: build/screens/insights_*.png. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class)
class InsightsRenderTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val zone = ZoneId.of("Asia/Kolkata")
    private var n = 0

    private fun t(date: LocalDate, amount: Long, merchant: String?, category: String, type: TransactionType = TransactionType.EXPENSE): Transaction {
        val at = date.atTime(13, 0).atZone(zone).toInstant().toEpochMilli()
        return Transaction("x${n++}", amount, "INR", merchant, merchant?.lowercase(), category, type, PaymentMethod.UPI, at, TimeSource.NOTIFICATION_TIME,
            null, null, "com.google.android.apps.nbu.paisa.user", null, SourceType.UPI_APP, null, 1.0, false, true, ReviewStatus.CONFIRMED, false, null, null, at, at)
    }

    private lateinit var allTxs: List<Transaction>
    private var recurringInsights: com.pocketzero.domain.insights.RecurringInsights? = null

    private fun state(): InsightsState {
        val today = LocalDate.of(2026, 12, 18)
        val month = YearMonth.from(today)
        val txs = buildList {
            for (m in listOf(YearMonth.of(2026, 9), YearMonth.of(2026, 10), YearMonth.of(2026, 11))) {
                add(t(m.atDay(1), 22_000_00, "Landlord", "rent"))
                add(t(m.atDay(1), 85_000_00, "Acme Technologies", "income", TransactionType.INCOME))
                add(t(m.atDay(12), 649_00, "Netflix", "subscriptions"))
                listOf(2, 9, 16, 23, 30).filter { it <= m.lengthOfMonth() }.forEach { add(t(m.atDay(it), 150_00, "Milk Basket", "groceries")) }
                for (d in 1..m.lengthOfMonth()) {
                    add(t(m.atDay(d), (180 + (d * 37 + m.monthValue * 53) % 260) * 100L, "Swiggy", "food"))
                    if (m.atDay(d).dayOfWeek.value >= 6) add(t(m.atDay(d), (900 + d * 23) * 100L, "Mall ${d % 5}", "shopping"))
                    if (d % 3 == 0) add(t(m.atDay(d), (200 + (d * 13 + m.monthValue * 7) % 90) * 100L, "Uber", "transport"))
                }
            }
            add(t(month.atDay(1), 22_000_00, "Landlord", "rent"))
            add(t(month.atDay(1), 85_000_00, "Acme Technologies", "income", TransactionType.INCOME))
            for (d in 1..today.dayOfMonth) {
                add(t(month.atDay(d), (120 + (d * 41) % 300) * 100L, if (d % 2 == 0) "Zomato" else "Chai Point", "food"))
                if (month.atDay(d).dayOfWeek.value >= 6) add(t(month.atDay(d), (1_100 + d * 31) * 100L, "Mall ${d % 5}", "shopping"))
                if (d % 3 == 0) add(t(month.atDay(d), (210 + d * 3) * 100L, "Uber", "transport"))
            }
            add(t(month.atDay(9), 42_000_00, "Croma", "shopping"))
            add(t(month.atDay(12), 799_00, "Netflix", "subscriptions"))
            listOf(7, 14).forEach { add(t(month.atDay(it), 150_00, "Milk Basket", "groceries")) }
            listOf(4 to 640_00L, 15 to 1_180_00L).forEach { (d, a) -> add(t(month.atDay(d), a, "Swiggy", "food")) }
            add(t(month.atDay(11), 1_200_00, "Croma", "shopping", TransactionType.REFUND))
        }
        allTxs = txs
        val rules = SpendingRules("INR", true)
        val intel = com.pocketzero.domain.insights.Intelligence(zone)
        val calc = InsightsCalculator(zone)
        val analytics = SpendingAnalytics(zone)
        val summary = calc.month(txs, month, today, rules)
        val previous = calc.previousMonthToDate(txs, today, rules)
        val recurring = RecurringDetector(zone).detect(txs)
        val categories = DefaultCategories.all.associateBy { it.id }
        val forecast = analytics.forecast(txs, today, rules, recurring)
        return InsightsState(
            loading = false, month = month, isCurrentMonth = true, summary = summary, previous = previous,
            trend = calc.trend(txs, month, 6, rules).map { it.first to it.second.spentMinor }, recurring = recurring,
            observations = calc.observations(summary, previous, recurring, categories.mapValues { it.value.name }, month.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli(),
                includeTotalChange = false, skipCategories = analytics.categoryChanges(txs, month, today, rules).map { it.categoryId }.toSet()),
            categories = categories,
            overview = analytics.overview(summary, month, today, 1_20_000_00, forecast), forecast = forecast,
            pace = analytics.pace(txs, today, rules), anomalies = analytics.anomalies(txs, month, rules, recurring),
            categoryChanges = analytics.categoryChanges(txs, month, today, rules),
            behaviour = analytics.behaviour(txs, month, today, rules, 200_00),
            merchants = intel.merchants(txs, month, today, rules),
            recurringInsights = intel.recurring(recurring, txs, today, emptySet()).also { recurringInsights = it },
            health = intel.health(txs, month, today, rules, summary, intel.recurring(recurring, txs, today, emptySet()),
                com.pocketzero.domain.insights.EssentialCategories.DEFAULT, 3_00_000_00),
        )
    }

    private fun capture(name: String, content: @Composable () -> Unit) {
        compose.mainClock.autoAdvance = false
        val dark = mutableStateOf(true)
        compose.setContent { PocketZeroTheme(darkTheme = dark.value) { Box(Modifier.fillMaxSize().background(Pz.colors.background)) { content() } } }
        for (d in listOf(true, false)) {
            compose.runOnUiThread { dark.value = d }; androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            repeat(25) { compose.mainClock.advanceTimeBy(100) }
            val view = compose.activity.window.decorView
            val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(bmp))
            File(File("build/screens").apply { mkdirs() }, if (d) "$name.png" else "${name}_light.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test @Config(qualifiers = "w411dp-h2600dp-xhdpi") fun phase2() {
        val s = state()
        capture("insights_phase2") {
            Column {
                com.pocketzero.presentation.insights.MerchantsSection(s, com.pocketzero.presentation.insights.InsightsActions())
                com.pocketzero.presentation.insights.HealthSection(s, com.pocketzero.presentation.insights.InsightsActions(), initiallyOpen = true)
                com.pocketzero.presentation.insights.RecurringSection(s, com.pocketzero.presentation.insights.InsightsActions())
            }
        }
    }

    private fun recapFor(month: YearMonth, s: InsightsState): com.pocketzero.domain.insights.Recap {
        val today = LocalDate.of(2026, 12, 18)
        val rules = SpendingRules("INR", true)
        val calc = InsightsCalculator(zone); val analytics = SpendingAnalytics(zone); val intel = com.pocketzero.domain.insights.Intelligence(zone)
        val current = YearMonth.from(today) == month
        val summary = calc.month(allTxs, month, today, rules)
        val recurring = RecurringDetector(zone).detect(allTxs)
        return com.pocketzero.domain.insights.RecapGenerator { m, c -> com.pocketzero.utils.Formatters.money(m, c, decimals = false) }.recap(
            com.pocketzero.domain.insights.RecapInputs(
                com.pocketzero.domain.insights.Cycle.of(month), today, "INR", summary, if (current) calc.previousMonthToDate(allTxs, today, rules) else calc.month(allTxs, month.minusMonths(1), today, rules),
                analytics.historyMonths(allTxs, month, 1).isNotEmpty(), analytics.categoryChanges(allTxs, month, today, rules),
                analytics.anomalies(allTxs, month, rules, recurring).anomalies, intel.merchants(allTxs, month, today, rules),
                analytics.behaviour(allTxs, month, today, rules, 200_00), intel.recurring(recurring, allTxs, today, emptySet()),
                s.categories.mapValues { it.value.name },
            ),
        )
    }

    @Test @Config(qualifiers = "w411dp-h1700dp-xhdpi") fun recap() {
        val s = state()
        val personality = com.pocketzero.domain.insights.PersonalityClassifier(zone).classify(allTxs, LocalDate.of(2026, 12, 18), SpendingRules("INR", true), RecurringDetector(zone).detect(allTxs))
        val nov = s.copy(recap = recapFor(YearMonth.of(2026, 11), s), personality = personality)
        val dec = s.copy(recap = recapFor(YearMonth.of(2026, 12), s), showPersonality = false)
        capture("insights_recap") {
            Column {
                com.pocketzero.presentation.insights.RecapSection(nov, com.pocketzero.presentation.insights.InsightsActions())
                com.pocketzero.presentation.insights.RecapSection(dec, com.pocketzero.presentation.insights.InsightsActions())
            }
        }
    }

    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun cardWarning() {
        val s = state().copy(cardBills = com.pocketzero.domain.insights.CardBills(97_155_00, 1, 0, false), observations = emptyList())
        capture("insights_card_warning") { Column { SmartInsights(s, {}) } }
    }

    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun merchant() {
        val s = state()
        val today = LocalDate.of(2026, 12, 18)
        val detail = com.pocketzero.domain.insights.Intelligence(zone).merchantDetail(allTxs, "swiggy", today, SpendingRules("INR", true))
        val ui = com.pocketzero.presentation.insights.MerchantUiState(
            loading = false, detail = detail, transactions = allTxs.filter { it.merchantKey == "swiggy" }.sortedByDescending { it.occurredAt }, categories = s.categories,
        )
        capture("merchant") { com.pocketzero.presentation.insights.MerchantContent(ui, {}, {}) }
    }

    /** The spending calendar for a cycle that runs 28 Nov – 27 Dec, with a few no-spend days. */
    @Test @Config(qualifiers = "w411dp-h1100dp-xxhdpi") fun calendar() {
        val s = state()
        val today = LocalDate.of(2026, 12, 18)
        val cycle = com.pocketzero.domain.insights.Cycle(LocalDate.of(2026, 11, 28), LocalDate.of(2026, 12, 27))
        val quiet = setOf(5, 6, 13).map { LocalDate.of(2026, 12, it) }.toSet()
        val txs = allTxs.filter { java.time.Instant.ofEpochMilli(it.occurredAt).atZone(zone).toLocalDate() !in quiet }
        val summary = InsightsCalculator(zone).cycle(txs, cycle, today, SpendingRules("INR", true))
        val cal = com.pocketzero.domain.insights.SpendingCalendars.build(summary.daily, cycle, today, java.time.DayOfWeek.MONDAY)
        val items = txs.filter { it.type == TransactionType.EXPENSE }.groupBy { java.time.Instant.ofEpochMilli(it.occurredAt).atZone(zone).toLocalDate() }
        capture("insights_calendar") {
            Column(Modifier.padding(20.dp)) {
                SpendingCalendarView(cal, items, "INR", s.categories, {})
            }
        }
    }

    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun top() { val s = state(); capture("insights_top") { InsightsContent(s, {}, {}) } }

    @Test @Config(qualifiers = "w411dp-h2600dp-xhdpi") fun sections() {
        val s = state()
        capture("insights_sections") { Column { OverviewDetails(s); SmartInsights(s, {}); BehaviourSection(s, {}, initiallyOpen = true) } }
    }
}
