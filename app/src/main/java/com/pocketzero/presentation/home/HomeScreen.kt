package com.pocketzero.presentation.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.unit.sp
import com.pocketzero.presentation.components.Flow
import com.pocketzero.presentation.components.MetricChip
import com.pocketzero.presentation.components.RollingFigure
import com.pocketzero.presentation.components.SheetPart
import com.pocketzero.presentation.components.rememberSettle
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pocketzero.domain.insights.CategoryAmount
import com.pocketzero.presentation.components.CategoryVisuals
import com.pocketzero.presentation.components.EmptyState
import com.pocketzero.presentation.components.HeroFigure
import com.pocketzero.presentation.components.ProgressLine
import com.pocketzero.presentation.components.Wordmark
import com.pocketzero.presentation.components.IconAction
import com.pocketzero.presentation.components.MonoBar
import com.pocketzero.presentation.components.ReceiptBar
import com.pocketzero.presentation.components.ReceiptHeader
import com.pocketzero.presentation.components.ReceiptLine
import com.pocketzero.presentation.components.ReceiptRule
import com.pocketzero.presentation.components.ThermalReceipt
import androidx.compose.ui.graphics.graphicsLayer
import com.pocketzero.presentation.components.PulseDot
import com.pocketzero.presentation.components.SectionLabel
import com.pocketzero.presentation.components.ThinDivider
import com.pocketzero.presentation.components.TransactionRow
import com.pocketzero.presentation.components.animatedMinor
import com.pocketzero.presentation.theme.Pz
import com.pocketzero.presentation.theme.Radii
import com.pocketzero.presentation.theme.Spacing
import com.pocketzero.presentation.theme.Elevation
import com.pocketzero.presentation.theme.Tactile
import com.pocketzero.presentation.theme.brushedBrush
import com.pocketzero.presentation.theme.pzSurface
import com.pocketzero.presentation.theme.tactileClickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import com.pocketzero.utils.Formatters
import kotlin.math.abs

@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onOpenTransaction: (String) -> Unit,
    onSeeAll: () -> Unit,
    onOpenReview: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAutomation: () -> Unit,
    onOpenSms: () -> Unit = {},
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        viewModel.onResume()
        onPauseOrDispose { }
    }
    HomeContent(ui, onOpenTransaction, onSeeAll, onOpenReview, onOpenSettings, onOpenAutomation, onOpenSms, viewModel::dismissSmsPrompt)
}

