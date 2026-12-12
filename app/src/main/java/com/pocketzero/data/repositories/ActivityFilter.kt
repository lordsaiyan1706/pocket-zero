package com.pocketzero.data.repositories

import androidx.sqlite.db.SimpleSQLiteQuery

enum class ActivityKind(val label: String) {
    ALL("All"), EXPENSES("Expenses"), INCOME("Income"), TRANSFERS("Transfers"), REFUNDS("Refunds"),
    /** Group expenses and settlements from Splits (not personal transactions). */
    SHARED("Shared"),
    PENDING("Review");
}

data class ActivityFilter(
    val query: String = "",
    val kind: ActivityKind = ActivityKind.ALL,
    val from: Long? = null,
    val to: Long? = null,
    val categoryIds: Set<String> = emptySet(),
    val sources: Set<String> = emptySet(),
    val manualOnly: Boolean = false,
    val minAmountMinor: Long? = null,
    val maxAmountMinor: Long? = null,
) {
    val activeCount: Int
        get() = listOf(from != null || to != null, categoryIds.isNotEmpty(), sources.isNotEmpty() || manualOnly, minAmountMinor != null || maxAmountMinor != null).count { it }

    /** Builds a parameterised query; user input is never concatenated into SQL. */
    fun toQuery(): SimpleSQLiteQuery {
        val where = mutableListOf<String>()
        val args = mutableListOf<Any>()
        when (kind) {
            ActivityKind.ALL, ActivityKind.SHARED -> Unit
            ActivityKind.EXPENSES -> where += "transactionType IN ('EXPENSE','CASH_WITHDRAWAL')"
            ActivityKind.INCOME -> where += "transactionType = 'INCOME'"
            ActivityKind.TRANSFERS -> where += "transactionType IN ('TRANSFER','CREDIT_CARD_PAYMENT')"
            ActivityKind.REFUNDS -> where += "transactionType IN ('REFUND','REVERSAL')"
            ActivityKind.PENDING -> where += "reviewStatus != 'CONFIRMED'"
        }
        val q = query.trim()
        if (q.isNotEmpty()) {
            val like = "%" + q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
            where += "(merchant LIKE ? ESCAPE '\\' OR notes LIKE ? ESCAPE '\\' OR transactionReference LIKE ? ESCAPE '\\')"
            args += like; args += like; args += like
        }
        from?.let { where += "transactionTime >= ?"; args += it }
        to?.let { where += "transactionTime <= ?"; args += it }
        if (categoryIds.isNotEmpty()) {
            where += "categoryId IN (${categoryIds.joinToString(",") { "?" }})"
            args.addAll(categoryIds)
        }
        if (sources.isNotEmpty() || manualOnly) {
            val parts = mutableListOf<String>()
            if (sources.isNotEmpty()) {
                parts += "sourcePackage IN (${sources.joinToString(",") { "?" }})"
                args.addAll(sources)
            }
            if (manualOnly) parts += "isManuallyAdded = 1"
            where += "(" + parts.joinToString(" OR ") + ")"
        }
        minAmountMinor?.let { where += "amountMinor >= ?"; args += it }
        maxAmountMinor?.let { where += "amountMinor <= ?"; args += it }
        val sql = buildString {
            append("SELECT * FROM transactions")
            if (where.isNotEmpty()) append(" WHERE ").append(where.joinToString(" AND "))
            append(" ORDER BY transactionTime DESC, createdAt DESC")
        }
        return SimpleSQLiteQuery(sql, args.toTypedArray())
    }
}
