package com.pocketzero.notification.processors

import android.util.Log
import com.pocketzero.data.preferences.SettingsRepository
import com.pocketzero.domain.engine.ProcessingResult
import com.pocketzero.domain.engine.TransactionProcessor
import com.pocketzero.domain.models.ProcessingStatus
import com.pocketzero.domain.models.RawNotification
import com.pocketzero.domain.parsers.SourceRegistry
import com.pocketzero.notification.AutomationState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Single ordered queue between the listener and the engine. Notifications are processed one at a time in arrival
 * order, off the main thread, so the listener callback returns immediately.
 *
 * Logs contain only statuses and counts. Notification text and amounts are never logged.
 */
@Singleton
class NotificationIngestor @Inject constructor(
    private val processor: TransactionProcessor,
    private val settings: SettingsRepository,
    private val state: AutomationState,
) {
    private sealed interface Job {
        data class Real(val n: RawNotification) : Job
        data class Test(val n: RawNotification) : Job
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val queue = Channel<Job>(Channel.UNLIMITED)

    init {
        scope.launch {
            for (job in queue) {
                state.setProcessing(true)
                try {
                    when (job) {
                        is Job.Real -> handle(job.n)
                        is Job.Test -> handleTest(job.n)
                    }
                } catch (t: Throwable) {
                    Log.w(TAG, "Processing failed: ${t.javaClass.simpleName}")
                } finally {
                    state.setProcessing(!queue.isEmpty)
                }
            }
        }
    }

    fun submit(n: RawNotification) { queue.trySend(Job.Real(n)) }
    fun submitTest(n: RawNotification) { queue.trySend(Job.Test(n)) }

    private suspend fun handle(n: RawNotification) {
        val s = settings.current()
        if (!s.automationEnabled || !s.onboardingComplete) return
        // Live SMS have their own switch; other sources follow the user's source list.
        if (n.packageName == SourceRegistry.SMS_PACKAGE) { if (!s.smsLive) return } else if (!s.isSourceEnabled(n.packageName)) return
        val result = processor.process(n, s.engineSettings())
        if (result.status !in QUIET_STATUSES) state.recordCapture(System.currentTimeMillis(), result)
        Log.d(TAG, "status=${result.status}")
    }

    /** The self-test runs the full pipeline without writing anything. */
    private suspend fun handleTest(n: RawNotification) {
        val result = processor.process(n.copy(packageName = SourceRegistry.SIMULATOR_PACKAGE), settings.current().engineSettings(), dryRun = true)
        state.finishTest(System.currentTimeMillis(), result)
    }

    /** Used by the developer simulator: same pipeline, optionally persisted. */
    suspend fun simulate(n: RawNotification, persist: Boolean): ProcessingResult {
        val result = processor.process(n, settings.current().engineSettings(), dryRun = !persist)
        if (persist && result.status !in QUIET_STATUSES) state.recordCapture(System.currentTimeMillis(), result)
        return result
    }

    companion object {
        private const val TAG = "PZIngest"
        private val QUIET_STATUSES = setOf(
            ProcessingStatus.IGNORED_REPOST, ProcessingStatus.IGNORED_NOT_TRANSACTION, ProcessingStatus.IGNORED_SOURCE_DISABLED,
        )
    }
}
