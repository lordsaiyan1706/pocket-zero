package com.pocketzero.domain.splits

/**
 * Turns a total and the user's inputs into exact per-person amounts in minor units (paise).
 *
 * Rounding uses the largest-remainder method: everyone gets the floor of their exact share, and the leftover paise
 * go one each to the people with the largest fractional remainders (ties broken by the order given). The result
 * always sums to the total exactly.
 */
object SplitCalculator {

    sealed class SplitError(val message: String) {
        data object NoParticipants : SplitError("Choose at least one person")
        data object NonPositiveTotal : SplitError("Enter an amount above zero")
        data class Negative(val personId: String) : SplitError("Amounts can't be negative")
        data class ExactMismatch(val differenceMinor: Long) : SplitError(
            if (differenceMinor > 0) "Amounts are short of the total" else "Amounts add up to more than the total",
        )
        data class PercentMismatch(val basisPoints: Long) : SplitError("Percentages must add up to 100%")
        data object NoShares : SplitError("Give at least one person a share")
    }

    data class Result(val allocations: List<Allocation>?, val error: SplitError?) {
        val isValid get() = allocations != null
    }

    private fun ok(list: List<Allocation>) = Result(list, null)
    private fun fail(e: SplitError) = Result(null, e)

    /**
     * @param inputs per person: ignored for EQUAL; paise for EXACT; basis points (1% = 100) for PERCENT; integer
     *   weights for SHARES. People missing from [inputs] count as 0.
     */
    /**
     * @param unit allocate in multiples of this many minor units (100 for currencies without decimals, e.g. JPY),
     *   so nobody's share is a fraction of the smallest coin. [totalMinor] must be a multiple of it.
     */
    fun split(totalMinor: Long, participants: List<String>, method: SplitMethod, inputs: Map<String, Long> = emptyMap(), unit: Long = 1L): Result {
        if (unit > 1L && totalMinor % unit == 0L && method != SplitMethod.EXACT) {
            return split(totalMinor / unit, participants, method, inputs).let { r ->
                r.allocations?.let { list -> ok(list.map { it.copy(amountMinor = it.amountMinor * unit) }) } ?: r
            }
        }
        return splitInMinor(totalMinor, participants, method, inputs)
    }

    private fun splitInMinor(totalMinor: Long, participants: List<String>, method: SplitMethod, inputs: Map<String, Long>): Result {
        if (totalMinor <= 0) return fail(SplitError.NonPositiveTotal)
        val people = participants.distinct()
        if (people.isEmpty()) return fail(SplitError.NoParticipants)
        people.firstOrNull { (inputs[it] ?: 0) < 0 }?.let { return fail(SplitError.Negative(it)) }

        return when (method) {
            SplitMethod.EQUAL -> ok(byWeights(totalMinor, people.associateWith { 1L }))
            SplitMethod.EXACT -> {
                val sum = people.sumOf { inputs[it] ?: 0 }
                if (sum != totalMinor) fail(SplitError.ExactMismatch(totalMinor - sum))
                else ok(people.map { Allocation(it, inputs[it] ?: 0, inputs[it] ?: 0) })
            }
            SplitMethod.PERCENT -> {
                val bp = people.sumOf { inputs[it] ?: 0 }
                if (bp != 10_000L) fail(SplitError.PercentMismatch(bp))
                else ok(byWeights(totalMinor, people.associateWith { inputs[it] ?: 0 }))
            }
            SplitMethod.SHARES -> {
                val weights = people.associateWith { inputs[it] ?: 0 }
                if (weights.values.sum() <= 0) fail(SplitError.NoShares)
                else ok(byWeights(totalMinor, weights))
            }
        }
    }

    /** Largest-remainder apportionment of [total] by integer [weights]; preserves the map's order for ties. */
    fun byWeights(total: Long, weights: Map<String, Long>): List<Allocation> {
        val sumW = weights.values.sum()
        require(sumW > 0) { "weights must sum to a positive number" }
        val entries = weights.entries.toList()
        val floors = LongArray(entries.size)
        val remainders = LongArray(entries.size)
        entries.forEachIndexed { i, (_, w) ->
            // total * w can exceed Long only for absurd amounts (> 9e13 rupees); use Math.multiplyExact to be safe.
            val product = Math.multiplyExact(total, w)
            floors[i] = product / sumW
            remainders[i] = product % sumW
        }
        var leftover = total - floors.sum()
        val order = entries.indices.sortedWith(compareByDescending<Int> { remainders[it] }.thenBy { it })
        for (i in order) {
            if (leftover <= 0) break
            if (entries[i].value > 0) { floors[i]++; leftover-- }
        }
        return entries.mapIndexed { i, (id, w) -> Allocation(id, floors[i], w) }
    }

    /** Convenience for the UI: what an equal split would give each person. */
    fun equalPreview(totalMinor: Long, count: Int): Long = if (count <= 0) 0 else totalMinor / count
}
