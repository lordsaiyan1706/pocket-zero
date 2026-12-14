package com.pocketzero.presentation.insights

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pocketzero.domain.insights.AmountRange
import com.pocketzero.domain.insights.Anomaly
import com.pocketzero.domain.insights.SpendingAnalytics
import com.pocketzero.domain.models.ConfidenceLevel
import com.pocketzero.presentation.components.AppIcon
import com.pocketzero.presentation.components.CategoryVisuals
import com.pocketzero.presentation.components.Chip
import com.pocketzero.presentation.components.SectionLabel
import com.pocketzero.presentation.components.ThinDivider
import com.pocketzero.presentation.components.rememberSettle
import com.pocketzero.presentation.components.title
import com.pocketzero.presentation.theme.Elevation
import com.pocketzero.presentation.theme.Pz
import com.pocketzero.presentation.theme.Spacing
import com.pocketzero.presentation.theme.pzSurface
import com.pocketzero.utils.Formatters
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs

// ---------------------------------------------------------------------------------------------------------------
// 1. Monthly overview: income, savings, pace, forecast and budget
// ---------------------------------------------------------------------------------------------------------------

@Composable
internal fun OverviewDetails(s: InsightsState) {
    val o = s.overview ?: return
    val c = Pz.colors
    Column(Modifier.padding(horizontal = Spacing.screen).fillMaxWidth().pzSurface(Elevation.Raised, RoundedCornerShape(18.dp), grain = true).padding(Spacing.md)) {
        Row(Modifier.fillMaxWidth()) {
            SmallMetric("Income", Formatters.money(o.incomeMinor, s.currency, decimals = false), Modifier.weight(1f), color = if (o.incomeMinor > 0) c.income else c.primary)
            SmallMetric(
                if (o.netSavingsMinor >= 0) "Saved" else "Overspent",
                Formatters.money(abs(o.netSavingsMinor), s.currency, decimals = false), Modifier.weight(1f),
                color = when {
                    o.incomeMinor == 0L && o.netSavingsMinor <= 0 -> c.primary
                    o.netSavingsMinor >= 0 -> c.income
                    else -> c.expense
                },
            )
        }
        Spacer(Modifier.height(Spacing.md))
        Row(Modifier.fillMaxWidth()) {
            SmallMetric(
                "Savings rate", o.savingsRatePercent?.let { "$it%" } ?: "—", Modifier.weight(1f),
                sub = if (o.savingsRatePercent == null) "No income recorded" else "Of income kept",
                color = when {
                    o.savingsRatePercent == null -> c.primary
                    o.savingsRatePercent >= 0 -> c.income
                    else -> c.expense
                },
            )
            SmallMetric("Daily average", Formatters.money(o.dailyAverageMinor, s.currency, decimals = false), Modifier.weight(1f), sub = "Over ${o.daysCounted} days")
        }

        s.pace?.let { p ->
            Spacer(Modifier.height(Spacing.md)); ThinDivider(); Spacer(Modifier.height(Spacing.md))
            val (text, color) = when {
                p.differencePercent >= 10 -> "${p.differencePercent}% faster than usual" to c.expense
                p.differencePercent <= -10 -> "${abs(p.differencePercent)}% slower than usual" to c.income
                else -> "About your usual pace" to c.primary
            }
            Text(text, style = Pz.type.title, color = color)
            Text(
                "${Formatters.money(p.spentSoFarMinor, s.currency, decimals = false)} so far. By this day you usually spend " +
                    "${Formatters.money(p.usualByNowMinor, s.currency, decimals = false)} (average of ${months(p.months)}).",
                style = Pz.type.bodySmall, color = c.secondary,
            )
        }

        if (s.isCurrentMonth) {
            Spacer(Modifier.height(Spacing.md)); ThinDivider(); Spacer(Modifier.height(Spacing.md))
            val f = s.forecast
            if (f == null) {
                SectionLabel("Month-end estimate")
                Text("Too early to estimate. Check back after a few days of spending.", style = Pz.type.bodySmall, color = c.secondary)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionLabel("Likely month-end", Modifier.weight(1f))
                    Text(confidenceLabel(f.confidence), style = Pz.type.label, color = c.tertiary)
                }
                Spacer(Modifier.height(4.dp))
                Text("About ${Formatters.money(f.projectedMinor, s.currency, decimals = false)}", style = Pz.type.monoLarge, color = c.primary)
                val parts = buildList {
                    add("${Formatters.money(f.spentSoFarMinor, s.currency, decimals = false)} so far")
                    if (f.remainingDays > 0) add("about ${Formatters.money(f.everydayDailyMinor, s.currency, decimals = false)} a day for ${f.remainingDays} days")
                    if (f.recurringDueMinor > 0) {
                        val names = f.recurringDue.take(2).joinToString { it.merchant } + if (f.recurringDue.size > 2) " and ${f.recurringDue.size - 2} more" else ""
                        add("${Formatters.money(f.recurringDueMinor, s.currency, decimals = false)} recurring still due ($names)")
                    }
                }
                Text(parts.joinToString(" + ") + ".", style = Pz.type.bodySmall, color = c.secondary)
                Text(
                    if (f.historyMonths > 0) "Daily rate blends this month with your last ${months(f.historyMonths)}; large one-off payments are left out."
                    else "Based on this month only; it settles as more days and months are recorded.",
                    style = Pz.type.bodySmall, color = c.tertiary,
                )
            }
        }

        o.budget?.let { b ->
            Spacer(Modifier.height(Spacing.md)); ThinDivider(); Spacer(Modifier.height(Spacing.md))
            SectionLabel("Budget")
            Spacer(Modifier.height(4.dp))
            Text(
                "${Formatters.money(b.spentMinor, s.currency, decimals = false)} of ${Formatters.money(b.budgetMinor, s.currency, decimals = false)}",
                style = Pz.type.title, color = if (b.spentMinor > b.budgetMinor) c.expense else c.primary,
            )
            Spacer(Modifier.height(Spacing.sm))
            BudgetBar(b.spentMinor.toFloat() / b.budgetMinor, if (s.isCurrentMonth) b.evenPaceMinor.toFloat() / b.budgetMinor else null, over = b.spentMinor > b.budgetMinor)
            Spacer(Modifier.height(Spacing.sm))
            Text(
                "${b.usedPercent}% used" + if (s.isCurrentMonth) " · ${b.daysRemaining} ${if (b.daysRemaining == 1) "day" else "days"} left" else "",
                style = Pz.type.bodySmall, color = c.secondary,
            )
            b.projectedOverMinor?.let { over ->
                Text(
                    if (over > 0) "At this pace, about ${Formatters.money(over, s.currency, decimals = false)} over budget by month end."
                    else "At this pace, about ${Formatters.money(-over, s.currency, decimals = false)} under budget by month end.",
                    style = Pz.type.bodySmall, color = if (over > 0) c.expense else c.income,
                )
            }
            if (s.isCurrentMonth) Text("The tick marks an even pace through the month.", style = Pz.type.bodySmall, color = c.tertiary)
        }
    }
}

