# Pocket Zero

**Spend normally. Everything gets tracked.**

Pocket Zero is a minimal, privacy-first Android expense tracker. It reads the payment notifications your UPI, bank,
card, wallet and messaging apps already post, extracts the transaction, removes duplicates and keeps a clean ledger.
You open the app to see where your money went, not to type in every coffee.

The look is clean and minimal: black and white, a serif display face for the big figures and headings, a plain sans
for everything else, thin line icons, simple bars, and red and green used sparingly. It uses the device's own serif and
sans fonts, so no font files are bundled.

| Home | Insights | Activity | Onboarding |
|---|---|---|---|
| ![](docs/screenshots/home.png) | ![](docs/screenshots/insights.png) | ![](docs/screenshots/activity_rows.png) | ![](docs/screenshots/onboarding.png) |

*Screenshots are rendered from the real Compose screens by `ScreenRenderTest` (Robolectric).*

## What it does

- **Automatic capture.** A `NotificationListenerService` reads notifications from the sources you enable.
  Bank SMS are read through your messaging app's notification. Optionally, with SMS permission, Pocket Zero also reads
  past bank SMS to fill in your history (reviewed before import) and new ones as they arrive. See [docs/SMS.md](docs/SMS.md).
- **Layered parsing.** Source-specific rules, then a generic regex parser, then a fallback parser.
  Low-confidence results are never confirmed automatically. Missing fields stay empty and nothing is invented.
- **Classification.** Expense, income, refund, reversal, transfer, cash withdrawal and credit-card bill payment.
  Transfers and card bill payments are kept out of spending, so card purchases aren't counted twice.
- **Duplicate detection.** One payment reported by Google Pay, a bank SMS and the bank app is recorded once.
  The checks include matching references (UTR, UPI ref), the same notification delivered twice, and edited notifications.
  Cross-app matches are scored on time, merchant, account and payment method.
  An app reporting two equal payments is treated as two payments.
  Uncertain matches are held for review, and every decision is logged.
- **Offline categorisation.** A built-in merchant map, keyword rules and rules learned from your corrections.
- **Who, how and with what.** Registered company names and gateway UPI IDs resolve to the brand ("BUNDL TECHNOLOGIES",
  "swiggy.rzp@hdfcbank" → Swiggy) from a curated list; anything else keeps the name the bank printed. Payment method
  (UPI, card, …) and the app paid with (Google Pay, PhonePe, …) are kept apart from the category, and the app is only
  recorded when that app itself reported the payment. Naming or recategorising a UPI payee teaches it for that UPI ID.
  Activity filters by payment method and by app.
- **Insights.** Monthly trend, categories, top merchants, daily average, highest day, income versus expenses,
  recurring payments and short factual observations. There is no financial advice.
- **Splits.** Groups and friends, with equal, exact, percentage or share splits and one or several payers.
  Balances are calculated per member, debts can be simplified, and settlements can be partial or full and undone.
  Any detected payment can be split with one tap. Only your share counts as your spending. See [docs/SPLITS.md](docs/SPLITS.md).
- **Manual entry.** A bottom sheet with a numeric keypad and merchant-based category suggestions.
- **Privacy.** Data stays on the device, there are no accounts or analytics, and Android backup is disabled.
  Exports can be encrypted (AES-256-GCM). Raw notification text is retained for a period you set, and an optional app lock is available.

## Build

Requirements: JDK 17+, Android SDK 35.

```bash
./gradlew :app:assembleDebug
```

```bash
./gradlew :app:testDebugUnitTest
```

Rendered screens land in `app/build/screens/` after the tests run.

## Project layout

```
app/src/main/java/com/pocketzero/
  domain/         Pure Kotlin. No Android imports. Fully unit tested.
    models/         Transaction, candidates, enums, Money (minor units)
    parsers/        Detector, amount/reference/account/date/merchant extractors, layered parsers, rules, sources
    classification/ Type classifier (extensible rule list), confidence scoring
    deduplication/  DuplicateDetector
    categorization/ Merchant normaliser, default categories, built-in merchant map, Categorizer
    recurring/      RecurringDetector
    insights/       InsightsCalculator
    engine/         TransactionProcessor (the pipeline) and the LedgerStore port
  data/           Room entities, DAOs, mappers, repositories, DataStore settings, backup, retention worker
  notification/   Listener service, extractor, ordered ingestion queue, access helpers, live status
  presentation/   Compose screens and ViewModels: home, activity, detail, add, insights, settings, onboarding
  di/             Hilt modules
```

See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for the pipeline, the de-duplication rules and the implementation plan.
See [docs/PLAY_STORE.md](docs/PLAY_STORE.md) for policy and release notes.
See [docs/STATEMENT_IMPORT.md](docs/STATEMENT_IMPORT.md) for importing bank statements (developer option).
See [docs/SHARED_SPLITS.md](docs/SHARED_SPLITS.md) for the Supabase backend for shared groups (in progress; the app does not use it yet).
