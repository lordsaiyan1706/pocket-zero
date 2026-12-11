package com.pocketzero.domain.classification

import com.pocketzero.domain.models.ApprovalMode
import com.pocketzero.domain.models.ConfidenceLevel
import com.pocketzero.domain.models.Direction
import com.pocketzero.domain.models.ParsedTransaction
import com.pocketzero.domain.models.ParserLayer
import com.pocketzero.domain.models.PaymentMethod
import com.pocketzero.domain.models.ReviewStatus
import com.pocketzero.domain.models.SourceType
import com.pocketzero.domain.models.TransactionType

/** Transparent, additive confidence model. Each signal is something that was actually extracted. */
object ConfidenceScorer {
    const val HIGH_THRESHOLD = 0.75
    const val MEDIUM_THRESHOLD = 0.5

    fun score(parsed: ParsedTransaction, type: TransactionType, sourceType: SourceType): Double {
        var s = when (parsed.layer) {
            ParserLayer.SOURCE_SPECIFIC -> 0.55
            ParserLayer.GENERIC -> 0.45
            ParserLayer.FALLBACK -> 0.2
        }
        if (parsed.reference != null) s += 0.15
        if (parsed.merchant != null) s += 0.1
        if (parsed.accountHint != null) s += 0.05
        if (sourceType != SourceType.UNKNOWN) s += 0.05
        if (parsed.paymentMethod != PaymentMethod.UNKNOWN) s += 0.05
        if (parsed.parsedDate != null) s += 0.05
        if (parsed.ambiguousAmount) s -= 0.15
        if (parsed.direction == Direction.NONE) s = minOf(s, 0.3)
        if (type == TransactionType.UNKNOWN) s = minOf(s, 0.35)
        if (parsed.layer == ParserLayer.FALLBACK) s = minOf(s, 0.45)
        return s.coerceIn(0.0, 1.0)
    }

    fun level(score: Double): ConfidenceLevel = when {
        score >= HIGH_THRESHOLD -> ConfidenceLevel.HIGH
        score >= MEDIUM_THRESHOLD -> ConfidenceLevel.MEDIUM
        else -> ConfidenceLevel.LOW
    }

    /** Low confidence is never auto-confirmed, whatever the mode. */
    fun reviewStatus(level: ConfidenceLevel, mode: ApprovalMode): ReviewStatus = when (level) {
        ConfidenceLevel.HIGH -> ReviewStatus.CONFIRMED
        ConfidenceLevel.MEDIUM -> when (mode) {
            ApprovalMode.STRICT -> ReviewStatus.SUGGESTED
            ApprovalMode.BALANCED -> ReviewStatus.NEEDS_REVIEW
            ApprovalMode.RELAXED -> ReviewStatus.CONFIRMED
        }
        ConfidenceLevel.LOW -> ReviewStatus.SUGGESTED
    }
}
