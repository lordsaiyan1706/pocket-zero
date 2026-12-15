# Financial intelligence engine: audit and target architecture

This is the Phase 1 audit for the financial intelligence engine brief. It records what Pocket Zero already did, where
that fell short of the blueprint's accounting rules, and the target design. Progress against the target is tracked in
[IMPLEMENTATION_TRACKER.md](IMPLEMENTATION_TRACKER.md). The expected-versus-actual accounting results are in
[ACCOUNTING_SCENARIOS.md](ACCOUNTING_SCENARIOS.md).

The blueprint is a report on another app. Nothing from that app (code, data, names or assets) is used here. Only its
accounting scenarios and its layer model were taken as requirements.

## 1. What existed before this work

| Area | Existing implementation | Verdict |
|---|---|---|
| Ingestion | `TransactionNotificationListener`, `SmsReceiver`, the SMS history scanner and statement import all feed one `TransactionProcessor`, which a mutex serialises | Sound. There is a single engine and it stays that way. |
| Observation log | `notification_events` stores one row per message received: a SHA-256 fingerprint, the key, the package, posted and received times, the linked transaction and the outcome status. The text is not stored there. | It is the observation layer. It has been kept. |
| Detection | `TransactionDetector`: OTP, promotions, loan offers, bill reminders, requests, failed and pending messages are recorded as observations with an IGNORED_* status, never as ledger entries | Sound. Loan disbursals were also rejected, which was a gap (fixed). |
| Parsing | `TransactionParserChain` (app-specific rules, then a generic bank parser) and field extractors | Sound. |
| Meaning | `TransactionClassifier`, ordered rules: reversal, refund, cash, card bill, payee rules, self transfer, wallet load, identity, then direction | There was no type for investments, investment proceeds, loans or income reversals (fixed). |
| De-duplication | `DuplicateDetector`: same message, same reference, cross-source within a time window, probable duplicates held for review, and `duplicate_events` as the merge and audit log | Sound. This covers scenarios 16 and 17. |
| Refunds | The processor links a refund or reversal to its purchase by reference, by merchant and amount, or by an exact unique amount for reversals. The user can relink. | Linking was sound, but a refund reduced the month it arrived in, not the purchase month (fixed). |
| Categorisation | `Categorizer`: user rules, transaction type, known merchants, keywords, then Others | It gave no explanation of its decision. It had no extension point for an optional model (fixed). |
| Learning | Corrections create merchant and UPI ID rules and carry to earlier entries | Bulk updates could overwrite an entry the user had corrected (fixed). |
| Aggregation | `SpendingRules` and `InsightsCalculator` hold one definition of spending, used by Home, Insights and the merchant pages | Sound in design. It had no cash-flow figure, investment policy, income-reversal handling or matched-refund accounting (fixed). |
| Recurring | `RecurringDetector` | Present. It still needs review against new types (see the tracker). |
| Privacy | No INTERNET permission, no backup to the cloud, raw text retention controls, and logs that carry no content | Sound. |
| Encryption at rest | None at the database level. Backups can be encrypted with a password. | This is a gap (see the tracker). |

## 2. Accounting rules and how they are enforced

