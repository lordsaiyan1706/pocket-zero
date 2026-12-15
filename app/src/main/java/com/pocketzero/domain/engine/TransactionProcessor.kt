package com.pocketzero.domain.engine

import com.pocketzero.domain.accounts.AccountEvidence
import com.pocketzero.domain.accounts.AccountEvidenceReader
import com.pocketzero.domain.accounts.AccountKind
import com.pocketzero.domain.accounts.AccountResolver
import com.pocketzero.domain.categorization.Categorizer
import com.pocketzero.domain.categorization.CategoryIds
import com.pocketzero.domain.categorization.MerchantNormalizer
import com.pocketzero.domain.categorization.MerchantResolver
import com.pocketzero.domain.categorization.PaymentApps
import com.pocketzero.domain.classification.ConfidenceScorer
import com.pocketzero.domain.classification.TransactionClassifier
import com.pocketzero.domain.deduplication.DuplicateDetector
import com.pocketzero.domain.deduplication.DuplicateVerdict
import com.pocketzero.domain.deduplication.KnownTransaction
import com.pocketzero.domain.models.Direction
import com.pocketzero.domain.models.DuplicateEvent
import com.pocketzero.domain.models.DuplicateReason
import com.pocketzero.domain.models.DuplicateResolution
import com.pocketzero.domain.models.EngineSettings
import com.pocketzero.domain.models.NotificationEvent
import com.pocketzero.domain.models.ParsedTransaction
import com.pocketzero.domain.models.PaymentMethod
import com.pocketzero.domain.models.ProcessingStatus
import com.pocketzero.domain.models.RawNotification
import com.pocketzero.domain.models.Reporter
import com.pocketzero.domain.models.SourceType
import com.pocketzero.domain.models.ReviewStatus
import com.pocketzero.domain.models.TimeSource
import com.pocketzero.domain.models.Transaction
import com.pocketzero.domain.ledger.PendingMatcher
import com.pocketzero.domain.ledger.PendingPayment
import com.pocketzero.domain.ledger.PendingState
import com.pocketzero.domain.models.TransactionCandidate
import com.pocketzero.domain.models.TransactionType
import com.pocketzero.domain.parsers.DateTimeExtractor
import com.pocketzero.domain.parsers.MerchantExtractor
import com.pocketzero.domain.parsers.SourceRegistry
import com.pocketzero.domain.parsers.TransactionDetector
import com.pocketzero.domain.parsers.TransactionParserChain
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.ZoneId
import java.util.UUID
import kotlin.math.abs

data class ProcessingResult(
    val status: ProcessingStatus,
    val transaction: Transaction? = null,
    val candidate: TransactionCandidate? = null,
    val matchedExisting: Transaction? = null,
    val duplicateReason: DuplicateReason? = null,
    val parserId: String? = null,
)

/**
 * The notification processing pipeline:
 * identify source -> extract text -> detect -> parse -> normalise -> classify -> validate/score ->
 * de-duplicate -> categorise -> persist.
 *
 * Processing is serialised with a mutex so that two notifications for the same payment that arrive at the same
 * moment are always evaluated one after the other against an up-to-date ledger.
 */
