package com.pocketzero.notification.listener

import android.app.NotificationManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.pocketzero.notification.AutomationState
import com.pocketzero.notification.filters.NotificationExtractor
import com.pocketzero.notification.processors.NotificationIngestor
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Real-time ingestion. The system binds this service while notification access is granted, including after reboot
 * and process death. On (re)connection the currently visible notifications are scanned so payments that arrived
 * while the process was not running are not missed; fingerprints make that scan idempotent.
 *
 * A notification being removed by its app does not delete the transaction: the payment still happened.
 */
@AndroidEntryPoint
class TransactionNotificationListener : NotificationListenerService() {

    @Inject lateinit var ingestor: NotificationIngestor
    @Inject lateinit var state: AutomationState

    override fun onListenerConnected() {
        super.onListenerConnected()
        state.setConnected(true)
        val cutoff = System.currentTimeMillis() - CATCH_UP_WINDOW_MS
        runCatching { activeNotifications }.getOrNull()
            ?.filter { it.postTime >= cutoff }
            ?.sortedBy { it.postTime }
            ?.forEach { handle(it, catchUp = true) }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        state.setConnected(false)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        handle(sbn, catchUp = false)
    }

    private fun handle(sbn: StatusBarNotification, catchUp: Boolean) {
        try {
            if (NotificationExtractor.shouldSkip(sbn, packageName)) return
            val isTest = sbn.packageName == packageName
            val items = NotificationExtractor.extract(sbn)
            if (isTest) {
                if (catchUp) return
                items.firstOrNull()?.let(ingestor::submitTest)
                getSystemService(NotificationManager::class.java)?.cancel(sbn.tag, sbn.id)
                return
            }
            items.forEach(ingestor::submit)
        } catch (t: Throwable) {
            Log.w("PZListener", "Could not read notification: ${t.javaClass.simpleName}")
        }
    }

    companion object {
        private const val CATCH_UP_WINDOW_MS = 24 * 60 * 60 * 1000L
    }
}
