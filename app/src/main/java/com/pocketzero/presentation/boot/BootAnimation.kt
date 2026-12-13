package com.pocketzero.presentation.boot

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketzero.presentation.theme.Pz
import com.pocketzero.presentation.theme.Spacing
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * First-launch identity animation: a printer line opens, a thermal receipt prints, curls into a zero, the red dot
 * lands and the wordmark settles where the onboarding header shows it.
 *
 * Everything is drawn on one Canvas from a single 0..1 timeline, so it is resolution independent and needs no assets.
 * The timeline is saved, so rotation or a trip to the background resumes rather than restarts. Tapping skips.
 */
@Composable
fun BootAnimation(onFinished: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val reduced = remember { prefersReducedMotion(context) }
    val finish by rememberUpdatedState(onFinished)
    var saved by rememberSaveable { mutableFloatStateOf(0f) }
    val progress = remember { Animatable(saved) }

    LaunchedEffect(Unit) {
        val total = if (reduced) REDUCED_DURATION_MS else DURATION_MS
        val remaining = ((1f - progress.value) * total).toInt().coerceAtLeast(0)
        progress.animateTo(1f, tween(remaining, easing = LinearEasing)) { saved = value }
        finish()
    }

    Box(
        modifier
            .fillMaxSize()
            .background(BLACK)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { finish() }
            .semantics { contentDescription = "Pocket Zero" },
    ) {
        if (reduced) ReducedFrame(progress.value) else BootFrame(progress.value)
    }
}

const val DURATION_MS = 2_900
private const val REDUCED_DURATION_MS = 900

private val BLACK = Color(0xFF050505)
private val PAPER = Color(0xFFEDEBE6)
private val INK = Color(0xFF1C1C1C)

private val receiptRows = listOf("SWIGGY" to "₹482", "BLINKIT" to "₹1,016", "METRO" to "₹60")
private const val TOTAL_LABEL = "TOTAL"
private const val TOTAL_VALUE = "₹1,558"
/** 16 top + 4 rows (header + 3) × 24 + 10 rule + total 24 + 18 bottom margin. */
private const val RECEIPT_CONTENT_DP = 16 + 4 * 24 + 10 + 24 + 18f

// Scene boundaries on the 0..1 timeline (≈ ms at 2.9 s).
private const val LINE_END = 0.11f      // 0–320   thin line opens
private const val PRINT_END = 0.47f     // 320–1360 receipt unfolds and prints
private const val CURL_END = 0.67f      // 1360–1940 curls into a zero
private const val DOT_END = 0.73f       // 1940–2120 red dot lands
private const val WORD_END = 0.87f      // 2120–2520 wordmark reveal, hold
// 2520–2900 wordmark settles into the onboarding header position

private val easeOut = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)
private val easeInOut = CubicBezierEasing(0.65f, 0f, 0.35f, 1f)
private val overshoot = CubicBezierEasing(0.34f, 1.56f, 0.64f, 1f)

private fun phase(t: Float, start: Float, end: Float) = ((t - start) / (end - start)).coerceIn(0f, 1f)
private fun lerp(a: Float, b: Float, f: Float) = a + (b - a) * f

