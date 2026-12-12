package com.pocketzero.presentation.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pocketzero.domain.categorization.CategoryIds
import com.pocketzero.domain.models.Category
import com.pocketzero.domain.models.ReviewStatus
import com.pocketzero.domain.models.Transaction
import com.pocketzero.domain.models.TransactionType
import com.pocketzero.domain.parsers.SourceRegistry
import com.pocketzero.presentation.theme.Pz
import com.pocketzero.presentation.theme.Radii
import com.pocketzero.presentation.theme.Spacing
import com.pocketzero.utils.Formatters

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier, color: Color = Pz.colors.secondary) {
    Text(text.uppercase(), style = Pz.type.label, color = color, modifier = modifier)
}

@Composable
fun ThinDivider(modifier: Modifier = Modifier) = HorizontalDivider(modifier, thickness = 0.5.dp, color = Pz.colors.divider)

@Composable
fun ScreenHeader(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = Spacing.screen, vertical = Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconAction("back", "Back", onBack)
            Spacer(Modifier.width(Spacing.sm))
        }
        Text(title, style = Pz.type.display, color = Pz.colors.primary, modifier = Modifier.weight(1f))
        actions()
    }
}

@Composable
fun IconAction(icon: String, description: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = Pz.colors.primary) {
    Box(
        modifier
            .size(40.dp)
            .clip(RoundedCornerShape(Radii.pill))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { AppIcon(icon, size = 22.dp, color = color) }
}

/** Animates between monetary values, counting through intermediate amounts. */
@Composable
fun animatedMinor(target: Long, durationMs: Int = 900): Long {
    var from by remember { mutableLongStateOf(0L) }
    var shown by remember { mutableLongStateOf(0L) }
    val progress = remember { Animatable(1f) }
    LaunchedEffect(target) {
        from = shown
        progress.snapTo(0f)
        progress.animateTo(1f, tween(durationMs, easing = FastOutSlowInEasing))
    }
    shown = from + ((target - from) * progress.value).toLong()
    if (progress.value >= 1f) shown = target
    return shown
}

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val haptics = LocalHapticFeedback.current
    Box(
        modifier
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(Radii.pill))
            .background(if (enabled) Pz.colors.primary else Pz.colors.surfaceRaised)
            .clickable(enabled = enabled, role = Role.Button) { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); onClick() }
            .padding(horizontal = Spacing.md),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = Pz.type.title.copy(fontSize = Pz.type.body.fontSize), color = if (enabled) Pz.colors.background else Pz.colors.tertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, color: Color = Pz.colors.primary) {
    Box(
        modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(Radii.pill))
            .border(BorderStroke(1.dp, if (enabled) Pz.colors.tertiary else Pz.colors.divider), RoundedCornerShape(Radii.pill))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = Spacing.md),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = Pz.type.title.copy(fontSize = Pz.type.body.fontSize), color = if (enabled) color else Pz.colors.tertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .clip(RoundedCornerShape(Radii.pill))
            .then(if (selected) Modifier.background(Pz.colors.primary) else Modifier.border(0.75.dp, Pz.colors.divider, RoundedCornerShape(Radii.pill)))
            .clickable(role = Role.Checkbox, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(text, style = Pz.type.bodySmall, color = if (selected) Pz.colors.background else Pz.colors.primary)
    }
}

@Composable
fun SettingRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: String? = null,
    value: String? = null,
    onClick: (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = Spacing.screen, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            AppIcon(icon, size = 20.dp, color = Pz.colors.secondary)
            Spacer(Modifier.width(Spacing.md))
        }
        // Values are capped in width so a long one wraps on the right instead of crushing the title.
        Column(Modifier.weight(1f)) {
            Text(title, style = Pz.type.body, color = Pz.colors.primary)
            if (subtitle != null) Text(subtitle, style = Pz.type.bodySmall, color = Pz.colors.secondary)
        }
        if (value != null) {
            Spacer(Modifier.width(Spacing.md))
            Text(
                value, style = Pz.type.mono, color = Pz.colors.secondary, maxLines = 2, overflow = TextOverflow.Ellipsis,
                textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.widthIn(max = 180.dp),
            )
            Spacer(Modifier.width(Spacing.sm))
        }
        if (trailing != null) trailing() else if (onClick != null) AppIcon("chevron", size = 18.dp, color = Pz.colors.tertiary)
    }
}