@Composable
fun HomeContent(
    ui: HomeUiState,
    onOpenTransaction: (String) -> Unit,
    onSeeAll: () -> Unit,
    onOpenReview: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAutomation: () -> Unit,
    onOpenSms: () -> Unit = {},
    onDismissSms: () -> Unit = {},
) {
    LazyColumn(Modifier.fillMaxSize()) {
        item { Header(ui, onOpenSettings) }
        item { SpendHero(ui) }
        if (ui.pendingReview > 0) item { ReviewBanner(ui.pendingReview, onOpenReview) }
        if (ui.showSmsPrompt) item { SmsPrompt(onOpenSms, onDismissSms) }
        item { Breakdown(ui) }
        item { AutomationCard(ui.automation, onOpenAutomation) }
        item {
            Row(Modifier.fillMaxWidth().padding(start = Spacing.screen, end = Spacing.sm, top = Spacing.xl, bottom = Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
                SectionLabel("Recent activity", Modifier.weight(1f))
                Text("SEE ALL", style = Pz.type.label, color = Pz.colors.primary, modifier = Modifier.clickable(onClick = onSeeAll).padding(12.dp))
            }
        }
        if (!ui.loading && ui.recent.isEmpty()) {
            item { EmptyState("Nothing yet", "Payments appear here as they happen. You can also add one with +.") }
        }
        itemsIndexed(ui.recent, key = { _, tx -> tx.id }) { i, tx ->
            val part = when { ui.recent.size == 1 -> SheetPart.SINGLE; i == 0 -> SheetPart.FIRST; i == ui.recent.lastIndex -> SheetPart.LAST; else -> SheetPart.MIDDLE }
            TransactionRow(tx, ui.categories, onClick = { onOpenTransaction(tx.id) }, showDate = true, modifier = Modifier.animateItem(), badge = ui.badges[tx.id], sheet = part)
        }
        item { Spacer(Modifier.height(120.dp)) }
    }
}

@Composable
private fun Header(ui: HomeUiState, onOpenSettings: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(start = Spacing.screen, end = Spacing.sm, top = Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Wordmark()
        Spacer(Modifier.width(10.dp))
        PulseDot(if (ui.automation.active) Pz.colors.accent else Pz.colors.tertiary, pulsing = ui.automation.active && ui.automation.processing, size = 6.dp)
        Spacer(Modifier.weight(1f))
        IconAction("settings", "Settings", onOpenSettings)
    }
    Column(Modifier.padding(horizontal = Spacing.screen).padding(top = Spacing.lg)) {
        Text(Formatters.cycleTitle(ui.cycle.start, ui.cycle.endInclusive), style = Pz.type.label, color = Pz.colors.primary, modifier = Modifier.semantics { heading() })
        Spacer(Modifier.height(4.dp))
        Text("Your money, accounted for.", style = Pz.type.bodySmall, color = Pz.colors.secondary)
    }
}

@Composable
private fun SpendHero(ui: HomeUiState) {
    val spent = ui.month?.spentMinor ?: 0L
    Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.screen).padding(top = Spacing.xl)) {
        SectionLabel("Total spent this month")
        Spacer(Modifier.height(Spacing.sm))
        RollingFigure(spent, ui.currency)
        Spacer(Modifier.height(Spacing.lg))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MetricChip("Income", Formatters.money(ui.month?.incomeMinor ?: 0, ui.currency), Flow.IN, Modifier.weight(1f))
            MetricChip("Expenses", Formatters.money(ui.month?.grossExpenseMinor ?: 0, ui.currency), Flow.OUT, Modifier.weight(1f))
        }
        ui.budgetMinor?.let { budget ->
            val left = budget - spent
            val settle = rememberSettle(budget to spent)
            Spacer(Modifier.height(Spacing.md))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(if (left >= 0) "Budget left" else "Over budget", style = Pz.type.bodySmall, color = Pz.colors.secondary, modifier = Modifier.weight(1f))
                Text(Formatters.money(abs(left), ui.currency) + " of " + Formatters.money(budget, ui.currency, decimals = false),
                    style = Pz.type.bodySmall, color = if (left >= 0) Pz.colors.primary else Pz.colors.expense)
            }
            Spacer(Modifier.height(6.dp))
            MonoBar((spent.toFloat() / budget).coerceIn(0f, 1f) * settle, height = 5.dp, color = if (left >= 0) Pz.colors.primary else Pz.colors.expense)
        }
        ui.estimatedBalanceMinor?.let { bal ->
            Spacer(Modifier.height(Spacing.md))
            Text("EST. BALANCE  ${Formatters.money(bal, ui.currency)}", style = Pz.type.label, color = Pz.colors.secondary)
        }
        ui.changePercent?.let { pct ->
            Spacer(Modifier.height(Spacing.md))
            val arrow = if (pct > 0) "▲" else if (pct < 0) "▼" else "="
            Text(
                "$arrow ${abs(pct)}% vs same days last month",
                style = Pz.type.label,
                color = if (pct > 0) Pz.colors.expense else Pz.colors.secondary,
            )
        }
        ui.month?.let { m ->
            if (m.refundsMinor > 0) {
                Spacer(Modifier.height(6.dp))
                Text("Includes ${Formatters.money(m.refundsMinor, ui.currency)} refunded", style = Pz.type.label, color = Pz.colors.secondary)
            }
            if (m.foreignCurrencyExcluded > 0) {
                Spacer(Modifier.height(6.dp))
                Text("${m.foreignCurrencyExcluded} foreign-currency entries not in total", style = Pz.type.label, color = Pz.colors.tertiary)
            }
        }
    }
}

@Composable
private fun ReviewBanner(count: Int, onClick: () -> Unit) {
    Row(
        Modifier
            .padding(horizontal = Spacing.screen)
            .padding(top = Spacing.lg)
            .fillMaxWidth()
            .tactileClickable(pressedScale = Tactile.CARD_PRESSED_SCALE, onClick = onClick)
            .pzSurface(Elevation.Raised, RoundedCornerShape(14.dp))
            .padding(Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusLight(Pz.colors.accent, pulsing = false)
        Spacer(Modifier.width(Spacing.md))
        Text(
            if (count == 1) "1 transaction needs a quick look" else "$count transactions need a quick look",
            style = Pz.type.body, color = Pz.colors.primary, modifier = Modifier.weight(1f),
        )
        Text("REVIEW", style = Pz.type.label, color = Pz.colors.primary)
    }
}

/** One-time suggestion to build history from past bank SMS. */
@Composable
private fun SmsPrompt(onOpen: () -> Unit, onDismiss: () -> Unit) {
    Column(
        Modifier.padding(horizontal = Spacing.screen).padding(top = Spacing.md).fillMaxWidth()
            .pzSurface(Elevation.Raised, RoundedCornerShape(14.dp)).padding(Spacing.md),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            com.pocketzero.presentation.components.AppIcon("sms", size = 18.dp, color = Pz.colors.secondary)
            Spacer(Modifier.width(Spacing.sm))
            Text("Fill in your history from bank SMS", style = Pz.type.title, color = Pz.colors.primary)
        }
        Text(
            "Read past messages from your bank and cards, on this phone, and review them before anything is added.",
            style = Pz.type.bodySmall, color = Pz.colors.secondary, modifier = Modifier.padding(top = 4.dp),
        )
        Spacer(Modifier.height(Spacing.md))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            com.pocketzero.presentation.components.PrimaryButton("Scan SMS", onOpen, Modifier.weight(1f))
            com.pocketzero.presentation.components.SecondaryButton("Not now", onDismiss, Modifier.weight(1f))
        }
    }
}

