package com.pocketzero.notification.filters

import android.app.Notification
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import com.pocketzero.domain.models.RawNotification

/**
 * Converts an Android notification into plain [RawNotification]s. Messaging-style notifications (SMS apps) are
 * split into one item per message, each with its own timestamp, so grouped bank SMS are all seen.
 */
object NotificationExtractor {
    const val TEST_EXTRA = "pocketzero.test_detection"
    private const val MAX_MESSAGES = 6

    /** Quick structural filter applied before any text is read. */
    fun shouldSkip(sbn: StatusBarNotification, ownPackage: String): Boolean {
        val n = sbn.notification ?: return true
        if (sbn.packageName == ownPackage) return !n.extras.getBoolean(TEST_EXTRA, false)
        // Group summaries repeat their children's text.
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return true
        // Ongoing notifications are progress/status, not completed payments.
        if (sbn.isOngoing) return true
        if (n.category == Notification.CATEGORY_PROGRESS || n.category == Notification.CATEGORY_CALL ||
            n.category == Notification.CATEGORY_TRANSPORT || n.category == Notification.CATEGORY_NAVIGATION
        ) return true
        return false
    }

    fun extract(sbn: StatusBarNotification): List<RawNotification> {
        val n = sbn.notification ?: return emptyList()
        val extras = n.extras ?: return emptyList()
        val messaging = runCatching { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n) }.getOrNull()
        if (messaging != null && messaging.messages.isNotEmpty()) {
            val conversation = messaging.conversationTitle?.toString()
                ?: extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()
                ?: extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
            return messaging.messages.takeLast(MAX_MESSAGES).mapNotNull { m ->
                val text = m.text?.toString()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val ts = if (m.timestamp > 0) m.timestamp else sbn.postTime
                RawNotification(
                    packageName = sbn.packageName,
                    title = m.person?.name?.toString() ?: conversation,
                    text = text,
                    postedAt = ts,
                    key = "${sbn.key}#msg#$ts",
                )
            }
        }
        val lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.map { it.toString() }.orEmpty()
        val raw = RawNotification(
            packageName = sbn.packageName,
            title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
                ?: extras.getCharSequence(Notification.EXTRA_TITLE_BIG)?.toString(),
            text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
            bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
            subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString(),
            textLines = lines,
            postedAt = sbn.postTime,
            key = sbn.key,
        )
        return if (raw.combinedText().isBlank()) emptyList() else listOf(raw)
    }
}