/** Stateless frame of the animation at [t] (0..1). Public for previews and frame tests. */
@Composable
fun BootFrame(t: Float) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val statusTop = WindowInsets.statusBars.getTop(density).toFloat()
    val serif = Pz.type.hero.fontFamily
    val accent = Pz.colors.accent
    val mono = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = INK, letterSpacing = 0.6.sp)
    val monoBold = mono.copy(fontWeight = FontWeight.Bold)
    val wordStyle = TextStyle(fontFamily = serif, fontSize = 34.sp, color = Color.White, letterSpacing = (-0.4).sp)
    val word = remember(measurer) { measurer.measure("Pocket Zero", wordStyle) }
    val headerScale = Pz.type.title.fontSize.value / 34f

    Canvas(Modifier.fillMaxSize()) {
        val dp = density.density
        val cx = size.width / 2
        val cy = size.height * 0.46f
        val rw = min(size.width * 0.56f, 220 * dp)
        // Paper is exactly as tall as what it prints, so printing runs for the whole unfold.
        val rh = RECEIPT_CONTENT_DP * dp
        val slotY = cy - rh / 2

        val lineP = easeOut.transform(phase(t, 0f, LINE_END))
        val printP = easeInOut.transform(phase(t, LINE_END, PRINT_END))
        val curlP = easeInOut.transform(phase(t, PRINT_END, CURL_END))
        val dotP = phase(t, CURL_END, DOT_END)
        val wordP = easeOut.transform(phase(t, DOT_END, WORD_END))
        val exitP = easeInOut.transform(phase(t, WORD_END, 1f))

        // Scene 1: the printer line.
        val lineAlpha = (1f - curlP * 1.6f).coerceIn(0f, 1f)
        if (lineAlpha > 0f) {
            val half = (rw / 2 + 10 * dp) * lineP
            drawLine(Color.White.copy(alpha = 0.9f * lineAlpha), Offset(cx - half, slotY), Offset(cx + half, slotY), strokeWidth = 1.2f * dp)
        }

        // Scenes 2–3: paper, printed rows, curl into a zero.
        val zeroW = 58 * dp
        val zeroH = 80 * dp
        val zeroCy = cy
        val unfold = rh * printP
        if (printP > 0f && wordP < 1f) {
            val w = lerp(rw, zeroW, curlP)
            val h = lerp(max(unfold, 1f), zeroH, curlP)
            val top = lerp(slotY, zeroCy - zeroH / 2, curlP)
            val left = cx - w / 2
            val sway = sin(t * PI.toFloat() * 3.2f) * 0.8f * (1f - curlP) * printP
            val squeeze = 1f - 0.18f * sin(PI.toFloat() * curlP)
            val ringFade = (1f - wordP * 2.5f).coerceIn(0f, 1f)

            rotate(sway, pivot = Offset(cx, slotY)) {
                scale(squeeze, 1f, pivot = Offset(cx, top + h / 2)) {
                    // Paper body fades as it becomes the outline of the zero.
                    val paperAlpha = (1f - curlP * 1.25f).coerceIn(0f, 1f)
                    if (paperAlpha > 0f) {
                        val corner = CornerRadius(w / 2 * curlP, h / 2 * curlP)
                        if (curlP < 0.02f) drawPaper(left, top, w, h, dp, paperAlpha)
                        else drawRoundRect(PAPER.copy(alpha = paperAlpha), Offset(left, top), Size(w, h), corner)
                        // Printed text: only what has come out of the printer, fading as the paper curls.
                        val textAlpha = (1f - curlP * 3f).coerceIn(0f, 1f)
                        if (textAlpha > 0f) clipRect(left, top, left + w, top + h) {
                            drawReceiptText(measurer, mono, monoBold, left, top, w, unfold, dp, textAlpha)
                        }
                    }
                    if (curlP > 0f) {
                        drawRoundRect(
                            Color.White.copy(alpha = (curlP * 1.4f).coerceIn(0f, 1f) * ringFade),
                            Offset(left, top), Size(w, h), CornerRadius(w / 2 * curlP, h / 2 * curlP),
                            style = Stroke(width = lerp(1f, 3.2f, curlP) * dp),
                        )
                    }
                }
            }
        }

        // Scene 3–5: the red dot. Lands beside the zero, then follows the wordmark.
        val headerX = Spacing.screen.toPx()
        val headerCy = statusTop + Spacing.screen.toPx() + 19 * dp
        val wordW = word.size.width.toFloat()
        val wordH = word.size.height.toFloat()
        val scaleNow = lerp(1f, headerScale, exitP)
        val wordLeft = lerp(cx - wordW / 2 - 6 * dp, headerX, exitP)
        val wordCy = lerp(cy + lerp(10 * dp, 0f, wordP), headerCy, exitP)
        val dotRest = Offset(cx + zeroW / 2 + 9 * dp, zeroCy + zeroH / 2 - 6 * dp)
        val dotBeside = Offset(wordLeft + wordW * scaleNow + 9 * dp * scaleNow.coerceAtLeast(0.6f), wordCy + wordH * 0.18f * scaleNow)
        if (dotP > 0f) {
            val pop = overshoot.transform(dotP)
            val pos = Offset(lerp(dotRest.x, dotBeside.x, wordP), lerp(dotRest.y, dotBeside.y, wordP))
            drawCircle(accent, radius = 4.5f * dp * pop * lerp(1f, 0.8f, exitP), center = pos)
        }

        // Scene 4–5: wordmark reveal, then it settles where onboarding draws it.
        if (wordP > 0f) {
            translate(wordLeft, wordCy - wordH * scaleNow / 2) {
                scale(scaleNow, scaleNow, pivot = Offset.Zero) {
                    drawText(word, alpha = wordP)
                }
            }
        }
    }
}

