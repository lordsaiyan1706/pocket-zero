package com.pocketzero.domain.models

/** What a transaction means for the user's ledger. */
enum class TransactionType {
    EXPENSE,
    INCOME,
    REFUND,
    TRANSFER,
    CASH_WITHDRAWAL,
    CREDIT_CARD_PAYMENT,
    REVERSAL,
    /** Money put into an investment (SIP, mutual fund, stocks). Spending only if the user counts investments. */
    INVESTMENT,
    /** Proceeds of selling or redeeming an investment: money in, but not income. */
    INVESTMENT_RETURN,
    /** A loan paid out to the user: money in, but a liability, not income. */
    LOAN_DISBURSEMENT,
    /** A credit taken back (e.g. a salary credited by mistake and reversed): reduces income. */
    INCOME_REVERSAL,
    UNKNOWN;

    /** Money left the user's pocket in a way that counts as spending (before refunds). */
    val isOutflowSpend: Boolean get() = this == EXPENSE

    /** Money coming back that offsets spending. */
    val offsetsSpend: Boolean get() = this == REFUND || this == REVERSAL
}

/** Raw money direction as stated by the notification, independent of meaning. */
enum class Direction { DEBIT, CREDIT, NONE }

enum class PaymentMethod {
    UPI,
    DEBIT_CARD,
    CREDIT_CARD,
    CARD,
    NET_BANKING,
    BANK_TRANSFER,
    WALLET,
    ATM,
    CASH,
    OTHER,
    UNKNOWN;

    val label: String
        get() = when (this) {
            UPI -> "UPI"
            DEBIT_CARD -> "Debit card"
            CREDIT_CARD -> "Credit card"
            CARD -> "Card"
            NET_BANKING -> "Net banking"
            BANK_TRANSFER -> "Bank transfer"
            WALLET -> "Wallet"
            ATM -> "ATM"
            CASH -> "Cash"
            OTHER -> "Other"
            UNKNOWN -> "Unknown"
        }
}

/** Kind of app that produced a transaction. */
enum class SourceType {
    UPI_APP,
    BANK_APP,
    CARD_APP,
    WALLET_APP,
    ECOMMERCE_APP,
    SMS_NOTIFICATION,
    MANUAL,
    SIMULATOR,
    /** Your share of a group expense someone else paid (no personal transaction exists). */
    SHARED,
    /** Imported from a bank statement file. */
    STATEMENT,
    UNKNOWN;

    val label: String
        get() = when (this) {
            UPI_APP -> "UPI app"
            BANK_APP -> "Bank app"
            CARD_APP -> "Card app"
            WALLET_APP -> "Wallet"
            ECOMMERCE_APP -> "Shopping app"
            SMS_NOTIFICATION -> "Bank SMS"
            MANUAL -> "Manual"
            SIMULATOR -> "Simulator"
            SHARED -> "Shared"
            STATEMENT -> "Bank statement"
            UNKNOWN -> "Unknown app"
        }
}

/**
 * Review lifecycle of a ledger entry.
 * - CONFIRMED: counted in all totals.
 * - NEEDS_REVIEW: counted in totals but flagged (medium confidence).
 * - SUGGESTED: NOT counted until the user accepts it (low confidence or probable duplicate).
 */
enum class ReviewStatus {
    CONFIRMED,
    NEEDS_REVIEW,
    SUGGESTED;

    val countsInTotals: Boolean get() = this != SUGGESTED
}

enum class ConfidenceLevel { HIGH, MEDIUM, LOW }

/** How the transaction time was obtained. We never invent a time. */
enum class TimeSource { PARSED_DATE_TIME, PARSED_DATE_ONLY, NOTIFICATION_TIME, MANUAL }

/** How aggressively low/medium confidence captures are auto-approved. */
enum class ApprovalMode {
    /** Only high confidence is confirmed; medium becomes a suggestion. */
    STRICT,
    /** High confirmed, medium counted but flagged, low suggested. */
    BALANCED,
    /** High and medium confirmed, low suggested. Low is never auto-confirmed. */
    RELAXED,
}

enum class ProcessingStatus {
    RECORDED,
    MERGED_DUPLICATE,
    HELD_PROBABLE_DUPLICATE,
    SUGGESTED_LOW_CONFIDENCE,
    IGNORED_NOT_TRANSACTION,
    IGNORED_FAILED,
    IGNORED_PENDING,
    IGNORED_REQUEST,
    IGNORED_REPOST,
    IGNORED_SOURCE_DISABLED,
    IGNORED_UNPARSEABLE,
}

enum class DuplicateReason {
    SAME_NOTIFICATION,
    SAME_REFERENCE,
    CROSS_SOURCE_MATCH,
    PROBABLE_MATCH,
    SELF_TRANSFER_SUSPECTED,
    /** Confirms a pending payment the user had already added. */
    CONFIRMS_PENDING,
}

enum class DuplicateResolution { AUTO_MERGED, PENDING, CONFIRMED_DUPLICATE, KEPT_SEPARATE }

enum class CategoryType { EXPENSE, INCOME, NEUTRAL }
