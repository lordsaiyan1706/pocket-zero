package com.pocketzero.presentation.insights

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketzero.domain.insights.CalendarDay
import com.pocketzero.domain.insights.SpendingCalendar
import com.pocketzero.domain.insights.SpendingCalendars
import com.pocketzero.domain.models.Category
import com.pocketzero.domain.models.Transaction
import com.pocketzero.presentation.components.AmountText
import com.pocketzero.presentation.components.AppIcon
import com.pocketzero.presentation.components.CategoryVisuals
import com.pocketzero.presentation.components.title
import com.pocketzero.presentation.theme.LocalReducedMotion
import com.pocketzero.presentation.theme.Pz
import com.pocketzero.presentation.theme.Spacing
import com.pocketzero.utils.Formatters
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

private val dayTitle = DateTimeFormatter.ofPattern("EEEE, d MMM", Locale.ENGLISH)
private val spokenDay = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH)

/** Ink density for each spending level: graphite in light mode, chalk in dark. One hue, so it reads as amount. */
private val levelAlpha = floatArrayOf(0f, 0.12f, 0.26f, 0.45f, 0.72f)

/**
 * The cycle as a calendar: each day inked by how much was spent, the highest day marked in the accent, and the
 * selected day's payments listed beneath. Days ahead are left blank.
 */
@Composable
internal fun SpendingCalendarView(
    calendar: SpendingCalendar,
    dayItems: Map<LocalDate, List<Transaction>>,
    currency: String,
    categories: Map<String, Category>,
    onOpenTransaction: (String) -> Unit,
) {
    val days = calendar.days
    val initial = days.firstOrNull { it.isToday }?.date ?: days.firstOrNull { it.isHighest }?.date
    var selected by rememberSaveable(days.first().date) { mutableStateOf(initial?.toEpochDay()) }
    val selectedDate = selected?.let(LocalDate::ofEpochDay)
    val spansMonths = days.first().date.month != days.last().date.month

    Row(Modifier.fillMaxWidth()) {
        (0 until 7).forEach { i ->
            val dow = calendar.firstDayOfWeek.plus(i.toLong())
            Text(
                dow.getDisplayName(TextStyle.NARROW, Locale.getDefault()),
                style = Pz.type.label, color = Pz.colors.tertiary, textAlign = TextAlign.Center, modifier = Modifier.weight(1f),
            )
        }
    }
    Spacer(Modifier.height(6.dp))
    calendar.weeks.forEach { week ->
        Row(Modifier.fillMaxWidth()) {
            week.forEach { d ->
                Box(Modifier.weight(1f).aspectRatio(1f).padding(2.5.dp)) {
                    if (d != null) {
                        DayCell(d, d.date == selectedDate, showMonth = spansMonths && (d.date.dayOfMonth == 1 || d == days.first()), currency) {
                            selected = if (d.date == selectedDate) null else d.date.toEpochDay()
                        }
                    }
                }
            }
        }
    }
    Spacer(Modifier.height(Spacing.sm))
    Legend(calendar)

    selectedDate?.let { date ->
        val day = days.firstOrNull { it.date == date } ?: return@let
        Spacer(Modifier.height(Spacing.md))
        DayDetail(day, dayItems[date].orEmpty(), currency, categories, onOpenTransaction)
    }
}

