package com.pocketzero.domain.insights

import com.pocketzero.domain.categorization.CategoryIds
import com.pocketzero.domain.models.Transaction
import com.pocketzero.domain.recurring.RecurringPattern
import java.security.MessageDigest
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * A month in a few sentences. Every sentence is built from a figure computed elsewhere in Insights: nothing is
 * inferred beyond the data. [observations] are facts; [suggestion] is the only recommendation and is null when the
 * data doesn't support one.
 */
data class Recap(
    val cycle: Cycle,
    /** The month is still in progress. */
    val partial: Boolean,
    val headline: String,
    val observations: List<String>,
    val suggestion: String?,
    /** Spending transactions the recap is based on. */
    val transactionCount: Int,
    /** Changes whenever anything the recap depends on changes. */
    val fingerprint: String,
)

/** Inputs, all already calculated by [InsightsCalculator], [SpendingAnalytics] and [Intelligence]. */
data class RecapInputs(
    val cycle: Cycle,
    val today: LocalDate,
    val currency: String,
    val summary: PeriodSummary,
    /** Previous month to the same day (current month) or the whole previous month (past months). */
    val previous: PeriodSummary?,
    /** True when the previous month is fully recorded, so comparing with it is fair. */
    val previousCovered: Boolean,
    val categoryChanges: List<CategoryChange>,
    val anomalies: List<Anomaly>,
    val merchants: MerchantInsights?,
    val behaviour: SpendingBehaviour?,
    val recurring: RecurringInsights?,
    val categoryNames: Map<String, String>,
)

/** Formats money for sentences, e.g. "₹2,08,527". Injected so the domain layer has no UI dependency. */
fun interface MoneyText { fun format(minor: Long, currency: String): String }

