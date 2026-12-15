package com.pocketzero.presentation.insights

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pocketzero.domain.insights.InsightsCalculator
import com.pocketzero.presentation.components.CategoryVisuals
import com.pocketzero.presentation.components.HeroFigure
import com.pocketzero.presentation.components.Flow
import com.pocketzero.presentation.components.MetricChip
import com.pocketzero.presentation.components.RollingFigure
import com.pocketzero.presentation.components.rememberSettle
import com.pocketzero.presentation.components.Spinner
import com.pocketzero.presentation.components.IconAction
import com.pocketzero.presentation.components.MonoBar
import com.pocketzero.presentation.components.AppIcon
import com.pocketzero.presentation.components.ScreenHeader
import com.pocketzero.presentation.components.SectionLabel
import com.pocketzero.presentation.components.ThinDivider
import com.pocketzero.presentation.components.animatedMinor
import com.pocketzero.presentation.theme.Pz
import com.pocketzero.presentation.theme.Spacing
import com.pocketzero.presentation.theme.Elevation
import com.pocketzero.presentation.theme.pzSurface
import com.pocketzero.presentation.theme.smoked
import androidx.compose.foundation.shape.RoundedCornerShape
import com.pocketzero.utils.Formatters
import kotlin.math.abs

@Composable
fun InsightsScreen(
    viewModel: InsightsViewModel,
    onOpenTransaction: (String) -> Unit = {},
    onOpenMerchant: (String) -> Unit = {},
    onOpenCategory: (String, com.pocketzero.domain.insights.Cycle) -> Unit = { _, _ -> },
    onOpenRefunds: () -> Unit = {},
) {
    val s by viewModel.state.collectAsStateWithLifecycle()
    val actions = androidx.compose.runtime.remember(viewModel) {
        InsightsActions(
            openTransaction = onOpenTransaction, openMerchant = onOpenMerchant, openCategory = onOpenCategory,
            smallThreshold = { viewModel.setSmallThreshold(it) }, confirmRecurring = { viewModel.confirmRecurring(it) },
            dismissRecurring = { viewModel.dismissRecurring(it) }, restoreRecurring = viewModel::restoreDismissedRecurring,
            setEssential = { viewModel.setEssentialCategories(it) }, setSavings = { viewModel.setSavingsBalance(it) },
            setShowPersonality = { viewModel.setShowPersonality(it) },
            setCountCardBills = { viewModel.setCountCardBills(it) },
            openRefunds = onOpenRefunds,
        )
    }
    InsightsContent(s, viewModel::previousMonth, viewModel::nextMonth, actions)
}

