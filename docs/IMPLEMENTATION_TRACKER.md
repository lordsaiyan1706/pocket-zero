# Implementation tracker: financial intelligence engine

This tracker records the status of each phase of the engine brief. Each entry has one of these statuses:

- **Completed**: built and tested.
- **Partially completed**: the part described is done.
- **Not implemented**
- **Blocked**
- **Requires external configuration**

Phases follow the brief's order. When work resumes in a later session, it starts at the first item that is not
completed in the highest-priority phase.

The earlier UI stages are recorded at the end.

## Phase 1: Audit — Completed

See [ENGINE_AUDIT.md](ENGINE_AUDIT.md) for the audit, the target architecture, the policy decisions and the schema
changes.

## Phase 2: Ledger and accounting semantics — Completed

The work is in commit `d08e751`. That commit went in under the previous commit's message, "Category colours, brand
marks and payment-app badges", but its contents are the Phase 2 work.

| Feature | Status | Notes |
|---|---|---|
| Types for investment, investment proceeds, loan received and income reversed | Completed | Classifier rules, labels, filters, de-duplication direction, and the Investments and EMI & Loans categories. |
| Loan disbursal detection that does not let loan offers through | Completed | A disbursal is accepted only in the past tense, into a masked account, with no offer wording. Tests are in `LedgerSemanticsTest`. |
| Central spending rules built from settings | Completed | `AppSettings.spendingRules()`, used by Home, Insights and the merchant pages. |
| Count investments setting | Completed | Settings → Processing. Off by default. |
| Payments to people filed under Transfers are not spending | Completed | Scenario 2. |
| Consolidated cash flow (in, out, net) | Completed | `SpendingRules.cashFlow`, shown in Insights → Income vs expenses. |
| Income net of reversals | Completed | Scenario 30. |
| Gross vs net and matched vs unlinked refunds | Completed | Shown in Insights. |
| A refund restates its purchase's period | Completed | Scenario 27. |
| Estimated balance includes the new types | Completed | `observeNetFlowSince`. |
| Accounting scenario suite and report | Completed | `AccountingScenariosTest`: 38 of 38 pass. See [ACCOUNTING_SCENARIOS.md](ACCOUNTING_SCENARIOS.md). |

## Phase 3: Observations, duplicate detection and reconciliation — Partially completed

| Feature | Status | Notes |
|---|---|---|
| Observation log separate from the ledger | Completed (pre-existing) | `notification_events`. |
| Same message, same reference and cross-source de-duplication | Completed (pre-existing) | Scenarios 16 and 17. |
| Probable duplicates and suspected self-transfers held for review | Completed (pre-existing) | |
| Failed and pending messages never posted | Completed | Scenarios 10 and 18. |
| Pending message linked to its outcome | Completed | A pending or scheduled message is kept as a `pending_payments` row (amount, payee, reference, account and dates only, never the text). A later confirmation (same amount and direction, plus the same reference, payee or account, within 10 days of the due date) links the row to its entry. A failure closes it. A confirmation that came first settles it at once. Nothing is counted until confirmed. Rows with no outcome are listed under Settings → Processing → Pending payments: "It went through" adds an entry from the message's fields, and a confirmation that arrives later merges into it (`CONFIRMS_PENDING`); "Didn't go through" closes it. After 3 days with no confirmation the row is flagged. The detail screen shows "Was pending". Tests: `PendingLifecycleTest`, `PendingPaymentsDataTest`, scenarios 18, 35 and 36. Pending messages received before schema 6 kept no fields and can't be listed. |
| General relationship table (refund, reversal, transfer pair, card settlement, split) | Not implemented | Today these links are `linkedTransactionId`, `duplicate_events` and the split tables. |
| Unlinked-refund review queue | Completed | Settings → Processing → Refunds to match, also reached from the unlinked-refunds line in Insights. Each refund shows up to three earlier purchases (same currency, within 180 days, enough left unrefunded), ranked by same reference, merchant, amount and account, and labelled with the reasons. Nothing links until the user taps Link. "Not from a purchase" keeps the refund unlinked and records the choice in its edit history, so it leaves the list. Tests: `RefundMatcherTest`, `RefundsReviewTest`. |
| Transfer pair matching across two own accounts | Partially completed | Both sides are classified as transfers using the self-transfer wording and the user's account suffixes. The two sides are not yet linked to each other. |

## Phase 4: Merchant intelligence — Partially completed

| Feature | Status | Notes |
|---|---|---|
| Merchant resolver (brand from name or UPI ID evidence) | Completed (pre-existing, Stage 2) | |
| Payee UPI ID learning (name and category) | Completed (pre-existing, Stage 2) | |
| Merchant aliases table and user merge/split of merchants | Not implemented | |

## Phase 5: Hybrid categorisation and user learning — Completed

| Feature | Status | Notes |
|---|---|---|
| Staged categoriser with stored decision and explanation | Completed | `DecisionMethod`, `decisionMethod` and `decisionDetail`. |
| "Why this category?" and "how it counts" on the detail screen | Completed | `Explanations`. |
| User corrections are never overwritten | Completed | The `userEdited` flag is respected by bulk learning, enrichment, re-checks, card bill rules and duplicate enrichment. Tested in `CorrectionsTest`. |
| Edit history (audit trail) | Completed | The `transaction_history` table, shown as "Changes" on the detail screen. |
| Migration 3 → 4 with a test | Completed | Additive only. |
| Optional model hook | Completed | `CategoryModel`. It is never consulted ahead of the user's rules, is used only above its threshold, and no model ships. |

