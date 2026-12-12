package com.pocketzero.presentation.insights

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pocketzero.data.preferences.SettingsRepository
import com.pocketzero.data.repositories.CategoryRepository
import com.pocketzero.data.repositories.TransactionRepository
import com.pocketzero.domain.insights.InsightsCalculator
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
)

@HiltViewModel
class InsightsViewModel @Inject constructor(
    transactions: TransactionRepository,
    settings: SettingsRepository,
    categories: CategoryRepository,
    private val calculator: InsightsCalculator,
    private val recurringDetector: RecurringDetector,
    splits: com.pocketzero.data.repositories.SplitsRepository,
) : ViewModel() {
    private val splitsSnapshot = splits.snapshot
    private val zone = ZoneId.systemDefault()
    private val selected = MutableStateFlow(YearMonth.now(zone))

    fun previousMonth() { selected.value = selected.value.minusMonths(1) }
    fun nextMonth() { if (selected.value < YearMonth.now(zone)) selected.value = selected.value.plusMonths(1) }

    private val history = transactions.observeSince(
        YearMonth.now(zone).minusMonths(14).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli(),
    )

    val state: StateFlow<InsightsState> = combine(history, selected, settings.settings, categories.categories, splitsSnapshot) { realTxs, month, s, cats, shared ->
        val txs = com.pocketzero.domain.splits.PersonalAccounting.effectiveTransactions(realTxs, shared.expenses, shared.settlements, shared.me?.id)
        val today = LocalDate.now(zone)
        val rules = SpendingRules(s.currency, s.countCashAsSpending)
        val isCurrent = month == YearMonth.from(today)
        val summary = calculator.month(txs, month, today, rules)
        // Current month is compared with the same days of last month; past months with the whole previous month.
        val previous = if (isCurrent) calculator.previousMonthToDate(txs, today, rules)
        else calculator.month(txs, month.minusMonths(1), today, rules)
        val recurring = recurringDetector.detect(realTxs)
        val catMap = cats.associateBy { it.id }
        val monthStart = month.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        InsightsState(
            loading = false,
            month = month,
            isCurrentMonth = isCurrent,
            currency = s.currency,
            summary = summary,
            previous = previous,
            trend = calculator.trend(txs, month, 6, rules).map { it.first to it.second.spentMinor },
            recurring = recurring,
            observations = calculator.observations(summary, previous, if (isCurrent) recurring else emptyList(), catMap.mapValues { it.value.name }, monthStart),
            categories = catMap,
            shared = com.pocketzero.domain.splits.PersonalAccounting.summary(
                shared.expenses, shared.settlements, shared.me?.id,
                com.pocketzero.domain.splits.PersonalAccounting.Period(monthStart, month.atEndOfMonth().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1),
                s.currency,
            ).takeIf { it.paidForOthersMinor + it.othersPaidForYouMinor + it.settlementsPaidMinor + it.settlementsReceivedMinor > 0 },
        )
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), InsightsState())
}
