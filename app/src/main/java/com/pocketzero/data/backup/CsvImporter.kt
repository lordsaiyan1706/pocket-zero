package com.pocketzero.data.backup

import com.pocketzero.data.entities.CategoryEntity
import com.pocketzero.data.entities.TransactionEntity
import com.pocketzero.domain.categorization.CategoryIds
import com.pocketzero.domain.categorization.MerchantNormalizer
import com.pocketzero.domain.models.Money
import com.pocketzero.domain.models.PaymentMethod
import com.pocketzero.domain.models.ReviewStatus
import com.pocketzero.domain.models.SourceType
import com.pocketzero.domain.models.TimeSource
import com.pocketzero.domain.models.TransactionType
import com.pocketzero.domain.parsers.SourceRegistry
import java.security.MessageDigest
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Reads the CSV that [BackupManager.exportCsv] writes (and tolerates light spreadsheet editing).
 * Pure parsing: no database access, so it is easy to test.
 */
object CsvImporter {
    const val HEADER = "date,type,amount,currency,merchant,category,payment_method,source,reference,notes"

    data class Parsed(val rows: List<TransactionEntity>, val invalidRows: Int)

    fun looksLikeCsv(text: String): Boolean = text.trimStart('﻿').lineSequence().firstOrNull()?.trim()?.lowercase()?.startsWith("date,type,amount") == true

    private val dateTimeFormats = listOf("yyyy-MM-dd HH:mm", "yyyy-MM-dd HH:mm:ss", "dd/MM/yyyy HH:mm", "dd-MM-yyyy HH:mm", "yyyy/MM/dd HH:mm").map { DateTimeFormatter.ofPattern(it) }
    private val dateFormats = listOf("yyyy-MM-dd", "dd/MM/yyyy", "dd-MM-yyyy", "yyyy/MM/dd").map { DateTimeFormatter.ofPattern(it) }

    fun parse(text: String, categories: List<CategoryEntity>, zone: ZoneId, now: Long): Parsed {
        val records = records(text.trimStart('﻿'))
        if (records.isEmpty()) return Parsed(emptyList(), 0)
        val header = records.first().map { it.trim().lowercase() }
        fun col(name: String) = header.indexOf(name)
        val iDate = col("date"); val iType = col("type"); val iAmount = col("amount"); val iCurrency = col("currency")
        val iMerchant = col("merchant"); val iCategory = col("category"); val iMethod = col("payment_method")
        val iSource = col("source"); val iRef = col("reference"); val iNotes = col("notes")
        require(iDate >= 0 && iType >= 0 && iAmount >= 0) { "This CSV doesn't have Pocket Zero's columns (date, type, amount)." }

        val catById = categories.associateBy { it.id }
        val catByName = categories.associateBy { it.name.lowercase() }
        val seen = HashMap<String, Int>()
        var invalid = 0
        val out = mutableListOf<TransactionEntity>()

        for (r in records.drop(1)) {
            if (r.all { it.isBlank() }) continue
            fun get(i: Int) = if (i in r.indices) unneutralise(r[i].trim()) else ""
            val at = parseTime(get(iDate), zone)
            val type = TransactionType.entries.firstOrNull { it.name.equals(get(iType), ignoreCase = true) }
            val amount = Money.toMinor(get(iAmount).replace("₹", "").replace(",", ""))?.let { kotlin.math.abs(it) }
            if (at == null || type == null || amount == null || amount == 0L) { invalid++; continue }

            val merchant = get(iMerchant).ifEmpty { null }
            val rawCat = get(iCategory)
            val category = catById[rawCat]?.id ?: catByName[rawCat.lowercase()]?.id ?: defaultCategory(type)
            val source = get(iSource)
            val manual = source.isEmpty() || source.equals("manual", ignoreCase = true)
            val currency = get(iCurrency).uppercase().ifEmpty { "INR" }

            // Stable id: the same row imported twice replaces itself; genuinely repeated rows stay separate.
            val key = listOf(at, type.name, amount, currency, merchant.orEmpty(), source, get(iRef)).joinToString("|")
            val occurrence = seen.merge(key, 1, Int::plus)!!
            val id = "csv-" + sha(key + "#" + occurrence).take(24)

            out += TransactionEntity(
                id = id, amountMinor = amount, currency = currency, merchant = merchant, merchantKey = MerchantNormalizer.key(merchant),
                categoryId = category, transactionType = type,
                paymentMethod = PaymentMethod.entries.firstOrNull { it.name.equals(get(iMethod), ignoreCase = true) } ?: PaymentMethod.UNKNOWN,
                transactionTime = at, timeSource = TimeSource.MANUAL, transactionReference = get(iRef).ifEmpty { null }, accountHint = null,
                sourcePackage = if (manual) null else source, sourceSender = null,
                sourceType = if (manual) SourceType.MANUAL else SourceRegistry.identify(source).type,
                originalNotificationText = null, confidenceScore = 1.0, isManuallyAdded = manual, isVerified = true,
                reviewStatus = ReviewStatus.CONFIRMED, isRecurring = false, linkedTransactionId = null,
                notes = get(iNotes).ifEmpty { null }, createdAt = now, updatedAt = now,
            )
        }
        return Parsed(out, invalid)
    }

    private fun defaultCategory(type: TransactionType) = when (type) {
        TransactionType.INCOME -> CategoryIds.INCOME
        TransactionType.TRANSFER, TransactionType.CREDIT_CARD_PAYMENT -> CategoryIds.TRANSFERS
        TransactionType.CASH_WITHDRAWAL -> CategoryIds.CASH
        else -> CategoryIds.OTHERS
    }

    private fun parseTime(s: String, zone: ZoneId): Long? {
        for (f in dateTimeFormats) runCatching { return LocalDateTime.parse(s, f).atZone(zone).toInstant().toEpochMilli() }
        for (f in dateFormats) runCatching { return LocalDate.parse(s, f).atTime(12, 0).atZone(zone).toInstant().toEpochMilli() }
        return null
    }

    /** The export prefixes values starting with = + - @ with an apostrophe so spreadsheets don't run them. */
    private fun unneutralise(v: String) = if (v.length > 1 && v[0] == '\'' && v[1] in "=+-@") v.substring(1) else v

    /** RFC 4180 records: quoted fields may contain commas, doubled quotes and newlines. */
    internal fun records(text: String): List<List<String>> {
        val out = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val field = StringBuilder()
        var quoted = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') { field.append('"'); i++ } else quoted = false
                } else field.append(c)
            } else when (c) {
                '"' -> quoted = true
                ',' -> { row.add(field.toString()); field.clear() }
                '\r' -> Unit
                '\n' -> { row.add(field.toString()); field.clear(); out.add(row); row = mutableListOf() }
                else -> field.append(c)
            }
            i++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) { row.add(field.toString()); out.add(row) }
        return out
    }

    private fun sha(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}
