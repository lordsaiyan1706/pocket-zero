package com.pocketzero.presentation

import android.content.Context
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.pocketzero.data.database.PocketZeroDatabase
import com.pocketzero.data.preferences.SettingsRepository
import com.pocketzero.data.repositories.CategoryRepository
import com.pocketzero.data.repositories.SplitsRepository
import com.pocketzero.domain.splits.Allocation
import com.pocketzero.domain.splits.GroupKind
import com.pocketzero.domain.splits.Settlement
import com.pocketzero.domain.splits.SettlementMethod
import com.pocketzero.domain.splits.SplitCalculator
import com.pocketzero.domain.splits.SplitExpense
import com.pocketzero.domain.splits.SplitMethod
import com.pocketzero.presentation.splits.FriendDetailScreen
import com.pocketzero.presentation.splits.GroupDetailScreen
import com.pocketzero.presentation.splits.SimplifyDebtsScreen
import com.pocketzero.presentation.splits.SplitsDashboardScreen
import com.pocketzero.presentation.splits.SplitsNav
import com.pocketzero.presentation.splits.SplitsViewModel
import com.pocketzero.presentation.theme.PocketZeroTheme
import com.pocketzero.presentation.theme.Pz
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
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

/** Renders the Splits screens from a real (in-memory) database: the Goa Trip example from the concept. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi", application = android.app.Application::class)
class SplitsRenderTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var db: PocketZeroDatabase
    private lateinit var vm: SplitsViewModel
    private lateinit var groupId: String
    private lateinit var ankit: String

    private val nav = object : SplitsNav {
        override fun group(id: String) {}
        override fun newGroup() {}
        override fun friend(id: String) {}
        override fun addExpense(groupId: String?, friendId: String?, transactionId: String?) {}
        override fun expense(id: String) {}
        override fun settle(groupId: String?, from: String?, to: String?, amount: Long?, transactionId: String?, currency: String?) {}
        override fun groupSettings(id: String) {}
        override fun history(groupId: String?) {}
        override fun simplify(groupId: String) {}
        override fun back() {}
    }

    private fun at(day: Int) = LocalDateTime.of(2026, 12, day, 20, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Before fun seed() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(context, PocketZeroDatabase::class.java).allowMainThreadQueries().build()
        val repo = SplitsRepository(db)
        CategoryRepository(db).seedDefaults()
        val me = repo.ensureMe().id
        ankit = repo.addPerson("Ankit Kumar", "+91 98xxxxxx01", null).id
        val rohan = repo.addPerson("Rohan Shah", null, null).id
        val manju = repo.addPerson("Manju", null, null).id
        val vishnu = repo.addPerson("Vishnu", null, null).id
        val five = listOf(me, ankit, rohan, manju, vishnu)
        groupId = repo.createGroup("Goa Trip", GroupKind.TRIP, "plane", "Dec 2026", "INR", five.drop(1))
        val flat = repo.createGroup("Flatmates", GroupKind.HOME, "rent", null, "INR", listOf(rohan))
        fun eq(t: Long, p: List<String>) = SplitCalculator.split(t, p, SplitMethod.EQUAL).allocations!!
        repo.saveExpense(SplitExpense("", groupId, "Dinner at Thalassa", 4_860_00, "INR", "food", at(11), SplitMethod.EQUAL, listOf(Allocation(ankit, 4_860_00)), eq(4_860_00, five)))
        repo.saveExpense(SplitExpense("", groupId, "Villa (2 nights)", 12_000_00, "INR", "travel", at(10), SplitMethod.EQUAL, listOf(Allocation(me, 12_000_00)), eq(12_000_00, five)))
        repo.saveExpense(SplitExpense("", groupId, "Cabs", 2_000_00, "INR", "transport", at(9), SplitMethod.EQUAL, listOf(Allocation(rohan, 2_000_00)), eq(2_000_00, five)))
        repo.saveExpense(SplitExpense("", flat, "Groceries", 1_360_00, "INR", "groceries", at(8), SplitMethod.EQUAL, listOf(Allocation(rohan, 1_360_00)), eq(1_360_00, listOf(me, rohan))))
        val lisbon = repo.createGroup("Lisbon", GroupKind.TRIP, "plane", null, "EUR", listOf(ankit))
        repo.saveExpense(SplitExpense("", lisbon, "Tram & pastéis", 84_50, "EUR", "food", at(7), SplitMethod.EQUAL, listOf(Allocation(ankit, 84_50)), eq(84_50, listOf(me, ankit))))
        repo.recordSettlement(Settlement("", groupId, vishnu, me, 1_000_00, "INR", SettlementMethod.UPI, at(12)))
        vm = SplitsViewModel(repo, SettingsRepository(context), CategoryRepository(db))
    }

    @After fun close() = db.close()

    /** Dark ([name].png) then light ([name]_light.png). */
    private fun capture(name: String, content: @Composable () -> Unit) {
        compose.mainClock.autoAdvance = false
        val dark = androidx.compose.runtime.mutableStateOf(true)
        compose.setContent { PocketZeroTheme(darkTheme = dark.value) { Box(Modifier.fillMaxSize().background(Pz.colors.background)) { content() } } }
        for (d in listOf(true, false)) {
            compose.runOnUiThread { dark.value = d }; androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            repeat(30) { ShadowLooper.idleMainLooper(); Thread.sleep(20); compose.mainClock.advanceTimeBy(100) }
            val view = compose.activity.window.decorView
            val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(bmp))
            File("build/screens").apply { mkdirs() }.let { File(it, if (d) "$name.png" else "${name}_light.png").outputStream().use { o -> bmp.compress(Bitmap.CompressFormat.PNG, 100, o) } }
        }
    }

    @Test fun dashboard() = capture("splits_dashboard") { SplitsDashboardScreen(vm, nav) }
    @Test fun group() = capture("splits_group") { GroupDetailScreen(vm, groupId, nav) }
    @Test fun simplify() = capture("splits_simplify") { SimplifyDebtsScreen(vm, groupId, nav) }
    @Test fun friend() = capture("splits_friend") { FriendDetailScreen(vm, ankit, nav) }
    @Test fun groupForm() = capture("splits_group_form") { com.pocketzero.presentation.splits.GroupFormScreen(vm, null, nav) {} }
}
