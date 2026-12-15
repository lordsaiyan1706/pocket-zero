package com.pocketzero.presentation.insights

import com.pocketzero.data.preferences.spendingRules
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pocketzero.data.preferences.SettingsRepository
import com.pocketzero.data.repositories.CategoryRepository
import com.pocketzero.data.repositories.TransactionRepository
import com.pocketzero.domain.insights.AnomalyResult
import com.pocketzero.domain.insights.CategoryChange
import com.pocketzero.domain.insights.InsightsCalculator
import com.pocketzero.domain.insights.MonthForecast
import com.pocketzero.domain.insights.MonthOverview
import com.pocketzero.domain.insights.SpendingAnalytics
import com.pocketzero.domain.insights.SpendingBehaviour
import com.pocketzero.domain.insights.SpendingPace
import kotlinx.coroutines.launch
import com.pocketzero.domain.insights.PeriodSummary
import com.pocketzero.domain.insights.SpendingRules
import com.pocketzero.domain.models.Category
import com.pocketzero.domain.recurring.RecurringDetector
import com.pocketzero.domain.recurring.RecurringPattern
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import javax.inject.Inject

data class InsightsState(
    val loading: Boolean = true,
    val month: YearMonth = YearMonth.now(),
    val isCurrentMonth: Boolean = true,
    val currency: String = "INR",
    val summary: PeriodSummary? = null,
    val previous: PeriodSummary? = null,
    val trend: List<Pair<YearMonth, Long>> = emptyList(),
    val recurring: List<RecurringPattern> = emptyList(),
    val observations: List<String> = emptyList(),
    val categories: Map<String, Category> = emptyMap(),
    val shared: com.pocketzero.domain.splits.PersonalAccounting.SharedSummary? = null,
    val overview: MonthOverview? = null,
    /** Current month only. */
    val forecast: MonthForecast? = null,
    /** Current month only. */
    val pace: SpendingPace? = null,
    val anomalies: AnomalyResult? = null,
    val categoryChanges: List<CategoryChange> = emptyList(),
    val behaviour: SpendingBehaviour? = null,
    val smallThresholdMinor: Long = 200_00,
    val merchants: com.pocketzero.domain.insights.MerchantInsights? = null,
    val recurringInsights: com.pocketzero.domain.insights.RecurringInsights? = null,
    val health: com.pocketzero.domain.insights.FinancialHealth? = null,
    val essentialCategories: Set<String> = com.pocketzero.domain.insights.EssentialCategories.DEFAULT,
    val dismissedRecurringCount: Int = 0,
    val recap: com.pocketzero.domain.insights.Recap? = null,
    /** Null when hidden or when there isn't enough data. */
    val personality: com.pocketzero.domain.insights.PersonalityResult? = null,
    val showPersonality: Boolean = true,
    /** The period shown: a calendar month by default, or the user's cycle (e.g. 28 Nov – 27 Dec). */
    val cycle: com.pocketzero.domain.insights.Cycle = com.pocketzero.domain.insights.Cycle.of(month),
    /** Credit card bills paid this cycle and whether card purchases are captured; null without bills. */
    val cardBills: com.pocketzero.domain.insights.CardBills? = null,
    /** The cycle as a calendar of daily spending. */
    val calendar: com.pocketzero.domain.insights.SpendingCalendar? = null,
    /** Spending and refunds on each day of the cycle, newest first, for the calendar's day view. */
    val dayItems: Map<LocalDate, List<com.pocketzero.domain.models.Transaction>> = emptyMap(),
)