@Composable
fun InsightsContent(
    s: InsightsState,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    actions: InsightsActions = InsightsActions(),
) {
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Insights")
        Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
            IconAction("back", "Previous month", onPrevious)
            Text(Formatters.cycleTitle(s.cycle.start, s.cycle.endInclusive), style = Pz.type.label, color = Pz.colors.primary, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
            IconAction("chevron", "Next month", onNext, color = if (s.isCurrentMonth) Pz.colors.tertiary else Pz.colors.primary)
        }
        val summary = s.summary
        if (s.loading || summary == null) {
            Spinner(Modifier.padding(Spacing.screen))
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Column(Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.lg)) {
                    SectionLabel("Spent")
                    Spacer(Modifier.height(Spacing.sm))
                    RollingFigure(summary.spentMinor, s.currency, maxSize = 48.sp)
                    s.previous?.let { p ->
                        if (p.spentMinor > 0) {
                            val pct = InsightsCalculator.percentChange(p.spentMinor, summary.spentMinor)
                            Text(
                                "${if (pct >= 0) "▲" else "▼"} ${abs(pct)}% vs ${if (s.isCurrentMonth) "same days last month" else "previous month"}",
                                style = Pz.type.label, color = if (pct > 0) Pz.colors.expense else Pz.colors.secondary,
                            )
                        }
                    }
                }
            }
            // 1. Monthly overview: income, savings, pace, month-end estimate and budget.
            item { OverviewDetails(s) }
            // 2. Smart insights: observations, unusual payments, category changes, potential savings.
            item { SmartInsights(s, actions.openTransaction, actions.setCountCardBills) }
            // 3. Six-month trend and daily spending.
            item { Section("Six-month trend") { TrendChart(s.trend, s.currency) } }
            // 3b. Daily spending: the cycle as a calendar.
            item {
                Section("Daily") {
                    Row(Modifier.fillMaxWidth()) {
                        Metric("Daily average", Formatters.money(summary.dailyAverageMinor, s.currency), Modifier.weight(1f))
                        Metric(
                            "Highest day",
                            summary.highestDay?.let { Formatters.money(it.amountMinor, s.currency) } ?: "—",
                            Modifier.weight(1f),
                            sub = summary.highestDay?.let { Formatters.fullDate(it.date) },
                        )
                    }
                    s.calendar?.let { cal ->
                        Spacer(Modifier.height(Spacing.md))
                        SpendingCalendarView(cal, s.dayItems, s.currency, s.categories, actions.openTransaction)
                    }
                }
            }
            // 4. Category breakdown: brushed bars, the largest category picked out in white.
            if (summary.byCategory.isNotEmpty()) {
                item {
                    Section("Categories") {
                        val settle = rememberSettle(summary.byCategory.map { it.amountMinor })
                        summary.byCategory.forEachIndexed { i, c ->
                            Column(Modifier.clickable { actions.openCategory(c.categoryId, s.cycle) }.padding(vertical = 7.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    AppIcon(CategoryVisuals.icon(c.categoryId, s.categories), size = 14.dp, color = com.pocketzero.presentation.theme.CategoryColors.of(c.categoryId))
                                    Spacer(Modifier.width(Spacing.sm))
                                    Text(CategoryVisuals.name(c.categoryId, s.categories), style = Pz.type.body, color = Pz.colors.primary, modifier = Modifier.weight(1f))
                                    Text("${(c.share * 100).toInt()}%", style = Pz.type.label, color = Pz.colors.tertiary)
                                    Spacer(Modifier.width(Spacing.md))
                                    Text(Formatters.money(c.amountMinor, s.currency, decimals = false), style = Pz.type.mono, color = Pz.colors.primary)
                                }
                                Spacer(Modifier.height(6.dp))
                                MonoBar(c.share * settle, height = 5.dp, brushed = i != 0)
                            }
                        }
                        Text("Tap a category to see its payments.", style = Pz.type.bodySmall, color = Pz.colors.tertiary, modifier = Modifier.padding(top = Spacing.sm))
                    }
                }
            }
            // 5. Spending behaviour (collapsed to a one-line summary).
            item { BehaviourSection(s, actions.smallThreshold) }
            // 6. Merchants.
            item { MerchantsSection(s, actions) }
            // Income versus expenses.
            item {
                Section("Income vs expenses") {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MetricChip("Income", Formatters.money(summary.incomeMinor, s.currency), Flow.IN, Modifier.weight(1f))
                        MetricChip("Expenses", Formatters.money(summary.grossExpenseMinor, s.currency), Flow.OUT, Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(Spacing.md))
                    val total = (summary.incomeMinor + summary.grossExpenseMinor).coerceAtLeast(1)
                    val settle = rememberSettle(total)
                    MonoBar(summary.incomeMinor.toFloat() / total * settle, height = 6.dp, color = Pz.colors.income)
                    Spacer(Modifier.height(Spacing.sm))
                    val net = summary.incomeMinor - summary.spentMinor
                    Text(
                        if (net >= 0) "Net ${Formatters.money(net, s.currency)} in after spending" else "Net ${Formatters.money(-net, s.currency)} more spent than received",
                        style = Pz.type.bodySmall, color = Pz.colors.secondary,
                    )
                    if (summary.transfersMinor > 0) {
                        Text("${Formatters.money(summary.transfersMinor, s.currency)} in transfers and card bills not counted", style = Pz.type.bodySmall, color = Pz.colors.tertiary)
                    }
                    if (summary.refundsMinor > 0) {
                        Text(
                            "Spent ${Formatters.money(summary.grossExpenseMinor, s.currency)} before ${Formatters.money(summary.refundsMinor, s.currency)} of refunds",
                            style = Pz.type.bodySmall, color = Pz.colors.tertiary,
                        )
                    }
                    if (summary.refundsUnmatchedCount > 0) {
                        Text(
                            "${summary.refundsUnmatchedCount} ${if (summary.refundsUnmatchedCount == 1) "refund isn't" else "refunds aren't"} linked to a purchase · MATCH",
                            style = Pz.type.bodySmall, color = Pz.colors.secondary,
                            modifier = Modifier.clickable(onClick = actions.openRefunds).padding(vertical = 4.dp),
                        )
                    }
                    if (summary.investedMinor > 0) {
                        Text("${Formatters.money(summary.investedMinor, s.currency)} invested, kept apart from spending", style = Pz.type.bodySmall, color = Pz.colors.tertiary)
                    }
                    if (summary.cashInMinor > 0 || summary.cashOutMinor > 0) {
                        Spacer(Modifier.height(Spacing.sm))
                        val flow = summary.netCashFlowMinor
                        Text(
                            "Cash flow: ${Formatters.money(summary.cashInMinor, s.currency)} in, ${Formatters.money(summary.cashOutMinor, s.currency)} out " +
                                "(${if (flow >= 0) "+" else "−"}${Formatters.money(kotlin.math.abs(flow), s.currency)})",
                            style = Pz.type.bodySmall, color = Pz.colors.secondary,
                        )
                    }
                }
            }
            // 7. Financial health.
            item { HealthSection(s, actions) }
            // Shared-money summary.
            s.shared?.let { sh ->
                item {
                    Section("Shared money") {
                        Text(
                            "Spending above counts only your share of split expenses. The rest is tracked here.",
                            style = Pz.type.bodySmall, color = Pz.colors.secondary,
                        )
                        Spacer(Modifier.height(Spacing.sm))
                        SharedLine("Paid on behalf of others", sh.paidForOthersMinor, s.currency)
                        SharedLine("Your share of what others paid", sh.othersPaidForYouMinor, s.currency)
                        SharedLine("Settlements you paid", sh.settlementsPaidMinor, s.currency)
                        SharedLine("Settlements you received", sh.settlementsReceivedMinor, s.currency)
                    }
                }
            }
            // 8. Recurring payments.
            item { RecurringSection(s, actions) }
            // 9. Monthly recap and spending personality.
            item { RecapSection(s, actions) }
            item { Spacer(Modifier.height(120.dp)) }
        }
    }
}

