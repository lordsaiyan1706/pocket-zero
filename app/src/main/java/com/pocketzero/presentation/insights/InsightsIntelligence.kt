package com.pocketzero.presentation.insights

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pocketzero.domain.insights.MerchantStat
import com.pocketzero.domain.insights.RecurringItem
import com.pocketzero.domain.insights.SplitAmount
import com.pocketzero.domain.insights.EssentialCategories
import com.pocketzero.domain.models.CategoryType
import com.pocketzero.domain.models.ConfidenceLevel
import com.pocketzero.domain.models.Money
import com.pocketzero.presentation.components.AppIcon
import com.pocketzero.presentation.components.CategoryVisuals
import com.pocketzero.presentation.components.SectionLabel
import com.pocketzero.presentation.components.Segmented
import com.pocketzero.presentation.components.ThinDivider
import com.pocketzero.presentation.components.ToggleRow
import com.pocketzero.presentation.settings.AmountDialog
import com.pocketzero.presentation.theme.Pz
import com.pocketzero.presentation.theme.Spacing
import com.pocketzero.presentation.theme.pzSurface
import com.pocketzero.utils.Formatters
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/** Everything the Insights screen can ask for; defaults do nothing (for previews and tests). */
data class InsightsActions(
    val openTransaction: (String) -> Unit = {},
    val openMerchant: (String) -> Unit = {},
    val openCategory: (String, com.pocketzero.domain.insights.Cycle) -> Unit = { _, _ -> },
    val smallThreshold: (Long) -> Unit = {},
    val confirmRecurring: (RecurringItem) -> Unit = {},
    val dismissRecurring: (RecurringItem) -> Unit = {},
    val restoreRecurring: () -> Unit = {},
    val setEssential: (Set<String>) -> Unit = {},
    val setSavings: (Long?) -> Unit = {},
    val setShowPersonality: (Boolean) -> Unit = {},
    val setCountCardBills: (Boolean) -> Unit = {},
    val openRefunds: () -> Unit = {},
)

private val shortDate = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

private fun money(minor: Long, currency: String) = Formatters.money(minor, currency, decimals = false)

// ---------------------------------------------------------------------------------------------------------------
// 6. Merchants
// ---------------------------------------------------------------------------------------------------------------

@Composable
internal fun MerchantsSection(s: InsightsState, actions: InsightsActions) {
    val m = s.merchants ?: return
    if (m.byAmount.isEmpty()) return
    var mode by rememberSaveable { mutableIntStateOf(0) }
    val c = Pz.colors
    InsightsPanel("Merchants") {
        Segmented(listOf("By amount", "By visits"), mode, { mode = it })
        Spacer(Modifier.height(Spacing.sm))
        val list = if (mode == 0) m.byAmount else m.byCount
        val firstTimeKeys = m.firstTime?.map { it.key }?.toSet().orEmpty()
        list.forEach { stat -> MerchantRow(stat, s.currency, stat.key in firstTimeKeys) { actions.openMerchant(stat.key) } }
        Spacer(Modifier.height(Spacing.sm)); ThinDivider(); Spacer(Modifier.height(Spacing.sm))
        Text(
            "Top ${minOf(5, m.merchantCount)} of ${m.merchantCount} merchants: ${m.topFiveSharePercent}% of spending" +
                if (m.unnamedMinor > 0) " (${money(m.unnamedMinor, s.currency)} had no merchant name)." else ".",
            style = Pz.type.bodySmall, color = c.secondary,
        )
        m.firstTime?.takeIf { it.isNotEmpty() }?.let { first ->
            Text(
                "First time: " + first.take(3).joinToString { "${it.name} (${money(it.amountMinor, s.currency)})" } +
                    if (first.size > 3) " and ${first.size - 3} more." else ".",
                style = Pz.type.bodySmall, color = c.secondary, modifier = Modifier.padding(top = 4.dp),
            )
        }
        Text("Tap a merchant for its history.", style = Pz.type.bodySmall, color = c.tertiary, modifier = Modifier.padding(top = 4.dp))
    }
}

