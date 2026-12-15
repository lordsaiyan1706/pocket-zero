package com.pocketzero.domain.classification

import com.pocketzero.domain.categorization.MerchantNormalizer
import com.pocketzero.domain.models.Direction
import com.pocketzero.domain.models.ParsedTransaction
import com.pocketzero.domain.models.PaymentMethod
import com.pocketzero.domain.models.SelfIdentity
import com.pocketzero.domain.models.TransactionType

/**
 * Turns a raw direction into a ledger meaning. Rules are evaluated in order; the first match wins.
 * New rules can be added to [rules] without touching the pipeline.
 */
class TransactionClassifier(
    private val rules: List<ClassificationRule> = DEFAULT_RULES,
) {
    data class Input(val parsed: ParsedTransaction, val text: String, val identity: SelfIdentity)

    fun interface ClassificationRule {
        fun classify(input: Input): TransactionType?
    }

    fun classify(parsed: ParsedTransaction, text: String, identity: SelfIdentity): TransactionType {
        val input = Input(parsed, text, identity)
        for (rule in rules) rule.classify(input)?.let { return it }
        return TransactionType.UNKNOWN
    }

    companion object {
        private fun rx(p: String) = Regex(p, RegexOption.IGNORE_CASE)

        private val reversal = rx("\\b(?:reversed|reversal|credited back|auto[- ]?reversed|returned to your|refunded for (?:the )?failed|failed transaction)")
        private val refund = rx("\\brefund(?:ed)?\\b")
        private val cash = rx("\\b(?:atm|cash withdrawal|cash wdl|wdl|withdrawn at|withdrawn from atm|cash withdrawn)\\b")
        private val cardBill = listOf(
            rx("\\bcredit card (?:bill|dues|payment|outstanding)"),
            rx("\\bpayment (?:of .{0,30})?(?:received|credited|successful|made) (?:on|towards|for|to) (?:your )?.{0,40}?\\bcard\\b"),
            rx("\\b(?:towards|for) (?:your )?.{0,30}?credit card\\b"),
            rx("\\bcard (?:bill )?payment (?:of|received|successful)"),
            rx("\\bpayment received.{0,40}\\bcard\\b"),
            rx("\\bbill ?desk\\W+credit card"),
        )
        private val selfTransfer = rx("\\b(?:self[- ]?transfer|to self|own account|between your accounts|to your (?:own )?(?:a/?c|account)\\s*[xX*]+\\d|from your (?:own )?(?:a/?c|account)\\s*[xX*]+\\d.{0,40}to your)")
        private val walletLoad = rx("\\b(?:added to (?:your )?(?:paytm |amazon pay |phonepe |mobikwik |freecharge )?(?:wallet|balance)|wallet (?:top[- ]?up|load(?:ed)?)|money added)")
        private val cardBillMerchants = setOf("cred", "cred club", "dreamplug")
        /** Money put into an investment. "Groww" or "Zerodha" alone could be a fee, so the wording has to say so. */
        private val investmentOut = rx("\\b(?:sip|systematic investment|mutual fund|mf (?:purchase|investment|sip)|(?:units|investment) (?:allotted|purchased)|nps (?:contribution|tier)|ppf (?:deposit|contribution)|recurring deposit|(?:fixed|term) deposit (?:booked|opened|created))\\b")
        private val investmentIn = rx("\\b(?:redemption|redeemed|(?:fixed|term) deposit (?:(?:has |was |is )?(?:matured|closed)|maturity)|maturity (?:amount|proceeds)|sale of units)\\b")
        private val loanDisbursal = rx("\\b(?:loan (?:amount )?(?:of .{0,25})?(?:has been |is |was )?disbursed|disburse?ment of (?:your )?(?:personal |home |car )?loan|loan disbursal)\\b")
        private val reversedCredit = rx("\\b(?:reversal of (?:the )?(?:credit|salary|neft|imps|rtgs)|(?:credit|salary) (?:has been |was )?reversed|reversed (?:the )?(?:credit|amount credited)|wrongly credited)")
        private val cashDeposit = rx("\\b(?:cash deposit(?:ed)?|deposited in cash|cash dep)\\b")

        val DEFAULT_RULES: List<ClassificationRule> = listOf(
            ClassificationRule { i -> if (i.parsed.direction == Direction.CREDIT && reversal.containsMatchIn(i.text)) TransactionType.REVERSAL else null },
            ClassificationRule { i -> if (i.parsed.direction == Direction.CREDIT && refund.containsMatchIn(i.text)) TransactionType.REFUND else null },
            // Money taken back after being credited: reduces income, it's not spending.
            ClassificationRule { i -> if (i.parsed.direction == Direction.DEBIT && reversedCredit.containsMatchIn(i.text)) TransactionType.INCOME_REVERSAL else null },
            ClassificationRule { i -> if (i.parsed.direction == Direction.CREDIT && loanDisbursal.containsMatchIn(i.text)) TransactionType.LOAN_DISBURSEMENT else null },
            ClassificationRule { i -> if (i.parsed.direction == Direction.CREDIT && investmentIn.containsMatchIn(i.text)) TransactionType.INVESTMENT_RETURN else null },
            ClassificationRule { i -> if (i.parsed.direction == Direction.DEBIT && investmentOut.containsMatchIn(i.text)) TransactionType.INVESTMENT else null },
            // Your own cash into your account moves money between your pockets.
            ClassificationRule { i -> if (i.parsed.direction == Direction.CREDIT && cashDeposit.containsMatchIn(i.text)) TransactionType.TRANSFER else null },
            ClassificationRule { i ->
                if (i.parsed.direction == Direction.DEBIT && (cash.containsMatchIn(i.text) || i.parsed.paymentMethod == PaymentMethod.ATM)) {
                    TransactionType.CASH_WITHDRAWAL
                } else null
            },
            ClassificationRule { i ->
                val key = MerchantNormalizer.key(i.parsed.merchant)
                when {
                    cardBill.any { it.containsMatchIn(i.text) } -> TransactionType.CREDIT_CARD_PAYMENT
                    i.parsed.direction == Direction.DEBIT && key != null && key in cardBillMerchants -> TransactionType.CREDIT_CARD_PAYMENT
                    else -> null
                }
            },
            ClassificationRule { i ->
                if (i.parsed.direction == Direction.DEBIT && CardBillRules.matchesAny(i.identity.cardBillPayees, i.parsed.merchant, i.parsed.counterpartyVpa, i.text)) {
                    TransactionType.CREDIT_CARD_PAYMENT
                } else null
            },
            ClassificationRule { i -> if (selfTransfer.containsMatchIn(i.text)) TransactionType.TRANSFER else null },
            ClassificationRule { i -> if (walletLoad.containsMatchIn(i.text)) TransactionType.TRANSFER else null },
            ClassificationRule { i -> if (matchesIdentity(i)) TransactionType.TRANSFER else null },
            ClassificationRule { i ->
                when (i.parsed.direction) {
                    Direction.DEBIT -> TransactionType.EXPENSE
                    Direction.CREDIT -> TransactionType.INCOME
                    Direction.NONE -> null
                }
            },
        )

        /** The counterparty is the user themself (their own name, VPA or another of their accounts). */
        private fun matchesIdentity(i: Input): Boolean {
            val id = i.identity
            val vpa = i.parsed.counterpartyVpa?.lowercase()
            if (vpa != null && id.vpas.any { it.equals(vpa, ignoreCase = true) }) return true
            val merchant = i.parsed.merchant?.lowercase()?.trim()
            if (merchant != null) {
                if (id.vpas.any { it.equals(merchant, true) }) return true
                if (id.names.any { name -> name.isNotBlank() && MerchantNormalizer.similarity(name.lowercase().trim(), merchant) >= 0.92 }) return true
            }
            // Text explicitly names two of the user's own accounts (e.g. "from a/c XX12 to a/c XX34").
            if (id.accountSuffixes.size >= 2) {
                val mentioned = Regex("[xX*]{2,}(\\d{3,6})").findAll(i.text).map { it.groupValues[1].takeLast(4) }.toSet()
                if (mentioned.count { m -> id.accountSuffixes.any { it.takeLast(4) == m } } >= 2) return true
            }
            return false
        }
    }
}
