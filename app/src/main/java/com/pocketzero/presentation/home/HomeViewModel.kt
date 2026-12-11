package com.pocketzero.presentation.home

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
    val categories: Map<String, Category> = emptyMap(),
    val pendingReview: Int = 0,
    val automation: AutomationUi = AutomationUi(),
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
    settings: SettingsRepository,
    state: AutomationState,
    private val insights: InsightsCalculator,
) : AndroidViewModel(app) {

    private val zone = ZoneId.systemDefault()
    private val refresh = MutableStateFlow(0)
    private val access = MutableStateFlow(NotificationAccess.isGranted(app))

    fun onResume() {
        access.value = NotificationAccess.isGranted(getApplication())
        refresh.value++
    }

    private val window = refresh.flatMapLatest {
        val today = LocalDate.now(zone)
        val start = YearMonth.from(today).minusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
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
        combine(window, balance) { a, b -> a to b },
        settings.settings,
        categories.categories,
        transactions.observeReviewCount(),
        automation,
    ) { (txs, bal), s, cats, review, auto ->
        val today = LocalDate.now(zone)
        val rules = SpendingRules(s.currency, s.countCashAsSpending)
        HomeUiState(
            loading = false,
            today = today,
            currency = s.currency,
            month = insights.month(txs, YearMonth.from(today), today, rules),
            previousToDate = insights.previousMonthToDate(txs, today, rules),
            budgetMinor = s.monthlyBudgetMinor,
            estimatedBalanceMinor = bal,
            recent = txs.take(8),
            categories = cats.associateBy { it.id },
            pendingReview = review,
            automation = auto,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())
}