@Composable
private fun MerchantRow(m: MerchantStat, currency: String, firstTime: Boolean, onClick: () -> Unit) {
    val c = Pz.colors
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(m.name, style = Pz.type.body, color = c.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val meta = buildList {
                add("${m.count}×")
                if (m.count > 1) add("largest ${money(m.largestMinor, currency)}")
            }
            Text(meta.joinToString(" · "), style = Pz.type.bodySmall, color = c.tertiary)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(money(m.amountMinor, currency), style = Pz.type.mono, color = c.primary)
            val (text, color) = when {
                firstTime -> "NEW" to c.secondary
                m.changePercent == null -> null to c.tertiary
                m.changePercent >= 15 -> "▲ ${m.changePercent}% vs usual" to c.expense
                m.changePercent <= -15 -> "▼ ${abs(m.changePercent)}% vs usual" to c.income
                else -> "≈ usual" to c.tertiary
            }
            text?.let { Text(it, style = Pz.type.label, color = color) }
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------
// 7. Financial health
// ---------------------------------------------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HealthSection(s: InsightsState, actions: InsightsActions, initiallyOpen: Boolean = false) {
    val h = s.health ?: return
    val c = Pz.colors
    var editCategories by rememberSaveable { mutableStateOf(false) }
    var editSavings by rememberSaveable { mutableStateOf(false) }
    val summary = buildList {
        h.savingsRatePercent?.let { add("Savings rate $it%") }
        if (h.monthlyCommitmentMinor > 0) add("${money(h.monthlyCommitmentMinor, s.currency)}/month committed")
        if (isEmpty()) add("Fixed, essential and savings")
    }.joinToString(" · ")
    ExpandablePanel("Financial health", summary, initiallyOpen) {
        SectionLabel("Savings rate")
        Spacer(Modifier.height(4.dp))
        Text(
            h.savingsRatePercent?.let { "$it% of income kept this month" } ?: "No income recorded this month",
            style = Pz.type.title, color = when {
                h.savingsRatePercent == null -> c.primary
                h.savingsRatePercent >= 0 -> c.income
                else -> c.expense
            },
        )
        h.historySavingsRatePercent?.let { Text("Your last ${h.historyMonths} months: $it%.", style = Pz.type.bodySmall, color = c.secondary) }
        Text("(Income − spending) ÷ income. Refunds and transfers aren't income.", style = Pz.type.bodySmall, color = c.tertiary)

        Spacer(Modifier.height(Spacing.md)); ThinDivider(); Spacer(Modifier.height(Spacing.md))
        SplitBlock("Fixed vs variable", "Fixed", "Variable", h.fixedVariable, s.currency)
        Text("Fixed means recurring payments (detected or marked by you).", style = Pz.type.bodySmall, color = c.tertiary)

        Spacer(Modifier.height(Spacing.md)); ThinDivider(); Spacer(Modifier.height(Spacing.md))
        SplitBlock("Essential vs discretionary", "Essential", "Discretionary", h.essentialDiscretionary, s.currency)
        Text(
            "Essential: " + s.essentialCategories.map { CategoryVisuals.name(it, s.categories) }.sorted().joinToString() + ".",
            style = Pz.type.bodySmall, color = c.tertiary,
        )
        Text("Edit categories", style = Pz.type.bodySmall, color = c.primary, modifier = Modifier.clickable { editCategories = true }.padding(vertical = 6.dp))

        if (h.monthlyCommitmentMinor > 0) {
            Spacer(Modifier.height(Spacing.sm)); ThinDivider(); Spacer(Modifier.height(Spacing.md))
            SectionLabel("Monthly commitments")
            Spacer(Modifier.height(4.dp))
            Text("${money(h.monthlyCommitmentMinor, s.currency)} a month", style = Pz.type.title, color = c.primary)
            Text("Expected monthly cost of your recurring payments.", style = Pz.type.bodySmall, color = c.tertiary)
        }

        Spacer(Modifier.height(Spacing.md)); ThinDivider(); Spacer(Modifier.height(Spacing.md))
        SectionLabel("Emergency fund")
        Spacer(Modifier.height(4.dp))
        when {
            h.savingsEnteredMinor == null -> {
                Text("Enter your available savings to see how many months of spending they would cover.", style = Pz.type.bodySmall, color = c.secondary)
                Text("Add savings", style = Pz.type.bodySmall, color = c.primary, modifier = Modifier.clickable { editSavings = true }.padding(vertical = 6.dp))
            }
            h.emergencyMonths == null -> {
                Text("${money(h.savingsEnteredMinor, s.currency)} entered.", style = Pz.type.body, color = c.primary)
                Text("An estimate needs at least one full month of recorded spending.", style = Pz.type.bodySmall, color = c.secondary)
                Text("Change", style = Pz.type.bodySmall, color = c.primary, modifier = Modifier.clickable { editSavings = true }.padding(vertical = 6.dp))
            }
            else -> {
                Text("About ${h.emergencyMonths} months of spending", style = Pz.type.title, color = if (h.emergencyMonths >= 3) c.income else c.primary)
                Text(
                    "${money(h.savingsEnteredMinor, s.currency)} ÷ your average ${money(h.averageMonthlySpendMinor ?: 0, s.currency)} a month over the last ${h.historyMonths} months.",
                    style = Pz.type.bodySmall, color = c.secondary,
                )
                Text("Change", style = Pz.type.bodySmall, color = c.primary, modifier = Modifier.clickable { editSavings = true }.padding(vertical = 6.dp))
            }
        }
        Text("Uses only the amount you enter. Pocket Zero can't see your bank balance.", style = Pz.type.bodySmall, color = c.tertiary)
    }

    if (editCategories) {
        ModalBottomSheet(onDismissRequest = { editCategories = false }, containerColor = c.surface) {
            Column(Modifier.navigationBarsPadding().verticalScroll(rememberScrollState()).padding(bottom = Spacing.lg)) {
                SectionLabel("Essential categories", Modifier.padding(horizontal = Spacing.screen))
                Text(
                    "Spending in these counts as essential; the rest is discretionary. Cash and \"Others\" stay unclassified.",
                    style = Pz.type.bodySmall, color = c.secondary, modifier = Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.sm),
                )
                s.categories.values.filter { it.type == CategoryType.EXPENSE && it.id !in EssentialCategories.UNCLASSIFIED }.sortedBy { it.sortOrder }.forEach { cat ->
                    val on = cat.id in s.essentialCategories
                    ToggleRow(cat.name, on, { v -> actions.setEssential(if (v) s.essentialCategories + cat.id else s.essentialCategories - cat.id) })
                }
            }
        }
    }
    if (editSavings) {
        AmountDialog(
            "Available savings", h.savingsEnteredMinor?.let { Money.toDecimal(it).stripTrailingZeros().toPlainString() } ?: "",
            "Money you could use in an emergency. Stored only on this phone.",
            onSave = { text -> actions.setSavings(Money.toMinor(text.replace(",", ""))?.takeIf { it >= 0 }) },
            onClear = if (h.savingsEnteredMinor != null) ({ actions.setSavings(null) }) else null,
            onDismiss = { editSavings = false },
        )
    }
}