@Composable
private fun DayCell(d: CalendarDay, selected: Boolean, showMonth: Boolean, currency: String, onClick: () -> Unit) {
    val c = Pz.colors
    val reduced = LocalReducedMotion.current
    val target = levelAlpha[d.level.coerceIn(0, SpendingCalendars.LEVELS)]
    val alpha by animateFloatAsState(target, if (reduced) tween(0) else tween(260), label = "ink")
    val shape = RoundedCornerShape(9.dp)
    // Dense days invert the numeral so it stays legible on the ink.
    val numeral = when {
        d.isFuture -> c.tertiary
        d.level >= 4 -> c.background
        else -> c.primary
    }
    val spoken = spokenDay.format(d.date) + when {
        d.isFuture -> ", upcoming"
        d.spentMinor == 0L -> ", no spending"
        else -> ", ${Formatters.money(d.spentMinor, currency)} spent" + if (d.isHighest) ", highest day" else ""
    }
    Box(
        Modifier
            .fillMaxSize()
            .clip(shape)
            .background(if (d.isFuture) Color.Transparent else c.primary.copy(alpha = alpha), shape)
            .then(
                when {
                    selected -> Modifier.border(1.5.dp, c.accent, shape)
                    d.isToday -> Modifier.border(1.dp, c.primary, shape)
                    d.level == 0 -> Modifier.border(0.75.dp, c.divider, shape)
                    else -> Modifier
                },
            )
            .clickable(enabled = !d.isFuture, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = spoken; this.selected = selected }
            .padding(2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (showMonth) {
                Text(d.date.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH).uppercase(), style = Pz.type.label.copy(fontSize = 7.sp), color = numeral.copy(alpha = 0.7f), maxLines = 1)
            }
            Text(d.date.dayOfMonth.toString(), style = Pz.type.mono.copy(fontSize = 12.sp), color = numeral, maxLines = 1)
        }
        if (d.isHighest) {
            Box(Modifier.align(Alignment.TopEnd).padding(3.dp).size(5.dp).background(c.accent, CircleShape))
        }
    }
}

@Composable
private fun Legend(calendar: SpendingCalendar) {
    val c = Pz.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Less", style = Pz.type.label, color = c.tertiary)
        Spacer(Modifier.width(6.dp))
        (0..SpendingCalendars.LEVELS).forEach { l ->
            Box(
                Modifier.padding(horizontal = 1.5.dp).size(10.dp).clip(RoundedCornerShape(3.dp))
                    .background(c.primary.copy(alpha = levelAlpha[l]))
                    .then(if (l == 0) Modifier.border(0.75.dp, c.divider, RoundedCornerShape(3.dp)) else Modifier),
            )
        }
        Spacer(Modifier.width(6.dp))
        Text("More", style = Pz.type.label, color = c.tertiary)
        Spacer(Modifier.weight(1f))
        Box(Modifier.size(5.dp).background(c.accent, CircleShape))
        Spacer(Modifier.width(5.dp))
        Text("Highest", style = Pz.type.label, color = c.tertiary)
    }
    Spacer(Modifier.height(Spacing.sm))
    val parts = buildList {
        add(plural(calendar.noSpendDays, "no-spend day"))
        if (calendar.longestNoSpendRun >= 2) add("longest run ${calendar.longestNoSpendRun} days")
    }
    Text(parts.joinToString(" · ").replaceFirstChar { it.uppercase() }, style = Pz.type.bodySmall, color = c.secondary)
}

@Composable
private fun DayDetail(day: CalendarDay, items: List<Transaction>, currency: String, categories: Map<String, Category>, onOpen: (String) -> Unit) {
    val c = Pz.colors
    Row(verticalAlignment = Alignment.Bottom) {
        Text(dayTitle.format(day.date), style = Pz.type.body, color = c.primary, modifier = Modifier.weight(1f))
        Text(if (day.spentMinor > 0) Formatters.money(day.spentMinor, currency) else "Nothing spent", style = Pz.type.mono, color = if (day.spentMinor > 0) c.primary else c.tertiary)
    }
    if (items.isEmpty()) return
    Spacer(Modifier.height(Spacing.xs))
    items.forEach { tx ->
        // Your share of a Splits-only expense has no transaction of its own to open.
        val openable = !tx.id.startsWith("split:")
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                .then(if (openable) Modifier.clickable { onOpen(tx.id) } else Modifier)
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            AppIcon(CategoryVisuals.icon(tx.categoryId, categories), size = 14.dp, color = com.pocketzero.presentation.theme.CategoryColors.of(tx.categoryId))
            Column(Modifier.weight(1f)) {
                Text(tx.title(), style = Pz.type.body, color = c.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    CategoryVisuals.name(tx.categoryId, categories) + " · " + Formatters.time(tx.occurredAt),
                    style = Pz.type.bodySmall, color = c.secondary, maxLines = 1,
                )
            }
            AmountText(tx)
        }
    }
}

private fun plural(n: Int, word: String) = "$n $word" + if (n == 1) "" else "s"