| Brief rule | Where it is enforced |
|---|---|
| The ledger is the single source of truth | Every total comes from `transactions` through `InsightsCalculator` with `SpendingRules` built from settings by `AppSettings.spendingRules()`. No screen computes its own totals. |
| AI is never authoritative | The optional `CategoryModel` runs after the user's rules, the transaction type and known merchants, and only above a confidence threshold. Its result is recorded as `MODEL` and the user can change it. It never sets a type, an amount or a link. |
| Duplicate observations are counted once | Observations go to `notification_events` and merges to `duplicate_events`. A ledger row is created only for a distinct event. |
| Failed and pending messages are never posted spending | The detector records them as observations only. A later success message posts the transaction once (scenario 18). Pending ones are kept aside in `pending_payments` and linked to that entry, or closed by a failure (scenario 36). |
| Own-account transfers are not spending | `TRANSFER` (self-transfer wording, the user's identity, cash deposits and wallet loads) is not spending and has zero consolidated cash flow. |
| A card bill is not a second purchase | `CREDIT_CARD_PAYMENT` is excluded by default. If the user chooses to count bills, card purchases and card refunds are excluded instead (scenario 32). |
| Refunds are linked | Linking happens automatically, and the user can relink. A linked refund nets against its purchase in the purchase's period, while its cash counts on the day it arrived (scenario 27). |
| Gross and net spending are separate | `PeriodSummary` keeps `grossExpenseMinor`, `refundsMinor`, matched and unlinked refunds, and `spentMinor` (net). |
| Income, transfers, refunds and investment proceeds are distinct | These are separate types. Income is `INCOME` minus `INCOME_REVERSAL`. Refunds, investment proceeds and loans received are money in but not income. |
| User corrections are preserved | `userEdited` is set when the user changes an entry's category, type, amount, payee or date. Learning, history enrichment, re-checks, card bill rules and enrichment from duplicates all skip such entries. Every change is written to `transaction_history`. |
| Categorisation is explainable | `decisionMethod` and `decisionDetail` are stored for every automatic decision. The detail screen shows "why this category" and how the entry counts. |
| No fabricated balances, merchants or insights | Balances exist only from a starting balance the user entered. Merchants come only from message evidence or the user. Brand marks appear only for recognised names. |
| Base app works without ML | No model ships. `Categorizer(model = null)` is the default. |
| Ambiguous entries are never silently discarded | Low-confidence entries are kept as SUGGESTED, and probable duplicates and suspected self-transfers are held for review. Unlinked refunds are counted, reported and listed for review. |
| No destructive changes without migrations | Room uses explicit migrations only, with no destructive fallback. Migration 3 to 4 is additive and has a test. |

## 3. Deliberate policy choices

- **Payments to a person** stay spending by default. Many shops in India take payment on a personal UPI ID, so
  dropping these silently would under-count spending. When the user files a person under Transfers, every payment to
  that UPI ID becomes money out but not spending. Splits and settlements handle shared costs (scenarios 2 and 2b).
- **Cash withdrawals** count as spending by default, because most people never log cash purchases. Settings, Count
  cash withdrawals, switches to the blueprint's model: the withdrawal is a transfer and cash purchases are entered by
  hand (scenarios 11, 11b and 24).
- **Investments** are not spending by default. Settings, Count investments, changes that (scenarios 22 and 31).
- **EMI** is spending in the EMI & Loans category. Most bank messages don't split principal from interest, so neither
  does Pocket Zero.
- **Cashback** is income. It is not a refund of a specific purchase.
- **Cash deposit** is a transfer from cash the user already holds (scenario 12).

## 4. Target architecture

```
Sources            notification listener · SMS receiver · SMS history scan · statement import · manual entry
   │
Observations       notification_events (fingerprint, key, source, times, outcome, linked event)
   │
Decision services  detector → parser chain → classifier (type) → confidence → duplicate detector
                   → categorizer (decision + explanation) → refund linker → self-transfer suspicion
   │
Canonical ledger   transactions (+ userEdited, decisionMethod, decisionDetail)
                   transaction_history (audit trail)    duplicate_events (merges and reviews)
   │
Reconciliation     linkedTransactionId (refund → purchase) · duplicate_events · split/settlement links
   │
Aggregation        SpendingRules (from settings) → InsightsCalculator → PeriodSummary
                   (gross, refunds matched/unlinked, net, income net of reversals, cash in/out, invested)
   │
Presentation       Home · Activity · Insights · calendar · merchant pages · detail ("why", history)
```

Accounts (schema version 5) sit beside the ledger. Each entry has `accountId`, `counterAccountId` and `direction`.
Accounts keep only the latest balance a message reported. Still to come (see the tracker): a general relationship
table to replace the single `linkedTransactionId`. Refunds the processor couldn't link go to a review list
(`RefundMatcher` suggests, the user decides). Pending and scheduled payments (schema version 6) are held in
`pending_payments` until a message confirms or cancels them. Any left without an outcome are listed for the user,
so a payment that was pending and never confirmed is not silently lost (scenario 35).

## 5. Schema changes

Version 4 (`Migrations.MIGRATION_3_4`, additive):

- `transactions.userEdited INTEGER NOT NULL DEFAULT 0`. Manual entries are set to 1 during the migration.
- `transactions.decisionMethod TEXT` and `transactions.decisionDetail TEXT`. These are null for entries recorded
  before version 4, which are explained as "recorded before Pocket Zero kept explanations".
- `transaction_history(id, transactionId → transactions ON DELETE CASCADE, field, oldValue, newValue, actor,
  changedAt)`, indexed on `transactionId`.

Backups carry the three new columns. Older backup files restore with their defaults. History is not part of backups.

Version 5 (`Migrations.MIGRATION_4_5`, additive):

- `accounts(id, kind, institution, suffix, name, currency, reportedBalanceMinor, reportedBalanceKind,
  balanceReportedAt, hidden, createdAt, updatedAt)`, indexed on `suffix`.
- `transactions.accountId`, `transactions.counterAccountId` and `transactions.direction`, indexed on `accountId`.
  Direction is set in SQL only where the type implies it. Accounts are linked afterwards from stored evidence.
- Backups include accounts and the new columns.

Version 6 (`Migrations.MIGRATION_5_6`, additive):

- `pending_payments(id, amountMinor, currency, direction, type, merchant, merchantKey, reference, accountHint,
  paymentMethod, counterpartyVpa, sourcePackage, sourceSender, sourceType, observedAt, scheduledFor, state,
  transactionId, resolvedAt)`, indexed on `state` and `transactionId`. Nothing is backfilled: pending messages
  received before version 6 kept only a fingerprint.
- Backups include pending payments.
