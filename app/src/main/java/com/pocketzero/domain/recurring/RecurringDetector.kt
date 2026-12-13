package com.pocketzero.domain.recurring

import com.pocketzero.domain.models.Transaction
import com.pocketzero.domain.models.TransactionType
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs

enum class Cadence(val label: String, val minDays: Int, val maxDays: Int, val nominalDays: Int) {
    WEEKLY("Weekly", 6, 8, 7),
    MONTHLY("Monthly", 27, 33, 30),
    QUARTERLY("Quarterly", 85, 97, 91),
    YEARLY("Yearly", 355, 375, 365),
}

data class RecurringPattern(
    val merchantKey: String,
    val merchant: String,
    val categoryId: String,
    val cadence: Cadence?,
    val typicalAmountMinor: Long,
    val currency: String,
    val occurrences: Int,
    val lastChargedAt: Long,
    val nextExpectedAt: Long?,
    val manuallyMarked: Boolean,
    val transactionIds: List<String>,
)

/**
 * Finds repeating payments from history. A pattern requires at least [MIN_OCCURRENCES] charges with regular
 * intervals and similar amounts; a single payment is never called recurring. Monthly patterns with an identical
 * amount are accepted from two charges, because that is how subscriptions look in their second month.
 */
class RecurringDetector(private val zone: ZoneId = ZoneId.systemDefault()) {

    fun detect(transactions: List<Transaction>): List<RecurringPattern> {
        val expenses = transactions.filter {
            (it.type == TransactionType.EXPENSE) && it.reviewStatus.countsInTotals && it.merchantKey != null
        }
        val patterns = mutableListOf<RecurringPattern>()
        expenses.groupBy { it.merchantKey!! to it.currency }.forEach { (key, group) ->
            val sorted = group.sortedBy { it.occurredAt }
            val manual = sorted.any { it.isRecurring }
            val detected = analyse(sorted)
            if (detected != null || manual) {
                val last = sorted.last()
                val amounts = sorted.map { it.amountMinor }.sorted()
                val median = amounts[amounts.size / 2]
                patterns += RecurringPattern(
                    merchantKey = key.first,
                    merchant = last.merchant ?: key.first,
                    categoryId = last.categoryId,
                    cadence = detected,
                    typicalAmountMinor = median,
                    currency = key.second,
                    occurrences = sorted.size,
                    lastChargedAt = last.occurredAt,
                    nextExpectedAt = detected?.let { last.occurredAt + it.nominalDays * DAY_MS },
                    manuallyMarked = manual,
                    transactionIds = sorted.map { it.id },
                )
            }
        }
        return patterns.sortedByDescending { it.lastChargedAt }
    }

    internal fun analyse(sorted: List<Transaction>): Cadence? {
        // Collapse multiple charges on the same day (e.g. split payments) into one occurrence.
        val perDay = sorted.distinctBy { Instant.ofEpochMilli(it.occurredAt).atZone(zone).toLocalDate() }
        if (perDay.size < 2) return null
        val intervals = perDay.zipWithNext { a, b ->
            ChronoUnit.DAYS.between(Instant.ofEpochMilli(a.occurredAt).atZone(zone).toLocalDate(), Instant.ofEpochMilli(b.occurredAt).atZone(zone).toLocalDate()).toInt()
        }
        val medianInterval = intervals.sorted()[intervals.size / 2]
        val cadence = Cadence.entries.firstOrNull { medianInterval in it.minDays..it.maxDays } ?: return null
        val regular = intervals.count { it in cadence.minDays..cadence.maxDays }
        if (regular < (intervals.size * 0.75).toInt().coerceAtLeast(1)) return null

        val amounts = perDay.map { it.amountMinor }
        val medianAmount = amounts.sorted()[amounts.size / 2].toDouble()
        val similar = amounts.all { abs(it - medianAmount) <= medianAmount * AMOUNT_TOLERANCE } || priceStep(amounts)
        if (!similar) return null

        if (perDay.size >= MIN_OCCURRENCES) return cadence
        val identicalAmounts = amounts.distinct().size == 1
        return if (perDay.size == 2 && identicalAmounts && cadence != Cadence.WEEKLY) cadence else null
    }

    /**
     * A subscription whose price changed once: at least two charges at the old price, then a steady new price
     * (between two thirds and one and a half times the old one). Each run stays within 5%.
     */
    internal fun priceStep(amounts: List<Long>): Boolean {
        val changes = (1 until amounts.size).filter { abs(amounts[it] - amounts[it - 1]) > amounts[it - 1] * 0.05 }
        if (changes.size != 1) return false
        val i = changes.single()
        if (i < 2) return false
        val ratio = amounts[i].toDouble() / amounts[i - 1]
        return ratio in 0.66..1.5
    }

    companion object {
        const val MIN_OCCURRENCES = 3
        const val AMOUNT_TOLERANCE = 0.15
        private const val DAY_MS = 24 * 60 * 60 * 1000L
    }
}
