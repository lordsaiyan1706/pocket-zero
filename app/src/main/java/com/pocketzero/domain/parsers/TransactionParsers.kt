package com.pocketzero.domain.parsers

import com.pocketzero.domain.models.Direction
import com.pocketzero.domain.models.Money
import com.pocketzero.domain.models.ParsedTransaction
import com.pocketzero.domain.models.ParserLayer
import com.pocketzero.domain.models.PaymentMethod
import com.pocketzero.domain.models.RawNotification
import com.pocketzero.domain.models.SourceApp
import com.pocketzero.domain.models.SourceType
import java.time.ZoneId

interface TransactionParser {
    val id: String
    fun parse(notification: RawNotification, source: SourceApp, text: String): ParsedTransaction?
}

/** Shared enrichment: fills fields the specific layer did not capture, from the same text only. */
internal object Enricher {
    fun enrich(base: ParsedTransaction, text: String, notification: RawNotification, source: SourceApp, zone: ZoneId): ParsedTransaction {
        val dt = DateTimeExtractor.extract(text, notification.postedAt, zone)
        val vpa = base.counterpartyVpa ?: VpaExtractor.extract(text)
        var method = if (base.paymentMethod != PaymentMethod.UNKNOWN) base.paymentMethod else PaymentMethodDetector.detect(text)
        if (method == PaymentMethod.UNKNOWN && source.type == SourceType.UPI_APP && vpa != null) method = PaymentMethod.UPI
        if (method == PaymentMethod.UNKNOWN && source.type == SourceType.WALLET_APP) method = PaymentMethod.WALLET
        return base.copy(
            reference = base.reference ?: ReferenceExtractor.extract(text),
            accountHint = base.accountHint ?: AccountExtractor.extract(text),
            counterpartyVpa = vpa,
            merchant = base.merchant ?: vpa?.takeIf { base.direction != Direction.NONE },
            paymentMethod = method,
            parsedDate = dt?.epochMillis,
            parsedTimeOfDay = dt?.hasTime ?: false,
        )
    }
}

/** Layer 1: declarative, source-specific rules. */
class RuleBasedParser(
    private val rules: List<ParsingRule>,
    private val zone: ZoneId,
) : TransactionParser {
    override val id = "rules"

    override fun parse(notification: RawNotification, source: SourceApp, text: String): ParsedTransaction? {
        val candidates = listOf(notification.bodyText(), text).distinct()
        for (rule in rules) {
            if (rule.packages.isNotEmpty() && source.packageName !in rule.packages) continue
            for (t in candidates) {
                val m = rule.pattern.find(t) ?: continue
                val amount = m.groups["amount"]?.value?.let(Money::toMinor) ?: continue
                if (amount <= 0) continue
                val currency = runCatching { m.groups["currency"]?.value }.getOrNull()?.let(AmountExtractor::currencyCode) ?: "INR"
                val merchant = runCatching { m.groups["merchant"]?.value }.getOrNull()?.let(MerchantExtractor::clean)
                val others = AmountExtractor.findAll(text).map { it.amountMinor }.distinct()
                val base = ParsedTransaction(
                    amountMinor = amount,
                    currency = currency,
                    direction = rule.direction,
                    merchant = merchant,
                    paymentMethod = rule.paymentMethod ?: PaymentMethod.UNKNOWN,
                    parserId = "rule:${rule.id}",
                    layer = ParserLayer.SOURCE_SPECIFIC,
                    ambiguousAmount = others.size > 1 && AmountExtractor.extract(text)?.ambiguous == true,
                )
                return Enricher.enrich(base, text, notification, source, zone)
            }
        }
        return null
    }
}

/** Layer 2: generic regex extraction that works across banks and apps. */
class GenericRegexParser(private val zone: ZoneId) : TransactionParser {
    override val id = "generic"

    override fun parse(notification: RawNotification, source: SourceApp, text: String): ParsedTransaction? {
        val amount = AmountExtractor.extract(text) ?: return null
        val direction = DirectionDetector.detect(text)
        if (direction == Direction.NONE) return null
        val body = notification.bodyText()
        val merchant = MerchantExtractor.extract(body, direction) ?: MerchantExtractor.extract(text, direction)
        val base = ParsedTransaction(
            amountMinor = amount.primary.amountMinor,
            currency = amount.primary.currency,
            direction = direction,
            merchant = merchant,
            parserId = id,
            layer = ParserLayer.GENERIC,
            ambiguousAmount = amount.ambiguous,
        )
        return Enricher.enrich(base, text, notification, source, zone)
    }
}

/** Layer 3: amount only; result is always low confidence and never auto-confirmed. */
class FallbackParser(private val zone: ZoneId) : TransactionParser {
    override val id = "fallback"

    override fun parse(notification: RawNotification, source: SourceApp, text: String): ParsedTransaction? {
        val amount = AmountExtractor.extract(text) ?: return null
        val base = ParsedTransaction(
            amountMinor = amount.primary.amountMinor,
            currency = amount.primary.currency,
            direction = DirectionDetector.detect(text),
            parserId = id,
            layer = ParserLayer.FALLBACK,
            ambiguousAmount = amount.ambiguous,
        )
        return Enricher.enrich(base, text, notification, source, zone)
    }
}

class TransactionParserChain(
    private val parsers: List<TransactionParser>,
) {
    fun parse(notification: RawNotification, source: SourceApp, text: String): ParsedTransaction? {
        for (p in parsers) {
            p.parse(notification, source, text)?.let { return it }
        }
        return null
    }

    companion object {
        fun default(zone: ZoneId = ZoneId.systemDefault(), rules: List<ParsingRule> = DefaultParsingRules.rules) =
            TransactionParserChain(listOf(RuleBasedParser(rules, zone), GenericRegexParser(zone), FallbackParser(zone)))
    }
}
