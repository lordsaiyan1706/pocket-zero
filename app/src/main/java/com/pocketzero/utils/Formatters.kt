package com.pocketzero.utils

import com.pocketzero.domain.models.Money
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Currency
import java.util.Locale

object Formatters {
    val supportedCurrencies = listOf("INR", "USD", "EUR", "GBP", "AED", "SGD")

    /** Currencies offered for shared expenses (trips abroad). Codes are ISO 4217. */
    val travelCurrencies = listOf(
        "INR", "USD", "EUR", "GBP", "AED", "SGD", "THB", "JPY", "AUD", "CAD", "CHF", "MYR",
        "IDR", "LKR", "NPR", "HKD", "VND", "KRW", "NZD", "QAR", "SAR", "MVR", "BTN", "CNY",
    )

    /** Currencies that have no minor unit in everyday use; amounts are shown and split in whole units. */
    private val zeroDecimal = setOf("JPY", "KRW", "VND", "IDR", "CLP", "ISK", "HUF")

    fun hasDecimals(currency: String) = currency !in zeroDecimal

    /** Smallest amount to split by, in minor units (whole units for zero-decimal currencies). */
    fun splitUnit(currency: String): Long = if (hasDecimals(currency)) 1L else 100L

    fun currencyName(code: String): String = runCatching { Currency.getInstance(code).getDisplayName(Locale.ENGLISH) }.getOrDefault(code)

    fun symbol(currency: String): String = when (currency) {
        "INR" -> "₹"
        "USD" -> "$"
        "EUR" -> "€"
        "GBP" -> "£"
        "JPY", "CNY" -> "¥"
        else -> runCatching { Currency.getInstance(currency).getSymbol(Locale.ENGLISH) }.getOrDefault(currency) + " "
    }

    /** Indian digit grouping for INR (1,20,000.00); international grouping otherwise. */
    fun number(minor: Long, currency: String, decimalsWanted: Boolean = true): String {
        val decimals = decimalsWanted && hasDecimals(currency)
        val value = Money.toDecimal(minor)
        val symbols = DecimalFormatSymbols(Locale.US)
        val pattern = if (currency == "INR") "##,##,##0" else "#,##0"
        val fmt = DecimalFormat(if (decimals) "$pattern.00" else pattern, symbols)
        if (currency == "INR") return indian(value, decimals)
        return fmt.format(if (decimals) value else value.setScale(0, RoundingMode.HALF_UP))
    }

    private fun indian(value: BigDecimal, decimals: Boolean): String {
        val negative = value.signum() < 0
        val v = value.abs().setScale(if (decimals) 2 else 0, RoundingMode.HALF_UP)
        val plain = v.toPlainString()
        val intPart = plain.substringBefore('.')
        val frac = if (decimals) "." + plain.substringAfter('.', "00") else ""
        val grouped = if (intPart.length <= 3) intPart else {
            val last3 = intPart.takeLast(3)
            val rest = intPart.dropLast(3).reversed().chunked(2).joinToString(",").reversed()
            "$rest,$last3"
        }
        return (if (negative) "-" else "") + grouped + frac
    }

    fun money(minor: Long, currency: String, decimals: Boolean = true): String = symbol(currency) + number(minor, currency, decimals)

    fun signedMoney(minor: Long, currency: String, positive: Boolean): String = (if (positive) "+" else "−") + money(minor, currency)

    /** Short form for charts: ₹1.2K, ₹3.4L, ₹1.1Cr (INR) or K/M elsewhere. */
    fun compact(minor: Long, currency: String): String {
        val v = minor / 100.0
        val s = symbol(currency)
        return if (currency == "INR") when {
            v >= 1_00_00_000 -> s + trim(v / 1_00_00_000) + "Cr"
            v >= 1_00_000 -> s + trim(v / 1_00_000) + "L"
            v >= 1_000 -> s + trim(v / 1_000) + "K"
            else -> s + v.toLong()
        } else when {
            v >= 1_000_000 -> s + trim(v / 1_000_000) + "M"
            v >= 1_000 -> s + trim(v / 1_000) + "K"
            else -> s + v.toLong()
        }
    }

    private fun trim(v: Double): String = if (v >= 10) v.toLong().toString() else String.format(Locale.US, "%.1f", v).removeSuffix(".0")

    private val timeFmt = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)
    private val dayFmt = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
    private val fullFmt = DateTimeFormatter.ofPattern("EEE, d MMM yyyy", Locale.ENGLISH)
    private val monthFmt = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)
    private val shortMonthFmt = DateTimeFormatter.ofPattern("MMM", Locale.ENGLISH)

    fun time(epoch: Long, zone: ZoneId = ZoneId.systemDefault()): String = timeFmt.format(Instant.ofEpochMilli(epoch).atZone(zone))
    fun day(epoch: Long, zone: ZoneId = ZoneId.systemDefault()): String = dayFmt.format(Instant.ofEpochMilli(epoch).atZone(zone))
    fun fullDate(epoch: Long, zone: ZoneId = ZoneId.systemDefault()): String = fullFmt.format(Instant.ofEpochMilli(epoch).atZone(zone))
    fun fullDate(date: LocalDate): String = fullFmt.format(date)
    fun monthTitle(date: LocalDate): String = monthFmt.format(date).uppercase(Locale.ENGLISH)

    private val cycleDayFmt = java.time.format.DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

    /** "DECEMBER 2026" for a calendar month, "28 NOV – 27 DEC" for a custom cycle. */
    fun cycleTitle(start: LocalDate, endInclusive: LocalDate): String =
        if (start.dayOfMonth == 1 && endInclusive == java.time.YearMonth.from(start).atEndOfMonth()) monthTitle(start)
        else "${cycleDayFmt.format(start)} – ${cycleDayFmt.format(endInclusive)}".uppercase(Locale.ENGLISH)
    fun shortMonth(date: LocalDate): String = shortMonthFmt.format(date).uppercase(Locale.ENGLISH)

    fun relativeDay(epoch: Long, zone: ZoneId = ZoneId.systemDefault(), today: LocalDate = LocalDate.now(zone)): String {
        val d = Instant.ofEpochMilli(epoch).atZone(zone).toLocalDate()
        return when (d) {
            today -> "Today"
            today.minusDays(1) -> "Yesterday"
            else -> if (d.year == today.year) dayFmt.format(d) else DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH).format(d)
        }
    }

    fun ago(epoch: Long, now: Long = System.currentTimeMillis()): String {
        val mins = (now - epoch) / 60_000
        return when {
            mins < 1 -> "just now"
            mins < 60 -> "${mins}m ago"
            mins < 24 * 60 -> "${mins / 60}h ago"
            else -> "${mins / (24 * 60)}d ago"
        }
    }

    /** Parses user input like "1,250.50" into minor units. */
    fun parseAmount(text: String): Long? = Money.toMinor(text)?.takeIf { it > 0 }
}
