package com.pocketzero.domain.parsers

/**
 * Gatekeeper: decides whether a notification describes a completed money movement.
 * Never assumes a notification from a payment app is a transaction.
 */
object TransactionDetector {
    enum class Outcome { TRANSACTION, NOT_TRANSACTION, FAILED, PENDING, REQUEST }

    /** Bump when rules change so stored captures are re-checked once (see DataMaintenance.recheckCaptures). */
    const val RULES_VERSION = 2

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
        "\\b(?:has requested|requested (?:money|rs|inr|₹|a payment|payment)|requesting|collect request|payment request|asks? you to pay|approve (?:the )?(?:request|payment|mandate)|wants (?:rs|inr|₹))\\b",
        RegexOption.IGNORE_CASE,
    )
    /** Bills, statements and reminders. No trailing word boundary: SMS often read "due on23/11". */
    private val billOrReminder = Regex(
        "\\b(?:statement (?:is )?(?:generated|ready)|bill (?:is |has been )?(?:generated|due)|minimum (?:amount )?due|total (?:amount )?due|amount due|" +
            "due\\s*(?:date|on|by)|payment due|is due|overdue|reminder|e-?mandate|autopay (?:is )?set ?up|recharge (?:now|expir)|expir(?:es|ing|ed)|" +
            "ignore if (?:already )?paid|if (?:already |not )?paid|please pay|pay (?:by|before|now)|avoid late|bill[- ]?no)",
        RegexOption.IGNORE_CASE,
    )

    /** Strong evidence that money actually moved, in the past tense. */
    private val confirmedMovement = Regex(
        "\\b(?:(?:has been|have been|was|is) (?:successfully )?(?:debited|credited|deducted|paid|received|spent|disbursed)|" +
            "(?:debited|deducted) (?:from|by|for|with)|credited (?:to|in|into) (?:your )?(?:a/?c|acct|account|card|wallet)\\s*[xX*]*\\d*|" +
            "spent (?:on|at|using)|paid (?:to|rs|inr|₹)|you(?:'ve| have)? (?:paid|sent|received)|paid you|sent you|" +
            "received (?:rs|inr|₹|from|a payment|payment)|withdrawn|thank you for (?:your )?payment|payment (?:of .{0,60}?)?(?:was |is |has been )?(?:successful|received))",
        RegexOption.IGNORE_CASE,
    )

    private val debitConfirmed = Regex(
        "\\b(?:(?:has been|was|is) (?:successfully )?(?:debited|deducted|spent)|(?:debited|deducted) (?:from|by|for|with)|spent (?:on|at|using)|withdrawn)",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Loan and credit offers. These say "credited" about money that has not moved, so a reference number or a
     * confirmed debit (e.g. an EMI) is required before they can count.
     */
    private val creditOffer = Regex(
        "\\b(?:pre-?approved|ready to be credited|can be credited|could be credited|get .{0,50}?credited|credited instantly|instant(?:ly)? (?:loan|credit|disburs)|" +
            "in \\d+ (?:sec|secs|seconds|mins?|minutes)|in minutes|\\bavail\\b|apply(?: now| today|:)?|t ?& ?c|tnc|eligible|offer|" +
            "loan|insta ?jumbo|jumbo|smart ?emi|credit limit|limit of|up ?to (?:rs|inr|₹)|click)",
        RegexOption.IGNORE_CASE,
    )

    /**
     * A loan that has actually been paid out: past tense, into one of the user's masked accounts, and none of the
     * wording offers use. Everything else that mentions a loan still needs a reference or a debit.
     */
    private val loanDisbursed = Regex(
        "\\b(?:has been|was|is) (?:successfully )?disbursed\\b.{0,120}?\\b(?:a/?c|acct|account)\\s*(?:no\\.?\\s*)?[xX*]+\\d{3,}",
        RegexOption.IGNORE_CASE,
    )
    private val offerWording = Regex(
        "\\b(?:pre-?approved|can be|could be|ready to be|apply|eligible|offer|click|avail|t ?& ?c|tnc|up ?to (?:rs|inr|₹)|instant(?:ly)?)\\b",
        RegexOption.IGNORE_CASE,
    )

    /** General marketing; only ignored when nothing confirms a real movement. */
    private val promotional = Regex(
        "\\b(?:win|won a|get flat|get up ?to|discount|coupon|voucher|upgrade|claim|scratch card|limited period|hurry|sale|deal|cashback up ?to)\\b",
        RegexOption.IGNORE_CASE,
    )

    private val transactionVerb = Regex(
        "\\b(?:debited|credited|paid|spent|sent|received|withdrawn|deposited|disbursed|refund(?:ed)?|reversed|transferred|trf|purchase|charged|deducted|added to|" +
            "payment (?:of .{0,60}?)?(?:was |is |has been )?successful|thank you for (?:your )?payment|txn of|transaction of|paid you|sent you)\\b",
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
        val confirmed = confirmedMovement.containsMatchIn(text)
        val hasReference = ReferenceExtractor.extract(text) != null
        // "Ignore if already paid" is a reminder, not a payment.
        if (billOrReminder.containsMatchIn(text) && !confirmed && !hasReference) return Outcome.NOT_TRANSACTION
        // Loan/credit offers talk about money being credited that hasn't moved.
        val disbursed = loanDisbursed.containsMatchIn(text) && !offerWording.containsMatchIn(text)
        if (creditOffer.containsMatchIn(text) && !isMoneyBack && !hasReference && !disbursed && !debitConfirmed.containsMatchIn(text)) return Outcome.NOT_TRANSACTION
        if (promotional.containsMatchIn(text) && !confirmed && !hasReference) return Outcome.NOT_TRANSACTION
        if (AmountExtractor.extract(text) == null) return Outcome.NOT_TRANSACTION
        return Outcome.TRANSACTION
    }
}
