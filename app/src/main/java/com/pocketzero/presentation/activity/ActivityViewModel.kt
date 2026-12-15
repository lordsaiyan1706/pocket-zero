package com.pocketzero.presentation.activity

import com.pocketzero.data.repositories.MethodFilter
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.insertSeparators
import androidx.paging.map
import com.pocketzero.data.repositories.ActivityFilter
import com.pocketzero.data.repositories.ActivityKind
import com.pocketzero.data.repositories.CategoryRepository
import com.pocketzero.data.repositories.TransactionRepository
import com.pocketzero.domain.models.Category
import com.pocketzero.domain.models.Transaction
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import javax.inject.Inject

sealed interface ActivityItem {
    data class Header(val date: LocalDate) : ActivityItem
    data class Row(val tx: Transaction) : ActivityItem
}

enum class DatePreset(val label: String) { ALL("All time"), THIS_MONTH("This month"), LAST_MONTH("Last month"), LAST_90("Last 90 days"), THIS_YEAR("This year") }

data class ActivityControls(
    val filter: ActivityFilter = ActivityFilter(),
    /** Null for a custom range (e.g. one month opened from Insights). */
    val datePreset: DatePreset? = DatePreset.ALL,
    val minAmountText: String = "",
    val maxAmountText: String = "",
)

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@HiltViewModel
class ActivityViewModel @Inject constructor(
    private val repo: TransactionRepository,
    categories: CategoryRepository,
    splits: com.pocketzero.data.repositories.SplitsRepository,
) : ViewModel() {
    val splitsSnapshot: StateFlow<com.pocketzero.data.repositories.SplitsSnapshot?> = splits.snapshot.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Labels for personal transactions that were split or recorded as settlements. */
    val badges: StateFlow<Map<String, String>> = splits.snapshot.map { snap ->
        val m = HashMap<String, String>()
        snap.expenses.forEach { e -> e.sourceTransactionId?.let { m[it] = (e.groupId?.let { g -> snap.groupsById[g]?.name } ?: "Friends") + " · Split (${e.shares.size})" } }
        snap.settlements.forEach { st -> st.linkedTransactionId?.let { m[it] = "Settlement · " + snap.name(if (st.fromPersonId == snap.me?.id) st.toPersonId else st.fromPersonId) } }
        m
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    private val zone = ZoneId.systemDefault()
    private val _controls = MutableStateFlow(ActivityControls())
    val controls: StateFlow<ActivityControls> = _controls.asStateFlow()

    val categories: StateFlow<List<Category>> = categories.categories.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val sources: StateFlow<List<String>> = repo.observeSourceCounts()
        .map { list -> list.mapNotNull { it.sourcePackage } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val paymentApps: StateFlow<List<String>> = repo.observePaymentApps()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val items: Flow<PagingData<ActivityItem>> = _controls
        .map { it.filter }
        .debounce(200)
        .flatMapLatest { repo.paged(it) }
        .map { page ->
            page.map<Transaction, ActivityItem> { ActivityItem.Row(it) }
                .insertSeparators { before, after ->
                    val a = (after as? ActivityItem.Row)?.tx ?: return@insertSeparators null
                    val dateAfter = Instant.ofEpochMilli(a.occurredAt).atZone(zone).toLocalDate()
                    val dateBefore = (before as? ActivityItem.Row)?.tx?.let { Instant.ofEpochMilli(it.occurredAt).atZone(zone).toLocalDate() }
                    if (dateBefore != dateAfter) ActivityItem.Header(dateAfter) else null
                }
        }
        .cachedIn(viewModelScope)

    fun setInitialKind(kind: ActivityKind?) {
        if (kind != null) _controls.update { it.copy(filter = it.filter.copy(kind = kind)) }
    }

    private var initialFilterApplied = false

    /**
     * Opens filtered to one category and period (from Insights; dates inclusive). Applied once, so the user's later
     * changes stick. A calendar month matching "This month" or "Last month" selects that preset.
     */
    fun setInitialFilter(categoryId: String?, from: LocalDate?, to: LocalDate?) {
        if (initialFilterApplied || (categoryId == null && from == null)) return
        initialFilterApplied = true
        _controls.update {
            val current = YearMonth.now(zone)
            val month = if (from != null && to != null && from.dayOfMonth == 1 && to == YearMonth.from(from).atEndOfMonth()) YearMonth.from(from) else null
            it.copy(
                datePreset = when {
                    from == null -> it.datePreset
                    month == current -> DatePreset.THIS_MONTH
                    month == current.minusMonths(1) -> DatePreset.LAST_MONTH
                    else -> null
                },
                filter = it.filter.copy(
                    categoryIds = categoryId?.let { c -> setOf(c) } ?: it.filter.categoryIds,
                    from = from?.atStartOfDay(zone)?.toInstant()?.toEpochMilli() ?: it.filter.from,
                    to = to?.plusDays(1)?.atStartOfDay(zone)?.toInstant()?.toEpochMilli()?.minus(1) ?: it.filter.to,
                ),
            )
        }
    }

    fun setQuery(q: String) = _controls.update { it.copy(filter = it.filter.copy(query = q)) }
    fun setKind(k: ActivityKind) = _controls.update { it.copy(filter = it.filter.copy(kind = k)) }

    fun setDatePreset(p: DatePreset) = _controls.update {
        val today = LocalDate.now(zone)
        val (from, to) = when (p) {
            DatePreset.ALL -> null to null
            DatePreset.THIS_MONTH -> YearMonth.from(today).atDay(1) to null
            DatePreset.LAST_MONTH -> YearMonth.from(today).minusMonths(1).let { m -> m.atDay(1) to m.atEndOfMonth() }
            DatePreset.LAST_90 -> today.minusDays(89) to null
            DatePreset.THIS_YEAR -> today.withDayOfYear(1) to null
        }
        it.copy(
            datePreset = p,
            filter = it.filter.copy(
                from = from?.atStartOfDay(zone)?.toInstant()?.toEpochMilli(),
                to = to?.plusDays(1)?.atStartOfDay(zone)?.toInstant()?.toEpochMilli()?.minus(1),
            ),
        )
    }

    fun toggleCategory(id: String) = _controls.update {
        val set = it.filter.categoryIds
        it.copy(filter = it.filter.copy(categoryIds = if (id in set) set - id else set + id))
    }

    fun toggleSource(pkg: String) = _controls.update {
        val set = it.filter.sources
        it.copy(filter = it.filter.copy(sources = if (pkg in set) set - pkg else set + pkg))
    }

    fun toggleMethod(m: MethodFilter) = _controls.update {
        val set = it.filter.methods
        it.copy(filter = it.filter.copy(methods = if (m in set) set - m else set + m))
    }

    fun togglePaymentApp(pkg: String) = _controls.update {
        val set = it.filter.paymentApps
        it.copy(filter = it.filter.copy(paymentApps = if (pkg in set) set - pkg else set + pkg))
    }

    fun toggleManual() = _controls.update { it.copy(filter = it.filter.copy(manualOnly = !it.filter.manualOnly)) }

    fun setAmountRange(min: String, max: String) = _controls.update {
        it.copy(
            minAmountText = min,
            maxAmountText = max,
            filter = it.filter.copy(
                minAmountMinor = com.pocketzero.utils.Formatters.parseAmount(min),
                maxAmountMinor = com.pocketzero.utils.Formatters.parseAmount(max),
            ),
        )
    }

    fun clearFilters() = _controls.update {
        ActivityControls(filter = ActivityFilter(query = it.filter.query, kind = it.filter.kind))
    }
}