@HiltViewModel
class InsightsViewModel @Inject constructor(
    private val transactions: TransactionRepository,
    private val settings: SettingsRepository,
    categories: CategoryRepository,
    private val calculator: InsightsCalculator,
    private val recurringDetector: RecurringDetector,
    private val analytics: SpendingAnalytics,
    private val intelligence: com.pocketzero.domain.insights.Intelligence,
    private val recapGenerator: com.pocketzero.domain.insights.RecapGenerator,
    private val personalityClassifier: com.pocketzero.domain.insights.PersonalityClassifier,
    splits: com.pocketzero.data.repositories.SplitsRepository,
) : ViewModel() {
    private val splitsSnapshot = splits.snapshot
    private val zone = ZoneId.systemDefault()
    /** Any date in the selected cycle; cycles are resolved with the user's calendar on every update. */
    private val selected = MutableStateFlow(LocalDate.now(zone))

    fun previousMonth() { selected.value = state.value.cycle.start.minusDays(1) }
    fun nextMonth() {
        val next = state.value.cycle.endInclusive.plusDays(1)
        if (!next.isAfter(LocalDate.now(zone))) selected.value = next
    }
    fun setSmallThreshold(minor: Long) = viewModelScope.launch { settings.setSmallPurchaseMinor(minor) }

    /** Confirms a detected recurring payment by marking its latest charge as recurring (as on the detail screen). */
    fun confirmRecurring(item: com.pocketzero.domain.insights.RecurringItem) = viewModelScope.launch {
        item.pattern.transactionIds.lastOrNull()?.let { transactions.setRecurring(it, true) }
    }

    /** "Not recurring": hidden from recurring payments, forecasts and fixed costs; manual marks are cleared. */
    fun dismissRecurring(item: com.pocketzero.domain.insights.RecurringItem) = viewModelScope.launch {
        settings.dismissRecurring(com.pocketzero.domain.insights.Intelligence.key(item.pattern))
        if (item.confirmed) item.pattern.transactionIds.forEach { transactions.setRecurring(it, false) }
    }

    fun setCountCardBills(v: Boolean) = viewModelScope.launch { settings.setCountCardBills(v) }
    fun setShowPersonality(v: Boolean) = viewModelScope.launch { settings.setShowPersonality(v) }
    fun restoreDismissedRecurring() = viewModelScope.launch { settings.restoreDismissedRecurring() }
    fun setEssentialCategories(ids: Set<String>) = viewModelScope.launch { settings.setEssentialCategories(ids) }
    fun setSavingsBalance(minor: Long?) = viewModelScope.launch { settings.setSavingsBalance(minor) }

    private val history = transactions.observeSince(
        YearMonth.now(zone).minusMonths(15).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli(),
    )

    val state: StateFlow<InsightsState> = combine(history, selected, settings.settings, categories.categories, splitsSnapshot) { realTxs, anchor, s, cats, shared ->
        val txs = com.pocketzero.domain.splits.PersonalAccounting.effectiveTransactions(realTxs, shared.expenses, shared.settlements, shared.me?.id)
        val today = LocalDate.now(zone)
        val rules = s.spendingRules()
        val calendar = com.pocketzero.domain.insights.Cycles.calendar(s.cycleMode, s.cycleStartDay, s.salarySource, realTxs, today, zone)
        val cycle = calendar.cycleOf(minOf(anchor, today))
        val month = cycle.labelMonth
        val isCurrent = today in cycle
        val summary = calculator.cycle(txs, cycle, today, rules)
        // The current cycle is compared with the same days of the previous one; past cycles with the whole previous cycle.
        val previous = calculator.previousCycleComparable(txs, cycle, calendar, today, rules)
        // Payments the user dismissed as "not recurring" are left out everywhere below.
        val recurring = recurringDetector.detect(realTxs).filter { com.pocketzero.domain.insights.Intelligence.key(it) !in s.dismissedRecurring }
        val recurringInsights = intelligence.recurring(recurring, realTxs, today, s.dismissedRecurring)
        val essential = s.essentialCategories ?: com.pocketzero.domain.insights.EssentialCategories.DEFAULT
        val catMap = cats.associateBy { it.id }
        val forecast = if (isCurrent) analytics.forecast(txs, today, rules, recurring, calendar) else null
        val pace = if (isCurrent) analytics.pace(txs, today, rules, calendar) else null
        val categoryChanges = analytics.categoryChanges(txs, cycle, today, rules, calendar)
        val anomalies = analytics.anomalies(txs, cycle, rules, recurring)
        val behaviour = analytics.behaviour(txs, cycle, today, rules, s.smallPurchaseMinor)
        val merchants = intelligence.merchants(txs, cycle, today, rules, calendar)
        val monthStart = cycle.start.atStartOfDay(zone).toInstant().toEpochMilli()
        InsightsState(
            loading = false,
            month = month,
            isCurrentMonth = isCurrent,
            currency = s.currency,
            summary = summary,
            previous = previous,
            trend = calculator.trendCycles(txs, cycle, calendar, 6, rules).map { it.first.labelMonth to it.second.spentMinor },
            recurring = recurring,
            observations = calculator.observations(
                summary, previous, if (isCurrent) recurring else emptyList(), catMap.mapValues { it.value.name }, monthStart,
                includeTotalChange = pace == null, skipCategories = categoryChanges.map { it.categoryId }.toSet(),
            ),
            categories = catMap,
            shared = com.pocketzero.domain.splits.PersonalAccounting.summary(
                shared.expenses, shared.settlements, shared.me?.id,
                com.pocketzero.domain.splits.PersonalAccounting.Period(monthStart, cycle.endInclusive.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1),
                s.currency,
            ).takeIf { it.paidForOthersMinor + it.othersPaidForYouMinor + it.settlementsPaidMinor + it.settlementsReceivedMinor > 0 },
            overview = analytics.overview(summary, cycle, today, s.monthlyBudgetMinor, forecast),
            forecast = forecast,
            pace = pace,
            anomalies = anomalies,
            categoryChanges = categoryChanges,
            behaviour = behaviour,
            smallThresholdMinor = s.smallPurchaseMinor,
            merchants = merchants,
            recurringInsights = recurringInsights,
            health = intelligence.health(txs, cycle, today, rules, summary, recurringInsights, essential, s.savingsBalanceMinor, calendar),
            essentialCategories = essential,
            dismissedRecurringCount = s.dismissedRecurring.size,
            recap = recapGenerator.recap(
                com.pocketzero.domain.insights.RecapInputs(
                    cycle = cycle, today = today, currency = s.currency, summary = summary, previous = previous,
                    previousCovered = analytics.historyCycles(txs, cycle, calendar, 1).isNotEmpty(), categoryChanges = categoryChanges,
                    anomalies = anomalies.anomalies, merchants = merchants, behaviour = behaviour, recurring = recurringInsights,
                    categoryNames = catMap.mapValues { it.value.name },
                ),
            ),
            personality = if (s.showPersonality) personalityClassifier.classify(txs, today, rules, recurring) else null,
            showPersonality = s.showPersonality,
            cycle = cycle,
            cardBills = analytics.cardBills(realTxs, cycle, today, rules),
            calendar = com.pocketzero.domain.insights.SpendingCalendars.build(
                summary.daily, cycle, today, java.time.temporal.WeekFields.of(java.util.Locale.getDefault()).firstDayOfWeek,
            ),
            dayItems = txs.asSequence()
                .filter { rules.isSpending(it) || rules.isRefund(it) }
                .map { java.time.Instant.ofEpochMilli(it.occurredAt).atZone(zone).toLocalDate() to it }
                .filter { it.first in cycle }
                .groupBy({ it.first }, { it.second })
                .mapValues { (_, l) -> l.sortedByDescending { it.occurredAt } },
        )
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), InsightsState())
}