@Composable
private fun SplitBlock(title: String, aLabel: String, bLabel: String, split: SplitAmount, currency: String) {
    val c = Pz.colors
    SectionLabel(title)
    Spacer(Modifier.height(Spacing.sm))
    if (split.total == 0L) {
        Text("No spending yet.", style = Pz.type.bodySmall, color = c.secondary)
        return
    }
    TwoPartBar(split)
    Spacer(Modifier.height(Spacing.sm))
    Row(Modifier.fillMaxWidth()) {
        Legend(aLabel, "${money(split.aMinor, currency)} · ${split.percentA()}%", Pz.controls.progressFill, Modifier.weight(1f))
        Legend(bLabel, "${money(split.bMinor, currency)} · ${split.percentB()}%", Pz.colors.tertiary, Modifier.weight(1f))
    }
    if (split.otherMinor > 0) Text("Unclassified (cash, others): ${money(split.otherMinor, currency)}", style = Pz.type.bodySmall, color = c.tertiary, modifier = Modifier.padding(top = 4.dp))
}

@Composable
private fun Legend(label: String, value: String, color: Color, modifier: Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(8.dp)) { drawCircle(color) }
        Spacer(Modifier.width(6.dp))
        Column {
            Text(label, style = Pz.type.bodySmall, color = Pz.colors.secondary)
            Text(value, style = Pz.type.mono, color = Pz.colors.primary)
        }
    }
}