@Composable
private fun SharedLine(label: String, amount: Long, currency: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Text(label, style = Pz.type.body, color = Pz.colors.primary, modifier = Modifier.weight(1f))
        Text(Formatters.money(amount, currency), style = Pz.type.mono, color = if (amount > 0) Pz.colors.primary else Pz.colors.tertiary)
    }
}

/** Each analytics block is its own raised surface, so the page reads as layered panels. */
@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(Modifier.padding(horizontal = Spacing.screen).padding(top = Spacing.lg)) {
        SectionLabel(title, Modifier.padding(start = 4.dp, bottom = Spacing.sm))
        Column(Modifier.fillMaxWidth().pzSurface(Elevation.Raised, RoundedCornerShape(18.dp), grain = true).padding(Spacing.md)) {
            content()
        }
    }
}

@Composable
private fun Metric(label: String, value: String, modifier: Modifier, sub: String? = null) {
    Column(modifier) {
        SectionLabel(label)
        Spacer(Modifier.height(4.dp))
        Text(value, style = Pz.type.monoLarge, color = Pz.colors.primary, maxLines = 1)
        if (sub != null) Text(sub, style = Pz.type.label, color = Pz.colors.tertiary)
    }
}

/** Six monthly bars; the selected (last) month is solid, earlier months are muted. */
@Composable
private fun TrendChart(trend: List<Pair<java.time.YearMonth, Long>>, currency: String) {
    val max = trend.maxOfOrNull { it.second }?.coerceAtLeast(1) ?: 1
    val inset = Pz.controls.chartTrack
    val shade = Pz.materials.edgeShade
    val active = Pz.controls.barActive
    val inactive = Pz.controls.barInactive
    val specular = Pz.controls.barSpecular
    val description = trend.joinToString { "${Formatters.shortMonth(it.first.atDay(1))} ${Formatters.money(it.second, currency, false)}" }
    val settle = rememberSettle(trend.map { it.second })
    Column(Modifier.semantics { contentDescription = "Monthly spending: $description" }) {
        Canvas(Modifier.fillMaxWidth().height(132.dp)) {
            val colW = size.width / trend.size.coerceAtLeast(1)
            val barW = colW * 0.2f
            val radius = androidx.compose.ui.geometry.CornerRadius(barW / 2, barW / 2)
            trend.forEachIndexed { i, (_, v) ->
                val left = i * colW + (colW - barW) / 2
                // Groove: inset track with a shade line on its upper edge.
                drawRoundRect(inset, Offset(left, 0f), androidx.compose.ui.geometry.Size(barW, size.height), radius)
                drawLine(shade, Offset(left + barW * 0.2f, 1f), Offset(left + barW * 0.8f, 1f), 1f)
                if (v > 0) {
                    val h = (v.toFloat() / max * size.height * settle).coerceAtLeast(barW)
                    val top = size.height - h
                    // Past months: inactive metal. The active month: Pz.controls.barActive, so it reads first.
                    // Cylindrical shading: dark edges, a highlight just left of centre, like turned metal.
                    val stops = if (i == trend.lastIndex) active else inactive
                    val fill = androidx.compose.ui.graphics.Brush.horizontalGradient(stops, startX = left, endX = left + barW)
                    drawRoundRect(fill, Offset(left, top), androidx.compose.ui.geometry.Size(barW, h), radius)
                    drawLine(specular, Offset(left + 1.2f, top + barW / 2), Offset(left + 1.2f, size.height - barW / 2), 1f)
                }
            }
        }
        Spacer(Modifier.height(Spacing.sm))
        Row(Modifier.fillMaxWidth()) {
            trend.forEach { (m, v) ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(Formatters.shortMonth(m.atDay(1)), style = Pz.type.label, color = Pz.colors.secondary)
                    Text(Formatters.compact(v, currency), style = Pz.type.bodySmall, color = Pz.colors.tertiary)
                }
            }
        }
    }
}
