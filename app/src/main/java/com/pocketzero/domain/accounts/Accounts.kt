package com.pocketzero.domain.accounts

import com.pocketzero.domain.models.Direction
import com.pocketzero.domain.models.Money
import com.pocketzero.domain.models.PaymentMethod
import com.pocketzero.domain.models.SourceType
import com.pocketzero.domain.models.TransactionType
import com.pocketzero.domain.parsers.SourceRegistry

enum class AccountKind { BANK, CARD, WALLET, CASH }

/** What a message said about money held: a bank balance, a card's remaining limit, or a card's outstanding amount. */
enum class BalanceKind { AVAILABLE_BALANCE, AVAILABLE_LIMIT, OUTSTANDING }

data class ReportedBalance(val amountMinor: Long, val kind: BalanceKind)

/**
 * One of the user's accounts, discovered from the messages that mention it. Only facts that a message stated are
 * kept: who sent it, the masked number, and the most recent balance a message reported. Nothing is estimated.
 */
data class Account(
    val id: String,
    val kind: AccountKind,
    /** Bank or issuer name, when the sender or app identified it. */
    val institution: String?,
    /** Last digits of the masked account or card number. */
    val suffix: String?,
    /** Name the user gave it; null shows [defaultName]. */
    val name: String?,
    val currency: String,
    val reportedBalanceMinor: Long?,
    val reportedBalanceKind: BalanceKind?,
    /** When the message that reported the balance was sent. */
    val balanceReportedAt: Long?,
    val hidden: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
) {
    val defaultName: String
        get() = listOfNotNull(institution ?: kindLabel(kind), suffix?.let { "••$it" }).joinToString(" ")
    val displayName: String get() = name?.takeIf { it.isNotBlank() } ?: defaultName

    companion object {
        fun kindLabel(kind: AccountKind) = when (kind) {
            AccountKind.BANK -> "Bank account"
            AccountKind.CARD -> "Credit card"
            AccountKind.WALLET -> "Wallet"
            AccountKind.CASH -> "Cash"
        }
    }
}

/** Bank and issuer names from SMS sender headers ("HDFCBK", "SBICRD"). Unknown headers give no name. */
object Institutions {
    private val bySender: List<Pair<Regex, String>> = listOf(
        "SBICRD|SBICAR|SBIACR" to "SBI Card",
        "HDFCBK|HDFCBN|HDFCCC" to "HDFC Bank",
        "ICICIB|ICICIT|ICICIC" to "ICICI Bank",
        "SBIINB|SBIUPI|CBSSBI|SBIPSG|SBIBNK|ATMSBI" to "SBI",
        "AXISBK|AXISCN|AXISBN" to "Axis Bank",
        "KOTAKB|KOTAK" to "Kotak Bank",
        "IDFCFB|IDFCBK" to "IDFC FIRST",
        "YESBNK|YESBK" to "YES Bank",
        "BOBTXN|BOBCRD|BOBSMS" to "Bank of Baroda",
        "PNBSMS|PUNBNK" to "PNB",
        "CANBNK" to "Canara Bank",
        "INDUSB|INDUSL" to "IndusInd Bank",
        "FEDBNK|FEDFIB" to "Federal Bank",
        "AUBANK" to "AU Bank",
        "RBLBNK|RBLCRD" to "RBL Bank",
        "UNIONB|UBOI" to "Union Bank",
        "AMEXIN" to "American Express",
        "ONECRD" to "OneCard",
        "HSBCIN|HSBCBK" to "HSBC",
        "SCBANK|STANCB" to "Standard Chartered",
        "PAYTMB" to "Paytm Payments Bank",
        "JUPITR" to "Jupiter",
        "FIMONY|FIBANK" to "Fi",
    ).map { (codes, name) -> Regex("^(?:$codes)") to name }

    fun fromSender(sender: String?): String? {
        val s = sender?.uppercase()?.trim() ?: return null
        return bySender.firstOrNull { it.first.containsMatchIn(s) }?.second
    }

    /** The institution behind a message: its SMS sender, or the bank, card or wallet app that posted it. */
    fun of(sourcePackage: String?, sender: String?): String? {
        fromSender(sender)?.let { return it }
        val app = sourcePackage?.let(SourceRegistry::identify) ?: return null
        return when (app.type) {
            SourceType.BANK_APP, SourceType.CARD_APP, SourceType.WALLET_APP -> app.displayName
            else -> null
        }
    }
}

/** Balances stated in a message. A balance is only taken when the wording says what it is. */
object BalanceExtractor {
    private const val AMOUNT = "(?:rs\\.?|inr|₹)\\s*(-)?\\s*(\\d{1,3}(?:,\\d{2,3})+(?:\\.\\d{1,2})?|\\d+(?:\\.\\d{1,2})?)"
    private const val SEP = "\\s*(?:is|of|:|-|=)?\\s*"
    private val opt = RegexOption.IGNORE_CASE

    private val limit = Regex("\\b(?:avl|avbl|available)\\.?\\s*(?:credit\\s*|card\\s*)?(?:lmt|limit)$SEP$AMOUNT", opt)
    private val outstanding = Regex("\\b(?:total\\s*)?(?:outstanding|o/s)(?:\\s*(?:amount|amt|balance|bal))?$SEP$AMOUNT", opt)
    private val balance = Regex(
        "\\b(?:(?:avl|avbl|available|a/c|acct|clr|clear|net\\s*avail(?:able)?)\\.?\\s*bal(?:ance)?|balance\\s*(?:in|of)\\s*(?:your\\s*)?(?:a/c|ac|account)[^.]{0,25}?|bal(?:ance)?\\s*:)$SEP$AMOUNT",
        opt,
    )