/** One bar split in two (plus an optional grey third part), no decoration. */
@Composable
private fun TwoPartBar(split: SplitAmount) {
    val k = Pz.controls
    val other = Pz.colors.divider
    val second = Pz.colors.tertiary
    Canvas(Modifier.fillMaxWidth().height(8.dp).semantics { contentDescription = "${split.percentA()}% and ${split.percentB()}%" }) {
        val r = CornerRadius(size.height / 2)
        drawRoundRect(k.progressTrack, Offset.Zero, size, r)
        val total = split.total.toFloat()
        val a = size.width * split.aMinor / total
        val b = size.width * split.bMinor / total
        val gap = 2.dp.toPx()
        if (split.otherMinor > 0) drawRoundRect(other, Offset.Zero, size, r)
        if (b > 0) drawRoundRect(second, Offset.Zero, Size((a + b).coerceAtMost(size.width), size.height), r)
        if (a > 0) drawRoundRect(k.progressFill, Offset.Zero, Size((a - if (b > 0) gap else 0f).coerceAtLeast(size.height), size.height), r)
    }
}

// ---------------------------------------------------------------------------------------------------------------
// 8. Recurring payments
// ---------------------------------------------------------------------------------------------------------------

@Composable
internal fun RecurringSection(s: InsightsState, actions: InsightsActions) {
    val r = s.recurringInsights ?: return
    val c = Pz.colors
    InsightsPanel("Recurring payments") {
        if (r.items.isEmpty()) {
            Text(
                "Nothing repeating yet. Patterns appear after a merchant charges you regularly; you can also mark a payment as recurring from its details.",
                style = Pz.type.bodySmall, color = c.secondary,
            )
        } else {
            if (r.monthlyCommitmentMinor > 0) {
                Text("${money(r.monthlyCommitmentMinor, s.currency)} a month", style = Pz.type.monoLarge, color = c.primary)
                Text("About ${money(r.monthlyCommitmentMinor * 12, s.currency)} a year", style = Pz.type.bodySmall, color = c.secondary)
            }
            if (r.upcoming.isNotEmpty()) {
                Spacer(Modifier.height(Spacing.md))
                SectionLabel("Next 30 days")
                r.upcoming.forEach { u ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                        Text(u.nextDate!!.format(shortDate), style = Pz.type.mono, color = c.secondary, modifier = Modifier.width(64.dp))
                        Text(u.pattern.merchant, style = Pz.type.body, color = c.primary, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(money(u.expectedMinor, u.pattern.currency), style = Pz.type.mono, color = c.primary)
                    }
                }
            }
            Spacer(Modifier.height(Spacing.md)); ThinDivider()
            r.items.forEach { item -> RecurringRow(item, actions) }
        }
        if (s.dismissedRecurringCount > 0) {
            Text(
                "Restore ${s.dismissedRecurringCount} hidden as not recurring",
                style = Pz.type.bodySmall, color = c.primary, modifier = Modifier.clickable { actions.restoreRecurring() }.padding(top = Spacing.md),
            )
        }
    }
}

@Composable
private fun RecurringRow(item: RecurringItem, actions: InsightsActions) {
    val c = Pz.colors
    val p = item.pattern
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppIcon("repeat", size = 12.dp, color = c.secondary)
            Spacer(Modifier.width(Spacing.sm))
            Text(p.merchant, style = Pz.type.body, color = c.primary, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(money(item.expectedMinor, p.currency), style = Pz.type.mono, color = c.primary)
        }
        val meta = buildList {
            add(p.cadence?.label ?: "Marked by you")
            item.confidence?.let { add(confidence(it)) }
            item.nextDate?.let { add("next ${it.format(shortDate)}") }
        }
        Row(Modifier.padding(start = 20.dp)) {
            Text(meta.joinToString(" · ").uppercase(Locale.ENGLISH), style = Pz.type.label, color = c.tertiary, modifier = Modifier.weight(1f))
            item.monthlyMinor?.takeIf { p.cadence != com.pocketzero.domain.recurring.Cadence.MONTHLY }?.let {
                Text("≈ ${money(it, p.currency)}/mo", style = Pz.type.label, color = c.tertiary)
            }
        }
        item.priceChange?.let { ch ->
            Text(
                "${if (ch.toMinor > ch.fromMinor) "Price up" else "Price down"} ${abs(ch.percent)}%: ${money(ch.fromMinor, p.currency)} → ${money(ch.toMinor, p.currency)} on ${ch.on.format(shortDate)}",
                style = Pz.type.bodySmall, color = if (ch.toMinor > ch.fromMinor) c.expense else c.income, modifier = Modifier.padding(start = 20.dp, top = 2.dp),
            )
        }
        Row(Modifier.padding(start = 20.dp, top = 4.dp), horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            if (item.confirmed) Text("Confirmed", style = Pz.type.bodySmall, color = c.secondary)
            else Text("Confirm", style = Pz.type.bodySmall, color = c.primary, modifier = Modifier.clickable { actions.confirmRecurring(item) })
            Text("Not recurring", style = Pz.type.bodySmall, color = c.secondary, modifier = Modifier.clickable { actions.dismissRecurring(item) })
        }
    }
}

