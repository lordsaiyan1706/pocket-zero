package com.pocketzero.data.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.pocketzero.domain.models.CategoryType
import com.pocketzero.domain.models.DuplicateReason
import com.pocketzero.domain.models.DuplicateResolution
import com.pocketzero.domain.models.PaymentMethod
import com.pocketzero.domain.models.ProcessingStatus
import com.pocketzero.domain.models.ReviewStatus
import com.pocketzero.domain.models.SourceType
import com.pocketzero.domain.models.TimeSource
import com.pocketzero.domain.models.TransactionType

@Entity(
    tableName = "transactions",
    indices = [
        Index("transactionTime"),
        Index(value = ["amountMinor", "currency", "transactionTime"]),
        Index("transactionReference"),
        Index("merchantKey"),
        Index("categoryId"),
        Index("reviewStatus"),
        Index("linkedTransactionId"),
        Index("accountId"),
    ],
)
data class TransactionEntity(
    @PrimaryKey val id: String,
    /** Amount in minor units (paise/cents). */
    val amountMinor: Long,
    val currency: String,
    val merchant: String?,
    val merchantKey: String?,
    val categoryId: String,
    val transactionType: TransactionType,
    val paymentMethod: PaymentMethod,
    /** Instant of the transaction, epoch millis. Date and time of day are derived from it. */
    val transactionTime: Long,
    /** Whether the time of day is known or only the date. */
    val timeSource: TimeSource,
    val transactionReference: String?,
    val accountHint: String?,
    val sourcePackage: String?,
    val sourceSender: String?,
    val sourceType: SourceType,
    /** Raw notification text; cleared after the retention period or never stored if the user opts out. */
    val originalNotificationText: String?,
    val confidenceScore: Double,
    val isManuallyAdded: Boolean,
    val isVerified: Boolean,
    val reviewStatus: ReviewStatus,
    val isRecurring: Boolean,
    val linkedTransactionId: String?,
    val notes: String?,
    val createdAt: Long,
    val updatedAt: Long,
    /** Package of the app the user paid with, when that app reported the payment. */
    val paymentApp: String? = null,
    /** The other side's UPI ID, lower case. */
    val counterpartyVpa: String? = null,
    /** The user changed this entry's category, type, amount or merchant: automatic updates leave it alone. */
    @ColumnInfo(defaultValue = "0") val userEdited: Boolean = false,
    /** How the category was decided (a DecisionMethod name) and what matched, for "Why this category?". */
    val decisionMethod: String? = null,
    val decisionDetail: String? = null,
    /** The user's account (accounts.id) and the other account involved, when known. */
    val accountId: String? = null,
    val counterAccountId: String? = null,
    /** DEBIT or CREDIT for [accountId]. */
    val direction: com.pocketzero.domain.models.Direction? = null,
)

/** Accounts discovered from messages, with the latest balance a message reported. */
@Entity(tableName = "accounts", indices = [Index("suffix")])
data class AccountEntity(
    @PrimaryKey val id: String,
    val kind: String,
    val institution: String?,
    val suffix: String?,
    val name: String?,
    val currency: String,
    val reportedBalanceMinor: Long?,
    val reportedBalanceKind: String?,
    val balanceReportedAt: Long?,
    @ColumnInfo(defaultValue = "0") val hidden: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long,
)

/** Every change made to a ledger entry after it was recorded, by the user or by the app. */
@Entity(
    tableName = "transaction_history",
    foreignKeys = [ForeignKey(entity = TransactionEntity::class, parentColumns = ["id"], childColumns = ["transactionId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("transactionId")],
)
data class TransactionHistoryEntity(
    @PrimaryKey val id: String,
    val transactionId: String,
    /** category, type, amount, merchant, date, status, link, notes. */
    val field: String,
    val oldValue: String?,
    val newValue: String?,
    /** USER or APP. */
    val actor: String,
    val changedAt: Long,
)

@Entity(
    tableName = "notification_events",
    indices = [Index("notificationFingerprint"), Index("notificationKey"), Index("receivedAt"), Index("linkedTransactionId")],
)
data class NotificationEventEntity(
    @PrimaryKey val id: String,
    /** SHA-256 of package + text. The text itself is not stored here. */
    val notificationFingerprint: String,
    val notificationKey: String?,
    val sourcePackage: String,
    val postedAt: Long,
    val receivedAt: Long,
    val linkedTransactionId: String?,
    val processingStatus: ProcessingStatus,
)

@Entity(tableName = "categories")
data class CategoryEntity(
    @PrimaryKey val id: String,
    val name: String,
    val icon: String,
    val categoryType: CategoryType,
    val isDefault: Boolean,
    val sortOrder: Int,
)

@Entity(tableName = "merchant_rules", indices = [Index(value = ["merchantPattern"], unique = true)])
data class MerchantRuleEntity(
    @PrimaryKey val id: String,
    val merchantPattern: String,
    val categoryId: String,
    val userDefined: Boolean,
    val updatedAt: Long,
    val displayName: String? = null,
)

@Entity(
    tableName = "duplicate_events",
    indices = [Index("existingTransactionId"), Index("incomingTransactionId"), Index("detectedAt"), Index("resolutionStatus")],
)
data class DuplicateEventEntity(
    @PrimaryKey val id: String,
    val existingTransactionId: String,
    /** Set when the incoming item was kept as its own (held) transaction. Null when it was merged away. */
    val incomingTransactionId: String?,
    val incomingFingerprint: String,
    @ColumnInfo(defaultValue = "NULL") val incomingSource: String?,
    val matchReason: DuplicateReason,
    val confidenceScore: Double,
    val detectedAt: Long,
    val resolutionStatus: DuplicateResolution,
)

/**
 * Payments a message reported as pending or scheduled, held aside until confirmed or cancelled. Holds the fields
 * read from the message, never its text. Enums are stored by name.
 */
@Entity(tableName = "pending_payments", indices = [Index("state"), Index("transactionId")])
data class PendingPaymentEntity(
    @PrimaryKey val id: String,
    val amountMinor: Long,
    val currency: String,
    val direction: String,
    val type: String,
    val merchant: String?,
    val merchantKey: String?,
    val reference: String?,
    val accountHint: String?,
    val paymentMethod: String,
    val counterpartyVpa: String?,
    val sourcePackage: String?,
    val sourceSender: String?,
    val sourceType: String,
    val observedAt: Long,
    val scheduledFor: Long?,
    val state: String,
    val transactionId: String?,
    val resolvedAt: Long?,
)
