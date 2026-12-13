package com.pocketzero.presentation

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.pocketzero.presentation.onboarding.slides.OnboardingSlides
import com.pocketzero.presentation.onboarding.slides.SLIDES
import com.pocketzero.presentation.onboarding.slides.SlidePage
import com.pocketzero.presentation.theme.PocketZeroTheme
import com.pocketzero.presentation.theme.Pz
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Each onboarding slide fully animated in, on a tall and a short screen, plus mid-animation frames. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class)
class OnboardingRenderTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun capture(name: String, advanceMs: Long, content: @Composable () -> Unit) {
        compose.mainClock.autoAdvance = false
        compose.setContent { PocketZeroTheme(darkTheme = true) { Box(Modifier.fillMaxSize().background(Pz.colors.background).statusBarsPadding().navigationBarsPadding()) { content() } } }
        var left = advanceMs
        while (left > 0) { compose.mainClock.advanceTimeBy(100); left -= 100 }
        val view = compose.activity.window.decorView
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(android.graphics.Canvas(bmp))
        File("build/screens/onboarding").apply { mkdirs() }.let { File(it, "$name.png").outputStream().use { o -> bmp.compress(Bitmap.CompressFormat.PNG, 100, o) } }
    }

    private fun slide(i: Int) = capture("slide_${i + 1}", 3_600) {
        OnboardingSlides(onDone = {}, pager = rememberPagerState(initialPage = i) { SLIDES.size })
    }

    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun tall1() = slide(0)
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun tall2() = slide(1)
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun tall3() = slide(2)
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun tall4() = slide(3)
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun tall5() = slide(4)
    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi") fun short4() = capture("short_slide_4", 3_600) {
        OnboardingSlides(onDone = {}, pager = rememberPagerState(initialPage = 3) { SLIDES.size })
    }
    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi") fun short1() = capture("short_slide_1", 3_600) {
        OnboardingSlides(onDone = {}, pager = rememberPagerState(initialPage = 0) { SLIDES.size })
    }

    /** Mid-animation frames of every slide (pure functions of time). */
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun midFrames() {
        val slide = androidx.compose.runtime.mutableIntStateOf(0)
        val time = androidx.compose.runtime.mutableLongStateOf(0L)
        compose.setContent { PocketZeroTheme(darkTheme = true) { Box(Modifier.fillMaxSize().background(Pz.colors.background)) { SlidePage(SLIDES[slide.intValue], time.longValue, 0f) } } }
        val dir = File("build/screens/onboarding").apply { mkdirs() }
        SLIDES.indices.forEach { i ->
            listOf(300L, 700L, 1300L, 1800L, 2300L).forEach { t ->
                slide.intValue = i; time.longValue = t
                compose.waitForIdle()
                val view = compose.activity.window.decorView
                val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                view.draw(android.graphics.Canvas(bmp))
                File(dir, "mid_${i + 1}_$t.png").outputStream().use { o -> bmp.compress(Bitmap.CompressFormat.PNG, 100, o) }
            }
        }
    }
}