@Composable
fun ToggleRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit, subtitle: String? = null, icon: String? = null, enabled: Boolean = true) {
    SettingRow(title = title, subtitle = subtitle, icon = icon, onClick = if (enabled) ({ onChange(!checked) }) else null) {
        PzSwitch(checked, onChange, enabled)
    }
}

@Composable
fun PzSwitch(checked: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true) {
    Switch(
        checked = checked,
        onCheckedChange = onChange,
        enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedThumbColor = Pz.colors.background,
            checkedTrackColor = Pz.colors.primary,
            checkedBorderColor = Pz.colors.primary,
            uncheckedThumbColor = Pz.colors.secondary,
            uncheckedTrackColor = Pz.colors.background,
            uncheckedBorderColor = Pz.colors.tertiary,
        ),
    )
}

/** Monochrome horizontal bar used for category distribution. */
@Composable
fun MonoBar(fraction: Float, modifier: Modifier = Modifier, height: Dp = 4.dp, color: Color = Pz.colors.primary) {
    Canvas(modifier.fillMaxWidth().height(height)) {
        val y = size.height / 2
        drawLine(Pz_dim(color), Offset(0f, y), Offset(size.width, y), size.height, StrokeCap.Round)
        if (fraction > 0f) drawLine(color, Offset(0f, y), Offset(size.width * fraction.coerceIn(0.01f, 1f), y), size.height, StrokeCap.Round)
    }
}

private fun Pz_dim(c: Color) = c.copy(alpha = 0.12f)

object CategoryVisuals {
    fun icon(categoryId: String, categories: Map<String, Category>): String {
        val icon = categories[categoryId]?.icon ?: "dot"
        return if (AppIcons.has(icon)) icon else "dot"
    }

    fun name(categoryId: String, categories: Map<String, Category>): String = categories[categoryId]?.name ?: categoryId.replaceFirstChar { it.uppercase() }
}

fun Transaction.isMoneyIn(): Boolean = type == TransactionType.INCOME || type == TransactionType.REFUND || type == TransactionType.REVERSAL

fun Transaction.isNeutral(): Boolean = type == TransactionType.TRANSFER || type == TransactionType.CREDIT_CARD_PAYMENT || type == TransactionType.UNKNOWN

fun Transaction.title(): String = merchant ?: when (type) {
    TransactionType.INCOME -> "Money received"
    TransactionType.REFUND -> "Refund"
    TransactionType.REVERSAL -> "Reversal"
    TransactionType.TRANSFER -> "Transfer"
    TransactionType.CASH_WITHDRAWAL -> "Cash withdrawal"
    TransactionType.CREDIT_CARD_PAYMENT -> "Card bill payment"
    else -> "Payment"
}

fun Transaction.sourceLabel(): String = if (isManual) "MANUAL" else SourceRegistry.displayName(sourcePackage).uppercase()

@Composable
fun AmountText(tx: Transaction, style: TextStyle = Pz.type.mono, modifier: Modifier = Modifier) {
    val c = Pz.colors
    val signColor = when {
        tx.isNeutral() -> c.secondary
        tx.isMoneyIn() -> c.income
        else -> c.expense
    }
    val sign = when {
        tx.isNeutral() -> ""
        tx.isMoneyIn() -> "+"
        else -> "−"
    }
    val text = buildAnnotatedString {
        withStyle(SpanStyle(color = signColor)) { append(sign) }
        withStyle(SpanStyle(color = if (tx.isNeutral()) c.secondary else if (tx.isMoneyIn()) c.income else c.primary)) {
            append(Formatters.money(tx.amountMinor, tx.currency))
        }
    }
    Text(text, style = style, modifier = modifier, maxLines = 1)
}

