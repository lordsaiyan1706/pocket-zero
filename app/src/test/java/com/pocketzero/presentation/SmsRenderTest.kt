package com.pocketzero.presentation

import android.app.Application
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.pocketzero.data.database.PocketZeroDatabase
import com.pocketzero.data.database.RoomLedgerStore
import com.pocketzero.data.preferences.SettingsRepository
import com.pocketzero.data.repositories.CategoryRepository
import com.pocketzero.domain.categorization.Categorizer
import com.pocketzero.domain.engine.TransactionProcessor
import com.pocketzero.domain.models.EngineSettings
import com.pocketzero.domain.models.RawNotification
import com.pocketzero.domain.parsers.TransactionParserChain
import com.pocketzero.presentation.settings.SmsScreen
import com.pocketzero.presentation.settings.SmsStage
import com.pocketzero.presentation.settings.SmsViewModel
import com.pocketzero.presentation.theme.PocketZeroTheme
import com.pocketzero.presentation.theme.Pz
import com.pocketzero.sms.SmsMessage
import com.pocketzero.sms.SmsScanner
import com.pocketzero.sms.SmsSource
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi", application = android.app.Application::class)
class SmsRenderTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val db = Room.inMemoryDatabaseBuilder(app, PocketZeroDatabase::class.java).allowMainThreadQueries().build()
    private val zone = ZoneId.systemDefault()
    @After fun close() = db.close()

    private fun at(d: Int, h: Int) = LocalDateTime.of(2026, 12, d, h, 0).atZone(zone).toInstant().toEpochMilli()

    private val inbox = object : SmsSource {
        val msgs = listOf(
            SmsMessage(1, "VM-HDFCBK", "Sent Rs.450.00 From HDFC Bank A/C *1234 To STARBUCKS On 03/12/26 Ref 412345678901 Not You? Call 18002586161", at(3, 9)),
            SmsMessage(2, "AD-SBICRD", "Rs.1,299.00 spent on your SBI Credit Card ending 4321 at AMAZON on 05/12/26.", at(5, 18)),
            SmsMessage(3, "VM-KOTAKB", "Rs.85,000.00 is credited in your Kotak Bank A/c XX5678 on 06-12-26 by NEFT from ACME TECHNOLOGIES. Ref KKBKN12345678", at(6, 10)),
            SmsMessage(4, "JD-ICICIB", "ICICI Bank Acct XX123 debited for Rs 640.00 on 08-Dec-26; SWIGGY credited. UPI:412345678903.", at(8, 21)),
            SmsMessage(5, "VM-SBIINB", "Rs.2000 withdrawn at ATM S1ANMU23 from A/c XX9012 on 09Dec26. Avl Bal Rs.12000", at(9, 19)),
            SmsMessage(6, "AX-HDFCBK", "482913 is your OTP for Rs.2,000 at FLIPKART. Do not share.", at(9, 20)),
            SmsMessage(7, "+919812345678", "Sent you 500 for dinner", at(9, 22)),
        )
        override fun canRead() = true
        override suspend fun count(after: Long) = msgs.count { it.date > after }
        override suspend fun read(after: Long, batchSize: Int, onBatch: suspend (List<SmsMessage>) -> Unit) = onBatch(msgs.filter { it.date > after })
    }

    @Test fun screens() {
        val processor = TransactionProcessor(RoomLedgerStore(db), TransactionParserChain.default(zone), categorizer = Categorizer(), zone = zone)
        runBlocking {
            CategoryRepository(db).seedDefaults()
            processor.process(RawNotification("com.google.android.apps.messaging", "VM-HDFCBK", inbox.msgs[0].body, postedAt = at(3, 9) + 20_000), EngineSettings())
        }
        val settings = SettingsRepository(app)
        val vm = SmsViewModel(app, SmsScanner(inbox, processor, settings), settings)
        compose.mainClock.autoAdvance = false
        val dark = mutableStateOf(true)
        compose.setContent { PocketZeroTheme(darkTheme = dark.value) { Box(Modifier.fillMaxSize().background(Pz.colors.background)) { SmsScreen(vm) {} } } }
        fun shot(name: String) {
            for (d in listOf(true, false)) {
                compose.runOnUiThread { dark.value = d }; androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
                repeat(20) { ShadowLooper.idleMainLooper(); compose.mainClock.advanceTimeBy(100) }
                val view = compose.activity.window.decorView
                val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                view.draw(android.graphics.Canvas(bmp))
                File(File("build/screens").apply { mkdirs() }, if (d) "$name.png" else "${name}_light.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
        shot("sms_intro")
        compose.runOnUiThread { vm.setMonths(null); vm.scan() }
        repeat(200) { if (vm.state.value.stage == SmsStage.REVIEW) return@repeat; ShadowLooper.idleMainLooper(); Thread.sleep(20); compose.mainClock.advanceTimeBy(50) }
        shot("sms_review")
    }
}
