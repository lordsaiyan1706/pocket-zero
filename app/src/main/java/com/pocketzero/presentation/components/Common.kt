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
import androidx.compose.ui.draw.drawBehind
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
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.stateDescription
import com.pocketzero.presentation.theme.Elevation
import com.pocketzero.presentation.theme.Tactile
import com.pocketzero.presentation.theme.pressTransform
import com.pocketzero.presentation.theme.pzSurface
import com.pocketzero.presentation.theme.rememberPress
import com.pocketzero.presentation.theme.tactileClickable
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
            .tactileClickable(pressedScale = 0.9f, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { AppIcon(icon, size = 22.dp, color = color) }
}

/** Animates between monetary values, counting through intermediate amounts. */
@Composable
fun animatedMinor(target: Long, durationMs: Int = 900): Long {
    if (Pz.reducedMotion) return target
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

/** The primary key (white in dark, black in light): lit from above, sinks and darkens on top when pressed. */
@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val (source, p) = rememberPress()
    val shape = RoundedCornerShape(Radii.pill)
    val k = Pz.controls
    val shadowScale = Pz.materials.shadowScale
    val fill = if (!enabled) Brush.verticalGradient(listOf(k.disabledFill, k.disabledFill))
    else Brush.verticalGradient(listOf(lerp(k.keyFill[0], k.keyFillPressed[0], p), lerp(k.keyFill[1], k.keyFillPressed[1], p)))
    Box(
        modifier
            .heightIn(min = 52.dp)
            .pressTransform(p)
            .shadow(if (enabled) (6 * shadowScale * (1f - 0.8f * p)).dp else 0.dp, shape, ambientColor = Color.Black, spotColor = Color.Black)
            .background(fill, shape)
            .border(0.75.dp, Brush.verticalGradient(k.keyEdge), shape)
            .clickable(interactionSource = source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = Spacing.md),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = Pz.type.title.copy(fontSize = Pz.type.body.fontSize), color = if (enabled) k.keyContent else k.disabledContent, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Raised dark pill; sinks into the page when pressed. */
@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, color: Color = Pz.colors.primary) {
    val (source, p) = rememberPress()
    val shape = RoundedCornerShape(Radii.pill)
    Box(
        modifier
            .heightIn(min = 48.dp)
            .pressTransform(p)
            .pzSurface(if (enabled) Elevation.Raised else Elevation.Flat, shape, pressed = p)
            .then(if (enabled) Modifier.border(0.75.dp, Pz.controls.secondaryBorder, shape) else Modifier.border(0.75.dp, Pz.colors.divider, shape))
            .clickable(interactionSource = source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = Spacing.md),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = Pz.type.title.copy(fontSize = Pz.type.body.fontSize), color = if (enabled) color else Pz.colors.tertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Selected chips are keys (silver in dark, black in light); unselected sit as small raised pills. */
@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(Radii.pill)
    val k = Pz.controls
    Box(
        modifier
            .tactileClickable(role = Role.Checkbox, onClick = onClick)
            .semantics { stateDescription = if (selected) "Selected" else "Not selected" }
            .then(
                if (selected) Modifier.shadow((3 * Pz.materials.shadowScale).dp, shape, ambientColor = Color.Black, spotColor = Color.Black)
                    .background(k.selectedFill, shape)
                    .border(0.75.dp, Brush.verticalGradient(k.keyEdge), shape)
                else Modifier.pzSurface(Elevation.Raised, shape).border(0.75.dp, k.secondaryBorder, shape),
            )
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(text, style = Pz.type.bodySmall, color = if (selected) k.keyContent else Pz.colors.primary)
    }
}

/** Horizontal padding for rows; panels reduce it so content keeps a comfortable inset inside the surface. */
val LocalRowPadding = androidx.compose.runtime.compositionLocalOf { Spacing.screen }

/** A titled group of rows on one raised panel. Rows inside are separated by fine rules. */
@Composable
fun SettingsPanel(title: String, content: @Composable () -> Unit) {
    Spacer(Modifier.height(Spacing.lg))
    SectionLabel(title, Modifier.padding(horizontal = Spacing.screen + 4.dp, vertical = Spacing.sm))
    Column(Modifier.padding(horizontal = 12.dp).fillMaxWidth().pzSurface(Elevation.Raised, RoundedCornerShape(Radii.panel)).padding(vertical = 4.dp)) {
        androidx.compose.runtime.CompositionLocalProvider(LocalRowPadding provides 16.dp) { content() }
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
            .then(if (onClick != null) Modifier.tactileClickable(pressedScale = Tactile.CARD_PRESSED_SCALE, haptic = false, onClick = onClick) else Modifier)
            .padding(horizontal = LocalRowPadding.current, vertical = 14.dp),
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

/** Inset track with a raised knob that travels on the shared spring. Colours come from [Pz.controls]. */
@Composable
fun PzSwitch(checked: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true) {
    val travel by animateFloatAsState(if (checked) 1f else 0f, Tactile.spring(), label = "switch")
    val track = RoundedCornerShape(Radii.pill)
    val k = Pz.controls
    // Dark dims the whole switch when disabled (state still visible); light swaps to flat disabled colours.
    val disabledColours = !enabled && k.switchDisabledAlpha >= 1f
    val trackColor = if (disabledColours) k.switchTrackDisabled else lerp(k.switchTrackOff, k.switchTrackOn, travel)
    val thumb = if (disabledColours) k.switchThumbDisabled
    else listOf(lerp(k.switchThumbOff[0], k.switchThumbOn[0], travel), lerp(k.switchThumbOff[1], k.switchThumbOn[1], travel))
    Box(
        Modifier
            .size(width = 48.dp, height = 28.dp)
            .graphicsLayer { alpha = if (enabled) 1f else k.switchDisabledAlpha }
            .pzSurface(Elevation.Inset, track)
            .background(trackColor, track)
            .tactileClickable(enabled = enabled, role = Role.Switch, pressedScale = 0.96f) { onChange(!checked) }
            .semantics { stateDescription = if (checked) "On" else "Off" }
            .padding(3.dp),
    ) {
        Box(
            Modifier
                .graphicsLayer { translationX = 20.dp.toPx() * travel }
                .size(22.dp)
                .shadow(3.dp, CircleShape, ambientColor = Color.Black, spotColor = Color.Black)
                .background(Brush.verticalGradient(thumb), CircleShape)
                .border(0.75.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.25f), Color.Transparent)), CircleShape),
        )
    }
}

/** Horizontal bar with depth: an inset groove and a fill lit along its top edge. */
@Composable
fun MonoBar(fraction: Float, modifier: Modifier = Modifier, height: Dp = 4.dp, color: Color = Pz.controls.progressFill, brushed: Boolean = false) {
    val m = Pz.materials
    val trackColor = Pz.controls.progressTrack
    Canvas(modifier.fillMaxWidth().height(height + 2.dp)) {
        val h = height.toPx()
        val top = (size.height - h) / 2
        val r = androidx.compose.ui.geometry.CornerRadius(h / 2)
        drawRoundRect(trackColor, Offset(0f, top), androidx.compose.ui.geometry.Size(size.width, h), r)
        drawLine(m.edgeShade, Offset(h / 2, top + 0.5f), Offset(size.width - h / 2, top + 0.5f), 1f)
        if (fraction > 0f) {
            val w = (size.width * fraction.coerceIn(0.01f, 1f)).coerceAtLeast(h)
            val fill = if (brushed) Brush.horizontalGradient(m.brushed + m.brushed.reversed(), endX = w)
            else Brush.verticalGradient(listOf(color, color.copy(alpha = 0.72f)), startY = top, endY = top + h)
            drawRoundRect(fill, Offset(0f, top), androidx.compose.ui.geometry.Size(w, h), r)
            drawLine(Color.White.copy(alpha = 0.35f), Offset(h / 2, top + 0.6f), Offset(w - h / 2, top + 0.6f), 0.8f)
        }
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

fun Transaction.isMoneyIn(): Boolean = type == TransactionType.INCOME || type == TransactionType.REFUND || type == TransactionType.REVERSAL ||
    type == TransactionType.INVESTMENT_RETURN || type == TransactionType.LOAN_DISBURSEMENT

fun Transaction.isNeutral(): Boolean = type == TransactionType.TRANSFER || type == TransactionType.CREDIT_CARD_PAYMENT || type == TransactionType.UNKNOWN

fun Transaction.title(): String = merchant ?: when (type) {
    TransactionType.INCOME -> "Money received"
    TransactionType.REFUND -> "Refund"
    TransactionType.REVERSAL -> "Reversal"
    TransactionType.TRANSFER -> "Transfer"
    TransactionType.CASH_WITHDRAWAL -> "Cash withdrawal"
    TransactionType.CREDIT_CARD_PAYMENT -> "Card bill payment"
    TransactionType.INVESTMENT -> "Investment"
    TransactionType.INVESTMENT_RETURN -> "Investment proceeds"
    TransactionType.LOAN_DISBURSEMENT -> "Loan received"
    TransactionType.INCOME_REVERSAL -> "Income reversed"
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

/**
 * A printed ledger entry: an inset category stamp, the entry, and a dotted rule beneath it (starting at the text,
 * like ruled paper). Rows are not cards, so long lists stay light.
 */
@Composable
fun TransactionRow(
    tx: Transaction, categories: Map<String, Category>, onClick: () -> Unit, modifier: Modifier = Modifier,
    showDate: Boolean = false, badge: String? = null, sheet: SheetPart? = null,
) {
    val c = Pz.colors
    val rule = c.divider
    // Inside a sheet the sheet supplies the outer margin; content stays aligned to the screen edge either way.
    val pad = if (sheet != null) Spacing.screen - 12.dp else Spacing.screen
    val drawRule = sheet == null || sheet == SheetPart.FIRST || sheet == SheetPart.MIDDLE
    Row(
        modifier
            .fillMaxWidth()
            .then(if (sheet != null) Modifier.ledgerSheet(sheet) else Modifier)
            .tactileClickable(pressedScale = Tactile.CARD_PRESSED_SCALE, haptic = false, onClick = onClick)
            .drawBehind {
                if (!drawRule) return@drawBehind
                val x = pad.toPx() + 50.dp.toPx()
                drawLine(rule, Offset(x, size.height - 0.5f), Offset(size.width - pad.toPx(), size.height - 0.5f), 1f,
                    pathEffect = if (sheet == null) androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 3.dp.toPx())) else null)
            }
            .padding(horizontal = pad, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val suggested = tx.reviewStatus == ReviewStatus.SUGGESTED
        TransactionMark(
            tx.merchant, CategoryVisuals.icon(tx.categoryId, categories),
            tint = if (suggested) c.tertiary else com.pocketzero.presentation.theme.CategoryColors.of(tx.categoryId),
            paymentApp = tx.paymentApp.takeUnless { tx.isManual }, muted = suggested,
        )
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
                // The app the user paid with says more than which source reported it.
                add(if (tx.isManual) "Manual" else tx.paymentApp?.let(com.pocketzero.domain.categorization.PaymentApps::displayName) ?: SourceRegistry.displayName(tx.sourcePackage))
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

fun categoryForTypeDefault(type: TransactionType): String =
    com.pocketzero.domain.categorization.Categorizer.typeCategory(type) ?: CategoryIds.OTHERS