/** Paper with a torn (zigzag) lower edge. */
private fun DrawScope.drawPaper(left: Float, top: Float, w: Float, h: Float, dp: Float, alpha: Float) {
    val tooth = 7 * dp
    val path = Path().apply {
        moveTo(left, top)
        lineTo(left + w, top)
        lineTo(left + w, top + h)
        var x = left + w
        var down = true
        while (x > left) {
            x = max(left, x - tooth)
            lineTo(x, top + h + if (down) -tooth * 0.55f else 0f)
            down = !down
        }
        close()
    }
    drawPath(path, PAPER.copy(alpha = alpha))
}

/** Rows appear as the paper passes the print head, a few characters at a time, darkening as they set. */
private fun DrawScope.drawReceiptText(
    measurer: androidx.compose.ui.text.TextMeasurer, mono: TextStyle, bold: TextStyle,
    left: Float, top: Float, w: Float, printed: Float, dp: Float, alpha: Float,
) {
    val pad = 16 * dp
    val rowH = 24 * dp
    // The print head sits at the slot, so a row is printed as soon as it emerges (not once fully past it).
    val head = printed + rowH * 1.5f
    var y = pad
    fun line(label: String, value: String, style: TextStyle) {
        val rowBottom = y + rowH
        val p = ((head - rowBottom) / (rowH * 1.4f)).coerceIn(0f, 1f)
        if (p > 0f) {
            val labelChars = ceil(label.length * min(1f, p * 1.6f)).toInt()
            val valueChars = ceil(value.length * ((p - 0.35f) / 0.65f).coerceIn(0f, 1f)).toInt()
            val ink = 0.55f + 0.45f * p
            if (labelChars > 0) drawText(measurer, label.take(labelChars), Offset(left + pad, top + y), style.copy(color = INK.copy(alpha = ink * alpha)))
            if (valueChars > 0) {
                val v = value.takeLast(valueChars)
                val m = measurer.measure(v, style)
                drawText(m, color = INK.copy(alpha = ink * alpha), topLeft = Offset(left + w - pad - m.size.width, top + y))
            }
        }
        y += rowH
    }
    line("SPEND", "", bold)
    receiptRows.forEach { (l, v) -> line(l, v, mono) }
    // Dashed rule before the total.
    if (head > y + 6 * dp) {
        drawLine(INK.copy(alpha = 0.5f * alpha), Offset(left + pad, top + y + 4 * dp), Offset(left + w - pad, top + y + 4 * dp), 1f * dp,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(4 * dp, 3 * dp)))
    }
    y += 10 * dp
    line(TOTAL_LABEL, TOTAL_VALUE, bold)
}

/** Reduced motion: no printing or morphing; the wordmark and dot simply fade in, then hand over. */
@Composable
private fun ReducedFrame(t: Float) {
    val measurer = rememberTextMeasurer()
    val accent = Pz.colors.accent
    val style = TextStyle(fontFamily = Pz.type.hero.fontFamily, fontSize = 34.sp, color = Color.White)
    val word = remember(measurer) { measurer.measure("Pocket Zero", style) }
    Canvas(Modifier.fillMaxSize()) {
        val a = (t / 0.4f).coerceIn(0f, 1f) * (1f - ((t - 0.8f) / 0.2f).coerceIn(0f, 1f))
        val left = size.width / 2 - word.size.width / 2f
        val top = size.height * 0.46f - word.size.height / 2f
        drawText(word, topLeft = Offset(left, top), alpha = a)
        drawCircle(accent.copy(alpha = a), radius = 4.5f * density, center = Offset(left + word.size.width + 9 * density, top + word.size.height * 0.68f))
    }
}

/** True when the user turned animations off (Settings › Accessibility › Remove animations). */
fun prefersReducedMotion(context: Context): Boolean = runCatching {
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f ||
        Settings.Global.getFloat(context.contentResolver, Settings.Global.TRANSITION_ANIMATION_SCALE, 1f) == 0f
}.getOrDefault(false)
