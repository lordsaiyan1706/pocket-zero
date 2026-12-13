package com.pocketzero.presentation

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.pocketzero.presentation.boot.BootFrame
import com.pocketzero.presentation.theme.PocketZeroTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Renders the boot animation at points on its timeline; also proves every frame draws without crashing. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi", application = android.app.Application::class)
class BootRenderTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun frames() {
        val t = mutableFloatStateOf(0f)
        compose.setContent { PocketZeroTheme(darkTheme = true) { Box(Modifier.fillMaxSize().background(Color(0xFF050505))) { BootFrame(t.floatValue) } } }
        val dir = File("build/screens/boot").apply { mkdirs() }
        listOf(0.06f, 0.2f, 0.33f, 0.47f, 0.55f, 0.62f, 0.7f, 0.8f, 0.9f, 1f).forEach { f ->
            t.floatValue = f
            compose.waitForIdle()
            val view = compose.activity.window.decorView
            val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(bmp))
            File(dir, "t_%03d.png".format((f * 100).toInt())).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
