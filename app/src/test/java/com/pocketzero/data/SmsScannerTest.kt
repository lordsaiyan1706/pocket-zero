package com.pocketzero.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.pocketzero.data.database.PocketZeroDatabase
import com.pocketzero.data.database.RoomLedgerStore
import com.pocketzero.data.preferences.SettingsRepository
import com.pocketzero.data.repositories.CategoryRepository
import com.pocketzero.domain.categorization.Categorizer
import com.pocketzero.domain.engine.TransactionProcessor
import com.pocketzero.domain.models.EngineSettings
import com.pocketzero.domain.models.RawNotification
import com.pocketzero.domain.parsers.SourceRegistry
import com.pocketzero.domain.parsers.TransactionParserChain
import com.pocketzero.sms.SmsMessage
import com.pocketzero.sms.SmsScanner
import com.pocketzero.sms.SmsScanner.Kind
import com.pocketzero.sms.SmsSource
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.ZoneId

/** The SMS history scan end to end: inbox -> preview -> review -> import -> incremental next scan. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class SmsScannerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(context, PocketZeroDatabase::class.java).allowMainThreadQueries().build()
    private val zone = ZoneId.of("Asia/Kolkata")
    private val processor = TransactionProcessor(RoomLedgerStore(db), TransactionParserChain.default(zone), categorizer = Categorizer(), zone = zone)
    private val settings = SettingsRepository(context)

    @After fun close() = db.close()

    private fun at(day: Int, h: Int, m: Int = 0) = LocalDateTime.of(2026, 12, day, h, m).atZone(zone).toInstant().toEpochMilli()

    /** A fake inbox; [batches] records how it was read. */
    private class FakeInbox(val messages: List<SmsMessage>) : SmsSource {
        val batches = mutableListOf<Int>()
        override fun canRead() = true
        override suspend fun count(after: Long) = messages.count { it.date > after }
        override suspend fun read(after: Long, batchSize: Int, onBatch: suspend (List<SmsMessage>) -> Unit) {
            messages.filter { it.date > after }.sortedBy { it.date }.chunked(batchSize).forEach { batches += it.size; onBatch(it) }
        }
    }

    private val inbox = FakeInbox(
        listOf(
            SmsMessage(1, "+919812345678", "Hey, sent you Rs 500 for dinner", at(1, 20)),                     // a person: skipped
            SmsMessage(2, "AX-HDFCBK", "482913 is your OTP for Rs.2,000 at FLIPKART. Do not share.", at(2, 10)), // OTP
            SmsMessage(3, "VM-HDFCBK", "Sent Rs.450.00 From HDFC Bank A/C *1234 To STARBUCKS On 03/12/26 Ref 412345678901 Not You? Call 18002586161", at(3, 9)),
            SmsMessage(4, "AD-SBICRD", "Rs.1,299.00 spent on your SBI Credit Card ending 4321 at AMAZON on 05/12/26.", at(5, 18)),
            SmsMessage(5, "VM-KOTAKB", "Rs.85,000.00 is credited in your Kotak Bank A/c XX5678 on 06-12-26 by NEFT from ACME TECHNOLOGIES. Ref KKBKN12345678", at(6, 10)),
            SmsMessage(6, "VM-HDFCBK", "Available balance in A/c XX1234 is Rs.12,345.67 as on 07-Dec-26.", at(7, 8)),       // balance
        ) + (1..250).map { SmsMessage(100L + it, "JM-PROMOS", "Flat 50% off on shoes! Shop now at http://x.co", at(8, 10)) }, // promotions
    )

    @Test fun `scan previews, import records, and the next scan only reads new messages`() = runTest {
        CategoryRepository(db).seedDefaults()
        // Starbucks was already captured live from the messaging app's notification.
        processor.process(
            RawNotification("com.google.android.apps.messaging", "VM-HDFCBK", inbox.messages[2].body, postedAt = at(3, 9) + 20_000),
            EngineSettings(),
        )
        val scanner = SmsScanner(inbox, processor, settings)
        val progress = mutableListOf<SmsScanner.Progress>()
        val result = scanner.scan(after = 0L) { progress += it }

        assertThat(result.read).isEqualTo(256)
        assertThat(result.skippedPersonal).isEqualTo(1)
        assertThat(result.skippedNonTransactions).isEqualTo(252) // OTP, balance, 250 promotions
        assertThat(result.found.map { it.kind }).containsExactly(Kind.ALREADY_RECORDED, Kind.NEW, Kind.NEW).inOrder()
        assertThat(inbox.batches).containsExactly(200, 56).inOrder() // batched, oldest first
        assertThat(progress.last().read).isEqualTo(256)
        assertThat(db.transactionDao().between(0, Long.MAX_VALUE)).hasSize(1) // the preview wrote nothing

        val imported = scanner.import(result.found.filter { it.kind == Kind.NEW }, result.latestDate)
        assertThat(imported.recorded).isEqualTo(2)
        val all = db.transactionDao().between(0, Long.MAX_VALUE)
        assertThat(all).hasSize(3)
        assertThat(all.filter { it.sourcePackage == SourceRegistry.SMS_PACKAGE }.map { it.sourceSender }).containsExactly("SBICRD", "KOTAKB")

        // Incremental: the inbox is remembered as scanned up to the newest message.
        val upTo = settings.settings.first().smsScannedUpTo!!
        assertThat(upTo).isEqualTo(at(8, 10))
        assertThat(scanner.scan(after = upTo).read).isEqualTo(0)

        // Scanning the same history again (e.g. from the start) finds everything already recorded.
        val again = scanner.scan(after = 0L)
        assertThat(again.found.map { it.kind }.toSet()).containsExactly(Kind.ALREADY_RECORDED)
    }
}