class RecapGenerator(private val money: MoneyText) {
    private val cache = object : LinkedHashMap<String, Recap>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Recap>?) = size > 24
    }

    /** Returns the cached recap when nothing it depends on has changed; otherwise generates and caches a new one. */
    @Synchronized
    fun recap(i: RecapInputs): Recap {
        val key = fingerprint(i)
        return cache[key] ?: generate(i, key).also { cache[key] = it }
    }

    private fun m(minor: Long, i: RecapInputs) = money.format(minor, i.currency)

    private fun name(id: String, i: RecapInputs) = i.categoryNames[id] ?: id.replaceFirstChar { it.uppercase() }

    private fun monthName(m: YearMonth) = m.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)

    private val dayMonth = java.time.format.DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

    /** "November" for calendar months; "28 Oct – 27 Nov" for custom cycles. */
    private fun periodName(c: Cycle) = if (c.isCalendarMonth) monthName(YearMonth.from(c.start)) else "${c.start.format(dayMonth)} – ${c.endInclusive.format(dayMonth)}"

    private fun generate(i: RecapInputs, key: String): Recap {
        val c = i.cycle
        val calendar = c.isCalendarMonth
        val partial = i.today in c
        val s = i.summary
        val count = i.behaviour?.transactionCount ?: 0
        // "in November" / "this cycle"; "in October" / "in the previous cycle".
        val inThis = if (calendar) "in ${periodName(c)}" else if (partial) "this cycle" else "in ${periodName(c)}"
        val prevName = if (calendar) monthName(YearMonth.from(c.start).minusMonths(1)) else "the previous cycle"
        val unit = if (calendar) "month" else "cycle"

        // Headline: spending, compared with the previous month only when that month is fully recorded.
        val p = i.previous?.takeIf { i.previousCovered && it.spentMinor > 0 }
        val headline = when {
            s.spentMinor == 0L && s.incomeMinor == 0L -> if (partial) "No spending recorded $inThis yet." else "No spending was recorded $inThis."
            s.spentMinor == 0L -> "You received ${m(s.incomeMinor, i)} $inThis and recorded no spending."
            p == null -> if (partial) "You've spent ${m(s.spentMinor, i)} so far $inThis." else "You spent ${m(s.spentMinor, i)} $inThis."
            else -> {
                val pct = InsightsCalculator.percentChange(p.spentMinor, s.spentMinor)
                val change = when {
                    abs(pct) < 3 -> "about the same as"
                    pct > 0 -> "$pct% more than"
                    else -> "${-pct}% less than"
                }
                if (partial) "You've spent ${m(s.spentMinor, i)} so far $inThis, $change by this point in $prevName."
                else "You spent ${m(s.spentMinor, i)} $inThis, $change in $prevName."
            }
        }

        // Observations, each with a weight so the most significant ones come first.
        val found = mutableListOf<Pair<Double, String>>()
        val gross = s.byCategory.sumOf { it.amountMinor }
        // The largest category, unless it's the one already reported as above its average.
        s.byCategory.firstOrNull()?.takeIf { gross > 0 && it.categoryId != i.categoryChanges.firstOrNull()?.categoryId }?.let { top ->
            val share = (top.amountMinor * 100.0 / gross).roundToInt()
            found += 0.5 + share / 100.0 to "${name(top.categoryId, i)} was your largest category: ${m(top.amountMinor, i)}, $share% of spending."
        }
        i.categoryChanges.firstOrNull()?.let { ch ->
            found += 1.0 + ch.changePercent / 100.0 to
                "${name(ch.categoryId, i)} was ${ch.changePercent}% above your ${ch.baselineMonths}-$unit average${if (partial) " for this point of the $unit" else ""}."
        }
        i.merchants?.takeIf { it.merchantCount >= 6 && it.topFiveSharePercent >= 60 }?.let { mi ->
            found += mi.topFiveSharePercent / 100.0 to "Your five largest merchants accounted for ${mi.topFiveSharePercent}% of spending."
        }
        if (p != null && p.dailyAverageMinor > 0 && s.dailyAverageMinor > 0) {
            val pct = InsightsCalculator.percentChange(p.dailyAverageMinor, s.dailyAverageMinor)
            if (abs(pct) >= 10) {
                // Low weight: for whole months this mostly restates the headline.
                found += 0.35 to "Average daily spending ${if (pct > 0) "rose" else "fell"} from ${m(p.dailyAverageMinor, i)} to ${m(s.dailyAverageMinor, i)}."
            }
        }
        if (s.incomeMinor > 0) {
            val net = s.incomeMinor - s.spentMinor
            val rate = (net * 100.0 / s.incomeMinor).roundToInt()
            found += 0.8 to if (net >= 0) "You kept $rate% of your income (${m(net, i)})." else "You spent ${m(-net, i)} more than you received."
        }
        i.anomalies.firstOrNull()?.let { a ->
            val more = if (i.anomalies.size > 1) " and ${i.anomalies.size - 1} more" else ""
            found += 0.9 to "Unusual payment: ${m(a.transaction.amountMinor, i)} at ${a.transaction.merchant ?: "an unnamed payee"}$more."
        }
        i.behaviour?.weekendDifferencePercent?.takeIf { abs(it) >= 30 && (i.behaviour.weekendDays >= 2) }?.let { d ->
            found += 0.3 + minOf(abs(d), 150) / 300.0 to "Weekend days cost ${abs(d)}% ${if (d > 0) "more" else "less"} than weekdays."
        }
        val rises = i.recurring?.items.orEmpty().filter { it.priceChange != null && it.priceChange.toMinor > it.priceChange.fromMinor && it.priceChange.on in c }
        rises.firstOrNull()?.let { r ->
            found += 0.7 to "${r.pattern.merchant} went up from ${m(r.priceChange!!.fromMinor, i)} to ${m(r.priceChange.toMinor, i)}."
        }

        // One suggestion, only where a comparison supports it.
        val excess = i.categoryChanges.firstOrNull { it.excessMinor >= 1_000_00 }
        val small = i.behaviour?.small?.takeIf { it.sharePercent >= 20 && it.count >= 10 }
        val suggestion = when {
            excess != null -> "Consider reviewing your ${name(excess.categoryId, i).lowercase()} spending: it was ${m(excess.excessMinor, i)} above your recent average."
            rises.isNotEmpty() -> "${rises.first().pattern.merchant} now costs ${m(rises.first().priceChange!!.toMinor, i)}. Check that the plan still suits you."
            s.incomeMinor > 0 && s.spentMinor > s.incomeMinor -> "Spending was higher than income this $unit. Your categories show where it went."
            small != null -> "Small purchases of ${m(small.thresholdMinor, i)} or less added up to ${m(small.totalMinor, i)} (${small.sharePercent}% of spending)."
            else -> null
        }

        return Recap(c, partial, headline, found.sortedByDescending { it.first }.map { it.second }.take(4), suggestion, count, key)
    }

    private fun fingerprint(i: RecapInputs): String {
        val s = i.summary
        val parts = listOf(
            i.cycle, i.today.takeIf { it in i.cycle }, i.currency, s.spentMinor, s.incomeMinor, s.countedTransactions,
            s.byCategory.joinToString { "${it.categoryId}:${it.amountMinor}" }, i.previous?.spentMinor, i.previousCovered,
            i.categoryChanges.joinToString { "${it.categoryId}:${it.currentMinor}:${it.baselineMinor}" },
            i.anomalies.joinToString { it.transaction.id }, i.merchants?.topFiveSharePercent, i.behaviour?.transactionCount,
            i.behaviour?.small?.thresholdMinor, i.recurring?.items?.joinToString { "${it.pattern.merchantKey}:${it.expectedMinor}" },
        ).joinToString("|")
        return MessageDigest.getInstance("SHA-256").digest(parts.toByteArray()).take(12).joinToString("") { "%02x".format(it) }
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Spending personality (for fun)
// ---------------------------------------------------------------------------------------------------------------

enum class Personality(val title: String) {
    MINIMALIST("The Minimalist"),
    FOODIE("The Foodie"),
    WEEKEND_SPENDER("The Weekend Spender"),
    ONLINE_SHOPPER("The Online Shopper"),
    FREQUENT_TRANSACTOR("The Frequent Transactor"),
    PLANNER("The Planner"),
    BALANCED("The All-Rounder"),
}

data class PersonalityResult(val personality: Personality, val reason: String, val windowDays: Int)

/**
 * Picks one playful label from the last three months of spending (needs 30+ days and 20+ payments). Each label has a
 * threshold; the one exceeded by the widest margin wins:
 *  - Foodie: food & dining is 25%+ of spending.
 *  - Weekend Spender: weekend days cost 1.5× weekdays or more.
 *  - Online Shopper: shopping is 20%+ of spending, over 6+ payments.
 *  - Frequent Transactor: 3+ payments a day on average.
 *  - Planner: recurring payments are 50%+ of spending and monthly totals vary by under 15%.
 *  - Minimalist: under 0.7 payments a day.
 * Nothing exceeded: "All-Rounder".
 */
class PersonalityClassifier(private val zone: ZoneId = ZoneId.systemDefault()) {
    private val analytics = SpendingAnalytics(zone)
    private fun date(t: Transaction): LocalDate = Instant.ofEpochMilli(t.occurredAt).atZone(zone).toLocalDate()

    fun classify(txs: List<Transaction>, today: LocalDate, rules: SpendingRules, recurring: List<RecurringPattern>): PersonalityResult? {
        val start = maxOf(today.minusMonths(3).plusDays(1), analytics.dataStart(txs) ?: return null)
        val days = (today.toEpochDay() - start.toEpochDay() + 1).toInt()
        val spend = txs.filter { analytics.isSpending(it, rules) && date(it) in start..today }
        if (days < 30 || spend.size < 20) return null
        val total = spend.sumOf { it.amountMinor }.toDouble().coerceAtLeast(1.0)
        fun share(cat: String) = spend.filter { it.categoryId == cat }.sumOf { it.amountMinor } / total
        val perDay = spend.size.toDouble() / days

        var weekendDays = 0; var weekdayDays = 0
        generateSequence(start) { it.plusDays(1) }.takeWhile { it <= today }.forEach {
            if (it.dayOfWeek == DayOfWeek.SATURDAY || it.dayOfWeek == DayOfWeek.SUNDAY) weekendDays++ else weekdayDays++
        }
        val weekendTotal = spend.filter { date(it).dayOfWeek.value >= 6 }.sumOf { it.amountMinor }
        val weekdayPer = (total - weekendTotal) / weekdayDays.coerceAtLeast(1)
        val weekendRatio = if (weekdayPer > 0 && weekendDays > 0) (weekendTotal.toDouble() / weekendDays) / weekdayPer else 0.0

        val recurringIds = recurring.filter { it.cadence != null || it.manuallyMarked }.flatMap { it.transactionIds }.toSet()
        val fixedShare = spend.filter { it.id in recurringIds }.sumOf { it.amountMinor } / total
        val monthly = spend.groupBy { YearMonth.from(date(it)) }.filterKeys { it != YearMonth.from(today) || today.dayOfMonth == today.lengthOfMonth() }
            .values.map { l -> l.sumOf { it.amountMinor }.toDouble() }
        val variation = if (monthly.size >= 2) { val mean = monthly.average(); sqrt(monthly.sumOf { (it - mean) * (it - mean) } / monthly.size) / mean } else 1.0
        val shoppingCount = spend.count { it.categoryId == CategoryIds.SHOPPING }

        val food = share(CategoryIds.FOOD)
        val shopping = share(CategoryIds.SHOPPING)
        val candidates = listOf(
            Triple(Personality.FOODIE, food / 0.25, "${pct(food)}% of your spending went to food & dining."),
            Triple(Personality.WEEKEND_SPENDER, weekendRatio / 1.5, "Weekend days cost ${"%.1f".format(Locale.ENGLISH, weekendRatio)}× your weekdays."),
            Triple(Personality.ONLINE_SHOPPER, if (shoppingCount >= 6) shopping / 0.20 else 0.0, "Shopping made up ${pct(shopping)}% of spending across $shoppingCount payments."),
            Triple(Personality.FREQUENT_TRANSACTOR, perDay / 3.0, "You made about ${"%.1f".format(Locale.ENGLISH, perDay)} payments a day."),
            Triple(Personality.PLANNER, if (variation < 0.15) fixedShare / 0.5 else 0.0, "${pct(fixedShare)}% of spending was recurring, and monthly totals stayed steady."),
            Triple(Personality.MINIMALIST, if (perDay > 0) 0.7 / perDay else 0.0, "You made only about ${"%.1f".format(Locale.ENGLISH, perDay)} payments a day."),
        )
        val best = candidates.filter { it.second >= 1.0 }.maxByOrNull { it.second }
        return if (best != null) PersonalityResult(best.first, best.third, days)
        else PersonalityResult(Personality.BALANCED, "No single habit stands out: your spending is spread across days and categories.", days)
    }

    private fun pct(v: Double) = (v * 100).roundToInt()
}
