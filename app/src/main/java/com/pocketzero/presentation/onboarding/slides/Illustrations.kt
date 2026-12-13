package com.pocketzero.presentation.onboarding.slides

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketzero.presentation.components.AppIcon
import com.pocketzero.presentation.onboarding.motion.IllustrationFrame
import com.pocketzero.presentation.onboarding.motion.Motion
import com.pocketzero.presentation.onboarding.motion.enter
import com.pocketzero.presentation.theme.Pz
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToLong

private val CARD = Color(0xFF111111)
private val CARD_EDGE = Color.White.copy(alpha = 0.09f)
private val PAPER = Color(0xFFEDEBE6)
private val PAPER_SHADE = Color(0xFFCFCBC3)
private val INK = Color(0xFF1C1C1C)

/** Matte dark acrylic card: flat fill, hairline edge, soft shadow. */
@Composable
private fun AcrylicCard(modifier: Modifier, corner: Dp = 18.dp, highlighted: Boolean = false, dim: Float = 0f, content: @Composable BoxScope.() -> Unit) {
    val shape = RoundedCornerShape(corner)
    val keep = 1f - dim
    Box(
        modifier
            .shadow(18.dp * keep, shape, ambientColor = Color.Black, spotColor = Color.Black)
            .background(lerp(CARD, Color(0xFF050505), dim), shape)
            .border(if (highlighted) 1.dp else 0.75.dp, (if (highlighted) Color.White.copy(alpha = 0.35f) else CARD_EDGE).let { it.copy(alpha = it.alpha * keep) }, shape),
        content = content,
    )
}

// ---------------------------------------------------------------- 01 Receipt

private val RECEIPT_ROWS = listOf("SWIGGY" to "₹482", "BLINKIT" to "₹1,016", "METRO" to "₹60")

@Composable
fun ReceiptIllustration(t: Long) {
    val measurer = rememberTextMeasurer()
    val accent = Pz.colors.accent
    IllustrationFrame(320.dp, 300.dp) {
        Canvas(Modifier.fillMaxSize()) {
            val d = density
            val w = 188 * d
            val fullH = 214 * d
            val left = (size.width - w) / 2
            val top = 34 * d
            // Viewfinder corners frame the receipt.
            val corners = Motion.ease(t, 250, 500)
            drawCorners(Offset(left - 26 * d, top - 18 * d), Size(w + 52 * d, fullH + 40 * d), 16 * d, accent.copy(alpha = corners))

            val unfold = Motion.spring(t, 120, 760)
            val h = max(fullH * unfold, 1f)
            rotate(-7f, pivot = Offset(size.width / 2, top)) {
                // Slot line the paper comes out of.
                val slot = Motion.ease(t, 0, 320)
                drawLine(Color.White.copy(alpha = 0.85f * (1f - Motion.ease(t, 900, 500))), Offset(size.width / 2 - (w / 2 + 10 * d) * slot, top), Offset(size.width / 2 + (w / 2 + 10 * d) * slot, top), 1.2f * d)
                drawReceiptPaper(left, top, w, h, d, curl = Motion.ease(t, 900, 700))
                clipRect(left, top, left + w, top + h) {
                    drawRows(measurer, t, left, top, w, d)
                    // Red scan line sweeping down the receipt once it has printed.
                    val scan = Motion.loop(t, 1700, 2600)
                    if (t >= 1700) {
                        val y = top + 14 * d + (h - 28 * d) * Motion.easeInOut.transform(scan)
                        drawLine(accent.copy(alpha = 0.18f), Offset(left, y), Offset(left + w, y), 6 * d)
                        drawLine(accent.copy(alpha = 0.95f), Offset(left, y), Offset(left + w, y), 1.6f * d)
                    }
                }
            }
        }
    }
}

private fun DrawScope.drawCorners(topLeft: Offset, size: Size, arm: Float, color: Color) {
    if (color.alpha <= 0f) return
    val s = 1.6f * density
    val (x, y) = topLeft
    val r = x + size.width
    val b = y + size.height
    listOf(
        Offset(x, y) to Offset(x + arm, y), Offset(x, y) to Offset(x, y + arm),
        Offset(r, y) to Offset(r - arm, y), Offset(r, y) to Offset(r, y + arm),
        Offset(x, b) to Offset(x + arm, b), Offset(x, b) to Offset(x, b - arm),
        Offset(r, b) to Offset(r - arm, b), Offset(r, b) to Offset(r, b - arm),
    ).forEach { (a, c) -> drawLine(color, a, c, s, StrokeCap.Square) }
}

