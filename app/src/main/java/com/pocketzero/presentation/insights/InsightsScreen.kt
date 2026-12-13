package com.pocketzero.presentation.insights

import androidx.compose.foundation.Canvas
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
fun InsightsScreen(viewModel: InsightsViewModel) {
    val s by viewModel.state.collectAsStateWithLifecycle()
    InsightsContent(s, viewModel::previousMonth, viewModel::nextMonth)
}

@Composable
fun InsightsContent(s: InsightsState, onPrevious: () -> Unit, onNext: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Insights")
        Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
            IconAction("back", "Previous month", onPrevious)
            Text(Formatters.monthTitle(s.month.atDay(1)), style = Pz.type.label, color = Pz.colors.primary, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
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
            if (s.observations.isNotEmpty()) {
                item {
                    Column(
                        Modifier.padding(horizontal = Spacing.screen).fillMaxWidth().smoked(RoundedCornerShape(14.dp)).padding(Spacing.md),
                        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        s.observations.forEach { o ->
                            Row(verticalAlignment = Alignment.Top) {
                                Text("•", style = Pz.type.body, color = Pz.colors.accent)
                                Spacer(Modifier.width(Spacing.sm))
                                Text(o, style = Pz.type.body, color = Pz.colors.primary)
                            }
                        }
                    }
                }
            }
            // 3. Six-month trend.
            item { Section("Six-month trend") { TrendChart(s.trend, s.currency) } }
            // 4. Category breakdown: brushed bars, the largest category picked out in white.
            if (summary.byCategory.isNotEmpty()) {
                item {
                    Section("Categories") {
                        val settle = rememberSettle(summary.byCategory.map { it.amountMinor })
                        summary.byCategory.forEachIndexed { i, c ->
                            Column(Modifier.padding(vertical = 7.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    AppIcon(CategoryVisuals.icon(c.categoryId, s.categories), size = 14.dp, color = Pz.colors.secondary)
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
                    }
                }
            }
            // 5. Income versus expenses.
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
                }
            }
            // 6. Shared-money summary.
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
            // Supporting detail after the main story.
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
                    Spacer(Modifier.height(Spacing.md))
                    DailyBars(summary.daily.map { it.amountMinor })
                }
            }
            if (summary.topMerchants.isNotEmpty()) {
                item { SectionLabel("Top merchants", Modifier.padding(start = Spacing.screen, top = Spacing.xl, bottom = Spacing.sm)) }
                items(summary.topMerchants.take(5), key = { "m" + it.key }) { m ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(m.name, style = Pz.type.body, color = Pz.colors.primary, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${m.count}×", style = Pz.type.label, color = Pz.colors.tertiary)
                        Spacer(Modifier.width(Spacing.md))
                        Text(Formatters.money(m.amountMinor, s.currency, decimals = false), style = Pz.type.mono, color = Pz.colors.primary)
                    }
                }
            }
            item { SectionLabel("Recurring payments", Modifier.padding(start = Spacing.screen, top = Spacing.xl, bottom = Spacing.sm)) }
            if (s.recurring.isEmpty()) {
                item {
                    Text(
                        "Nothing repeating yet. Patterns appear after a merchant charges you regularly; you can also mark a payment as recurring.",
                        style = Pz.type.bodySmall, color = Pz.colors.secondary, modifier = Modifier.padding(horizontal = Spacing.screen),
                    )
                }
            }
            items(s.recurring, key = { "r" + it.merchantKey + it.currency }) { r ->
                Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    AppIcon("repeat", size = 12.dp, color = Pz.colors.secondary)
                    Spacer(Modifier.width(Spacing.md))
                    Column(Modifier.weight(1f)) {
                        Text(r.merchant, style = Pz.type.body, color = Pz.colors.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val meta = buildList {
                            add(r.cadence?.label ?: "Marked by you")
                            add("${r.occurrences}×")
                            r.nextExpectedAt?.let { add("next ~${Formatters.day(it)}") }
                        }
                        Text(meta.joinToString("  ·  ").uppercase(), style = Pz.type.label, color = Pz.colors.tertiary)
                    }
                    Text(Formatters.money(r.typicalAmountMinor, r.currency), style = Pz.type.mono, color = Pz.colors.primary)
                }
            }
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
    val on = Pz.colors.primary
    val muted = Pz.colors.tertiary
    val inset = Pz.materials.inset
    val shade = Pz.materials.edgeShade
    val description = trend.joinToString { "${Formatters.shortMonth(it.first.atDay(1))} ${Formatters.money(it.second, currency, false)}" }
    val settle = rememberSettle(trend.map { it.second })
    val brushed = Pz.materials.brushed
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
                    // Past months: brushed graphite. The active month: bright metal, so it reads first.
                    // Cylindrical shading: dark edges, a highlight just left of centre, like turned metal.
                    val stops = if (i == trend.lastIndex) listOf(Color(0xFF9E9E9E), Color.White, Color(0xFFE2E2E2), Color(0xFF8C8C8C))
                    else listOf(brushed[0], brushed[1].copy(alpha = 1f).let { androidx.compose.ui.graphics.lerp(it, Color.White, 0.25f) }, brushed[3], brushed[2])
                    val fill = androidx.compose.ui.graphics.Brush.horizontalGradient(stops, startX = left, endX = left + barW)
                    drawRoundRect(fill, Offset(left, top), androidx.compose.ui.geometry.Size(barW, h), radius)
                    drawLine(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.35f), Offset(left + 1.2f, top + barW / 2), Offset(left + 1.2f, size.height - barW / 2), 1f)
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

/** One thin bar per day of the month, height proportional to spending. */
@Composable
private fun DailyBars(values: List<Long>) {
    val max = values.maxOrNull()?.coerceAtLeast(1) ?: 1
    val on = Pz.colors.primary
    val track = Pz.materials.inset
    Canvas(Modifier.fillMaxWidth().height(72.dp)) {
        if (values.isEmpty()) return@Canvas
        val colW = size.width / values.size
        val barW = (colW * 0.5f).coerceAtLeast(2f)
        values.forEachIndexed { i, v ->
            val x = i * colW + colW / 2
            drawLine(track, Offset(x, size.height), Offset(x, 0f), barW, androidx.compose.ui.graphics.StrokeCap.Round)
            if (v > 0) {
                val h = (v.toFloat() / max * size.height).coerceAtLeast(barW)
                drawLine(on.copy(alpha = 0.75f), Offset(x, size.height), Offset(x, size.height - h), barW, androidx.compose.ui.graphics.StrokeCap.Round)
                drawLine(on, Offset(x - barW * 0.2f, size.height - barW / 2), Offset(x - barW * 0.2f, size.height - h + barW / 2), barW * 0.45f, androidx.compose.ui.graphics.StrokeCap.Round)
            }
        }
    }
}