    fun extract(text: String): List<ReportedBalance> = buildList {
        fun take(r: Regex, kind: BalanceKind) {
            val m = r.find(text) ?: return
            if (r.findAll(text).map { it.groupValues[2] }.distinct().count() > 1) return // two different figures: don't pick one
            val minor = Money.toMinor(m.groupValues[2]) ?: return
            add(ReportedBalance(if (m.groupValues[1] == "-") -minor else minor, kind))
        }
        take(limit, BalanceKind.AVAILABLE_LIMIT)
        take(outstanding, BalanceKind.OUTSTANDING)
        take(balance, BalanceKind.AVAILABLE_BALANCE)
    }

    /** The balance that describes an account of [kind]. */
    fun forKind(balances: List<ReportedBalance>, kind: AccountKind): ReportedBalance? = when (kind) {
        AccountKind.CARD -> balances.firstOrNull { it.kind == BalanceKind.OUTSTANDING } ?: balances.firstOrNull { it.kind == BalanceKind.AVAILABLE_LIMIT }
        else -> balances.firstOrNull { it.kind == BalanceKind.AVAILABLE_BALANCE }
    }
}

/** What one message says about the account it came from. */
data class AccountEvidence(
    val kind: AccountKind,
    val institution: String?,
    val suffix: String?,
    val currency: String,
    val balance: ReportedBalance?,
    val at: Long,
)

object AccountEvidenceReader {
    private val cardSuffix = Regex(
        "\\bcard\\b[^.;]{0,40}?(?:ending(?:\\s*(?:with|in))?|no\\.?|number|[xX*•]{2,})\\s*[:-]?\\s*[xX*•]*(\\d{4})\\b",
        RegexOption.IGNORE_CASE,
    )
    private val masked = Regex("(?:[xX*•]{2,}|ending(?:\\s*(?:with|in))?\\s*)(\\d{3,6})\\b", RegexOption.IGNORE_CASE)

    fun kindOf(type: TransactionType, direction: Direction?, method: PaymentMethod, sourceType: SourceType, institution: String?): AccountKind = when {
        // A card bill message from the card's issuer is about the card; from the bank, about the account it was paid from.
        type == TransactionType.CREDIT_CARD_PAYMENT -> if (direction == Direction.CREDIT || sourceType == SourceType.CARD_APP) AccountKind.CARD else AccountKind.BANK
        method == PaymentMethod.CREDIT_CARD || sourceType == SourceType.CARD_APP -> AccountKind.CARD
        sourceType == SourceType.WALLET_APP || method == PaymentMethod.WALLET -> AccountKind.WALLET
        institution?.endsWith("Card") == true && type != TransactionType.TRANSFER -> AccountKind.CARD
        else -> AccountKind.BANK
    }

    /** Null when the message doesn't identify an account (no masked number, and not a wallet app). */
    fun read(
        text: String?, sourcePackage: String?, sender: String?, sourceType: SourceType, type: TransactionType, direction: Direction?,
        method: PaymentMethod, accountHint: String?, currency: String, at: Long,
    ): AccountEvidence? {
        val institution = Institutions.of(sourcePackage, sender)
        val kind = kindOf(type, direction, method, sourceType, institution)
        if (accountHint == null && kind != AccountKind.WALLET) return null
        if (accountHint == null && institution == null) return null
        val balance = text?.let { BalanceExtractor.forKind(BalanceExtractor.extract(it), kind) }
        return AccountEvidence(kind, institution, accountHint, currency, balance, at)
    }

    /** The card a bank-side card bill payment went to ("towards your SBI Credit Card XX4321"). */
    fun paidCardSuffix(text: String?, accountHint: String?): String? =
        text?.let { cardSuffix.findAll(it).map { m -> m.groupValues[1] }.firstOrNull { s -> s != accountHint } }

    /** Other masked numbers in the text besides the entry's own account. */
    fun otherSuffixes(text: String?, accountHint: String?): Set<String> =
        text?.let { masked.findAll(it).map { m -> m.groupValues[1].takeLast(4) }.filter { s -> s != accountHint }.toSet() }.orEmpty()
}

/**
 * Finds the account a message belongs to among those known, or describes a new one. Matching is by kind and masked
 * number; the institution must agree when both sides know it. A newer reported balance replaces an older one.
 */
object AccountResolver {
    data class Resolution(val account: Account, val changed: Boolean)

    fun resolve(known: List<Account>, ev: AccountEvidence, newId: () -> String, now: Long): Resolution {
        val sameNumber = known.filter { it.kind == ev.kind && it.suffix == ev.suffix }
        val match = sameNumber.firstOrNull { it.institution != null && it.institution.equals(ev.institution, true) }
            ?: sameNumber.firstOrNull { it.institution == null || ev.institution == null }
        val base = match ?: Account(
            id = newId(), kind = ev.kind, institution = ev.institution, suffix = ev.suffix, name = null, currency = ev.currency,
            reportedBalanceMinor = null, reportedBalanceKind = null, balanceReportedAt = null, hidden = false, createdAt = now, updatedAt = now,
        )
        var updated = base
        if (updated.institution == null && ev.institution != null) updated = updated.copy(institution = ev.institution)
        val b = ev.balance
        if (b != null && ev.currency == updated.currency && (updated.balanceReportedAt == null || ev.at >= updated.balanceReportedAt!!)) {
            updated = updated.copy(reportedBalanceMinor = b.amountMinor, reportedBalanceKind = b.kind, balanceReportedAt = ev.at)
        }
        val changed = match == null || updated != match
        return Resolution(if (changed) updated.copy(updatedAt = now) else updated, changed)
    }
}
