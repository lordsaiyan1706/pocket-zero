package com.pocketzero.presentation.home

import com.pocketzero.data.preferences.spendingRules
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pocketzero.data.preferences.SettingsRepository
import com.pocketzero.data.repositories.CategoryRepository
import com.pocketzero.data.repositories.DuplicateRepository
import com.pocketzero.data.repositories.TransactionRepository
import com.pocketzero.domain.insights.InsightsCalculator
import com.pocketzero.domain.insights.PeriodSummary
import com.pocketzero.domain.insights.SpendingRules
import com.pocketzero.domain.models.Category
import com.pocketzero.domain.models.Transaction
import com.pocketzero.notification.AutomationState
import com.pocketzero.notification.NotificationAccess
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import javax.inject.Inject

data class AutomationUi(
    val accessGranted: Boolean = false,
    val enabled: Boolean = true,
    val connected: Boolean = false,
    val processing: Boolean = false,
    val capturedThisMonth: Int = 0,
    val duplicatesPrevented: Int = 0,
    val lastDetectionAt: Long? = null,
) {
    val active: Boolean get() = accessGranted && enabled
}

data class HomeUiState(
    val loading: Boolean = true,
    val today: LocalDate = LocalDate.now(),
    val currency: String = "INR",
    val month: PeriodSummary? = null,
    val previousToDate: PeriodSummary? = null,
    val budgetMinor: Long? = null,
    /** Starting balance plus recorded flows since it was set. Only shown when the user gave a starting balance. */
    val estimatedBalanceMinor: Long? = null,
    val recent: List<Transaction> = emptyList(),
    val badges: Map<String, String> = emptyMap(),
    val categories: Map<String, Category> = emptyMap(),
    val pendingReview: Int = 0,
    val automation: AutomationUi = AutomationUi(),
    /** The current spending cycle (calendar month unless the user chose another start). */
    val cycle: com.pocketzero.domain.insights.Cycle = com.pocketzero.domain.insights.Cycle.of(YearMonth.from(today)),
    /** Suggest an SMS history scan (until done or dismissed). */
    val showSmsPrompt: Boolean = false,
) {
    /** Percentage change vs the same days of last month; null when there is nothing to compare. */
    val changePercent: Int?
        get() {
            val prev = previousToDate?.spentMinor ?: return null
            val cur = month?.spentMinor ?: return null
            if (prev == 0L) return null
            return InsightsCalculator.percentChange(prev, cur)
        }
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HomeViewModel @Inject constructor(
    app: Application,
    transactions: TransactionRepository,
    duplicates: DuplicateRepository,
    categories: CategoryRepository,
    private val settings: SettingsRepository,
    state: AutomationState,
    private val insights: InsightsCalculator,
    splits: com.pocketzero.data.repositories.SplitsRepository,
) : AndroidViewModel(app) {
    private val splitsSnapshot = splits.snapshot

    private val zone = ZoneId.systemDefault()
    private val refresh = MutableStateFlow(0)
    private val access = MutableStateFlow(NotificationAccess.isGranted(app))

    fun dismissSmsPrompt() = viewModelScope.launch { settings.setSmsPromptDismissed(true) }

    fun onResume() {
        access.value = NotificationAccess.isGranted(getApplication())
        refresh.value++
    }

    private val window = refresh.flatMapLatest {
        val today = LocalDate.now(zone)
        // Three months back: enough for the current and previous cycle whatever day they start, and recent salaries.
        val start = YearMonth.from(today).minusMonths(3).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        transactions.observeSince(start)
    }

    private val monthStart: Long get() = YearMonth.now(zone).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()

    private val automation = combine(
        access,
        settings.settings,
        state.listenerConnected,
        state.processing,
        combine(
            transactions.observeAutoCapturedSince(monthStart),
            duplicates.observePreventedSince(monthStart),
            transactions.observeLastAutoCapture(),
        ) { a, b, c -> Triple(a, b, c) },
    ) { granted, s, connected, processing, counts ->
        AutomationUi(granted, s.automationEnabled, connected, processing, counts.first, counts.second, counts.third)
    }

    private val balance = settings.settings.flatMapLatest { s ->
        val start = s.startingBalanceMinor
        val at = s.startingBalanceAt
        if (start == null || at == null) kotlinx.coroutines.flow.flowOf(null)
        else transactions.observeNetFlowSince(s.currency, at).map { start + it }
    }

    val ui: StateFlow<HomeUiState> = combine(
        combine(window, balance, splitsSnapshot) { a, b, c -> Triple(a, b, c) },
        settings.settings,
        categories.categories,
        transactions.observeReviewCount(),
        automation,
    ) { (txs, bal, shared), s, cats, review, auto ->
        // Split payments count only your share; settlement payments aren't spending (see PersonalAccounting).
        val effective = com.pocketzero.domain.splits.PersonalAccounting.effectiveTransactions(txs, shared.expenses, shared.settlements, shared.me?.id)
        val today = LocalDate.now(zone)
        val rules = s.spendingRules()
        val calendar = com.pocketzero.domain.insights.Cycles.calendar(s.cycleMode, s.cycleStartDay, s.salarySource, txs, today, zone)
        val cycle = calendar.cycleOf(today)
        HomeUiState(
            loading = false,
            today = today,
            currency = s.currency,
            month = insights.cycle(effective, cycle, today, rules),
            previousToDate = insights.previousCycleComparable(effective, cycle, calendar, today, rules),
            cycle = cycle,
            showSmsPrompt = s.onboardingComplete && s.smsScannedUpTo == null && !s.smsPromptDismissed,
            budgetMinor = s.monthlyBudgetMinor,
            estimatedBalanceMinor = bal,
            recent = txs.take(8),
            badges = shared.expenses.mapNotNull { e -> e.sourceTransactionId?.let { it to ((e.groupId?.let { g -> shared.groupsById[g]?.name } ?: "Friends") + " · Split (${e.shares.size})") } }.toMap() +
                shared.settlements.mapNotNull { st -> st.linkedTransactionId?.let { it to "Settlement" } }.toMap(),
            categories = cats.associateBy { it.id },
            pendingReview = review,
            automation = auto,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())
}
