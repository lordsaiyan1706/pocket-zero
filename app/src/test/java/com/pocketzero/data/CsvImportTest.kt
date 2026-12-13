package com.pocketzero.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.pocketzero.data.backup.BackupManager
import com.pocketzero.data.backup.CsvImporter
import com.pocketzero.data.database.PocketZeroDatabase
import com.pocketzero.data.repositories.CategoryRepository
import com.pocketzero.data.repositories.ManualEntry
import com.pocketzero.data.repositories.TransactionRepository
import com.pocketzero.domain.categorization.Categorizer
import com.pocketzero.domain.categorization.CategoryIds
import com.pocketzero.domain.models.PaymentMethod
import com.pocketzero.domain.models.TransactionType
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class CsvImportTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var db: PocketZeroDatabase
    private lateinit var tx: TransactionRepository
    private lateinit var backup: BackupManager
    private val zone = ZoneId.systemDefault()

    @Before fun setUp() = runTest {
        db = Room.inMemoryDatabaseBuilder(context, PocketZeroDatabase::class.java).allowMainThreadQueries().build()
        CategoryRepository(db).seedDefaults()
        tx = TransactionRepository(db, Categorizer())
        backup = BackupManager(db)
    }

    @After fun close() = db.close()

    private fun at(d: Int, h: Int, m: Int) = LocalDateTime.of(2026, 12, d, h, m).atZone(zone).toInstant().toEpochMilli()

    private suspend fun seed() {
        tx.addManual(ManualEntry(45_000, "INR", TransactionType.EXPENSE, "Starbucks", CategoryIds.FOOD, at(10, 9, 15), PaymentMethod.UPI, null))
        tx.addManual(ManualEntry(8_500_000, "INR", TransactionType.INCOME, "Acme, Inc.", CategoryIds.INCOME, at(1, 10, 0), PaymentMethod.BANK_TRANSFER, "Salary \"Dec\"\nthanks"))
        tx.addManual(ManualEntry(12_000, "INR", TransactionType.EXPENSE, "-Minus Mart", CategoryIds.GROCERIES, at(11, 18, 0), PaymentMethod.CASH, "=SUM(A1)"))
        // Two genuine identical payments in the same minute.
        tx.addManual(ManualEntry(10_000, "INR", TransactionType.EXPENSE, "Chai Point", CategoryIds.FOOD, at(12, 8, 0), PaymentMethod.UPI, null))
        tx.addManual(ManualEntry(10_000, "INR", TransactionType.EXPENSE, "Chai Point", CategoryIds.FOOD, at(12, 8, 0), PaymentMethod.UPI, null))
    }

    private fun summary() = runCatching { kotlinx.coroutines.runBlocking { db.transactionDao().all() } }.getOrThrow()
        .map { listOf(it.transactionTime / 60_000, it.transactionType, it.amountMinor, it.merchant, it.categoryId, it.paymentMethod, it.notes) }
        .sortedBy { it.toString() }

    @Test fun `exported CSV restores the same transactions`() = runTest {
        seed()
        val before = summary()
        val csv = backup.exportCsv()
        db.transactionDao().deleteAll()
        val r = backup.import(csv, null)
        assertThat(r.fromCsv).isTrue()
        assertThat(r.transactions).isEqualTo(5)
        assertThat(summary()).isEqualTo(before)
    }

    @Test fun `importing twice, or onto a phone that still has the data, adds nothing`() = runTest {
        seed()
        val csv = backup.exportCsv()
        val onSamePhone = backup.import(csv, null)
        assertThat(onSamePhone.transactions).isEqualTo(0)
        assertThat(onSamePhone.skippedDuplicates).isEqualTo(5)
        db.transactionDao().deleteAll()
        backup.import(csv, null)
        val again = backup.import(csv, null)
        assertThat(again.transactions).isEqualTo(0)
        assertThat(db.transactionDao().all()).hasSize(5)
    }

    @Test fun `spreadsheet-edited CSV is tolerated and bad rows are counted`() = runTest {
        val csv = """
            date,type,amount,currency,merchant,category,payment_method,source,reference,notes
            11/12/2026 20:30,expense,"1,299.50",INR,Amazon,Shopping,CARD,manual,,
            2026-12-05,INCOME,500,,Rahul,income,UPI,com.google.android.apps.nbu.paisa.user,412345678901,
            not a date,EXPENSE,10,INR,X,others,UPI,manual,,
            2026-12-06 10:00,EXPENSE,abc,INR,Y,others,UPI,manual,,
        """.trimIndent()
        val r = backup.import(csv.toByteArray(), null)
        assertThat(r.transactions).isEqualTo(2)
        assertThat(r.skippedInvalid).isEqualTo(2)
        val rows = db.transactionDao().all().sortedBy { it.transactionTime }
        assertThat(rows[0].isManuallyAdded).isFalse()
        assertThat(rows[0].transactionReference).isEqualTo("412345678901")
        assertThat(rows[1].amountMinor).isEqualTo(129_950)
        assertThat(rows[1].categoryId).isEqualTo(CategoryIds.SHOPPING) // matched by name
    }

    @Test fun `quoted fields with commas, quotes and newlines parse`() {
        val recs = CsvImporter.records("a,b\n\"x, y\",\"he said \"\"hi\"\"\nline2\"\n")
        assertThat(recs[1]).containsExactly("x, y", "he said \"hi\"\nline2").inOrder()
    }
}