private fun months(n: Int) = if (n == 1) "1 month" else "$n months"

private fun confidenceLabel(c: ConfidenceLevel) = when (c) {
    ConfidenceLevel.HIGH -> "GOOD ESTIMATE"
    ConfidenceLevel.MEDIUM -> "ROUGH ESTIMATE"
    ConfidenceLevel.LOW -> "EARLY ESTIMATE"
}

@Composable
private fun SmallMetric(label: String, value: String, modifier: Modifier, sub: String? = null, color: Color = Pz.colors.primary) {
    Column(modifier) {
        SectionLabel(label)
        Spacer(Modifier.height(2.dp))
        Text(value, style = Pz.type.monoLarge, color = color, maxLines = 1)
        if (sub != null) Text(sub, style = Pz.type.bodySmall, color = Pz.colors.tertiary, maxLines = 1)
    }
}

/** Budget progress with a tick at the even-pace position. */
@Composable
private fun BudgetBar(fraction: Float, evenPace: Float?, over: Boolean) {
    val k = Pz.controls
    val fill = if (over) Pz.colors.expense else k.progressFill
    val tick = Pz.colors.secondary
    val settle = rememberSettle(fraction)
    Canvas(Modifier.fillMaxWidth().height(12.dp).semantics { contentDescription = "${(fraction * 100).toInt()}% of budget used" }) {
        val h = 5.dp.toPx()
        val top = (size.height - h) / 2
        drawRoundRect(k.progressTrack, Offset(0f, top), Size(size.width, h), CornerRadius(h / 2))
        val w = size.width * (fraction.coerceIn(0f, 1f) * settle)
        if (w > 0) drawRoundRect(fill, Offset(0f, top), Size(w.coerceAtLeast(h), h), CornerRadius(h / 2))
        evenPace?.let { e -> val x = size.width * e.coerceIn(0f, 1f); drawLine(tick, Offset(x, 0f), Offset(x, size.height), 1.5.dp.toPx()) }
    }
}

