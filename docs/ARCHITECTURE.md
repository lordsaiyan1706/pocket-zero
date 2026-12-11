# Architecture and implementation plan

## Starting point

The repository was empty. The app was built from scratch in phases, and each phase was committed as a compiling, tested state.

## Stack

Kotlin, Jetpack Compose (Material 3 heavily restyled), Room, Paging 3, Coroutines/Flow, Hilt, DataStore, WorkManager,
kotlinx.serialization and AndroidX Biometric. Min SDK 26, target SDK 35.

## Layers

| Layer | Responsibility | Android? |
|---|---|---|
| `domain` | Parsing, classification, confidence, de-duplication, categorisation, recurring detection, insights | No. Pure JVM. |
| `data` | Room schema, DAOs, repositories, settings, backup/export, retention | Yes |
| `notification` | Listener service, extraction from `StatusBarNotification`, ordered queue, self-test | Yes |
| `presentation` | Compose UI and ViewModels. No parsing or business rules here. | Yes |

The engine talks to storage only through the `LedgerStore` interface. Room implements it in production
(`RoomLedgerStore`), and an in-memory fake implements it in tests.

## Notification pipeline (`TransactionProcessor`)

```
Notification posted
 → structural filter (group summaries, ongoing, progress, own app except self-test)
 → source enabled? automation on?                     (NotificationIngestor, one ordered queue)
 → extract text (messaging-style: one item per message, each with its own timestamp)
 → fingerprint (SHA-256 of package + normalised text)
     same key & ≤2 min  → re-delivery, ignored silently
     other key & ≤2 min → duplicate post, merged and logged
 → TransactionDetector: TRANSACTION / NOT_TRANSACTION / FAILED / PENDING / REQUEST
     (OTPs, collect requests, failed and pending payments, mandates, statements and promotions are rejected)
 → parser chain: source rules → generic regex → fallback
 → classify type → resolve time (parsed date/time, or notification time; never invented)
 → confidence score (additive, from fields actually extracted)
 → de-duplicate (edit of same notification → reference → cross-source scoring)
 → categorise → link refunds → flag suspected self-transfers
 → persist (one DB transaction) per approval mode
```

Processing is serialised with a mutex inside one database transaction. Two notifications for the same payment
that arrive together are therefore evaluated one after the other.

On listener (re)connect, the currently visible notifications from the last 24 hours are re-scanned to catch payments
missed while the process was dead. The fingerprints make that idempotent. WorkManager is used only for daily retention,
never for capture.

## Confidence and review

The score is additive. The base depends on the parser layer, and points are added for reference, merchant, account,
known source, payment method and date. It is penalised for ambiguous amounts, and capped when the direction or type
is unknown or the fallback parser was used.

| Level | Careful | Balanced (default) | Hands-off |
|---|---|---|---|
| High (≥ 0.75) | Confirmed | Confirmed | Confirmed |
| Medium (≥ 0.5) | Suggested | Counted, flagged | Confirmed |
| Low | Suggested | Suggested | Suggested |

*Suggested* entries are excluded from every total until the user accepts them.

## Duplicate detection (`DuplicateDetector`)

1. **Same notification edited:** same system key, different text, same amount and merchant, within 30 minutes. Merged.
2. **Reference:** the same UTR or UPI ref with a compatible meaning is merged. A refund quoting the original
   reference is *not* a duplicate; it is linked as a refund instead.
3. **Cross-source scoring:** applies to the same amount and currency, compatible meaning, and within the window
   (default 15 minutes, or the same day when one side has only a date).
   - Hard stops: different references, different accounts (except the two legs of a transfer), or the same reporter.
   - The base score is 0.6.
   - Time proximity adds up to +0.2.
   - Merchant similarity adds +0.2, or subtracts 0.4 when merchants clearly differ.
   - A matching account adds +0.1.
   - A payment method adds ±, and a matching type in money-movement pairs adds +0.15.
   - A score of ≥ 0.85 merges, ≥ 0.6 holds the entry for review, and anything lower keeps it separate.
4. **One report per reporter:** a reporter is an app, or an app plus SMS sender. Each existing entry absorbs at most one
   notification per reporter. Two genuine ₹100 payments, each confirmed by a bank SMS, therefore stay two entries.
5. **Manual entries** are never merged automatically; a match is only suggested.
6. **Suspected self-transfer:** a debit and a credit of the same amount from different accounts within the window
   are flagged for review. If the user lists their own names, UPI IDs or account digits, these are classified as
   transfers automatically.

Every merge, hold and decision is written to `duplicate_events` and shown in Settings → Duplicate detection.

## Database

Tables: `transactions`, `notification_events` (fingerprints only, no text), `categories`, `merchant_rules`,
`duplicate_events`. Indexes cover the time, amount, reference, merchant and review lookups.
The schema is exported to `app/schemas`. Migrations are explicit (`PocketZeroDatabase.MIGRATIONS`), and destructive
fallback is never enabled.

Field notes against the original brief:
- Amounts are stored as `amountMinor` (paise or cents, `Long`) to avoid floating-point errors.
- `transactionTime` (epoch millis) plus `timeSource` replace the separate date and time columns. `timeSource`
  records whether the time of day is known.
- `reviewStatus` complements `isVerified`.
- `sourceSender` and `merchantKey` were added for de-duplication.

## Phases

| Phase | Scope | Status |
|---|---|---|
| 1. Foundation | Architecture, design system, navigation, Room, Home, manual entry, Activity | Done |
| 2. Automation | Listener, permission onboarding, source identification, parsers, insertion, status UI | Done |
| 3. Intelligent processing | De-duplication, confidence, classification, categorisation, refunds and transfers | Done |
| 4. Insights | Monthly analytics, categories, trends, recurring detection | Done |
| 5. Polish | Animations, accessibility labels, edge cases, tests, privacy review, Play readiness notes | Done (see open items) |

## Testing

- `ParsingPipelineTest`: 27 real-world notification formats from UPI apps, bank SMS (HDFC, ICICI, Axis, SBI),
  cards, wallets, refunds, reversals, ATM, salary, international spends, and things that must not be recorded.
- `DuplicateScenariosTest`: the 7 required scenarios plus edits, late bank alerts, conflicting references,
  ambiguous matches, low-confidence and failed-then-retried payments, checked against monthly spending totals.
- `RoomPipelineTest` (Robolectric): the same engine on the real Room schema, filter SQL, learned categories,
  duplicate resolution, encrypted backup round trip and retention.
- `ScreenRenderTest` (Robolectric, native graphics): renders the main screens to PNG and smoke-tests composition.
- The developer **notification simulator** (Settings → About → tap version 7 times; always shown in debug builds)
  runs any text through the live pipeline as a dry run or an insert.

## Known limits and open items

- The notification formats are modelled on common Indian bank and UPI wording. Real-world variants will need new
  `ParsingRule`s; collecting anonymised failures from simulator runs is the intended workflow.
- Not yet tested on physical devices or OEM battery managers (no device or emulator was available in the build
  environment). The listener follows the platform contract, and the app asks users to exempt it when captures go missing.
- Direct SMS reading is deliberately not implemented. If ever added, it must be a separate, optional
  capability that passes Google Play's SMS and Call Log policy review.
- Dependency versions are pinned to stable releases known to work together. Lint lists newer versions to evaluate.
