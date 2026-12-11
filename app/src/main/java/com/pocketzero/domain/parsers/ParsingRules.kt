package com.pocketzero.domain.parsers

import com.pocketzero.domain.models.Direction
import com.pocketzero.domain.models.PaymentMethod

/**
 * A declarative parsing rule. Named groups: `amount` (required), `currency`, `merchant`, `ref`, `account`.
 * Rules are data, so adding support for a new notification format means adding a rule, not code.
 */
data class ParsingRule(
    val id: String,
    val packages: Set<String>,
    val pattern: Regex,
    val direction: Direction,
    val paymentMethod: PaymentMethod? = null,
)

object DefaultParsingRules {
    private const val AMT = "(?<currency>₹|Rs\\.?|INR)\\s*(?<amount>\\d[\\d,]*(?:\\.\\d{1,2})?)"
    private const val NAME = "(?<merchant>[^\\n•]{2,48}?)"
    private const val END = "(?=\\s*(?:\\.|•|$|\\s+(?:via|using|on|from|UPI|Ref)\\b))"
    private val I = setOf(RegexOption.IGNORE_CASE)

    private const val GPAY = "com.google.android.apps.nbu.paisa.user"
    private const val PHONEPE = "com.phonepe.app"
    private const val PAYTM = "net.one97.paytm"
    private const val BHIM = "in.org.npci.upiapp"
    private const val CRED = "com.dreamplug.androidapp"
    private const val AMAZON = "in.amazon.mShop.android.shopping"
    private val UPI_APPS = setOf(GPAY, PHONEPE, PAYTM, BHIM, CRED, AMAZON, "com.mobikwik_new", "com.freecharge.android")

    val rules: List<ParsingRule> = listOf(
        // "Rahul Sharma paid you ₹500" / "Rahul sent you ₹500"
        ParsingRule("upi.paid_you", UPI_APPS, Regex("^\\s*$NAME\\s+(?:has\\s+)?(?:paid|sent) you\\s+$AMT", I), Direction.CREDIT, PaymentMethod.UPI),
        // "₹500 received from Rahul" / "Received ₹500 from Rahul"
        ParsingRule("upi.received_from_1", UPI_APPS, Regex("$AMT\\s+received\\s+from\\s+$NAME$END", I), Direction.CREDIT, PaymentMethod.UPI),
        ParsingRule("upi.received_from_2", UPI_APPS, Regex("Received\\s+$AMT\\s+from\\s+$NAME$END", I), Direction.CREDIT, PaymentMethod.UPI),
        // "You paid ₹450 to Starbucks" / "Paid ₹450 to Starbucks" / "₹450 paid to Starbucks"
        ParsingRule("upi.paid_to_1", UPI_APPS, Regex("(?:You(?:'ve| have)?\\s+)?(?:paid|sent)\\s+$AMT\\s+to\\s+$NAME$END", I), Direction.DEBIT, PaymentMethod.UPI),
        ParsingRule("upi.paid_to_2", UPI_APPS, Regex("$AMT\\s+(?:paid|sent)\\s+(?:successfully\\s+)?to\\s+$NAME$END", I), Direction.DEBIT, PaymentMethod.UPI),
        // "Payment of Rs. 450.00 successful to Starbucks via UPI"
        ParsingRule("upi.payment_successful", UPI_APPS, Regex("Payment of\\s+$AMT\\s+(?:was\\s+|is\\s+|has been\\s+)?successful(?:ly made)?\\s+to\\s+$NAME$END", I), Direction.DEBIT, PaymentMethod.UPI),
        // Paytm wallet: "Paid Rs.450 from Paytm Wallet to Starbucks"
        ParsingRule("paytm.wallet", setOf(PAYTM), Regex("Paid\\s+$AMT\\s+from\\s+(?:your\\s+)?Paytm Wallet\\s+to\\s+$NAME$END", I), Direction.DEBIT, PaymentMethod.WALLET),
        // CRED: "Payment of ₹12,000 for your HDFC Bank credit card was successful"
        ParsingRule("cred.card_bill", setOf(CRED), Regex("(?:Payment of\\s+)?$AMT\\s+(?:payment\\s+)?(?:for|towards)\\s+(?<merchant>[^\\n•]{2,48}?credit card)", I), Direction.DEBIT, PaymentMethod.UPI),
    )
}