// ---------------------------------------------------------------------------------------------------------------
// 2. Smart insights: observations, unusual payments, category changes and potential savings
// ---------------------------------------------------------------------------------------------------------------

@Composable
internal fun SmartInsights(s: InsightsState, onOpenTransaction: (String) -> Unit, onCountCardBills: (Boolean) -> Unit = {}) {
    val c = Pz.colors
    val anomalies = s.anomalies?.anomalies.orEmpty()
    InsightsPanel("Smart insights") {
        // Card bills excluded while no card purchases are captured: that spending is missing. Shown first.
        s.cardBills?.takeIf { it.likelyMissing }?.let { cb ->
            Column(Modifier.fillMaxWidth().padding(bottom = Spacing.sm)) {
                Text("CARD SPENDING MISSING", style = Pz.type.label, color = c.accent)
                Spacer(Modifier.height(2.dp))
                Text(
                    "${Formatters.money(cb.billsMinor, s.currency, decimals = false)} paid to credit card bills isn't counted, and no card purchases were recorded in the last 60 days.",
                    style = Pz.type.body, color = c.primary,
                )
                Text(
                    "Bills are left out because card purchases are normally counted one by one. If your card alerts aren't captured, count the bills instead.",
                    style = Pz.type.bodySmall, color = c.secondary,
                )
                Spacer(Modifier.height(Spacing.sm))
                com.pocketzero.presentation.components.SecondaryButton("Count card bills as spending", { onCountCardBills(true) }, Modifier.fillMaxWidth())
            }
        }
        if (s.observations.isNotEmpty()) {
            s.observations.forEach { o ->
                Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.Top) {
                    Text("•", style = Pz.type.body, color = c.accent)
                    Spacer(Modifier.width(Spacing.sm))
                    Text(o, style = Pz.type.body, color = c.primary)
                }
            }
        }
        anomalies.forEach { a ->
            Finding("UNUSUAL PAYMENT", Modifier.clickable { onOpenTransaction(a.transaction.id) }) {
                Text(
                    "${Formatters.money(a.transaction.amountMinor, s.currency, decimals = a.transaction.amountMinor % 100 != 0L)} at ${a.transaction.title()} on ${Formatters.day(a.transaction.occurredAt)}",
                    style = Pz.type.body, color = c.primary,
                )
                Text(
                    when (a.basis) {
                        Anomaly.Basis.MERCHANT -> "${ratio(a.ratio)} what you usually pay there (${Formatters.money(a.typicalMinor, s.currency, decimals = false)})."
                        Anomaly.Basis.ALL_PAYMENTS -> "${ratio(a.ratio)} your typical payment (${Formatters.money(a.typicalMinor, s.currency, decimals = false)})."
                    } + " Tap to review.",
                    style = Pz.type.bodySmall, color = c.secondary,
                )
            }
        }
        s.categoryChanges.take(3).forEach { ch ->
            val name = CategoryVisuals.name(ch.categoryId, s.categories)
            Finding("CATEGORY") {
                Text("$name up ${ch.changePercent}%", style = Pz.type.body, color = c.expense)
                Text(
                    "${Formatters.money(ch.currentMinor, s.currency, decimals = false)} ${if (s.isCurrentMonth) "so far" else "this month"}, against an average of " +
                        "${Formatters.money(ch.baselineMinor, s.currency, decimals = false)} ${if (s.isCurrentMonth) "by this point of the month" else "a month"} over your last ${months(ch.baselineMonths)}.",
                    style = Pz.type.bodySmall, color = c.secondary,
                )
            }
        }
        val savings = s.categoryChanges.filter { it.excessMinor > 0 }
        if (savings.isNotEmpty()) {
            Finding("POTENTIAL SAVING") {
                val total = savings.sumOf { it.excessMinor }
                Text(
                    "Up to ${Formatters.money(total, s.currency, decimals = false)} less if " +
                        savings.joinToString(" and ") { CategoryVisuals.name(it.categoryId, s.categories) } + " returned to " +
                        (if (savings.size == 1) "its" else "their") + " recent average.",
                    style = Pz.type.body, color = c.primary,
                )
                Text("A comparison with your own history, not a guarantee.", style = Pz.type.bodySmall, color = c.tertiary)
            }
        }
        s.cardBills?.takeIf { it.countedAsSpending }?.let { cb ->
            Finding("CARD BILLS") {
                Text("${Formatters.money(cb.billsMinor, s.currency, decimals = false)} in credit card bills is counted as spending.", style = Pz.type.body, color = c.primary)
                Text("Card purchases aren't counted separately while this is on (Settings → Processing).", style = Pz.type.bodySmall, color = c.secondary)
            }
        }
        val nothing = s.observations.isEmpty() && anomalies.isEmpty() && s.categoryChanges.isEmpty() && s.cardBills?.likelyMissing != true
        val note = when {
            s.anomalies?.enoughHistory == false -> "Checks for unusual payments start once about a month of spending is recorded."
            nothing -> "Nothing unusual this month."
            else -> null
        }
        note?.let { Text(it, style = Pz.type.bodySmall, color = c.secondary, modifier = Modifier.padding(top = if (nothing) 0.dp else Spacing.sm)) }
    }
}

