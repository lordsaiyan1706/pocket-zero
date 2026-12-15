package com.pocketzero.domain.engine

import java.security.MessageDigest

/** One-way fingerprint of a notification. Stored instead of the notification text for de-duplication. */
object Fingerprint {
    fun of(packageName: String, text: String): String {
        val normalized = text.lowercase().replace(Regex("\\s+"), " ").trim()
        val digest = MessageDigest.getInstance("SHA-256").digest("$packageName|$normalized".toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    /** SMS fingerprint: the message body only, whichever way it reached the app. */
    fun ofSms(body: String): String = of("sms", body)
}
