# Privacy and security

Pocket Zero processes financial messages on the phone and nowhere else. This page lists what is read, what is
stored, and what never leaves the device. Each statement here can be checked in the source.

## What is read

- **Notifications**, only from the sources the user enables (Settings → Notification sources), through Android's
  notification listener. Reading notifications does not give access to bank accounts. Pocket Zero sees only what a
  notification says, and it can miss payments that never produced a notification.
- **SMS**, only after the user allows it. Bank SMS arrive live through the receiver. Past SMS are read only when the
  user starts a history scan.
- **Statement files** the user picks.

## What is stored, on the device only

- **Ledger entries:**
  - amount, date, payee, category and type;
  - payment method, reference and masked account hint;
  - the reporting app;
  - how the category was decided;
  - whether the user corrected the entry;
  - the history of changes to the entry.
- **The original message text**, kept so the user can see what was understood. It is cleared after the retention
  period the user sets, or never stored if the user turns that off (Settings → Your data).
- **Observations.** For each message received, a SHA-256 fingerprint and its outcome are kept. The message text is
  not kept there. Observations are deleted after a fixed period.
- **Pending payments.** For a message that called a payment pending or scheduled: the amount, payee, reference,
  masked account digits and dates read from it, and whether it later completed or failed. The message text is not
  kept there.
- **Learned rules.** These are payee and UPI ID names and categories the user taught.
- **Accounts.** For each account: the bank or issuer name, the masked last digits as the message printed them, and the
  latest balance a message reported, with its date. Full account numbers are never seen or stored.

## What never happens

- **No network access.** The app does not request the INTERNET permission, so it cannot send anything anywhere. The
  Shared Splits backend described in [SHARED_SPLITS.md](SHARED_SPLITS.md) is not connected to the app.
- **No cloud backup** (`allowBackup="false"`, `fullBackupContent="false"`). Backups are files the user exports, and
  they can be encrypted with a password.
- **No message content in logs.** Production logs record only an outcome status or an exception class name.
- **No model or AI service** sees messages. The optional category model interface runs on the device, and no model
  ships.

## Accuracy safeguards

- Merchants, balances and insights are never invented:
  - A brand name or mark appears only when the message or the user names it.
  - A balance appears only from a starting balance the user entered.
- Ambiguous messages are kept for review instead of being dropped or counted silently.
- Corrections the user makes are never overwritten by automatic processing.

## Not yet done

The database is not encrypted beyond Android's own file-based encryption. See
[IMPLEMENTATION_TRACKER.md](IMPLEMENTATION_TRACKER.md).