private fun ratio(r: Double) = if (r >= 10) "About ${r.toInt()}×" else "About ${"%.1f".format(Locale.ENGLISH, r).removeSuffix(".0")}×"

@Composable
private fun Finding(tag: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(modifier.fillMaxWidth().padding(top = Spacing.md)) {
        Text(tag, style = Pz.type.label, color = Pz.colors.tertiary)
        Spacer(Modifier.height(2.dp))
        content()
    }
}

// ---------------------------------------------------------------------------------------------------------------
// 5. Spending behaviour
// ---------------------------------------------------------------------------------------------------------------

@Composable
internal fun BehaviourSection(s: InsightsState, onThreshold: (Long) -> Unit, initiallyOpen: Boolean = false) {
    val b = s.behaviour ?: return
    val c = Pz.colors
    val summary = when {
        b.transactionCount == 0 -> "No spending recorded yet this month."
        b.weekendDifferencePercent != null && abs(b.weekendDifferencePercent) >= 10 ->
            "${b.transactionCount} payments · weekends ${abs(b.weekendDifferencePercent)}% ${if (b.weekendDifferencePercent > 0) "more" else "less"} per day"
        else -> "${b.transactionCount} payments · average ${Formatters.money(b.averageTransactionMinor, s.currency, decimals = false)}"
    }
    ExpandablePanel("Spending behaviour", summary, initiallyOpen) {
        if (b.transactionCount == 0) return@ExpandablePanel
        SectionLabel("Weekdays vs weekends")
        Spacer(Modifier.height(Spacing.sm))
        Row(Modifier.fillMaxWidth()) {
            SmallMetric("Weekday / day", Formatters.money(b.weekdayPerDayMinor, s.currency, decimals = false), Modifier.weight(1f),
                sub = "${Formatters.money(b.weekdayTotalMinor, s.currency, decimals = false)} over ${b.weekdayDays} days")
            SmallMetric("Weekend / day", Formatters.money(b.weekendPerDayMinor, s.currency, decimals = false), Modifier.weight(1f),
                sub = "${Formatters.money(b.weekendTotalMinor, s.currency, decimals = false)} over ${b.weekendDays} days")
        }
        b.weekendDifferencePercent?.let { d ->
            Text(
                if (d >= 0) "Weekends cost $d% more per day than weekdays." else "Weekends cost ${-d}% less per day than weekdays.",
                style = Pz.type.bodySmall, color = c.secondary, modifier = Modifier.padding(top = Spacing.sm),
            )
        }

        Spacer(Modifier.height(Spacing.md)); ThinDivider(); Spacer(Modifier.height(Spacing.md))
        SectionLabel("Frequency")
        Spacer(Modifier.height(Spacing.sm))
        Row(Modifier.fillMaxWidth()) {
            SmallMetric("Payments", b.transactionCount.toString(), Modifier.weight(1f))
            SmallMetric("Per day", "%.1f".format(Locale.ENGLISH, b.transactionsPerDay), Modifier.weight(1f))
            SmallMetric("Average", Formatters.money(b.averageTransactionMinor, s.currency, decimals = false), Modifier.weight(1f))
        }

        Spacer(Modifier.height(Spacing.md)); ThinDivider(); Spacer(Modifier.height(Spacing.md))
        SectionLabel("Small purchases")
        Spacer(Modifier.height(Spacing.sm))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SpendingAnalytics.SMALL_THRESHOLDS.forEach { t ->
                Chip("≤ ${Formatters.money(t, s.currency, decimals = false)}", t == b.small.thresholdMinor, { onThreshold(t) })
            }
        }
        Spacer(Modifier.height(Spacing.sm))
        Text(
            if (b.small.count == 0) "No purchases of ${Formatters.money(b.small.thresholdMinor, s.currency, decimals = false)} or less."
            else "${b.small.count} ${if (b.small.count == 1) "purchase" else "purchases"} · ${Formatters.money(b.small.totalMinor, s.currency, decimals = false)} · ${b.small.sharePercent}% of spending",
            style = Pz.type.body, color = c.primary,
        )

        val p = b.patterns
        Spacer(Modifier.height(Spacing.md)); ThinDivider(); Spacer(Modifier.height(Spacing.md))
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel("Patterns", Modifier.weight(1f))
            Text(if (p.windowDays >= 84) "LAST 3 MONTHS" else "LAST ${p.windowDays} DAYS", style = Pz.type.label, color = c.tertiary)
        }
        Spacer(Modifier.height(Spacing.sm))
        WeekdayBars(p.weekdayAverages, s.currency)
        Spacer(Modifier.height(Spacing.md))
        p.busiestWeekday?.let { (d, avg) ->
            PatternLine("Busiest weekday", "${d.getDisplayName(TextStyle.FULL, Locale.ENGLISH)} · avg ${Formatters.money(avg, s.currency, decimals = false)}")
        }
        p.busiestDayOfMonth?.let { (day, avg) -> PatternLine("Busiest day of the month", "${ordinal(day)} · avg ${Formatters.money(avg, s.currency, decimals = false)}") }
        p.mostFrequentCategory?.let { (cat, n) -> PatternLine("Most frequent category", "${CategoryVisuals.name(cat, s.categories)} · $n payments") }
        p.commonRange?.let { r ->
            val total = p.amountRanges.sumOf { it.count }.coerceAtLeast(1)
            PatternLine("Most common amount", "${rangeLabel(r, s.currency)} · ${r.count * 100 / total}% of payments")
        }
        Spacer(Modifier.height(Spacing.sm))
        RangeBars(p.amountRanges, s.currency)
    }
}

