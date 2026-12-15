package com.pocketzero.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketzero.domain.categorization.PaymentApps
import com.pocketzero.presentation.theme.Pz
import com.pocketzero.presentation.theme.Radii

/**
 * Letter-marks for businesses and payment apps Pocket Zero recognises: the initial on the brand's own colour. No
 * artwork is bundled or downloaded, and nothing is drawn for a name that isn't recognised; those keep the category
 * icon. Only brands whose colour is well established are listed.
 */
object Marks {
    class Mark(val letter: String, val background: Color, val foreground: Color = Color.White)

    private fun m(letter: String, bg: Long, fg: Long = 0xFFFFFFFF) = Mark(letter, Color(bg), Color(fg))

    /** Keyed by the display names MerchantResolver gives. */
    private val brands: Map<String, Mark> = mapOf(
        "Swiggy" to m("S", 0xFFFC8019), "Swiggy Instamart" to m("S", 0xFFFC8019), "Zomato" to m("Z", 0xFFE23744),
        "Blinkit" to m("b", 0xFFF8CB46, 0xFF1D1D1B), "Zepto" to m("Z", 0xFF3C0A6B), "BigBasket" to m("b", 0xFF84C225),
        "Starbucks" to m("S", 0xFF00704A), "Domino's" to m("D", 0xFF006491), "McDonald's" to m("M", 0xFFDA291C, 0xFFFFC72C),
        "KFC" to m("K", 0xFFE4002B), "Pizza Hut" to m("P", 0xFFEE3124), "Burger King" to m("B", 0xFFD62300),
        "Amazon" to m("a", 0xFF232F3E, 0xFFFF9900), "AWS" to m("a", 0xFF232F3E, 0xFFFF9900), "Flipkart" to m("F", 0xFF2874F0, 0xFFFFE11B),
        "Myntra" to m("M", 0xFFFF3F6C), "Nykaa" to m("N", 0xFFFC2779), "Meesho" to m("m", 0xFF570A57),
        "Decathlon" to m("D", 0xFF0082C3), "IKEA" to m("I", 0xFF0058A3, 0xFFFFDB00),
        "Uber" to m("U", 0xFF000000), "Rapido" to m("R", 0xFFF9C935, 0xFF1D1D1B),
        "IndiGo" to m("I", 0xFF001B94), "Air India" to m("A", 0xFFDA0E29), "redBus" to m("r", 0xFFD84E55), "OYO" to m("O", 0xFFEE2A24),
        "Indian Oil" to m("I", 0xFFF37022), "Shell" to m("S", 0xFFFFD500, 0xFFDD1D21),
        "Airtel" to m("a", 0xFFE40000), "Jio" to m("J", 0xFF0F3CC9),
        "Netflix" to m("N", 0xFF000000, 0xFFE50914), "Spotify" to m("S", 0xFF1DB954, 0xFF191414), "YouTube" to m("Y", 0xFFFF0000),
        "Apple" to m("A", 0xFF000000), "BookMyShow" to m("B", 0xFFF84464),
    )

    private val apps: Map<String, Mark> = mapOf(
        "com.google.android.apps.nbu.paisa.user" to m("G", 0xFF1A73E8),
        "com.phonepe.app" to m("P", 0xFF5F259F),
        "net.one97.paytm" to m("P", 0xFF00BAF2),
        "com.dreamplug.androidapp" to m("C", 0xFF000000),
        "in.amazon.mShop.android.shopping" to m("a", 0xFF232F3E, 0xFFFF9900),
    )

    fun brand(merchant: String?): Mark? = merchant?.let { brands[it] }
    fun app(packageName: String?): Mark? = packageName?.let { apps[it] }
}

/** A raised rounded square in the brand's colour holding its initial, the same size as a category chip. */
@Composable
fun BrandMark(mark: Marks.Mark, name: String, modifier: Modifier = Modifier, size: Dp = 36.dp) {
    val shape = RoundedCornerShape(Radii.xs + 4.dp)
    Box(
        modifier.size(size).clip(shape)
            .background(mark.background)
            // A soft top light, like the other raised surfaces, so a flat brand colour still sits in the material.
            .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.16f), Color.Transparent, Color.Black.copy(alpha = 0.10f))))
            .border(0.75.dp, Pz.colors.divider, shape)
            .semantics { contentDescription = name },
        contentAlignment = Alignment.Center,
    ) {
        Text(mark.letter, color = mark.foreground, fontWeight = FontWeight.Bold, fontSize = (size.value * 0.44f).sp, style = Pz.type.body)
    }
}

/** A small round badge for the payment app, pinned to a corner of a mark or chip. */
@Composable
fun AppBadge(packageName: String, modifier: Modifier = Modifier, size: Dp = 15.dp) {
    val mark = Marks.app(packageName) ?: return
    Box(
        modifier.size(size).clip(CircleShape).background(mark.background)
            .border(1.dp, Pz.colors.background, CircleShape)
            .semantics { contentDescription = "Paid with " + PaymentApps.displayName(packageName) },
        contentAlignment = Alignment.Center,
    ) {
        Text(mark.letter, color = mark.foreground, fontWeight = FontWeight.Bold, fontSize = (size.value * 0.55f).sp, style = Pz.type.label.copy(letterSpacing = 0.sp))
    }
}

/**
 * The leading mark of a transaction: the brand's mark when the payee is a recognised business, otherwise the category
 * icon in its colour; with the payment app's badge when one reported the payment.
 */
@Composable
fun TransactionMark(merchant: String?, icon: String, tint: Color, paymentApp: String?, size: Dp = 36.dp, muted: Boolean = false) {
    Box {
        val brand = if (muted) null else Marks.brand(merchant)
        if (brand != null) BrandMark(brand, merchant!!, size = size) else CategoryChip(icon, size = size, tint = tint)
        // Amazon paid with Amazon Pay: the badge would only repeat the mark.
        val repeats = brand != null && Marks.app(paymentApp)?.let { it.background == brand.background && it.letter == brand.letter } == true
        if (paymentApp != null && !repeats) AppBadge(paymentApp, Modifier.align(Alignment.BottomEnd).offset(x = 4.dp, y = 4.dp))
    }
}
