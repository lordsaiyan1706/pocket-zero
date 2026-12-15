package com.pocketzero.data

import android.content.Context
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import com.pocketzero.data.backup.BackupManager
import com.pocketzero.data.database.Migrations
import com.pocketzero.data.database.PocketZeroDatabase
import com.pocketzero.data.database.RoomLedgerStore
import com.pocketzero.data.database.toEntity
import com.pocketzero.data.preferences.SettingsRepository
import com.pocketzero.data.repositories.AccountRepository
import com.pocketzero.data.repositories.CategoryRepository
import com.pocketzero.data.repositories.DataMaintenance
import com.pocketzero.domain.ZONE
import com.pocketzero.domain.at
import com.pocketzero.domain.engine.TransactionProcessor
import com.pocketzero.domain.models.EngineSettings
import com.pocketzero.domain.parsers.TransactionParserChain
import com.pocketzero.sms.SmsMessages
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Accounts on the real schema: capture, earlier entries linked afterwards, user edits, backup, and the v4 → v5 upgrade. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class AccountsDataTest {
    @get:Rule val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), PocketZeroDatabase::class.java)

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var db: PocketZeroDatabase
    private lateinit var processor: TransactionProcessor
    private var now = at(9, 0)

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, PocketZeroDatabase::class.java).allowMainThreadQueries().build()
        processor = TransactionProcessor(RoomLedgerStore(db), TransactionParserChain.default(ZONE), zone = ZONE, clock = { now })
    }

    @After fun tearDown() = db.close()

    private suspend fun sms(sender: String, text: String, time: Long, id: Long) =
        run { now = time + 500; processor.process(SmsMessages.toRaw(sender, text, time, id), EngineSettings()) }.transaction!!

    @Test fun `captures are linked, entries listed per account, and the user can rename or hide`() = runTest {
        CategoryRepository(db).seedDefaults()
        val t = sms("VM-HDFCBK", "Rs 450.00 debited from A/c XX1234 to VPA swiggy@icici on 10-12-26. UPI Ref 412300000091. Avl Bal Rs 9,550.00", at(10, 0), 1)
        val repo = AccountRepository(db)
        val a = repo.observeAll().first().single()
        assertThat(a.reportedBalanceMinor).isEqualTo(9_550_00)
        assertThat(repo.observeEntries(a.id).first().map { it.id }).containsExactly(t.id)
        assertThat(repo.observeEntryCounts().first()[a.id]).isEqualTo(1)
        repo.rename(a.id, "Salary account")
        repo.setHidden(a.id, true)
        val after = repo.observe(a.id).first()!!
        assertThat(after.displayName).isEqualTo("Salary account")
        assertThat(after.hidden).isTrue()
        // A later message about the same account keeps the user's name.
        sms("VM-HDFCBK", "Rs 50.00 debited from A/c XX1234 to VPA chai@ybl on 11-12-26. UPI Ref 412300000092", at(10, 0, day = 11), 2)
        assertThat(repo.observeAll().first().single().name).isEqualTo("Salary account")
    }

    @Test fun `entries recorded before accounts are linked from stored evidence`() = runTest {
        CategoryRepository(db).seedDefaults()
        val t = sms("VM-HDFCBK", "Rs 450.00 debited from A/c XX1234 to VPA swiggy@icici on 10-12-26. UPI Ref 412300000093", at(10, 0), 1)
        // Simulate an entry from before accounts: no account, no direction.
        db.transactionDao().update(t.copy(accountId = null, direction = null).toEntity())
        db.accountDao().deleteAll()
        val changed = DataMaintenance(db, SettingsRepository(context), CategoryRepository(db)).linkAccounts()
        assertThat(changed).isEqualTo(1)
        val a = db.accountDao().all().single()
        assertThat(a.institution).isEqualTo("HDFC Bank")
        assertThat(a.reportedBalanceMinor).isNull() // old messages don't set a balance
        val linked = db.transactionDao().get(t.id)!!
        assertThat(linked.accountId).isEqualTo(a.id)
        assertThat(linked.direction).isNotNull()
        // Idempotent.
        assertThat(DataMaintenance(db, SettingsRepository(context), CategoryRepository(db)).linkAccounts()).isEqualTo(0)
    }

    @Test fun `accounts survive a backup and restore`() = runTest {
        CategoryRepository(db).seedDefaults()
        sms("VM-HDFCBK", "Rs 450.00 debited from A/c XX1234 to VPA swiggy@icici on 10-12-26. UPI Ref 412300000094. Avl Bal Rs 9,550.00", at(10, 0), 1)
        val backup = BackupManager(db)
        val bytes = backup.exportJson(null)
        val accountsBefore = db.accountDao().all()
        val txBefore = db.transactionDao().all()
        db.transactionDao().deleteAll()
        db.accountDao().deleteAll()
        backup.import(bytes, null)
        assertThat(db.accountDao().all()).isEqualTo(accountsBefore)
        assertThat(db.transactionDao().all().map { it.accountId to it.direction }).isEqualTo(txBefore.map { it.accountId to it.direction })
    }

    @Test fun `upgrade from v4 keeps every row and fills direction where the type implies it`() {
        helper.createDatabase("migration-5", 4).apply {
            fun insert(id: String, type: String) = execSQL(
                "INSERT INTO transactions (id, amountMinor, currency, categoryId, transactionType, paymentMethod, transactionTime, timeSource, sourceType, " +
                    "confidenceScore, isManuallyAdded, isVerified, reviewStatus, isRecurring, createdAt, updatedAt, userEdited, accountHint) " +
                    "VALUES ('$id', 45000, 'INR', 'food', '$type', 'UPI', 1, 'NOTIFICATION_TIME', 'UPI_APP', 0.9, 0, 1, 'CONFIRMED', 0, 1, 1, 1, '1234')",
            )
            insert("e", "EXPENSE")
            insert("i", "INCOME")
            insert("t", "TRANSFER")
            close()
        }
        val migrated = helper.runMigrationsAndValidate("migration-5", 5, true, Migrations.MIGRATION_4_5)
        migrated.query("SELECT id, direction, accountId, userEdited, accountHint FROM transactions ORDER BY id").use { c ->
            val rows = buildList { while (c.moveToNext()) add(listOf(c.getString(0), c.getString(1), c.getString(2), c.getInt(3).toString(), c.getString(4))) }
            assertThat(rows).containsExactly(
                listOf("e", "DEBIT", null, "1", "1234"),
                listOf("i", "CREDIT", null, "1", "1234"),
                listOf("t", null, null, "1", "1234"),
            ).inOrder()
        }
        migrated.query("SELECT COUNT(*) FROM accounts").use { c -> c.moveToFirst(); assertThat(c.getInt(0)).isEqualTo(0) }
    }
}
