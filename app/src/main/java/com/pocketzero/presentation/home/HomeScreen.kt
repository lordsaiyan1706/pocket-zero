package com.pocketzero.presentation.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pocketzero.domain.insights.CategoryAmount
import com.pocketzero.presentation.components.CategoryVisuals
import com.pocketzero.presentation.components.DotFont
import com.pocketzero.presentation.components.DotMatrixText
import com.pocketzero.presentation.components.DotScanner
import com.pocketzero.presentation.components.EmptyState
import com.pocketzero.presentation.components.IconAction
import com.pocketzero.presentation.components.MonoBar
import com.pocketzero.presentation.components.PulseDot
import com.pocketzero.presentation.components.SectionLabel
import com.pocketzero.presentation.components.ThinDivider
import com.pocketzero.presentation.components.TransactionRow
import com.pocketzero.presentation.components.animatedMinor
import com.pocketzero.presentation.components.rememberReveal
import com.pocketzero.presentation.theme.Pz
import com.pocketzero.presentation.theme.Radii
import com.pocketzero.presentation.theme.Spacing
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
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        viewModel.onResume()
        onPauseOrDispose { }
    }
    HomeContent(ui, onOpenTransaction, onSeeAll, onOpenReview, onOpenSettings, onOpenAutomation)
}

@Composable
fun HomeContent(
    ui: HomeUiState,
    onOpenTransaction: (String) -> Unit,
    onSeeAll: () -> Unit,
    onOpenReview: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAutomation: () -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize()) {
        item { Header(ui, onOpenSettings) }
        item { SpendHero(ui) }
        if (ui.pendingReview > 0) item { ReviewBanner(ui.pendingReview, onOpenReview) }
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
        items(ui.recent, key = { it.id }) { tx ->
            TransactionRow(tx, ui.categories, onClick = { onOpenTransaction(tx.id) }, showDate = true, modifier = Modifier.animateItem())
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
        DotMatrixText("PZ", dot = 3.dp, gap = 1.dp)
        Spacer(Modifier.width(10.dp))
        PulseDot(if (ui.automation.active) Pz.colors.accent else Pz.colors.tertiary, pulsing = ui.automation.active && ui.automation.processing, size = 6.dp)
        Spacer(Modifier.weight(1f))
        IconAction("settings", "Settings", onOpenSettings)
    }
    Column(Modifier.padding(horizontal = Spacing.screen).padding(top = Spacing.lg)) {
        Text(Formatters.monthTitle(ui.today), style = Pz.type.label, color = Pz.colors.primary, modifier = Modifier.semantics { heading() })
        Spacer(Modifier.height(4.dp))
        Text("Your money, accounted for.", style = Pz.type.bodySmall, color = Pz.colors.secondary)
    }
}

