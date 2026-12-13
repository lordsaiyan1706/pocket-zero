package com.pocketzero.presentation

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Checkbox
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import com.pocketzero.presentation.components.Chip
import com.pocketzero.presentation.components.MonoBar
import com.pocketzero.presentation.components.PrimaryButton
import com.pocketzero.presentation.components.PzSwitch
import com.pocketzero.presentation.components.SecondaryButton
import com.pocketzero.presentation.components.SectionLabel
import com.pocketzero.presentation.components.Segmented
import com.pocketzero.presentation.components.SettingsPanel
import com.pocketzero.presentation.components.ToggleRow
import com.pocketzero.presentation.theme.PocketZeroTheme
import com.pocketzero.presentation.theme.Pz
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Every shared control in each state, in both themes: build/screens/controls.png and controls_light.png. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi", application = android.app.Application::class)
class ControlsRenderTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Composable
    private fun Gallery() {
        Column(Modifier.statusBarsPadding().padding(vertical = 12.dp)) {
            Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SectionLabel("Buttons")
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryButton("Save", {}, Modifier.weight(1f))
                    PrimaryButton("Disabled", {}, Modifier.weight(1f), enabled = false)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SecondaryButton("Cancel", {}, Modifier.weight(1f))
                    SecondaryButton("Disabled", {}, Modifier.weight(1f), enabled = false)
                }
                SectionLabel("Segmented and chips")
                Segmented(listOf("Groups", "Friends"), 0, {})
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("All", true, {}); Chip("Food", false, {}); Chip("Travel", false, {})
                }
                SectionLabel("Switches, radios, checkboxes")
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    PzSwitch(true, {}); PzSwitch(false, {}); PzSwitch(true, {}, enabled = false); PzSwitch(false, {}, enabled = false)
                }
                Row {
                    RadioButton(true, {}); RadioButton(false, {}); Checkbox(true, {}); Checkbox(false, {})
                    Text("  Radio · Checkbox", style = Pz.type.bodySmall, color = Pz.colors.secondary, modifier = Modifier.padding(top = 14.dp))
                }
                SectionLabel("Progress")
                MonoBar(0.62f, height = 5.dp)
                MonoBar(0.35f, height = 5.dp, brushed = true)
                MonoBar(0f, height = 5.dp)
            }
            SettingsPanel("Panel") {
                ToggleRow("Automatic capture", true, {}, subtitle = "Record payments from notifications", icon = "spark")
                ToggleRow("App lock", false, {}, icon = "lock")
                ToggleRow("Unavailable", false, {}, icon = "bell", enabled = false)
            }
        }
    }

    @Test fun controls() {
        compose.mainClock.autoAdvance = false
        val dark = mutableStateOf(true)
        compose.setContent { PocketZeroTheme(darkTheme = dark.value) { Box(Modifier.fillMaxSize().background(Pz.colors.background)) { Gallery() } } }
        for (d in listOf(true, false)) {
            compose.runOnUiThread { dark.value = d }; androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            repeat(20) { compose.mainClock.advanceTimeBy(100) }
            val view = compose.activity.window.decorView
            val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(bmp))
            File(File("build/screens").apply { mkdirs() }, if (d) "controls.png" else "controls_light.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
