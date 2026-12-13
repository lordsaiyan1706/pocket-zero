package com.pocketzero.presentation.onboarding.motion

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The onboarding motion kit. Every illustration is a pure function of `t` (milliseconds since its slide became
 * active), built from these helpers, so all slides share the same curves, timing and reduced-motion behaviour.
 */
object Motion {
    /** Entrances. */
    val easeOut = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)
    val easeInOut = CubicBezierEasing(0.65f, 0f, 0.35f, 1f)

    /** Time used for "everything has finished" (reduced motion, previews). */
    const val END = 60_000L

    /** Linear 0..1 progress of a segment starting at [delay] lasting [duration] ms. */
    fun progress(t: Long, delay: Long, duration: Long): Float = ((t - delay).toFloat() / duration).coerceIn(0f, 1f)

    fun ease(t: Long, delay: Long, duration: Long = 520): Float = easeOut.transform(progress(t, delay, duration))

    /**
     * Physical objects: an under-damped spring (ζ = 0.72) normalised to settle at p = 1, with ~4% overshoot.
     * Gentle enough to feel physical without bouncing.
     */
    fun spring(p: Float): Float {
        if (p <= 0f) return 0f
        if (p >= 1f) return 1f
        val zeta = 0.72
        val omega = 4.6 / zeta // envelope has decayed to ~1% at p = 1
        val wd = omega * sqrt(1 - zeta * zeta)
        val x = p.toDouble()
        return (1 - exp(-zeta * omega * x) * (cos(wd * x) + zeta * omega / wd * sin(wd * x))).toFloat()
    }

    fun spring(t: Long, delay: Long, duration: Long = 650): Float = spring(progress(t, delay, duration))

    /** Staggered list/card entrances: item [index] starts [step] ms after the previous one. */
    fun stagger(t: Long, index: Int, base: Long = 0, step: Long = 90, duration: Long = 520): Float = ease(t, base + index * step, duration)

    /** Slow continuous loop (0..1) for ambient motion such as a scan line, starting at [start]. */
    fun loop(t: Long, start: Long, period: Long): Float = if (t < start) 0f else ((t - start) % period).toFloat() / period

    /** Gentle float for settled objects: ±[amplitude] in the same unit, period ~4 s, phase-shifted per item. */
    fun float(t: Long, phase: Int, amplitude: Float): Float = (sin(t / 650.0 + phase * 1.7) * amplitude).toFloat()

    fun lerp(a: Float, b: Float, f: Float) = a + (b - a) * f

    const val PI_F = PI.toFloat()
}

/**
 * A slide's clock. Restarts at 0 each time the slide becomes active, so animations replay when you come back; holds
 * at [Motion.END] for reduced motion. Driven by the frame clock, so it pauses when the app is in the background.
 */
@Composable
fun rememberSlideClock(active: Boolean, reducedMotion: Boolean): State<Long> {
    val t = remember { mutableLongStateOf(if (reducedMotion) Motion.END else 0L) }
    LaunchedEffect(active, reducedMotion) {
        if (reducedMotion) { t.longValue = Motion.END; return@LaunchedEffect }
        if (!active) { t.longValue = 0L; return@LaunchedEffect }
        val start = withFrameMillis { it }
        while (true) withFrameMillis { t.longValue = it - start }
    }
    return t
}

/** Entrance transform: fades in while travelling [dx]/[dy] and scaling from [scaleFrom]. p is 0..1 (may overshoot). */
fun Modifier.enter(p: Float, dx: Dp = 0.dp, dy: Dp = 14.dp, scaleFrom: Float = 1f, rotationFrom: Float = 0f): Modifier = graphicsLayer {
    alpha = p.coerceIn(0f, 1f)
    translationX = (1 - p) * dx.toPx()
    translationY = (1 - p) * dy.toPx()
    val s = Motion.lerp(scaleFrom, 1f, p)
    scaleX = s
    scaleY = s
    rotationZ = (1 - p) * rotationFrom
}

/**
 * Lays out an illustration on a fixed design canvas and scales it to the space available, so the same artwork works
 * on short and tall screens without reflowing.
 */
@Composable
fun IllustrationFrame(designWidth: Dp, designHeight: Dp, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val scale = min(min(maxWidth / designWidth, maxHeight / designHeight), 1.25f)

        Box(
            Modifier.requiredSize(designWidth, designHeight).graphicsLayer { scaleX = scale; scaleY = scale },
            contentAlignment = Alignment.TopStart,
        ) { content() }
    }
}
