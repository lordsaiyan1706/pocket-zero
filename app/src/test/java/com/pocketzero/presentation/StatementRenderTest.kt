package com.pocketzero.presentation

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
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
import com.pocketzero.data.preferences.SettingsRepository
import com.pocketzero.data.repositories.CategoryRepository
import com.pocketzero.data.repositories.ManualEntry
import com.pocketzero.data.repositories.TransactionRepository
import com.pocketzero.data.statements.StatementImporter
import com.pocketzero.domain.categorization.Categorizer
import com.pocketzero.domain.models.PaymentMethod
import com.pocketzero.domain.models.TransactionType
import com.pocketzero.presentation.settings.StatementImportScreen
import com.pocketzero.presentation.settings.StatementImportViewModel
import com.pocketzero.presentation.theme.PocketZeroTheme
import com.pocketzero.presentation.theme.Pz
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
import java.time.LocalDate
import java.time.ZoneId

/** Renders the statement import preview in both themes: build/screens/statement_preview(_light).png. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi", application = android.app.Application::class)
class StatementRenderTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val db = Room.inMemoryDatabaseBuilder(app, PocketZeroDatabase::class.java).allowMainThreadQueries().build()

    @After fun close() = db.close()

    @Test fun preview() {
        runBlocking {
            CategoryRepository(db).seedDefaults()
            val at = LocalDate.of(2025, 4, 1).atTime(20, 15).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            TransactionRepository(db, Categorizer()).addManual(ManualEntry(450_00, "INR", TransactionType.EXPENSE, "Swiggy", "food", at, PaymentMethod.UPI, null))
        }
        val file = File(app.cacheDir, "hdfc-april.csv").apply {
            writeText(
                """
                |Date,Narration,Value Dat,Debit Amount,Credit Amount,Chq/Ref Number,Closing Balance
                |01/04/25,UPI-SWIGGY-SWIGGY8@ICICI-ICIC0DC0099-509112345678-PAYMENT FROM PHONE,01/04/25,450.00,0.00,0000509112345678,12000.00
                |02/04/25,NEFT CR-ICIC0000001-ACME TECHNOLOGIES PVT LTD-SALARY APR,02/04/25,0.00,85000.00,ICICN52025040212,97000.00
                |03/04/25,ATW-416021XXXXXX1234-S1ANMU23-MUMBAI,03/04/25,2000.00,0.00,0000000000003456,95000.00
                |04/04/25,UPI-BLUE TOKAI-BLUETOKAI@YBL-YESB0YBLUPI-509412345678-COFFEE,04/04/25,180.00,0.00,0000509412345678,94820.00
                |05/04/25,POS 416021XXXXXX1234 AMAZON SELLER SERV,05/04/25,1299.00,0.00,0000000000004567,93521.00
                |06/04/25,BIL/ONL/000123456789/AIRTEL PAYMENTS/AIRTEL,06/04/25,499.00,0.00,0000000000005678,93022.00
                |07/04/25,UPI-RAHUL SHARMA-RAHUL@OKSBI-SBIN0001234-509712345678-DINNER SHARE,07/04/25,0.00,600.00,0000509712345678,93622.00
                """.trimMargin(),
            )
        }
        val vm = StatementImportViewModel(app, StatementImporter(db, Categorizer(), SettingsRepository(app)))
        vm.open(Uri.fromFile(file))
        repeat(100) { if (vm.state.value.candidates.isNotEmpty()) return@repeat; ShadowLooper.idleMainLooper(); Thread.sleep(30) }

        compose.mainClock.autoAdvance = false
        val dark = mutableStateOf(true)
        compose.setContent { PocketZeroTheme(darkTheme = dark.value) { Box(Modifier.fillMaxSize().background(Pz.colors.background)) { StatementImportScreen(vm) {} } } }
        for (d in listOf(true, false)) {
            compose.runOnUiThread { dark.value = d }; androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            repeat(20) { ShadowLooper.idleMainLooper(); compose.mainClock.advanceTimeBy(100) }
            val view = compose.activity.window.decorView
            val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(bmp))
            File(File("build/screens").apply { mkdirs() }, if (d) "statement_preview.png" else "statement_preview_light.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
