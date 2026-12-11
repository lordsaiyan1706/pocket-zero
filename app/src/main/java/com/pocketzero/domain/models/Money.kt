package com.pocketzero.domain.models

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Amounts are stored as Long minor units (paise / cents) to avoid floating point errors.
 */
object Money {
    fun toMinor(value: BigDecimal): Long = value.setScale(2, RoundingMode.HALF_UP).movePointRight(2).longValueExact()

    fun toMinor(text: String): Long? {
        val cleaned = text.replace(",", "").replace(" ", "").trim()
        if (cleaned.isEmpty()) return null
        return runCatching { toMinor(BigDecimal(cleaned)) }.getOrNull()
    }

    fun toDecimal(minor: Long): BigDecimal = BigDecimal.valueOf(minor, 2)
}
