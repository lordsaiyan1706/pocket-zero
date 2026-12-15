package com.pocketzero.sms

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Telephony
import androidx.core.content.ContextCompat
import com.pocketzero.domain.models.RawNotification
import com.pocketzero.domain.parsers.SourceRegistry
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** One SMS from the inbox. Held in memory only while scanning; never logged or uploaded. */
data class SmsMessage(val id: Long, val address: String, val body: String, val date: Long)

/** Reads the SMS inbox. An interface so the scanner can be tested without a device inbox. */
interface SmsSource {
    fun canRead(): Boolean

    /** Inbox messages received after [after] (epoch ms). */
    suspend fun count(after: Long): Int

    /** Inbox messages received after [after], oldest first, delivered in batches. */
    suspend fun read(after: Long, batchSize: Int, onBatch: suspend (List<SmsMessage>) -> Unit)
}

@Singleton
class AndroidSmsInbox @Inject constructor(@ApplicationContext private val context: Context) : SmsSource {
    override fun canRead(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED

    override suspend fun count(after: Long): Int = withContext(Dispatchers.IO) {
        if (!canRead()) return@withContext 0
        context.contentResolver.query(
            Telephony.Sms.Inbox.CONTENT_URI, arrayOf(Telephony.Sms._ID), "${Telephony.Sms.DATE} > ?", arrayOf(after.toString()), null,
        )?.use { it.count } ?: 0
    }

    override suspend fun read(after: Long, batchSize: Int, onBatch: suspend (List<SmsMessage>) -> Unit) {
        if (!canRead()) return
        val cursor = withContext(Dispatchers.IO) {
            context.contentResolver.query(
                Telephony.Sms.Inbox.CONTENT_URI,
                arrayOf(Telephony.Sms._ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE),
                "${Telephony.Sms.DATE} > ?", arrayOf(after.toString()), "${Telephony.Sms.DATE} ASC",
            )
        } ?: return
        cursor.use { c ->
            val iId = c.getColumnIndexOrThrow(Telephony.Sms._ID)
            val iAddress = c.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)
            val iBody = c.getColumnIndexOrThrow(Telephony.Sms.BODY)
            val iDate = c.getColumnIndexOrThrow(Telephony.Sms.DATE)
            val batch = ArrayList<SmsMessage>(batchSize)
            while (withContext(Dispatchers.IO) { c.moveToNext() }) {
                batch += SmsMessage(c.getLong(iId), c.getString(iAddress).orEmpty(), c.getString(iBody).orEmpty(), c.getLong(iDate))
                if (batch.size == batchSize) { onBatch(batch.toList()); batch.clear() }
            }
            if (batch.isNotEmpty()) onBatch(batch.toList())
        }
    }
}

/** Turning SMS into the pipeline's input, and deciding which senders are worth reading at all. */
object SmsMessages {
    /**
     * Banks, card issuers and payment apps send from registered business headers ("AX-HDFCBK-S", "VM-ICICIT"), not
     * phone numbers. Messages from people (numbers) are skipped, so personal SMS are never processed or stored.
     */
    fun isBusinessSender(address: String): Boolean {
        val a = address.trim()
        if (a.isEmpty() || a.any { it == '@' }) return false
        val letters = a.count(Char::isLetter)
        return letters >= 3 && a.length <= 20
    }

    fun toRaw(address: String, body: String, date: Long, id: Long? = null) = RawNotification(
        packageName = SourceRegistry.SMS_PACKAGE,
        title = address,
        text = body,
        postedAt = date,
        key = id?.let { "sms|$it" },
    )
}