## Phase 6: Lifecycle and refunds — Partially completed

| Feature | Status | Notes |
|---|---|---|
| Automatic refund and reversal linking | Completed (pre-existing) | Scenarios 7, 8 and 9. |
| Partial and multiple refunds against one purchase | Completed | Net spending can't go below zero for the period. |
| Refund in a later period | Completed | Scenario 27. |
| Review of refunds the app couldn't link | Completed | See Phase 3. A suggestion is never applied automatically. |
| Pending → posted lifecycle | Completed | Held in `pending_payments` beside the ledger, not as a state on entries, so no total can include a pending payment. See Phase 3. |
| A failure after the user added a pending payment | Not implemented | The entry the user added is left as they chose. |

## Phase 7: Central aggregation — Completed

All screens use `InsightsCalculator` with `AppSettings.spendingRules()`. The splits adjustment, which counts only your
share, runs before aggregation (`PersonalAccounting`).

## Phase 8: Recurring — Partially completed

| Feature | Status | Notes |
|---|---|---|
| Recurring detection for spending | Completed (pre-existing) | |
| Recurring investments (SIPs) and EMIs as series | Not implemented | The detector looks at expenses only. EMIs are expenses, so they are covered. SIPs are investments, so they are not. |

## Phase 9: Insights and calendar — Completed

The spending calendar is from Stage 3. Cash flow, investments and refund matching were added in Phase 2.

## Phase 10: Optional ML extension — Partially completed

The interface and its precedence rules are complete and tested. Nothing is bundled: the base app is fully functional
without a model, and there is no download or extension manager. Shipping a model would need a training dataset that
Pocket Zero may legally use. This needs **external configuration**.

## Phase 11: Chatbot context — Not implemented

This phase depends on a reliable ledger, which Phases 2 to 7 now provide. The planned design is local tool functions
(totals for a period, a category or a merchant, the explanation for an entry) over `InsightsCalculator`, so the
assistant never computes money itself. Any language model would need either network access (which the app does not
have) or an on-device model. Either choice is a product decision: **requires external configuration**.

## Phase 12: Credit-card intelligence — Partially completed

| Feature | Status | Notes |
|---|---|---|
| Card bill detection, payee rules and the count-bills policy | Completed (pre-existing) | Scenarios 6, 28 and 32. |
| Card accounts with charges, refunds and bill payments received | Completed | Bank-side bill payments are linked to the card they paid. |
| Outstanding amount and available limit per card | Partially completed | Shown when a message reports them, with the date. They are not computed: without a statement figure to start from, a computed liability would be a guess. Statement and due-date messages are not yet read for this. |
| Card recommendations | Not implemented | Needs card reward data that Pocket Zero may use. **Requires external configuration.** |

## Phase 13: Performance, security and release — Partially completed

| Feature | Status | Notes |
|---|---|---|
| No network permission, no cloud backup, logs without content | Completed (pre-existing) | See [PRIVACY_AND_SECURITY.md](PRIVACY_AND_SECURITY.md). |
| Encrypted backups | Completed (pre-existing) | |
| Database encryption at rest (SQLCipher) | Not implemented | This would add a dependency and a key-management decision. The app relies on Android's file-based encryption and app sandbox today. |
| Aggregation benchmark (10k+ entries) | Not implemented | |
| Play Permissions Declaration (SMS) | Requires external configuration | The developer submits it in Play Console. |

## Accounts and balances — Partially completed

| Feature | Status | Notes |
|---|---|---|
| `accounts` table and migration 4 → 5 | Completed | Additive. `transactions` gains `accountId`, `counterAccountId` and `direction`. Direction is filled in by SQL where the type implies it. Tested. |
| Discovery from messages | Completed | Kind, institution (from the SMS sender or the bank/card/wallet app) and masked number. The same last digits at two banks give two accounts. A payment app's report without an account is filled in when the bank's SMS for the same payment merges. |
| Reported balances | Completed | Available balance, available limit and outstanding, read only from wording that says what the figure is. The newest message wins: an older message read during a history scan never replaces a newer balance. Two different figures in one message are both ignored. |
| Earlier entries linked to accounts | Completed | `DataMaintenance.linkAccounts`, run at start-up. It is idempotent and works from stored evidence only. It doesn't take balances from old messages. |
| Transfer direction and the other account | Completed | A card bill paid from a bank is linked to the card. A transfer naming two of the user's accounts is linked to both. |
| The user's established accounts help recognise transfers | Completed | Only visible accounts with at least 3 entries count. A number seen once is never assumed to be the user's. |
| Accounts screen and account detail | Completed | Settings → Money → Accounts. The detail screen shows the reported balance with its date, this month's money in and out (for cards: charges, refunds and payments), and entries. The user can rename, change the kind, or hide an account. The transaction detail links to its account. |
| Backup and restore of accounts | Completed | |
| Estimated running balance per account | Not implemented, by design | It would need every movement to be captured. Only reported balances are shown. |
| Cash as an account (manual cash entries) | Not implemented | Manual entries aren't yet assigned to accounts. |
| Merging two accounts the user knows are the same | Not implemented | For example, a debit card number and its bank account. Hiding one is the workaround. |

## Earlier UI stages

| Stage | Status |
|---|---|
| 1 SMS | Completed |
| 2 Smarter transactions | Completed (`9eefaa2`) |
| 3 Spending calendar | Completed (`33616e1`) |
| 4 Category colours and marks | Completed (`51df4a3`) |
| 5 Tactility and motion | Not implemented: paused for the engine work |
