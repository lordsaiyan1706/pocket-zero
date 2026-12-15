package com.pocketzero.data.database

import com.pocketzero.data.entities.AccountEntity
import com.pocketzero.data.entities.CategoryEntity
import com.pocketzero.data.entities.DuplicateEventEntity
import com.pocketzero.data.entities.MerchantRuleEntity
import com.pocketzero.data.entities.NotificationEventEntity
import com.pocketzero.data.entities.TransactionEntity
import com.pocketzero.domain.models.Category
import com.pocketzero.domain.models.DuplicateEvent
import com.pocketzero.domain.models.MerchantRule
import com.pocketzero.domain.models.NotificationEvent
import com.pocketzero.domain.models.Transaction

fun TransactionEntity.toDomain() = Transaction(
    id = id,
    amountMinor = amountMinor,
    currency = currency,
    merchant = merchant,
    merchantKey = merchantKey,
    categoryId = categoryId,
    type = transactionType,
    paymentMethod = paymentMethod,
    occurredAt = transactionTime,
    timeSource = timeSource,
    reference = transactionReference,
    accountHint = accountHint,
    sourcePackage = sourcePackage,
    sourceSender = sourceSender,
    sourceType = sourceType,
    originalText = originalNotificationText,
    confidence = confidenceScore,
    isManual = isManuallyAdded,
    isVerified = isVerified,
    reviewStatus = reviewStatus,
    isRecurring = isRecurring,
    linkedTransactionId = linkedTransactionId,
    notes = notes,
    createdAt = createdAt,
    updatedAt = updatedAt,
    paymentApp = paymentApp,
    counterpartyVpa = counterpartyVpa,
    userEdited = userEdited,
    decisionMethod = decisionMethod,
    decisionDetail = decisionDetail,
    accountId = accountId,
    counterAccountId = counterAccountId,
    direction = direction,
)

fun Transaction.toEntity() = TransactionEntity(
    id = id,
    amountMinor = amountMinor,
    currency = currency,
    merchant = merchant,
    merchantKey = merchantKey,
    categoryId = categoryId,
    transactionType = type,
    paymentMethod = paymentMethod,
    transactionTime = occurredAt,
    timeSource = timeSource,
    transactionReference = reference,
    accountHint = accountHint,
    sourcePackage = sourcePackage,
    sourceSender = sourceSender,
    sourceType = sourceType,
    originalNotificationText = originalText,
    confidenceScore = confidence,
    isManuallyAdded = isManual,
    isVerified = isVerified,
    reviewStatus = reviewStatus,
    isRecurring = isRecurring,
    linkedTransactionId = linkedTransactionId,
    notes = notes,
    createdAt = createdAt,
    updatedAt = updatedAt,
    paymentApp = paymentApp,
    counterpartyVpa = counterpartyVpa,
    userEdited = userEdited,
    decisionMethod = decisionMethod,
    decisionDetail = decisionDetail,
    accountId = accountId,
    counterAccountId = counterAccountId,
    direction = direction,
)

fun NotificationEventEntity.toDomain() = NotificationEvent(id, notificationFingerprint, notificationKey, sourcePackage, postedAt, receivedAt, linkedTransactionId, processingStatus)
fun NotificationEvent.toEntity() = NotificationEventEntity(id, fingerprint, notificationKey, sourcePackage, postedAt, receivedAt, linkedTransactionId, status)

fun DuplicateEventEntity.toDomain() = DuplicateEvent(id, existingTransactionId, incomingTransactionId, incomingFingerprint, incomingSource, matchReason, confidenceScore, detectedAt, resolutionStatus)
fun DuplicateEvent.toEntity() = DuplicateEventEntity(id, existingTransactionId, incomingTransactionId, incomingFingerprint, incomingSource, matchReason, confidence, detectedAt, resolution)

fun CategoryEntity.toDomain() = Category(id, name, icon, categoryType, isDefault, sortOrder)
fun Category.toEntity() = CategoryEntity(id, name, icon, type, isDefault, sortOrder)

fun MerchantRuleEntity.toDomain() = MerchantRule(id, merchantPattern, categoryId, userDefined, updatedAt, displayName)
fun MerchantRule.toEntity() = MerchantRuleEntity(id, merchantPattern, categoryId, userDefined, updatedAt, displayName)

fun AccountEntity.toDomain() = com.pocketzero.domain.accounts.Account(
    id = id,
    kind = com.pocketzero.domain.accounts.AccountKind.entries.firstOrNull { it.name == kind } ?: com.pocketzero.domain.accounts.AccountKind.BANK,
    institution = institution, suffix = suffix, name = name, currency = currency,
    reportedBalanceMinor = reportedBalanceMinor,
    reportedBalanceKind = com.pocketzero.domain.accounts.BalanceKind.entries.firstOrNull { it.name == reportedBalanceKind },
    balanceReportedAt = balanceReportedAt, hidden = hidden, createdAt = createdAt, updatedAt = updatedAt,
)

fun com.pocketzero.domain.accounts.Account.toEntity() = AccountEntity(
    id, kind.name, institution, suffix, name, currency, reportedBalanceMinor, reportedBalanceKind?.name, balanceReportedAt, hidden, createdAt, updatedAt,
)

private inline fun <reified E : Enum<E>> enumNamed(name: String?, fallback: E): E = enumValues<E>().firstOrNull { it.name == name } ?: fallback

fun com.pocketzero.data.entities.PendingPaymentEntity.toDomain() = com.pocketzero.domain.ledger.PendingPayment(
    id = id, amountMinor = amountMinor, currency = currency,
    direction = enumNamed(direction, com.pocketzero.domain.models.Direction.NONE),
    type = enumNamed(type, com.pocketzero.domain.models.TransactionType.EXPENSE),
    merchant = merchant, merchantKey = merchantKey, reference = reference, accountHint = accountHint,
    paymentMethod = enumNamed(paymentMethod, com.pocketzero.domain.models.PaymentMethod.UNKNOWN),
    counterpartyVpa = counterpartyVpa, sourcePackage = sourcePackage, sourceSender = sourceSender,
    sourceType = enumNamed(sourceType, com.pocketzero.domain.models.SourceType.SMS_NOTIFICATION),
    observedAt = observedAt, scheduledFor = scheduledFor,
    state = enumNamed(state, com.pocketzero.domain.ledger.PendingState.OPEN),
    transactionId = transactionId, resolvedAt = resolvedAt,
)

fun com.pocketzero.domain.ledger.PendingPayment.toEntity() = com.pocketzero.data.entities.PendingPaymentEntity(
    id, amountMinor, currency, direction.name, type.name, merchant, merchantKey, reference, accountHint, paymentMethod.name, counterpartyVpa,
    sourcePackage, sourceSender, sourceType.name, observedAt, scheduledFor, state.name, transactionId, resolvedAt,
)