@Composable
private fun SpendHero(ui: HomeUiState) {
    val spent = ui.month?.spentMinor ?: 0L
    val shown = animatedMinor(spent)
    val reveal = rememberReveal(ui.loading)
    Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.screen).padding(top = Spacing.xl)) {
        SectionLabel("Total spent this month")
        Spacer(Modifier.height(Spacing.md))
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val text = Formatters.money(shown, ui.currency)
            val columns = Formatters.money(spent, ui.currency).sumOf { DotFont.width(it) + 1 }
            val density = LocalDensity.current
            val pitch = with(density) { (maxWidth.toPx() / columns.coerceAtLeast(1)).toDp() }
            val dot = (pitch * 0.74f).coerceIn(3.dp, 9.dp)
            val gap = (pitch * 0.26f).coerceIn(1.dp, 3.dp)
            DotMatrixText(text, dot = dot, gap = gap, reveal = reveal)
        }
        Spacer(Modifier.height(Spacing.lg))
        Row(Modifier.fillMaxWidth()) {
            Stat("Income", Formatters.money(ui.month?.incomeMinor ?: 0, ui.currency), Modifier.weight(1f), color = Pz.colors.income)
            Stat("Expenses", Formatters.money(ui.month?.grossExpenseMinor ?: 0, ui.currency), Modifier.weight(1f))
            ui.budgetMinor?.let { budget ->
                val left = budget - spent
                Stat(if (left >= 0) "Budget left" else "Over budget", Formatters.money(abs(left), ui.currency), Modifier.weight(1f), color = if (left >= 0) Pz.colors.primary else Pz.colors.expense)
            }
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
private fun Stat(label: String, value: String, modifier: Modifier, color: androidx.compose.ui.graphics.Color = Pz.colors.primary) {
    Column(modifier) {
        SectionLabel(label)
        Spacer(Modifier.height(4.dp))
        Text(value, style = Pz.type.mono, color = color, maxLines = 1)
    }
}

@Composable
private fun ReviewBanner(count: Int, onClick: () -> Unit) {
    Row(
        Modifier
            .padding(horizontal = Spacing.screen)
            .padding(top = Spacing.lg)
            .fillMaxWidth()
            .border(0.75.dp, Pz.colors.divider, RoundedCornerShape(Radii.md))
            .clickable(onClick = onClick)
            .padding(Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PulseDot(Pz.colors.accent, size = 6.dp, pulsing = false)
        Spacer(Modifier.width(Spacing.md))
        Text(
            if (count == 1) "1 transaction needs a quick look" else "$count transactions need a quick look",
            style = Pz.type.body, color = Pz.colors.primary, modifier = Modifier.weight(1f),
        )
        Text("REVIEW", style = Pz.type.label, color = Pz.colors.primary)
    }
}

@Composable
private fun Breakdown(ui: HomeUiState) {
    val cats = ui.month?.byCategory.orEmpty()
    if (cats.isEmpty()) return
    val top = cats.take(5)
    val rest = cats.drop(5)
    val rows: List<Pair<String, CategoryAmount>> = top.map { CategoryVisuals.name(it.categoryId, ui.categories) to it } +
        if (rest.isNotEmpty()) listOf("Everything else" to CategoryAmount("rest", rest.sumOf { it.amountMinor }, rest.sumOf { it.share.toDouble() }.toFloat())) else emptyList()
    val max = rows.maxOf { it.second.amountMinor }.toFloat().coerceAtLeast(1f)
    Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.screen).padding(top = Spacing.xl).animateContentSize()) {
        SectionLabel("Where it went")
        Spacer(Modifier.height(Spacing.md))
        rows.forEach { (name, c) ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(name, style = Pz.type.bodySmall, color = Pz.colors.primary, modifier = Modifier.weight(1f))
                Text("${(c.share * 100).toInt()}%", style = Pz.type.label, color = Pz.colors.tertiary)
                Spacer(Modifier.width(Spacing.md))
                Text(Formatters.money(c.amountMinor, ui.currency, decimals = false), style = Pz.type.mono, color = Pz.colors.primary)
            }
            Spacer(Modifier.height(6.dp))
            MonoBar(c.amountMinor / max, height = 3.dp)
            Spacer(Modifier.height(14.dp))
        }
    }
}

@Composable
private fun AutomationCard(a: AutomationUi, onOpen: () -> Unit) {
    val c = Pz.colors
    Column(
        Modifier
            .padding(horizontal = Spacing.screen)
            .padding(top = Spacing.lg)
            .fillMaxWidth()
            .border(0.75.dp, c.divider, RoundedCornerShape(Radii.md))
            .clickable(onClick = onOpen)
            .padding(Spacing.md),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PulseDot(if (a.active) c.income else c.accent, size = 7.dp, pulsing = a.active)
            Spacer(Modifier.width(10.dp))
            Text(
                when {
                    !a.accessGranted -> "AUTOMATION OFF"
                    !a.enabled -> "AUTOMATION PAUSED"
                    else -> "AUTOMATION ACTIVE"
                },
                style = Pz.type.label, color = c.primary, modifier = Modifier.weight(1f),
            )
            AnimatedVisibility(a.processing) { DotScanner(dots = 8) }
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
            ThinDivider()
            Spacer(Modifier.height(Spacing.md))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                MiniStat("Captured", a.capturedThisMonth.toString())
                MiniStat("Duplicates stopped", a.duplicatesPrevented.toString())
                MiniStat("Last", a.lastDetectionAt?.let { Formatters.ago(it) } ?: "—")
            }
        }
    }
}

@Composable
private fun MiniStat(label: String, value: String) {
    Column {
        Text(value, style = Pz.type.monoLarge, color = Pz.colors.primary)
        Text(label.uppercase(), style = Pz.type.label, color = Pz.colors.tertiary)
    }
}
