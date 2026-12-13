package com.pocketzero.presentation.onboarding.slides

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketzero.presentation.boot.prefersReducedMotion
import com.pocketzero.presentation.components.PrimaryButton
import com.pocketzero.presentation.components.Wordmark
import com.pocketzero.presentation.onboarding.motion.Motion
import com.pocketzero.presentation.onboarding.motion.enter
import com.pocketzero.presentation.onboarding.motion.rememberSlideClock
import com.pocketzero.presentation.theme.Pz
import com.pocketzero.presentation.theme.Spacing
import kotlinx.coroutines.launch
import kotlin.math.abs

data class Slide(
    val number: String,
    val line1: String,
    val line2: String,
    val body: String,
    val description: String,
    val illustration: @Composable (t: Long) -> Unit,
)

val SLIDES = listOf(
    Slide("01", "Your money.", "Automatically accounted for.",
        "Payments you make are recorded from the notifications your apps already send. No typing every coffee.",
        "A receipt printing Swiggy ₹482, Blinkit ₹1,016 and Metro ₹60") { ReceiptIllustration(it) },
    Slide("02", "Understand where", "your money goes.",
        "Get clear insights, spot patterns and take control of your spending habits.",
        "Monthly spend ₹5,565 with a bar chart") { InsightsIllustration(it) },
    Slide("03", "No duplicates.", "Just your actual spending.",
        "When your UPI app, your bank and an SMS all report the same payment, you see it once.",
        "Three notifications for the same ₹482 payment merging into one") { DuplicatesIllustration(it) },
    Slide("04", "Good times.", "Shared expenses. Sorted.",
        "Create groups, split expenses and settle up easily with friends, roommates or travel buddies.",
        "₹5,000 split five ways: you paid ₹5,000, your share ₹1,000, others owe ₹4,000") { SplitsIllustration(it) },
    Slide("05", "Your privacy.", "Always in your hands.",
        "Choose which apps Pocket Zero can read. Your notification data stays on your device.",
        "Payment app tiles around a phone with a lock") { PrivacyIllustration(it) },
)

/**
 * The informational onboarding slides. [onDone] continues to the permission setup flow (also used by Skip).
 * Navigation never waits for animations; each slide's clock restarts when it becomes the settled page.
 */
@Composable
fun OnboardingSlides(onDone: () -> Unit, pager: PagerState = rememberPagerState { SLIDES.size }) {
    val context = LocalContext.current
    val reduced = remember { prefersReducedMotion(context) }
    val scope = rememberCoroutineScope()
    val last = pager.currentPage == SLIDES.lastIndex
    BackHandler(enabled = pager.currentPage > 0) { scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } }

    Column(Modifier.fillMaxSize()) {
        // Header: wordmark with its dot (where the launch animation leaves it), and Skip.
        Row(Modifier.fillMaxWidth().padding(Spacing.screen), verticalAlignment = Alignment.CenterVertically) {
            Wordmark()
            Spacer(Modifier.width(7.dp))
            Box(Modifier.padding(top = 6.dp).size(6.dp).background(Pz.colors.accent, RoundedCornerShape(50)))
            Spacer(Modifier.weight(1f))
            Text("Skip", style = Pz.type.bodySmall, color = Pz.colors.secondary,
                modifier = Modifier.clickable(role = Role.Button, onClick = onDone).padding(12.dp))
        }
        HorizontalPager(pager, Modifier.weight(1f), beyondViewportPageCount = 1) { page ->
            val slide = SLIDES[page]
            val active = pager.settledPage == page
            val t by rememberSlideClock(active, reduced)
            val offset = (pager.currentPage - page) + pager.currentPageOffsetFraction
            SlidePage(slide, t, offset)
        }
        // Progress and the primary action stay anchored at the bottom.
        Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = Spacing.md), verticalAlignment = Alignment.CenterVertically) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.semantics { contentDescription = "Slide ${pager.currentPage + 1} of ${SLIDES.size}" }) {
                repeat(SLIDES.size) { i ->
                    val selected = i == pager.currentPage
                    val w by animateDpAsState(if (selected) 16.dp else 6.dp, label = "dot")
                    val c by animateColorAsState(if (selected) Pz.colors.primary else Pz.colors.tertiary, label = "dotc")
                    Box(Modifier.height(6.dp).width(w).background(c, RoundedCornerShape(50)))
                }
            }
            Spacer(Modifier.weight(1f))
            PrimaryButton(if (last) "Get started" else "Next", {
                if (last) onDone() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) }
            }, Modifier.width(if (last) 140.dp else 104.dp).heightIn(min = 46.dp))
        }
    }
}

/** One slide: illustration in the upper/middle region with parallax, copy below. */
@Composable
fun SlidePage(slide: Slide, t: Long, pageOffset: Float) {
    val fade = (1f - abs(pageOffset) * 1.3f).coerceIn(0f, 1f)
    Column(Modifier.fillMaxSize().padding(horizontal = Spacing.screen)) {
        Box(
            Modifier.weight(1f).fillMaxWidth().heightIn(min = 140.dp)
                .graphicsLayer {
                    // Parallax: the illustration trails the page slightly as it is swiped.
                    translationX = pageOffset * size.width * 0.28f
                    alpha = fade
                }
                .semantics { contentDescription = slide.description },
        ) { slide.illustration(t) }
        // Fixed minimum height keeps the 01–05 labels and headlines on the same line from slide to slide.
        Column(Modifier.fillMaxWidth().heightIn(min = 228.dp).padding(top = Spacing.md, bottom = Spacing.sm).graphicsLayer { alpha = fade }) {
            Text(slide.number, style = Pz.type.label, color = Pz.colors.accent, modifier = Modifier.enter(Motion.ease(t, 60, 420), dy = 8.dp))
            Spacer(Modifier.height(Spacing.sm))
            val headline = Pz.type.hero.copy(fontSize = 34.sp, lineHeight = 39.sp, letterSpacing = (-0.6).sp)
            Text(slide.line1, style = headline, color = Pz.colors.primary, modifier = Modifier.semantics { heading() }.enter(Motion.ease(t, 120, 560), dy = 14.dp))
            Text(slide.line2, style = headline, color = Pz.colors.secondary, modifier = Modifier.enter(Motion.ease(t, 200, 560), dy = 14.dp))
            Spacer(Modifier.height(Spacing.md))
            Text(slide.body, style = Pz.type.body, color = Pz.colors.secondary, modifier = Modifier.enter(Motion.ease(t, 300, 560), dy = 12.dp))
        }
    }
}
