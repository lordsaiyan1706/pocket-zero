package com.pocketzero.presentation

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.pocketzero.data.database.PocketZeroDatabase
import com.pocketzero.data.preferences.SettingsRepository
import com.pocketzero.data.repositories.SplitsRepository
import com.pocketzero.data.repositories.TransactionRepository
import com.pocketzero.domain.categorization.Categorizer
import com.pocketzero.presentation.splits.ExpenseEditorViewModel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/** "Paid by" outside a group: a friend who isn't on the expense yet can be the payer. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class ExpensePayerTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val db = Room.inMemoryDatabaseBuilder(app, PocketZeroDatabase::class.java).allowMainThreadQueries().build()
    private val repo = SplitsRepository(db)

    @After fun close() = db.close()

    private fun idle(vm: ExpenseEditorViewModel) {
        repeat(50) { if (vm.state.value.loaded) return; ShadowLooper.idleMainLooper(); Thread.sleep(20) }
    }

    @Test fun `a friend added from Paid by becomes the payer and joins the split`() {
        val ana = runBlocking { repo.ensureMe(); repo.addPerson("Ana", null, null).id }
        val vm = ExpenseEditorViewModel(app, repo, TransactionRepository(db, Categorizer()), SettingsRepository(app))
        vm.start(null, null, null, null)
        idle(vm)
        val me = vm.snapshot.me!!.id
        assertThat(vm.state.value.singlePayer).isEqualTo(me)
        vm.setAmount("900")
        vm.addPayer(ana)
        val s = vm.state.value
        assertThat(s.singlePayer).isEqualTo(ana)
        assertThat(s.participants).containsExactly(me, ana)
        assertThat(s.payersValid).isTrue()
        assertThat(s.split.allocations!!.map { it.amountMinor }).containsExactly(450_00L, 450_00L)

        // Several paid, then back to one: the bigger payer is kept.
        vm.useMultiplePayers()
        vm.setPayerAmount(me, "300"); vm.setPayerAmount(ana, "600")
        assertThat(vm.state.value.payersValid).isTrue()
        vm.useSinglePayer()
        assertThat(vm.state.value.singlePayer).isEqualTo(ana)
    }
}