/** Paper with a torn edge and a gentle curl lifting the bottom-right corner. */
private fun DrawScope.drawReceiptPaper(left: Float, top: Float, w: Float, h: Float, d: Float, curl: Float) {
    val tooth = 7 * d
    val curlW = 46 * d * curl
    val path = Path().apply {
        moveTo(left, top)
        lineTo(left + w, top)
        lineTo(left + w, top + h - curlW * 0.6f)
        // Curl: the corner rolls up and inward.
        quadraticTo(left + w - curlW * 0.15f, top + h, left + w - curlW, top + h)
        var x = left + w - curlW
        var down = true
        while (x > left) {
            x = max(left, x - tooth)
            lineTo(x, top + h + if (down) -tooth * 0.55f else 0f)
            down = !down
        }
        close()
    }
    drawPath(path, PAPER)
    // Thermal paper: a fine, fixed speckle (deterministic, a few hundred dots).
    val rnd = kotlin.random.Random(11)
    repeat(260) {
        val x = left + rnd.nextFloat() * w
        val y = top + rnd.nextFloat() * (h - tooth)
        drawCircle(INK.copy(alpha = 0.035f + rnd.nextFloat() * 0.03f), radius = 0.45f * d, center = Offset(x, y))
    }
    if (curl > 0f) {
        val under = Path().apply {
            moveTo(left + w, top + h - curlW * 0.6f)
            quadraticTo(left + w - curlW * 0.15f, top + h, left + w - curlW, top + h)
            quadraticTo(left + w - curlW * 0.55f, top + h - curlW * 0.55f, left + w, top + h - curlW * 0.6f)
            close()
        }
        drawPath(under, PAPER_SHADE)
    }
}

private fun DrawScope.drawRows(measurer: TextMeasurer, t: Long, left: Float, top: Float, w: Float, d: Float) {
    val mono = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = INK, letterSpacing = 0.6.sp)
    val bold = mono.copy(fontWeight = FontWeight.Bold, fontSize = 14.sp)
    val pad = 20 * d
    var y = top + 20 * d
    fun row(i: Int, label: String, value: String, style: TextStyle) {
        val start = 450L + i * 190
        val type = Motion.progress(t, start, 300)
        val chars = ceil(label.length * type).toInt()
        if (chars > 0) drawText(measurer, label.take(chars), Offset(left + pad, y), style.copy(color = INK.copy(alpha = 0.55f + 0.45f * type)))
        if (value.isNotEmpty()) {
            val slide = Motion.spring(t, start + 140, 520)
            if (slide > 0f) {
                val m = measurer.measure(value, style)
                drawText(m, color = INK.copy(alpha = slide.coerceIn(0f, 1f)), topLeft = Offset(left + w - pad - m.size.width + (1 - slide) * 26 * d, y))
            }
        }
        y += 30 * d
    }
    row(0, "SPEND", "", bold)
    RECEIPT_ROWS.forEachIndexed { i, (l, v) -> row(i + 1, l, v, mono) }
    val rule = Motion.ease(t, 450 + 4 * 190, 300)
    if (rule > 0f) drawLine(INK.copy(alpha = 0.45f), Offset(left + pad, y + 2 * d), Offset(left + pad + (w - 2 * pad) * rule, y + 2 * d), 1f * d, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4 * d, 3 * d)))
    y += 12 * d
    row(5, "TOTAL", "₹1,558", bold.copy(fontSize = 13.sp))
}

// ---------------------------------------------------------------- 02 Insights

private val BARS = listOf(0.30f, 0.52f, 0.38f, 0.66f, 0.46f, 0.80f, 0.42f, 0.58f, 1.0f)