class TransactionProcessor(
    private val store: LedgerStore,
    private val parserChain: TransactionParserChain,
    private val classifier: TransactionClassifier = TransactionClassifier(),
    private val categorizer: Categorizer = Categorizer(),
    private val detector: DuplicateDetector = DuplicateDetector(),
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val clock: () -> Long = System::currentTimeMillis,
    private val newId: () -> String = { UUID.randomUUID().toString() },
) {
    private val mutex = Mutex()

    suspend fun process(raw: RawNotification, settings: EngineSettings, dryRun: Boolean = false): ProcessingResult = mutex.withLock {
        if (dryRun) execute(raw, settings, dryRun = true) else store.inTransaction { execute(raw, settings, dryRun = false) }
    }

    private suspend fun execute(raw: RawNotification, settings: EngineSettings, dryRun: Boolean): ProcessingResult {
        val now = clock()
        val source = SourceRegistry.identify(raw.packageName)
        val text = raw.combinedText()
        if (text.isBlank()) return ProcessingResult(ProcessingStatus.IGNORED_NOT_TRANSACTION)
        // A bank SMS can arrive twice: as the messaging app's notification and from the SMS inbox (live or in a history
        // scan). Its fingerprint uses the message body alone so both are recognised as one message.
        val isSms = source.type == SourceType.SMS_NOTIFICATION
        val fingerprint = if (isSms) Fingerprint.ofSms(raw.bodyText()) else Fingerprint.of(raw.packageName, text)

        val sender = if (source.type == SourceType.SMS_NOTIFICATION) Reporter.normalizeSmsSender(raw.title) else null
        val reporterId = Reporter.id(raw.packageName, sender)

        fun event(status: ProcessingStatus, linked: String? = null) =
            NotificationEvent(newId(), fingerprint, raw.key, raw.packageName, raw.postedAt, now, linked, status)

        // Identical notification text seen before. Checked in dry runs too (read-only), so previews show what's
        // already recorded. SMS look back without limit: a history scan meets messages processed months ago.
        run {
            store.findEventByFingerprint(fingerprint, if (isSms) 0L else now - REPOST_LOOKBACK_MS)?.let { previous ->
                val sameKey = previous.notificationKey != null && previous.notificationKey == raw.key
                val gap = abs(raw.postedAt - previous.postedAt)
                val linked = previous.linkedTransactionId
                when {
                    // The system re-delivered the same notification (update, listener reconnect): nothing new happened.
                    sameKey && gap <= SAME_NOTIFICATION_WINDOW_MS ->
                        return ProcessingResult(ProcessingStatus.IGNORED_REPOST, matchedExisting = linked?.let { store.getTransaction(it) })
                    // The app posted the same message twice: one transaction, log the prevented duplicate.
                    gap <= SAME_NOTIFICATION_WINDOW_MS -> {
                        if (linked != null) {
                            if (!dryRun) {
                                store.insertDuplicateEvent(
                                    DuplicateEvent(newId(), linked, null, fingerprint, reporterId, DuplicateReason.SAME_NOTIFICATION, 1.0, now, DuplicateResolution.AUTO_MERGED),
                                )
                                store.insertNotificationEvent(event(ProcessingStatus.MERGED_DUPLICATE, linked))
                            }
                            return ProcessingResult(ProcessingStatus.MERGED_DUPLICATE, matchedExisting = store.getTransaction(linked), duplicateReason = DuplicateReason.SAME_NOTIFICATION)
                        }
                        return ProcessingResult(previous.status)
                    }
                    // Same wording, later on: a separate payment that happens to read identically. Process normally.
                    else -> Unit
                }
            }
        }

        val outcome = TransactionDetector.detect(text)
        val ignoredStatus = when (outcome) {
            TransactionDetector.Outcome.TRANSACTION -> null
            TransactionDetector.Outcome.NOT_TRANSACTION -> ProcessingStatus.IGNORED_NOT_TRANSACTION
            TransactionDetector.Outcome.FAILED -> ProcessingStatus.IGNORED_FAILED
            TransactionDetector.Outcome.PENDING -> ProcessingStatus.IGNORED_PENDING
            TransactionDetector.Outcome.REQUEST -> ProcessingStatus.IGNORED_REQUEST
        }
        if (ignoredStatus != null) {
            if (!dryRun) {
                store.insertNotificationEvent(event(ignoredStatus))
                // Pending and failed payments never reach the ledger, but are kept track of so a payment that was
                // pending and never confirmed isn't silently lost.
                when (outcome) {
                    TransactionDetector.Outcome.PENDING -> notePending(raw, source, text, settings, now)
                    TransactionDetector.Outcome.FAILED -> settleFailed(raw, source, text, now)
                    else -> Unit
                }
            }
            return ProcessingResult(ignoredStatus)
        }

        val parsed = parserChain.parse(raw, source, text)
        if (parsed == null) {
            if (!dryRun) store.insertNotificationEvent(event(ProcessingStatus.IGNORED_UNPARSEABLE))
            return ProcessingResult(ProcessingStatus.IGNORED_UNPARSEABLE)
        }

        // Accounts seen often in the user's own messages also count as theirs when a transfer names two of them.
        val identity = settings.selfIdentity.let { id ->
            val own = runCatching { store.ownAccountSuffixes(OWN_ACCOUNT_MIN_ENTRIES) }.getOrDefault(emptySet())
            if (own.isEmpty()) id else id.copy(accountSuffixes = id.accountSuffixes + own)
        }
        val type = classifier.classify(parsed, text, identity)
        val (occurredAt, timeSource) = resolveTime(parsed, raw.postedAt)
        val confidence = ConfidenceScorer.score(parsed, type, source.type)
        val level = ConfidenceScorer.level(confidence)
        // An ATM's machine code ("ATM S1ANMU23") isn't a merchant: cash withdrawals show as "Cash withdrawal".
        val rules = store.merchantRules()
        val vpa = parsed.counterpartyVpa?.lowercase()?.takeIf { type != TransactionType.CASH_WITHDRAWAL }
        val merchantName = parsed.merchant?.takeUnless { type == TransactionType.CASH_WITHDRAWAL && Regex("(?i)\\batm\\b|\\d").containsMatchIn(it) }
        // Who was paid: a name the user gave this UPI ID, else a recognised business, else the name as written.
        val learnedName = vpa?.let { v -> rules.firstOrNull { it.userDefined && it.merchantPattern == Categorizer.vpaPattern(v) }?.displayName }
        val brand = if (type == TransactionType.CASH_WITHDRAWAL) null else MerchantResolver.resolve(merchantName, vpa)
        val displayMerchant = learnedName ?: brand ?: merchantName?.let(MerchantExtractor::prettify)
        val merchantKey = MerchantNormalizer.key(learnedName ?: brand ?: merchantName ?: vpa)

        val candidate = TransactionCandidate(
            amountMinor = parsed.amountMinor,
            currency = parsed.currency,
            type = type,
            direction = parsed.direction,
            merchant = displayMerchant,
            merchantKey = merchantKey,
            reference = parsed.reference,
            accountHint = parsed.accountHint,
            paymentMethod = parsed.paymentMethod,
            occurredAt = occurredAt,
            timeSource = timeSource,
            sourcePackage = raw.packageName,
            sourceSender = sender,
            sourceType = source.type,
            originalText = if (settings.storeOriginalText) text else null,
            confidence = confidence,
            confidenceLevel = level,
            fingerprint = fingerprint,
            notificationKey = raw.key,
            paymentApp = PaymentApps.fromPackage(raw.packageName),
            counterpartyVpa = vpa,
        )

        // A payment that was reported as pending earlier. If the user already added it, this confirms that entry.
        val pending = PendingMatcher.find(store.unsettledPending(occurredAt - PENDING_LOOKBACK_MS), candidate.observed())
        val addedEarlier = pending?.takeIf { it.state == PendingState.ADDED }?.transactionId?.let { store.getTransaction(it) }

        // --- De-duplication ---
        val verdict = sameNotificationMatch(raw, candidate, fingerprint, now)
            ?: addedEarlier?.let { DuplicateVerdict.Duplicate(it, DuplicateReason.CONFIRMS_PENDING, 0.95) }
            ?: run {
            val referenceMatches = candidate.reference?.let { store.findByReference(it) }.orEmpty()
            val nearby = store.findByAmountBetween(candidate.amountMinor, candidate.currency, occurredAt - DAY_MS, occurredAt + DAY_MS)
            val known = withSources(referenceMatches + nearby)
            val refKnown = known.filter { k -> referenceMatches.any { it.id == k.transaction.id } }
            detector.evaluate(candidate, refKnown, known, settings.duplicateWindowMinutes)
        }

        val decision = if (settings.autoCategorize) categorizer.decide(type, merchantKey, text, rules, vpa)
        else com.pocketzero.domain.categorization.CategoryDecision(
            defaultCategory(type),
            if (Categorizer.typeCategory(type) != null) com.pocketzero.domain.categorization.DecisionMethod.TRANSACTION_TYPE else com.pocketzero.domain.categorization.DecisionMethod.FALLBACK,
        )
        val categoryId = decision.categoryId

        when (verdict) {
            is DuplicateVerdict.Duplicate -> {
                val enriched = enrich(verdict.existing, candidate, rules, now)
                val merged = if (dryRun) enriched else attachAccounts(enriched, candidate, text, now)
                if (!dryRun) {
                    if (merged != verdict.existing) store.updateTransaction(if (merged != enriched) merged.copy(updatedAt = now) else merged)
                    store.insertDuplicateEvent(
                        DuplicateEvent(newId(), verdict.existing.id, null, fingerprint, reporterId, verdict.reason, verdict.score, now, DuplicateResolution.AUTO_MERGED),
                    )
                    store.insertNotificationEvent(event(ProcessingStatus.MERGED_DUPLICATE, verdict.existing.id))
                    pending?.let { settle(it, PendingState.COMPLETED, verdict.existing.id, now) }
                }
                return ProcessingResult(ProcessingStatus.MERGED_DUPLICATE, merged, candidate, verdict.existing, verdict.reason, parsed.parserId)
            }
            is DuplicateVerdict.Probable -> {
                val tx = toTransaction(candidate, categoryId, ReviewStatus.SUGGESTED, linked = null, now).explained(decision)
                    .let { if (dryRun) it else attachAccounts(it, candidate, text, now) }
                if (!dryRun) {
                    store.insertTransaction(tx)
                    store.insertDuplicateEvent(
                        DuplicateEvent(newId(), verdict.existing.id, tx.id, fingerprint, reporterId, verdict.reason, verdict.score, now, DuplicateResolution.PENDING),
                    )
                    store.insertNotificationEvent(event(ProcessingStatus.HELD_PROBABLE_DUPLICATE, tx.id))
                    pending?.let { settle(it, PendingState.COMPLETED, tx.id, now) }
                }
                return ProcessingResult(ProcessingStatus.HELD_PROBABLE_DUPLICATE, tx, candidate, verdict.existing, verdict.reason, parsed.parserId)
            }
            DuplicateVerdict.Distinct -> Unit
        }

        var status = ConfidenceScorer.reviewStatus(level, settings.approvalMode)
        val linked = if (type == TransactionType.REFUND || type == TransactionType.REVERSAL) findOriginalForRefund(candidate) else null

        val nearbyForTransfer = withSources(
            store.findByAmountBetween(candidate.amountMinor, candidate.currency, occurredAt - settings.duplicateWindowMinutes * 60_000L, occurredAt + settings.duplicateWindowMinutes * 60_000L),
        )
        val suspectedTransfer = detector.suspectSelfTransfer(candidate, nearbyForTransfer, settings.duplicateWindowMinutes)
        if (suspectedTransfer != null && status == ReviewStatus.CONFIRMED) status = ReviewStatus.NEEDS_REVIEW

        val tx = toTransaction(candidate, categoryId, status, linked?.id, now).explained(decision)
            .let { if (dryRun) it else attachAccounts(it, candidate, text, now) }
        val resultStatus = if (status == ReviewStatus.SUGGESTED) ProcessingStatus.SUGGESTED_LOW_CONFIDENCE else ProcessingStatus.RECORDED
        if (!dryRun) {
            store.insertTransaction(tx)
            if (suspectedTransfer != null) {
                store.insertDuplicateEvent(
                    DuplicateEvent(newId(), suspectedTransfer.id, tx.id, fingerprint, reporterId, DuplicateReason.SELF_TRANSFER_SUSPECTED, 0.6, now, DuplicateResolution.PENDING),
                )
            }
            store.insertNotificationEvent(event(resultStatus, tx.id))
            pending?.let { settle(it, PendingState.COMPLETED, tx.id, now) }
        }
        return ProcessingResult(resultStatus, tx, candidate, suspectedTransfer, if (suspectedTransfer != null) DuplicateReason.SELF_TRANSFER_SUSPECTED else null, parsed.parserId)
    }

    private fun TransactionCandidate.observed() =
        PendingMatcher.Observed(amountMinor, currency, direction, reference, merchantKey, accountHint, occurredAt)

    private suspend fun settle(p: PendingPayment, state: PendingState, transactionId: String?, now: Long) =
        store.upsertPending(p.copy(state = state, transactionId = transactionId ?: p.transactionId, resolvedAt = now))

    /**
     * Keeps the fields of a pending or scheduled payment (never the message), so it can be paired with the message
     * that confirms or cancels it, or listed if none comes. A second report of the same pending payment is not
     * kept twice, and one whose confirmation already arrived (messages out of order) is recorded as completed.
     */
    private suspend fun notePending(raw: RawNotification, source: com.pocketzero.domain.models.SourceApp, text: String, settings: EngineSettings, now: Long) {
        val parsed = parserChain.parse(raw, source, text) ?: return
        val type = classifier.classify(parsed, text, settings.selfIdentity)
        val vpa = parsed.counterpartyVpa?.lowercase()
        val brand = MerchantResolver.resolve(parsed.merchant, vpa)
        val key = MerchantNormalizer.key(brand ?: parsed.merchant ?: vpa)
        val at = raw.postedAt
        val observed = PendingMatcher.Observed(parsed.amountMinor, parsed.currency, parsed.direction, parsed.reference, key, parsed.accountHint, at)
        if (store.unsettledPending(at - DAY_MS).any { it.state == PendingState.OPEN && abs(it.observedAt - at) <= DAY_MS && PendingMatcher.samePayment(it, observed) }) return
        val p = PendingPayment(
            id = newId(), amountMinor = parsed.amountMinor, currency = parsed.currency, direction = parsed.direction, type = type,
            merchant = brand ?: parsed.merchant?.let(MerchantExtractor::prettify), merchantKey = key, reference = parsed.reference,
            accountHint = parsed.accountHint, paymentMethod = parsed.paymentMethod, counterpartyVpa = vpa,
            sourcePackage = raw.packageName, sourceSender = if (source.type == SourceType.SMS_NOTIFICATION) Reporter.normalizeSmsSender(raw.title) else null,
            sourceType = source.type, observedAt = at,
            scheduledFor = scheduledDate(text, at),
            state = PendingState.OPEN, transactionId = null, resolvedAt = null,
        )
        val confirmedAlready = store.findByAmountBetween(p.amountMinor, p.currency, at - DAY_MS, at)
            .filter { it.reviewStatus.countsInTotals }
            .firstOrNull { t ->
                PendingMatcher.samePayment(p, PendingMatcher.Observed(t.amountMinor, t.currency, t.direction ?: Direction.NONE, t.reference, t.merchantKey, t.accountHint, t.occurredAt))
            }
        store.upsertPending(if (confirmedAlready != null) p.copy(state = PendingState.COMPLETED, transactionId = confirmedAlready.id, resolvedAt = now) else p)
    }

    /** A date up to 60 days ahead that a pending or scheduled message names ("will be debited on 20-12-26"), at noon. */
    private fun scheduledDate(text: String, at: Long): Long? {
        val today = java.time.Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
        val date = DateTimeExtractor.parseDate(text, today) ?: return null
        if (!date.isAfter(today) || date.isAfter(today.plusDays(60))) return null
        return date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
    }

    /** A failure message closes the pending payment it refers to. One the user already added is left as they chose. */
    private suspend fun settleFailed(raw: RawNotification, source: com.pocketzero.domain.models.SourceApp, text: String, now: Long) {
        val parsed = parserChain.parse(raw, source, text) ?: return
        val vpa = parsed.counterpartyVpa?.lowercase()
        val key = MerchantNormalizer.key(MerchantResolver.resolve(parsed.merchant, vpa) ?: parsed.merchant ?: vpa)
        val observed = PendingMatcher.Observed(parsed.amountMinor, parsed.currency, parsed.direction, parsed.reference, key, parsed.accountHint, raw.postedAt)
        val open = store.unsettledPending(raw.postedAt - PENDING_LOOKBACK_MS).filter { it.state == PendingState.OPEN }
        PendingMatcher.find(open, observed)?.let { settle(it, PendingState.FAILED, null, now) }
    }

    private fun resolveTime(parsed: ParsedTransaction, postedAt: Long): Pair<Long, TimeSource> {
        val date = parsed.parsedDate ?: return postedAt to TimeSource.NOTIFICATION_TIME
        return when {
            parsed.parsedTimeOfDay -> date to TimeSource.PARSED_DATE_TIME
            DateTimeExtractor.sameDay(date, postedAt, zone) -> postedAt to TimeSource.NOTIFICATION_TIME
            else -> date to TimeSource.PARSED_DATE_ONLY
        }
    }

    /**
     * An edited notification (same system key, different text) about the same amount and merchant, shortly after the
     * original, is the same transaction. Conflicting references or merchants mean the app reused its notification id
     * for a new payment.
     */
    private suspend fun sameNotificationMatch(raw: RawNotification, candidate: TransactionCandidate, fingerprint: String, now: Long): DuplicateVerdict? {
        val key = raw.key ?: return null
        val events = store.findEventsByNotificationKey(key, now - EDIT_LOOKBACK_MS)
            .filter { it.fingerprint != fingerprint && abs(it.postedAt - raw.postedAt) <= EDIT_WINDOW_MS }
        for (id in events.mapNotNull { it.linkedTransactionId }.distinct()) {
            val tx = store.getTransaction(id) ?: continue
            if (tx.amountMinor != candidate.amountMinor || tx.currency != candidate.currency) continue
            if (!detector.compatible(candidate, tx)) continue
            if (tx.reference != null && candidate.reference != null && tx.reference != candidate.reference) continue
            if (tx.merchantKey != null && candidate.merchantKey != null &&
                MerchantNormalizer.similarity(tx.merchantKey, candidate.merchantKey) < 0.85
            ) continue
            return DuplicateVerdict.Duplicate(tx, DuplicateReason.SAME_NOTIFICATION, 1.0)
        }
        return null
    }

    private suspend fun withSources(transactions: List<Transaction>): List<KnownTransaction> {
        val unique = transactions.distinctBy { it.id }
        if (unique.isEmpty()) return emptyList()
        val sources = store.reportingSources(unique.map { it.id })
        return unique.map { KnownTransaction(it, sources[it.id].orEmpty() + listOfNotNull(it.reporterId)) }
    }

    /** Fill gaps in the existing entry with facts from the corroborating notification; never overwrite. */
    private fun enrich(existing: Transaction, c: TransactionCandidate, rules: List<com.pocketzero.domain.models.MerchantRule>, now: Long): Transaction {
        val merchant = existing.merchant ?: c.merchant
        val merchantKey = existing.merchantKey ?: c.merchantKey
        val decision = if (!existing.userEdited && existing.categoryId == CategoryIds.OTHERS && existing.merchantKey == null && merchantKey != null) {
            categorizer.decide(existing.type, merchantKey, null, rules)
        } else null
        val category = decision?.categoryId ?: existing.categoryId
        val status = when {
            existing.reviewStatus == ReviewStatus.NEEDS_REVIEW && c.confidenceLevel != com.pocketzero.domain.models.ConfidenceLevel.LOW -> ReviewStatus.CONFIRMED
            else -> existing.reviewStatus
        }
        val updated = existing.copy(
            merchant = merchant,
            merchantKey = merchantKey,
            categoryId = category,
            reference = existing.reference ?: c.reference,
            accountHint = existing.accountHint ?: c.accountHint,
            paymentMethod = if (existing.paymentMethod == PaymentMethod.UNKNOWN) c.paymentMethod else existing.paymentMethod,
            // A payment app that reported the same payment tells us what the user paid with.
            paymentApp = existing.paymentApp ?: c.paymentApp,
            counterpartyVpa = existing.counterpartyVpa ?: c.counterpartyVpa,
            confidence = maxOf(existing.confidence, c.confidence),
            reviewStatus = status,
            isVerified = existing.isVerified || status == ReviewStatus.CONFIRMED,
        ).let { if (decision != null && decision.categoryId != existing.categoryId) it.explained(decision) else it }
        return if (updated == existing) existing else updated.copy(updatedAt = now)
    }

    private suspend fun findOriginalForRefund(c: TransactionCandidate): Transaction? {
        if (c.reference != null) {
            store.findByReference(c.reference)
                .filter { it.type == TransactionType.EXPENSE && it.currency == c.currency && it.amountMinor >= c.amountMinor }
                .minByOrNull { abs(it.occurredAt - c.occurredAt) }
                ?.let { return it }
        }
        val lookback = if (c.type == TransactionType.REVERSAL) 7 * DAY_MS else 120 * DAY_MS
        val pool = store.findRefundCandidates(c.amountMinor, c.currency, c.occurredAt - lookback, c.occurredAt)
            .filter { it.type == TransactionType.EXPENSE }
        val byMerchant = if (c.merchantKey != null) {
            pool.filter { it.merchantKey != null && MerchantNormalizer.similarity(it.merchantKey, c.merchantKey) >= 0.85 }
        } else emptyList()
        val exactByMerchant = byMerchant.filter { it.amountMinor == c.amountMinor }
        if (exactByMerchant.isNotEmpty()) return exactByMerchant.maxBy { it.occurredAt }
        if (byMerchant.size == 1) return byMerchant.first()
        if (c.type == TransactionType.REVERSAL) {
            // A reversal returns the exact failed amount; only link when unambiguous.
            val exact = pool.filter { it.amountMinor == c.amountMinor }
            if (exact.size == 1) return exact.first()
        }
        return null
    }

    /**
     * Links the entry to the account the message came from (and, for card bills and transfers, the other account),
     * creating an account the first time one is seen and keeping the newest balance a message reported. Ids already
     * set are kept.
     */
    private suspend fun attachAccounts(t: Transaction, c: TransactionCandidate, text: String, now: Long): Transaction {
        val ev = AccountEvidenceReader.read(
            text, c.sourcePackage, c.sourceSender, c.sourceType, c.type, c.direction, c.paymentMethod, c.accountHint, c.currency, c.occurredAt,
        ) ?: return t.copy(direction = t.direction ?: c.direction.takeIf { it != Direction.NONE })
        val known = store.accounts()
        val own = AccountResolver.resolve(known, ev, newId, now)
        if (own.changed) store.upsertAccount(own.account)
        var counter = t.counterAccountId
        // A second report of a card bill or transfer from the other side names the other account.
        if (counter == null && t.accountId != null && t.accountId != own.account.id &&
            (c.type == TransactionType.CREDIT_CARD_PAYMENT || c.type == TransactionType.TRANSFER)
        ) counter = own.account.id
        if (counter == null && c.type == TransactionType.CREDIT_CARD_PAYMENT && ev.kind == AccountKind.BANK) {
            AccountEvidenceReader.paidCardSuffix(text, c.accountHint)?.let { suffix ->
                val card = AccountResolver.resolve(store.accounts(), AccountEvidence(AccountKind.CARD, null, suffix, c.currency, null, c.occurredAt), newId, now)
                if (card.changed) store.upsertAccount(card.account)
                counter = card.account.id
            }
        }
        if (counter == null && c.type == TransactionType.TRANSFER) {
            val others = AccountEvidenceReader.otherSuffixes(text, c.accountHint)
            counter = known.filter { it.id != own.account.id && it.suffix in others && !it.hidden }.singleOrNull()?.id
        }
        return t.copy(
            accountId = t.accountId ?: own.account.id,
            counterAccountId = counter,
            direction = t.direction ?: c.direction.takeIf { it != Direction.NONE },
        )
    }

    private fun Transaction.explained(d: com.pocketzero.domain.categorization.CategoryDecision) =
        copy(decisionMethod = d.method.name, decisionDetail = d.matched)

    private fun defaultCategory(type: TransactionType) = Categorizer.typeCategory(type) ?: CategoryIds.OTHERS

    private fun toTransaction(c: TransactionCandidate, categoryId: String, status: ReviewStatus, linked: String?, now: Long) = Transaction(
        id = newId(),
        amountMinor = c.amountMinor,
        currency = c.currency,
        merchant = c.merchant,
        merchantKey = c.merchantKey,
        categoryId = categoryId,
        type = c.type,
        paymentMethod = c.paymentMethod,
        occurredAt = c.occurredAt,
        timeSource = c.timeSource,
        reference = c.reference,
        accountHint = c.accountHint,
        sourcePackage = c.sourcePackage,
        sourceSender = c.sourceSender,
        sourceType = c.sourceType,
        originalText = c.originalText,
        confidence = c.confidence,
        paymentApp = c.paymentApp,
        counterpartyVpa = c.counterpartyVpa,
        isManual = false,
        isVerified = status == ReviewStatus.CONFIRMED,
        reviewStatus = status,
        isRecurring = false,
        linkedTransactionId = linked,
        notes = null,
        createdAt = now,
        updatedAt = now,
        direction = c.direction.takeIf { it != Direction.NONE },
    )

    companion object {
        const val OWN_ACCOUNT_MIN_ENTRIES = 3
        const val DAY_MS = 24 * 60 * 60 * 1000L
        const val REPOST_LOOKBACK_MS = 7 * DAY_MS
        /** How far back a confirmation looks for the pending payment it settles (scheduled ones can be weeks ahead). */
        const val PENDING_LOOKBACK_MS = 60 * DAY_MS
        const val EDIT_LOOKBACK_MS = 2 * DAY_MS
        const val EDIT_WINDOW_MS = 30 * 60 * 1000L
        const val SAME_NOTIFICATION_WINDOW_MS = 2 * 60 * 1000L
    }
}
