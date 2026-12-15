package com.pocketzero.sms

import com.pocketzero.data.preferences.SettingsRepository
import com.pocketzero.domain.engine.ProcessingResult
import com.pocketzero.domain.engine.TransactionProcessor
import com.pocketzero.domain.models.ProcessingStatus
import com.pocketzero.domain.models.RawNotification
import com.pocketzero.domain.parsers.TransactionDetector
import kotlinx.coroutines.ensureActive
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

/**
 * Builds transaction history from the SMS inbox, on the phone. Scanning is a dry run through the same
 * [TransactionProcessor] that handles notifications (parsing, classification, categories, duplicate checks), so the
 * user reviews exactly what would be recorded. Importing then runs the chosen messages for real, oldest first.
 * Only messages from business senders that read as transactions are kept in memory; nothing is uploaded or logged.
 */
@Singleton
class SmsScanner @Inject constructor(
    private val source: SmsSource,
    private val processor: TransactionProcessor,
    private val settings: SettingsRepository,
) {
    enum class Kind {
        /** Would be recorded. */
        NEW,
        /** Already recorded (from a notification or an earlier scan). */
        ALREADY_RECORDED,
        /** Looks like a payment already recorded; importing holds it for review. */
        POSSIBLE_DUPLICATE,
        /** Would be recorded, but as a suggestion to confirm (low confidence). */
        LOW_CONFIDENCE,
    }

    data class Found(val sms: SmsMessage, val raw: RawNotification, val result: ProcessingResult, val kind: Kind)

    data class Progress(val read: Int, val total: Int, val found: Int)

    data class ScanResult(
        val found: List<Found>,
        val read: Int,
        /** Messages from business senders that weren't transactions (OTPs, offers, balances, reminders). */
        val skippedNonTransactions: Int,
        /** Messages from personal numbers, skipped without being read further. */
        val skippedPersonal: Int,
        /** Date of the newest message read: the next scan starts after it. */
        val latestDate: Long?,
    )

    data class ImportResult(val recorded: Int, val merged: Int, val heldForReview: Int, val skipped: Int)

    suspend fun scan(after: Long, onProgress: (Progress) -> Unit = {}): ScanResult {
        val engine = settings.current().engineSettings()
        val total = source.count(after)
        val found = ArrayList<Found>()
        var read = 0; var nonTx = 0; var personal = 0
        var latest: Long? = null
        onProgress(Progress(0, total, 0))
        source.read(after, BATCH) { batch ->
            for (sms in batch) {
                coroutineContext.ensureActive()
                read++
                latest = maxOf(latest ?: sms.date, sms.date)
                if (!SmsMessages.isBusinessSender(sms.address)) { personal++; continue }
                if (TransactionDetector.detect(sms.body) != TransactionDetector.Outcome.TRANSACTION) { nonTx++; continue }
                val raw = SmsMessages.toRaw(sms.address, sms.body, sms.date, sms.id)
                val result = processor.process(raw, engine, dryRun = true)
                val kind = when (result.status) {
                    ProcessingStatus.RECORDED -> Kind.NEW
                    ProcessingStatus.SUGGESTED_LOW_CONFIDENCE -> Kind.LOW_CONFIDENCE
                    ProcessingStatus.MERGED_DUPLICATE, ProcessingStatus.IGNORED_REPOST -> Kind.ALREADY_RECORDED
                    ProcessingStatus.HELD_PROBABLE_DUPLICATE -> Kind.POSSIBLE_DUPLICATE
                    else -> null
                }
                if (kind == null) nonTx++ else found += Found(sms, raw, result, kind)
            }
            onProgress(Progress(read, maxOf(total, read), found.size))
        }
        return ScanResult(found, read, nonTx, personal, latest)
    }

    /** Records the chosen messages, oldest first, then remembers how far the inbox has been scanned. */
    suspend fun import(items: List<Found>, scannedUpTo: Long?, onProgress: (Int, Int) -> Unit = { _, _ -> }): ImportResult {
        val engine = settings.current().engineSettings()
        var recorded = 0; var merged = 0; var held = 0; var skipped = 0
        items.sortedBy { it.sms.date }.forEachIndexed { i, f ->
            coroutineContext.ensureActive()
            when (processor.process(f.raw, engine).status) {
                ProcessingStatus.RECORDED, ProcessingStatus.SUGGESTED_LOW_CONFIDENCE -> recorded++
                ProcessingStatus.MERGED_DUPLICATE, ProcessingStatus.IGNORED_REPOST -> merged++
                ProcessingStatus.HELD_PROBABLE_DUPLICATE -> held++
                else -> skipped++
            }
            onProgress(i + 1, items.size)
        }
        scannedUpTo?.let { settings.setSmsScannedUpTo(it) }
        return ImportResult(recorded, merged, held, skipped)
    }

    companion object {
        const val BATCH = 200
    }
}
