package com.pocketzero.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import com.pocketzero.notification.processors.NotificationIngestor
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

/**
 * New SMS, handed to the same queue as notifications. Only business senders go further; the ingestor then checks
 * the "Read new bank SMS" switch. If the messaging app also shows a notification for the message, the shared SMS
 * fingerprint makes it one transaction. Nothing is logged or uploaded.
 */
class SmsReceiver : BroadcastReceiver() {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps { fun ingestor(): NotificationIngestor }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val ingestor = EntryPointAccessors.fromApplication(context.applicationContext, Deps::class.java).ingestor()
        val parts = runCatching { Telephony.Sms.Intents.getMessagesFromIntent(intent) }.getOrNull() ?: return
        val receivedAt = System.currentTimeMillis()
        // A long SMS arrives in parts; join them per sender.
        parts.filterNotNull().groupBy { it.displayOriginatingAddress ?: it.originatingAddress.orEmpty() }.forEach { (address, messages) ->
            if (!SmsMessages.isBusinessSender(address)) return@forEach
            val body = messages.joinToString("") { it.displayMessageBody ?: it.messageBody.orEmpty() }
            if (body.isNotBlank()) ingestor.submit(SmsMessages.toRaw(address, body, receivedAt))
        }
    }
}