@Composable
fun TransactionRow(tx: Transaction, categories: Map<String, Category>, onClick: () -> Unit, modifier: Modifier = Modifier, showDate: Boolean = false, badge: String? = null) {
    val c = Pz.colors
    Row(
        modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = Spacing.screen, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).background(c.surfaceRaised, RoundedCornerShape(Radii.pill)),
            contentAlignment = Alignment.Center,
        ) {
            AppIcon(CategoryVisuals.icon(tx.categoryId, categories), size = 18.dp, color = if (tx.reviewStatus == ReviewStatus.SUGGESTED) c.tertiary else c.primary)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    tx.title(),
                    style = Pz.type.body,
                    color = if (tx.reviewStatus == ReviewStatus.SUGGESTED) c.secondary else c.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (tx.reviewStatus != ReviewStatus.CONFIRMED) {
                    Spacer(Modifier.width(6.dp))
                    Canvas(Modifier.size(6.dp).semantics { contentDescription = "Needs review" }) { drawCircle(c.accent) }
                }
                if (tx.isRecurring) {
                    Spacer(Modifier.width(6.dp))
                    AppIcon("repeat", size = 12.dp, color = c.tertiary)
                }
            }
            Spacer(Modifier.height(2.dp))
            val meta = buildList {
                add(badge ?: CategoryVisuals.name(tx.categoryId, categories))
                add(if (showDate) Formatters.relativeDay(tx.occurredAt) + " " + Formatters.time(tx.occurredAt) else Formatters.time(tx.occurredAt))
                add(if (tx.isManual) "Manual" else SourceRegistry.displayName(tx.sourcePackage))
            }
            Text(meta.joinToString(" · "), style = Pz.type.bodySmall, color = c.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(Spacing.sm))
        AmountText(tx)
    }
}

@Composable
fun EmptyState(title: String, body: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(Spacing.xl), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Text(title, style = Pz.type.display, color = Pz.colors.primary)
        Text(body, style = Pz.type.bodySmall, color = Pz.colors.secondary)
    }
}

/** A short "recorded" checkmark that draws itself. */
@Composable
fun AnimatedCheck(modifier: Modifier = Modifier, color: Color = Pz.colors.primary, trigger: Any? = Unit) {
    val p = remember(trigger) { Animatable(0f) }
    LaunchedEffect(trigger) { p.animateTo(1f, tween(450, easing = FastOutSlowInEasing)) }
    Canvas(modifier.size(40.dp)) {
        val w = size.width
        val a = Offset(w * 0.22f, w * 0.52f)
        val b = Offset(w * 0.42f, w * 0.72f)
        val cEnd = Offset(w * 0.80f, w * 0.30f)
        val stroke = w * 0.08f
        drawCircle(color.copy(alpha = 0.15f * p.value), w / 2)
        val first = (p.value / 0.4f).coerceIn(0f, 1f)
        drawLine(color, a, Offset(a.x + (b.x - a.x) * first, a.y + (b.y - a.y) * first), stroke, StrokeCap.Round)
        if (p.value > 0.4f) {
            val second = ((p.value - 0.4f) / 0.6f).coerceIn(0f, 1f)
            drawLine(color, b, Offset(b.x + (cEnd.x - b.x) * second, b.y + (cEnd.y - b.y) * second), stroke, StrokeCap.Round)
        }
    }
}

fun categoryForTypeDefault(type: TransactionType): String = when (type) {
    TransactionType.INCOME -> CategoryIds.INCOME
    TransactionType.TRANSFER, TransactionType.CREDIT_CARD_PAYMENT -> CategoryIds.TRANSFERS
    TransactionType.CASH_WITHDRAWAL -> CategoryIds.CASH
    else -> CategoryIds.OTHERS
}