@Composable
private fun PatternLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, style = Pz.type.bodySmall, color = Pz.colors.secondary, modifier = Modifier.weight(1f))
        Text(value, style = Pz.type.bodySmall, color = Pz.colors.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun ordinal(n: Int) = n.toString() + when {
    n % 100 in 11..13 -> "th"
    n % 10 == 1 -> "st"
    n % 10 == 2 -> "nd"
    n % 10 == 3 -> "rd"
    else -> "th"
}

private fun rangeLabel(r: AmountRange, currency: String): String = when {
    r.toMinor == null -> "${Formatters.compact(r.fromMinor, currency)}+"
    r.fromMinor == 0L -> "Under ${Formatters.compact(r.toMinor, currency)}"
    else -> "${Formatters.compact(r.fromMinor, currency)}–${Formatters.compact(r.toMinor, currency)}"
}

/** Average spend per weekday (Mon–Sun); the busiest day is the active bar. */
@Composable
private fun WeekdayBars(values: List<Pair<DayOfWeek, Long>>, currency: String) {
    val max = values.maxOfOrNull { it.second }?.coerceAtLeast(1) ?: 1
    val k = Pz.controls
    val description = values.joinToString { "${it.first.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)} ${Formatters.money(it.second, currency, false)}" }
    Column(Modifier.semantics { contentDescription = "Average spend by weekday: $description" }) {
        Canvas(Modifier.fillMaxWidth().height(56.dp)) {
            val colW = size.width / 7
            val barW = colW * 0.34f
            values.forEachIndexed { i, (_, v) ->
                val left = i * colW + (colW - barW) / 2
                drawRoundRect(k.chartTrack, Offset(left, 0f), Size(barW, size.height), CornerRadius(barW / 2))
                if (v > 0) {
                    val h = (v.toFloat() / max * size.height).coerceAtLeast(barW)
                    val fill = androidx.compose.ui.graphics.Brush.horizontalGradient(if (v == max) k.barActive else k.barInactive, startX = left, endX = left + barW)
                    drawRoundRect(fill, Offset(left, size.height - h), Size(barW, h), CornerRadius(barW / 2))
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth()) {
            values.forEach { (d, _) ->
                Text(d.getDisplayName(TextStyle.NARROW, Locale.ENGLISH), style = Pz.type.label, color = Pz.colors.tertiary,
                    modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
}

/** Share of payments in each amount range, as thin horizontal bars. */
@Composable
private fun RangeBars(ranges: List<AmountRange>, currency: String) {
    val total = ranges.sumOf { it.count }
    if (total == 0) return
    val top = ranges.maxOf { it.count }
    ranges.forEach { r ->
        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(rangeLabel(r, currency), style = Pz.type.bodySmall, color = Pz.colors.secondary, modifier = Modifier.width(92.dp))
            val k = Pz.controls
            val active = r.count == top
            Canvas(Modifier.weight(1f).height(6.dp)) {
                drawRoundRect(k.progressTrack, Offset.Zero, size, CornerRadius(size.height / 2))
                val w = size.width * r.count / total
                if (w > 0) drawRoundRect(if (active) k.progressFill else k.barInactive[2], Offset.Zero, Size(w.coerceAtLeast(size.height), size.height), CornerRadius(size.height / 2))
            }
            Text("${r.count}", style = Pz.type.bodySmall, color = Pz.colors.tertiary, modifier = Modifier.width(36.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End)
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Panels
// ---------------------------------------------------------------------------------------------------------------

@Composable
internal fun InsightsPanel(title: String, content: @Composable () -> Unit) {
    Column(Modifier.padding(horizontal = Spacing.screen).padding(top = Spacing.lg)) {
        SectionLabel(title, Modifier.padding(start = 4.dp, bottom = Spacing.sm))
        Column(Modifier.fillMaxWidth().pzSurface(Elevation.Raised, RoundedCornerShape(18.dp), grain = true).padding(Spacing.md)) { content() }
    }
}

/** A panel that shows a one-line summary and opens to the full detail. */
@Composable
internal fun ExpandablePanel(title: String, summary: String, initiallyOpen: Boolean = false, content: @Composable () -> Unit) {
    var open by rememberSaveable(title) { mutableStateOf(initiallyOpen) }
    val turn by animateFloatAsState(if (open) 90f else 0f, label = "chevron")
    Column(Modifier.padding(horizontal = Spacing.screen).padding(top = Spacing.lg)) {
        SectionLabel(title, Modifier.padding(start = 4.dp, bottom = Spacing.sm))
        Column(Modifier.fillMaxWidth().pzSurface(Elevation.Raised, RoundedCornerShape(18.dp), grain = true)) {
            Row(
                Modifier.fillMaxWidth().clickable { open = !open }.padding(Spacing.md).semantics { contentDescription = "$title. ${if (open) "Collapse" else "Expand"}" },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(summary, style = Pz.type.body, color = Pz.colors.primary, modifier = Modifier.weight(1f))
                AppIcon("chevron", size = 18.dp, color = Pz.colors.tertiary, modifier = Modifier.rotate(turn))
            }
            AnimatedVisibility(open) {
                Column(Modifier.padding(start = Spacing.md, end = Spacing.md, bottom = Spacing.md)) { content() }
            }
        }
    }
}