/** Spending summary printed on thermal paper: a line and printed bar per category, then the total. */
@Composable
private fun Breakdown(ui: HomeUiState) {
    val cats = ui.month?.byCategory.orEmpty()
    if (cats.isEmpty()) return
    val top = cats.take(5)
    val rest = cats.drop(5)
    val rows: List<Pair<String, CategoryAmount>> = top.map { CategoryVisuals.name(it.categoryId, ui.categories) to it } +
        if (rest.isNotEmpty()) listOf("Everything else" to CategoryAmount("rest", rest.sumOf { it.amountMinor }, rest.sumOf { it.share.toDouble() }.toFloat())) else emptyList()
    val max = rows.maxOf { it.second.amountMinor }.toFloat().coerceAtLeast(1f)
    val settle = rememberSettle(rows.map { it.second.amountMinor })
    // Lines print one after another as the receipt settles in.
    fun reveal(i: Int) = (settle * (rows.size + 2) - i).coerceIn(0f, 1f)
    Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.screen).padding(top = Spacing.xl)) {
        SectionLabel("Where it went")
        Spacer(Modifier.height(Spacing.md))
        ThermalReceipt(Modifier.fillMaxWidth()) {
            ReceiptHeader("Spend · " + Formatters.shortMonth(ui.cycle.labelMonth.atDay(1)))
            rows.forEachIndexed { i, (name, c) ->
                ReceiptLine(name, Formatters.money(c.amountMinor, ui.currency, decimals = false), reveal = reveal(i))
                Box(Modifier.graphicsLayer { alpha = reveal(i) }) { ReceiptBar(c.amountMinor / max * reveal(i)) }
                Spacer(Modifier.height(4.dp))
            }
            ReceiptRule()
            ReceiptLine("Total", Formatters.money(ui.month?.spentMinor ?: 0, ui.currency), bold = true, reveal = reveal(rows.size))
        }
    }
}

@Composable
private fun AutomationCard(a: AutomationUi, onOpen: () -> Unit) {
    val c = Pz.colors
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier
            .padding(horizontal = Spacing.screen)
            .padding(top = Spacing.lg)
            .fillMaxWidth()
            .tactileClickable(pressedScale = Tactile.CARD_PRESSED_SCALE, onClick = onOpen)
            .pzSurface(Elevation.Floating, shape, grain = true),
    ) {
        // Brushed-metal rail along the top edge.
        Box(Modifier.padding(horizontal = 18.dp).fillMaxWidth().height(2.dp).background(brushedBrush(), RoundedCornerShape(1.dp)))
        Column(Modifier.padding(Spacing.md)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusLight(if (a.active) c.income else c.accent, pulsing = a.active)
                Spacer(Modifier.width(12.dp))
                Text(
                    when {
                        !a.accessGranted -> "AUTOMATION OFF"
                        !a.enabled -> "AUTOMATION PAUSED"
                        else -> "AUTOMATION ACTIVE"
                    },
                    style = Pz.type.label, color = c.primary, modifier = Modifier.weight(1f),
                )
                AnimatedVisibility(a.processing) { ProgressLine() }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                when {
                    !a.accessGranted -> "Notification access is off. Tap to turn on automatic capture."
                    !a.enabled -> "Capture is paused. Tap to resume."
                    a.processing -> "Reading a new notification…"
                    else -> "Listening for transaction notifications."
                },
                style = Pz.type.bodySmall, color = c.secondary,
            )
            if (a.accessGranted) {
                Spacer(Modifier.height(Spacing.md))
                // Stats sit in an inset tray.
                Row(
                    Modifier.fillMaxWidth().pzSurface(Elevation.Inset, RoundedCornerShape(12.dp)).padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    val captured = a.capturedThisMonth.toString()
                    val dupes = a.duplicatesPrevented.toString()
                    val last = a.lastDetectionAt?.let { Formatters.ago(it) } ?: "—"
                    // One size for all three values so their baselines align.
                    val valueSize = if (maxOf(captured.length, dupes.length, last.length) > 5) 19.sp else 22.sp
                    MiniStat("Captured", captured, valueSize, Modifier.weight(0.85f))
                    MiniStat("Duplicates stopped", dupes, valueSize, Modifier.weight(1.2f))
                    MiniStat("Last captured", last, valueSize, Modifier.weight(1f))
                }
            }
        }
    }
}

/** A small indicator light seated in an inset socket. */
@Composable
private fun StatusLight(color: androidx.compose.ui.graphics.Color, pulsing: Boolean) {
    Box(Modifier.size(14.dp).pzSurface(Elevation.Inset, RoundedCornerShape(50)), contentAlignment = Alignment.Center) {
        PulseDot(color, size = 7.dp, pulsing = pulsing)
    }
}

/** One metric column: value on one line (never wraps), label beneath. Columns share the width equally. */
@Composable
private fun MiniStat(label: String, value: String, valueSize: androidx.compose.ui.unit.TextUnit, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(value, style = Pz.type.monoLarge.copy(fontSize = valueSize), color = Pz.colors.primary, maxLines = 1, softWrap = false)
        Text(label, style = Pz.type.bodySmall.copy(fontSize = 11.sp), color = Pz.colors.tertiary, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}