private fun confidence(c: ConfidenceLevel) = when (c) {
    ConfidenceLevel.HIGH -> "strong match"
    ConfidenceLevel.MEDIUM -> "likely"
    ConfidenceLevel.LOW -> "possible"
}

// ---------------------------------------------------------------------------------------------------------------
// 9. Monthly recap and spending personality
// ---------------------------------------------------------------------------------------------------------------

@Composable
internal fun RecapSection(s: InsightsState, actions: InsightsActions) {
    val r = s.recap ?: return
    val c = Pz.colors
    InsightsPanel("Monthly recap") {
        Text(
            (if (r.cycle.isCalendarMonth) {
                if (r.partial) "${java.time.YearMonth.from(r.cycle.start).month.getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH)} so far" else Formatters.monthTitle(r.cycle.start) + " recap"
            } else Formatters.cycleTitle(r.cycle.start, r.cycle.endInclusive) + if (r.partial) " · so far" else " · recap").uppercase(Locale.ENGLISH),
            style = Pz.type.label, color = c.tertiary,
        )
        Spacer(Modifier.height(6.dp))
        Text(r.headline, style = Pz.type.title, color = c.primary)
        if (r.observations.isNotEmpty()) {
            Spacer(Modifier.height(Spacing.md))
            SectionLabel("Key observations")
            Spacer(Modifier.height(4.dp))
            r.observations.forEach { o ->
                Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.Top) {
                    Text("•", style = Pz.type.body, color = c.tertiary)
                    Spacer(Modifier.width(Spacing.sm))
                    Text(o, style = Pz.type.body, color = c.primary)
                }
            }
        }
        r.suggestion?.let { sg ->
            Spacer(Modifier.height(Spacing.md))
            Column(Modifier.fillMaxWidth().pzSurface(com.pocketzero.presentation.theme.Elevation.Inset, androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).padding(12.dp)) {
                Text("ONE THING TO REVIEW", style = Pz.type.label, color = c.accent)
                Spacer(Modifier.height(4.dp))
                Text(sg, style = Pz.type.body, color = c.primary)
            }
        }
        if (r.suggestion == null && r.observations.isNotEmpty()) {
            Text("Nothing stands out to review this month.", style = Pz.type.bodySmall, color = c.secondary, modifier = Modifier.padding(top = Spacing.sm))
        }
        Spacer(Modifier.height(Spacing.sm))
        Text(
            "Written on this phone from ${r.transactionCount} ${if (r.transactionCount == 1) "payment" else "payments"}. Observations are figures from your data" +
                if (r.suggestion != null) "; the suggestion is an idea, not financial advice." else ".",
            style = Pz.type.bodySmall, color = c.tertiary,
        )

        Spacer(Modifier.height(Spacing.md)); ThinDivider(); Spacer(Modifier.height(Spacing.md))
        if (!s.showPersonality) {
            Text("Show my spending personality", style = Pz.type.bodySmall, color = c.primary, modifier = Modifier.clickable { actions.setShowPersonality(true) }.padding(vertical = 4.dp))
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionLabel("Your spending personality", Modifier.weight(1f))
                Text("JUST FOR FUN", style = Pz.type.label, color = c.tertiary)
            }
            Spacer(Modifier.height(6.dp))
            val p = s.personality
            if (p == null) {
                Text("Needs about a month and 20 payments to pick one.", style = Pz.type.bodySmall, color = c.secondary)
            } else {
                Text(p.personality.title, style = Pz.type.display, color = c.primary)
                Text(p.reason, style = Pz.type.body, color = c.secondary)
                Text("Based on the last ${if (p.windowDays >= 84) "3 months" else "${p.windowDays} days"}. A playful label, not a financial assessment.", style = Pz.type.bodySmall, color = c.tertiary, modifier = Modifier.padding(top = 4.dp))
            }
            Text("Hide", style = Pz.type.bodySmall, color = c.secondary, modifier = Modifier.clickable { actions.setShowPersonality(false) }.padding(vertical = 6.dp))
        }
    }
}
