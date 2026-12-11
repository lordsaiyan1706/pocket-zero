package com.pocketzero.domain.parsers

/**
 * Gatekeeper: decides whether a notification describes a completed money movement.
 * Never assumes a notification from a payment app is a transaction.
 */
object TransactionDetector {
    enum class Outcome { TRANSACTION, NOT_TRANSACTION, FAILED, PENDING, REQUEST }

    private val otp = Regex("\\b(?:otp|one[- ]time password|verification code|cvv|do not share)\\b", RegexOption.IGNORE_CASE)
    /** Money actually came back (past tense). "will be refunded" does not count. */
    private val moneyBack = Regex(
        "\\b(?:has been (?:refunded|reversed|credited)|(?:is|was) (?:refunded|reversed)|refunded (?:to|in|into)|reversed (?:to|in|into)|credited back|reversal of|refund (?:of|for) .{0,60}?credited|returned to your)",
        RegexOption.IGNORE_CASE,
    )
    private val failed = Regex(
        "\\b(?:failed|declined|unsuccessful|was not successful|not been successful|could not be (?:processed|completed)|rejected|insufficient (?:funds|balance)|cancelled|canceled|timed out)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val pending = Regex(
        "\\b(?:pending|processing|in progress|will be (?:debited|credited|deducted|charged)|is scheduled|scheduled for|awaiting|under process|being processed|initiated)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val request = Regex(
        "\\b(?:has requested|requested (?:money|rs|inr|₹|a payment|payment)|requesting|collect request|payment request|asks? you to pay|approve (?:the )?(?:request|payment|mandate)|wants (?:rs|inr|₹)|pay now)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val billOrStatement = Regex(
        "\\b(?:statement (?:is )?(?:generated|ready)|bill (?:is )?(?:generated|due)|minimum (?:amount )?due|total (?:amount )?due|due (?:date|on|by)|payment due|is due|overdue|reminder|e-?mandate|autopay (?:is )?set ?up|recharge (?:now|expir)|expir(?:es|ing|ed))\\b",
        RegexOption.IGNORE_CASE,
    )
    private val promotional = Regex(
        "\\b(?:offer|win|won a|get flat|get up ?to|discount|coupon|apply now|pre-?approved|eligible|voucher|upgrade|claim|scratch card|limited period|hurry|sale|deal)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val transactionVerb = Regex(
        "\\b(?:debited|credited|paid|spent|sent|received|withdrawn|deposited|refund(?:ed)?|reversed|transferred|trf|purchase|charged|deducted|added to|payment (?:of .{0,60}?)?(?:was |is |has been )?successful|txn of|transaction of|paid you|sent you)\\b",
        RegexOption.IGNORE_CASE,
    )

    fun detect(text: String): Outcome {
        if (text.isBlank()) return Outcome.NOT_TRANSACTION
        if (AmountExtractor.findAll(text).isEmpty()) return Outcome.NOT_TRANSACTION
        if (otp.containsMatchIn(text)) return Outcome.NOT_TRANSACTION
        val hasVerb = transactionVerb.containsMatchIn(text)
        val isMoneyBack = moneyBack.containsMatchIn(text)
        if (request.containsMatchIn(text) && !isMoneyBack) return Outcome.REQUEST
        if (failed.containsMatchIn(text) && !isMoneyBack) return Outcome.FAILED
        if (pending.containsMatchIn(text) && !isMoneyBack) return Outcome.PENDING
        if (!hasVerb) return Outcome.NOT_TRANSACTION
        if (billOrStatement.containsMatchIn(text) && !Regex("\\b(?:debited|credited|paid|received|successful)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)) {
            return Outcome.NOT_TRANSACTION
        }
        if (promotional.containsMatchIn(text) &&
            !Regex("\\b(?:debited|credited|has been|successful|received|spent)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)
        ) {
            return Outcome.NOT_TRANSACTION
        }
        if (AmountExtractor.extract(text) == null) return Outcome.NOT_TRANSACTION
        return Outcome.TRANSACTION
    }
}
