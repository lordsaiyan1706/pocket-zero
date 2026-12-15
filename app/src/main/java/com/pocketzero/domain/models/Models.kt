package com.pocketzero.domain.models

/** A notification as seen by the ingestion layer, stripped of Android types. */
data class RawNotification(
    val packageName: String,
    val title: String?,
    val text: String?,
    val bigText: String? = null,
    val subText: String? = null,
    val textLines: List<String> = emptyList(),
    val postedAt: Long,
    /** System notification key (package|id|tag|uid). Same key + new text = edited notification. */
    val key: String? = null,
) {
    /** Combined searchable text: prefer the expanded body; title kept for sender/merchant hints. */
    fun combinedText(): String {
        val body = when {
            !bigText.isNullOrBlank() -> bigText
            textLines.isNotEmpty() -> textLines.last()
            else -> text.orEmpty()
        }
        return listOfNotNull(title?.takeIf { it.isNotBlank() }, body.takeIf { it.isNotBlank() })
            .joinToString(" • ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    fun bodyText(): String = when {
        !bigText.isNullOrBlank() -> bigText
        textLines.isNotEmpty() -> textLines.last()
        else -> text.orEmpty()
    }.replace(Regex("\\s+"), " ").trim()
}

data class SourceApp(
    val packageName: String,
    val displayName: String,
    val type: SourceType,
)

/** Output of the parsers. Missing fields stay null: nothing is invented. */
data class ParsedTransaction(
    val amountMinor: Long,
    val currency: String,
    val direction: Direction,
    val merchant: String? = null,
    val counterpartyVpa: String? = null,
    val reference: String? = null,
    val accountHint: String? = null,
    val paymentMethod: PaymentMethod = PaymentMethod.UNKNOWN,
    /** Epoch millis, only when a date was actually present in the text. */
    val parsedDate: Long? = null,
    val parsedTimeOfDay: Boolean = false,
    val parserId: String,
    /** Which parser layer produced this result. */
    val layer: ParserLayer,
    /** More than one plausible amount was present (penalises confidence). */
    val ambiguousAmount: Boolean = false,
)

enum class ParserLayer { SOURCE_SPECIFIC, GENERIC, FALLBACK }

/** A fully processed candidate ready for de-duplication and storage. */
data class TransactionCandidate(
    val amountMinor: Long,
    val currency: String,
    val type: TransactionType,
    val direction: Direction,
    val merchant: String?,
    val merchantKey: String?,
    val reference: String?,
    val accountHint: String?,
    val paymentMethod: PaymentMethod,
    val occurredAt: Long,
    val timeSource: TimeSource,
    val sourcePackage: String,
    /** Sender shown by a messaging app (e.g. "HDFCBK"), so bank SMS from different banks are different reporters. */
    val sourceSender: String?,
    val sourceType: SourceType,
    val originalText: String?,
    val confidence: Double,
    val confidenceLevel: ConfidenceLevel,
    val fingerprint: String,
    val notificationKey: String?,
    val categoryId: String? = null,
    val paymentApp: String? = null,
    val counterpartyVpa: String? = null,
) {
    val reporterId: String get() = Reporter.id(sourcePackage, sourceSender)
}

/** The ledger entry as the domain sees it. */
data class Transaction(
    val id: String,
    val amountMinor: Long,
    val currency: String,
    val merchant: String?,
    val merchantKey: String?,
    val categoryId: String,
    val type: TransactionType,
    val paymentMethod: PaymentMethod,
    val occurredAt: Long,
    val timeSource: TimeSource,
    val reference: String?,
    val accountHint: String?,
    val sourcePackage: String?,
    val sourceSender: String?,
    val sourceType: SourceType,
    val originalText: String?,
    val confidence: Double,
    val isManual: Boolean,
    val isVerified: Boolean,
    val reviewStatus: ReviewStatus,
    val isRecurring: Boolean,
    val linkedTransactionId: String?,
    val notes: String?,
    val createdAt: Long,
    val updatedAt: Long,
    /** Package of the app the user paid with (Google Pay, PhonePe…), only when that app reported this payment. */
    val paymentApp: String? = null,
    /** The other side's UPI ID, when the message showed it (lower case). */
    val counterpartyVpa: String? = null,
    /** The user corrected this entry: automatic re-categorisation and enrichment leave it alone. */
    val userEdited: Boolean = false,
    /** How the category was decided ([com.pocketzero.domain.categorization.DecisionMethod] name) and what matched. */
    val decisionMethod: String? = null,
    val decisionDetail: String? = null,
    /** The user's account this happened in ([com.pocketzero.domain.accounts.Account]), when a message identified it. */
    val accountId: String? = null,
    /** The user's other account involved: the card a bill paid, or the account a transfer went to or came from. */
    val counterAccountId: String? = null,
    /** Which way money moved for [accountId]: needed for transfers, whose type doesn't say. */
    val direction: Direction? = null,
) {
    val reporterId: String? get() = sourcePackage?.let { Reporter.id(it, sourceSender) }
}

object Reporter {
    fun id(packageName: String, sender: String?): String = if (sender.isNullOrBlank()) packageName else "$packageName#$sender"

    /** "AX-HDFCBK-S" / "VM-HDFCBK" / "HDFCBK" -> "HDFCBK". Returns null for things that are not bank sender ids. */
    fun normalizeSmsSender(title: String?): String? {
        if (title.isNullOrBlank()) return null
        val t = title.trim().uppercase()
        val m = Regex("^(?:[A-Z]{2}-)?([A-Z0-9]{5,8})(?:-[A-Z])?$").find(t) ?: return t.take(40)
        return m.groupValues[1]
    }
}

data class Category(
    val id: String,
    val name: String,
    val icon: String,
    val type: CategoryType,
    val isDefault: Boolean,
    val sortOrder: Int,
)

data class MerchantRule(
    val id: String,
    /** A merchant key, or "vpa:<upi id>" for a rule learned from a UPI ID. */
    val merchantPattern: String,
    val categoryId: String,
    val userDefined: Boolean,
    val updatedAt: Long,
    /** Merchant name the user gave payments matching this rule (UPI ID rules). */
    val displayName: String? = null,
)

data class DuplicateEvent(
    val id: String,
    val existingTransactionId: String,
    val incomingTransactionId: String?,
    val incomingFingerprint: String,
    val incomingSource: String?,
    val matchReason: DuplicateReason,
    val confidence: Double,
    val detectedAt: Long,
    val resolution: DuplicateResolution,
)

data class NotificationEvent(
    val id: String,
    val fingerprint: String,
    val notificationKey: String?,
    val sourcePackage: String,
    val postedAt: Long,
    val receivedAt: Long,
    val linkedTransactionId: String?,
    val status: ProcessingStatus,
)

/** User's own identities, used to recognise self-transfers. */
data class SelfIdentity(
    val names: Set<String> = emptySet(),
    val vpas: Set<String> = emptySet(),
    val accountSuffixes: Set<String> = emptySet(),
    /** The user's card bill payee rules (see CardBillRules): matching outgoing payments are card bills. */
    val cardBillPayees: Set<String> = emptySet(),
)

/** Snapshot of the engine-relevant settings. */
data class EngineSettings(
    val approvalMode: ApprovalMode = ApprovalMode.BALANCED,
    val duplicateWindowMinutes: Int = 15,
    val autoCategorize: Boolean = true,
    val storeOriginalText: Boolean = true,
    val selfIdentity: SelfIdentity = SelfIdentity(),
    val defaultCurrency: String = "INR",
)