@Composable
fun InsightsIllustration(t: Long) {
    IllustrationFrame(320.dp, 300.dp) {
        Box(Modifier.fillMaxSize()) {
            // Back, middle and front cards enter from different directions and settle into a stack.
            AcrylicCard(Modifier.size(232.dp, 168.dp).offset(30.dp, 38.dp).graphicsLayer { rotationZ = -7f }.enter(Motion.spring(t, 0), dx = (-90).dp, dy = 0.dp)) {}
            AcrylicCard(Modifier.size(232.dp, 168.dp).offset(44.dp, 56.dp).graphicsLayer { rotationZ = -3.5f }.enter(Motion.spring(t, 110), dx = 90.dp, dy = 0.dp)) {}
            AcrylicCard(
                Modifier.size(236.dp, 172.dp).offset(56.dp, 78.dp).enter(Motion.spring(t, 220, 700), dy = 70.dp),
                highlighted = true,
            ) {
                Column(Modifier.padding(18.dp)) {
                    Text("Monthly spend", style = Pz.type.bodySmall, color = Pz.colors.secondary)
                    val count = Motion.ease(t, 520, 1000)
                    val shown = (5_565 * count).roundToLong()
                    Text("₹" + "%,d".format(shown).replace(',', ','), style = Pz.type.hero.copy(fontSize = 34.sp, lineHeight = 38.sp), color = Pz.colors.primary)
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth().height(62.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
                        BARS.forEachIndexed { i, f ->
                            val grow = Motion.spring(t, 760L + i * 70, 560)
                            Box(
                                Modifier.weight(1f).fillMaxHeight(f * grow.coerceAtLeast(0.001f))
                                    .background(if (i == BARS.lastIndex) Pz.colors.accent else Color.White.copy(alpha = 0.78f), RoundedCornerShape(2.dp)),
                            )
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 03 Duplicates

@Composable
fun DuplicatesIllustration(t: Long) {
    val accent = Pz.colors.accent
    // Timeline: enter (0–850), amounts flash (1000–1500), merge (1500–2100), confirm (2100+).
    val flash = if (t in 1000..1500) kotlin.math.sin(Motion.progress(t, 1000, 500) * Motion.PI_F) else 0f
    val merge = Motion.easeInOut.transform(Motion.progress(t, 1500, 600))
    val confirm = Motion.spring(t, 2050, 560)
    IllustrationFrame(320.dp, 300.dp) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            NotificationCard(
                "bank", "Bank", "Paid ₹482 at Swiggy", flash, accent,
                Modifier.graphicsLayer {
                    translationY = Motion.lerp(-92f, -36f, merge) * density
                    translationX = -10 * density
                    rotationZ = -3f
                    scaleX = Motion.lerp(1f, 0.93f, merge); scaleY = scaleX
                }.enter(Motion.stagger(t, 0, step = 150, duration = 560), dx = (-70).dp, dy = 0.dp),
                dim = 0.55f * merge,
            )
            NotificationCard(
                "sms", "SMS", "₹482 spent at Swiggy", flash, accent,
                Modifier.graphicsLayer {
                    translationY = Motion.lerp(92f, 36f, merge) * density
                    translationX = 10 * density
                    rotationZ = 2.5f
                    scaleX = Motion.lerp(1f, 0.93f, merge); scaleY = scaleX
                }.enter(Motion.stagger(t, 1, step = 150, duration = 560), dx = 70.dp, dy = 0.dp),
                dim = 0.55f * merge,
            )
            NotificationCard(
                "split", "Swiggy", "₹482 · Food & Dining", flash, accent,
                Modifier.graphicsLayer { scaleX = 1f + 0.05f * merge; scaleY = scaleX }.enter(Motion.stagger(t, 2, step = 150, duration = 600), dy = 50.dp),
                primary = true, check = confirm,
            )
        }
    }
}

@Composable
private fun NotificationCard(icon: String, app: String, line: String, flash: Float, accent: Color, modifier: Modifier, primary: Boolean = false, check: Float = 0f, dim: Float = 0f) {
    // Dimmed by fading the card's own colours (not a layer alpha), which stays reliable with shadows.
    fun Color.dimmed() = copy(alpha = alpha * (1f - dim))
    AcrylicCard(modifier.size(width = 244.dp, height = 66.dp), corner = 16.dp, highlighted = primary, dim = dim) {
        Row(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) {
                if (primary && check > 0f) {
                    Box(Modifier.size(32.dp).graphicsLayer { scaleX = check; scaleY = check }.background(accent, RoundedCornerShape(50)), contentAlignment = Alignment.Center) {
                        AppIcon("check", size = 18.dp, color = Color.White)
                    }
                } else {
                    Box(Modifier.size(32.dp).background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(50)), contentAlignment = Alignment.Center) {
                        AppIcon(icon, size = 16.dp, color = Pz.colors.secondary.dimmed())
                    }
                }
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Text("$app · Now", style = Pz.type.bodySmall.copy(fontSize = 12.sp), color = (if (primary) Pz.colors.primary else Pz.colors.secondary).dimmed())
                Text(line, style = Pz.type.bodySmall, color = lerp(Pz.colors.secondary, accent, flash).dimmed())
            }
        }
    }
}

// ---------------------------------------------------------------- 04 Splits

private val GROUPS = listOf(Triple("plane", "Goa Trip", "5 members"), Triple("rent", "Flatmates", "4 members"), Triple("food", "Office Lunch", "8 members"))
private val MEMBERS = listOf("You", "AK", "RS", "MJ", "VS")

@Composable
fun SplitsIllustration(t: Long) {
    val select = Motion.spring(t, 850, 600)
    val amount = Motion.ease(t, 1250, 450)
    val divide = Motion.easeInOut.transform(Motion.progress(t, 1650, 650))
    val summary = Motion.ease(t, 2450, 500)
    IllustrationFrame(320.dp, 330.dp) {
        Box(Modifier.fillMaxSize()) {
            // Group cards, staggered in from the right; Goa Trip is drawn last so it can come forward.
            listOf(2, 1, 0).forEach { i ->
                val (icon, name, members) = GROUPS[i]
                val rot = listOf(-5f, 2.5f, -3f)[i]
                val selected = i == 0
                AcrylicCard(
                    Modifier.size(236.dp, 60.dp).offset(40.dp + (i * 6).dp, (8 + i * 56).dp)
                        .graphicsLayer {
                            rotationZ = rot * (if (selected) 1f - 0.6f * select else 1f)
                            val s = if (selected) 1f + 0.06f * select else 1f
                            scaleX = s; scaleY = s
                            translationY = if (selected) -6 * density * select else 0f
                            alpha = if (selected) 1f else 1f - 0.5f * select
                        }
                        .enter(Motion.stagger(t, i, step = 120, duration = 560), dx = 80.dp, dy = 0.dp),
                    corner = 14.dp, highlighted = selected && select > 0.5f,
                ) {
                    Row(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        AppIcon(icon, size = 20.dp)
                        Spacer(Modifier.width(14.dp))
                        Column {
                            Text(name, style = Pz.type.body, color = Pz.colors.primary)
                            Text(members, style = Pz.type.bodySmall.copy(fontSize = 12.sp), color = Pz.colors.secondary)
                        }
                    }
                }
            }
            // ₹5,000 divides into five shares, members appearing one by one.
            Column(Modifier.offset(y = 192.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("₹5,000", style = Pz.type.hero.copy(fontSize = 22.sp, lineHeight = 24.sp), color = Pz.colors.primary,
                    modifier = Modifier.enter(amount, dy = 8.dp).graphicsLayer { alpha = amount * (1f - 0.65f * divide) })
                Spacer(Modifier.height(6.dp))
                Box(Modifier.width(300.dp).height(46.dp)) {
                    MEMBERS.forEachIndexed { i, m ->
                        val slot = (i - 2) * 58f
                        val avatar = Motion.spring(t, 1950L + i * 90, 480)
                        Column(
                            Modifier.align(Alignment.TopCenter).graphicsLayer { translationX = slot * divide * density; alpha = divide },
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(
                                Modifier.size(26.dp).graphicsLayer { scaleX = avatar; scaleY = avatar }
                                    .background(if (i == 0) Pz.colors.primary else Color.White.copy(alpha = 0.12f), RoundedCornerShape(50)),
                                contentAlignment = Alignment.Center,
                            ) { Text(m, style = Pz.type.label.copy(fontSize = if (m.length > 2) 7.5.sp else 8.sp, letterSpacing = 0.sp), color = if (i == 0) Pz.colors.background else Pz.colors.primary) }
                            Text("₹1,000", style = Pz.type.bodySmall.copy(fontSize = 11.sp), color = Pz.colors.secondary)
                        }
                    }
                }
            }
            // Balance summary.
            Row(Modifier.offset(x = 14.dp, y = 270.dp).width(292.dp).enter(summary, dy = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                SummaryCell("You paid", "₹5,000", Pz.colors.primary)
                SummaryCell("Your share", "₹1,000", Pz.colors.primary)
                SummaryCell("Others owe", "₹4,000", Pz.colors.income)
            }
        }
    }
}

@Composable
private fun SummaryCell(label: String, value: String, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = Pz.type.bodySmall.copy(fontSize = 11.sp), color = Pz.colors.secondary)
        Text(value, style = Pz.type.mono, color = color)
    }
}

// ---------------------------------------------------------------- 05 Privacy

private data class Tile(val icon: String?, val text: String?, val x: Float, val y: Float, val rot: Float, val fromX: Float, val fromY: Float)

private val TILES = listOf(
    Tile(null, "UPI", 34f, 34f, -8f, -40f, -30f),
    Tile("bank", null, 226f, 26f, 7f, 40f, -30f),
    Tile("sms", null, 30f, 186f, 6f, -40f, 30f),
    Tile("wallet", null, 230f, 178f, -6f, 40f, 30f),
)

@Composable
fun PrivacyIllustration(t: Long) {
    val accent = Pz.colors.accent
    val phone = Motion.ease(t, 420, 560)
    val notif = Motion.spring(t, 1050, 560)
    val lock = Motion.spring(t, 1550, 520)
    IllustrationFrame(320.dp, 300.dp) {
        Box(Modifier.fillMaxSize()) {
            // Phone silhouette.
            Box(Modifier.offset(100.dp, 22.dp).size(120.dp, 236.dp).enter(phone, dy = 16.dp)) {
                Canvas(Modifier.fillMaxSize()) {
                    val r = 22 * density
                    drawRoundRect(Color.White.copy(alpha = 0.03f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(r))
                    drawRoundRect(Color.White.copy(alpha = 0.28f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(r), style = Stroke(1.4f * density))
                    drawRoundRect(Color.White.copy(alpha = 0.28f), Offset(size.width / 2 - 14 * density, 9 * density), Size(28 * density, 5 * density), androidx.compose.ui.geometry.CornerRadius(3 * density))
                }
                // Notification arriving on the phone.
                Box(
                    Modifier.align(Alignment.TopCenter).padding(top = 28.dp).width(104.dp)
                        .enter(notif, dy = (-14).dp).background(Color.White.copy(alpha = 0.1f), RoundedCornerShape(10.dp)).padding(8.dp),
                ) {
                    Column {
                        Text("Swiggy · Now", style = Pz.type.label.copy(fontSize = 8.sp, letterSpacing = 0.2.sp), color = Pz.colors.secondary)
                        Text("₹482 paid", style = Pz.type.bodySmall.copy(fontSize = 11.sp), color = Pz.colors.primary)
                    }
                }
                // Lock: stays on this phone.
                Box(
                    Modifier.align(Alignment.BottomCenter).padding(bottom = 26.dp).size(40.dp).graphicsLayer { scaleX = lock; scaleY = lock; alpha = lock.coerceIn(0f, 1f) }
                        .background(accent, RoundedCornerShape(50)),
                    contentAlignment = Alignment.Center,
                ) { AppIcon("lock", size = 20.dp, color = Color.White) }
            }
            // App tiles settle around the phone, then float gently.
            TILES.forEachIndexed { i, tile ->
                val p = Motion.spring(t, i * 100L, 640)
                AcrylicCard(
                    Modifier.offset(tile.x.dp, tile.y.dp).size(58.dp)
                        .graphicsLayer {
                            rotationZ = tile.rot
                            translationY = Motion.float(t, i, 2.5f) * density * Motion.ease(t, 900, 600)
                        }
                        .enter(p, dx = tile.fromX.dp, dy = tile.fromY.dp, scaleFrom = 0.85f),
                    corner = 16.dp,
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        if (tile.text != null) Text(tile.text, style = Pz.type.title.copy(fontWeight = FontWeight.Bold), color = Pz.colors.primary)
                        else AppIcon(tile.icon!!, size = 24.dp)
                    }
                }
            }
        }
    }
}

