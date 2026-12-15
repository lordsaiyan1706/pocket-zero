package com.pocketzero.presentation.insights

import com.pocketzero.data.preferences.spendingRules
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.pocketzero.data.preferences.SettingsRepository
import com.pocketzero.data.repositories.CategoryRepository
import com.pocketzero.data.repositories.TransactionRepository
import com.pocketzero.domain.insights.Intelligence
import com.pocketzero.domain.insights.MerchantDetail
import com.pocketzero.domain.insights.SpendingRules
import com.pocketzero.domain.models.Category
import com.pocketzero.domain.models.Transaction
import com.pocketzero.presentation.components.CategoryVisuals
import com.pocketzero.presentation.components.RollingFigure
import com.pocketzero.presentation.components.ScreenHeader
import com.pocketzero.presentation.components.SectionLabel
import com.pocketzero.presentation.components.Spinner
import com.pocketzero.presentation.components.TransactionRow
import com.pocketzero.presentation.theme.Elevation
import com.pocketzero.presentation.theme.Pz
import com.pocketzero.presentation.theme.Spacing
import com.pocketzero.presentation.theme.pzSurface
import com.pocketzero.utils.Formatters
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

data class MerchantUiState(
    val loading: Boolean = true,
    val detail: MerchantDetail? = null,
    val transactions: List<Transaction> = emptyList(),
    val categories: Map<String, Category> = emptyMap(),
    val currency: String = "INR",
)

@HiltViewModel
class MerchantViewModel @Inject constructor(
    handle: SavedStateHandle,
    transactions: TransactionRepository,
    settings: SettingsRepository,
    categories: CategoryRepository,
    intelligence: Intelligence,
) : ViewModel() {
    private val key: String = handle.get<String>("key").orEmpty()
    private val zone = ZoneId.systemDefault()

    // Recent history too: salary-based cycles need the salary credits, which aren't this merchant's.
    private val recent = transactions.observeSince(java.time.YearMonth.now(zone).minusMonths(8).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli())

    val state: StateFlow<MerchantUiState> = combine(transactions.observeByMerchant(key), recent, settings.settings, categories.categories) { txs, all, s, cats ->
        val today = LocalDate.now(zone)
        val calendar = com.pocketzero.domain.insights.Cycles.calendar(s.cycleMode, s.cycleStartDay, s.salarySource, all, today, zone)
        MerchantUiState(
            loading = false,
            detail = intelligence.merchantDetail(txs, key, today, s.spendingRules(), calendar),
            transactions = txs,
            categories = cats.associateBy { it.id },
            currency = s.currency,
        )
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MerchantUiState())
}

@Composable
fun MerchantScreen(viewModel: MerchantViewModel, onBack: () -> Unit, onOpenTransaction: (String) -> Unit) {
    val s by viewModel.state.collectAsStateWithLifecycle()
    MerchantContent(s, onBack, onOpenTransaction)
}

@Composable
fun MerchantContent(s: MerchantUiState, onBack: () -> Unit, onOpenTransaction: (String) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        val d = s.detail
        ScreenHeader(d?.name ?: "Merchant", onBack = onBack)
        if (s.loading) { Spinner(Modifier.padding(Spacing.screen)); return@Column }
        if (d == null) {
            Text("No payments found for this merchant.", style = Pz.type.body, color = Pz.colors.secondary, modifier = Modifier.padding(Spacing.screen))
            return@Column
        }
        val c = Pz.colors
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Column(Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.md)) {
                    SectionLabel("This month")
                    Spacer(Modifier.height(Spacing.sm))
                    RollingFigure(d.thisMonthMinor, s.currency, maxSize = 44.sp)
                    // No percentage: this month is usually still in progress, so it isn't comparable with a whole month.
                    Text(
                        buildList {
                            add("Last month ${Formatters.money(d.previousMonthMinor, s.currency, decimals = false)}")
                            add("3-month average ${Formatters.money(d.threeMonthAverageMinor, s.currency, decimals = false)}")
                        }.joinToString(" · "),
                        style = Pz.type.bodySmall, color = c.secondary,
                    )
                    d.categoryId?.let { Text(CategoryVisuals.name(it, s.categories), style = Pz.type.label, color = c.tertiary, modifier = Modifier.padding(top = 4.dp)) }
                }
            }
            item {
                Column(Modifier.padding(horizontal = Spacing.screen).fillMaxWidth().pzSurface(Elevation.Raised, RoundedCornerShape(18.dp), grain = true).padding(Spacing.md)) {
                    Row(Modifier.fillMaxWidth()) {
                        Stat("Payments", d.count.toString(), Modifier.weight(1f))
                        Stat("Average", Formatters.money(d.averageMinor, s.currency, decimals = false), Modifier.weight(1f))
                        Stat("Largest", d.largest?.let { Formatters.money(it.amountMinor, s.currency, decimals = false) } ?: "—", Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(Spacing.sm))
                    Text(
                        "Total ${Formatters.money(d.totalMinor, s.currency, decimals = false)}" + (d.firstSeen?.let { " since ${Formatters.fullDate(it)}" } ?: "") + ".",
                        style = Pz.type.bodySmall, color = c.secondary,
                    )
                    Spacer(Modifier.height(Spacing.md))
                    SectionLabel("Last six months")
                    Spacer(Modifier.height(Spacing.sm))
                    MonthBars(d, s.currency)
                }
            }
            item { SectionLabel("Payments", Modifier.padding(start = Spacing.screen, top = Spacing.xl, bottom = Spacing.sm)) }
            items(s.transactions, key = { it.id }) { tx -> TransactionRow(tx, s.categories, { onOpenTransaction(tx.id) }, showDate = true) }
            item { Spacer(Modifier.height(120.dp)) }
        }
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier) {
    Column(modifier) {
        SectionLabel(label)
        Text(value, style = Pz.type.monoLarge, color = Pz.colors.primary, maxLines = 1)
    }
}

/** Six monthly bars; the current month uses the active bar colour. */
@Composable
private fun MonthBars(d: MerchantDetail, currency: String) {
    val k = Pz.controls
    val max = d.months.maxOf { it.amountMinor }.coerceAtLeast(1)
    val description = d.months.joinToString { "${Formatters.shortMonth(it.month.atDay(1))} ${Formatters.money(it.amountMinor, currency, false)}" }
    Column(Modifier.semantics { contentDescription = "Monthly spending at ${d.name}: $description" }) {
        Canvas(Modifier.fillMaxWidth().height(72.dp)) {
            val colW = size.width / d.months.size
            val barW = colW * 0.22f
            d.months.forEachIndexed { i, m ->
                val left = i * colW + (colW - barW) / 2
                drawRoundRect(k.chartTrack, Offset(left, 0f), Size(barW, size.height), CornerRadius(barW / 2))
                if (m.amountMinor > 0) {
                    val h = (m.amountMinor.toFloat() / max * size.height).coerceAtLeast(barW)
                    val stops = if (i == d.months.lastIndex) k.barActive else k.barInactive
                    drawRoundRect(Brush.horizontalGradient(stops, startX = left, endX = left + barW), Offset(left, size.height - h), Size(barW, h), CornerRadius(barW / 2))
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth()) {
            d.months.forEach { m ->
                Column(Modifier.weight(1f)) {
                    Text(Formatters.shortMonth(m.month.atDay(1)), style = Pz.type.label, color = Pz.colors.secondary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                    Text(Formatters.compact(m.amountMinor, currency), style = Pz.type.bodySmall, color = Pz.colors.tertiary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}
