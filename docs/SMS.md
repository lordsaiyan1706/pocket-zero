# Bank SMS

Optional. Settings → Automation → **Bank SMS**, or the "Fill in your history from bank SMS" card on Home.

## Privacy

- A disclosure screen explains what's read before Android asks for `READ_SMS` / `RECEIVE_SMS`.
- Only **business senders** (registered headers such as `AX-HDFCBK-S`) are read further. Messages from phone numbers
  (people) are skipped immediately.
- Of those, only messages that read as transactions go further; OTPs, offers, balance alerts, reminders and failed
  payments are ignored (`TransactionDetector`). Nothing else is stored; transaction text is kept only if "store original
  text" is on, like notifications.
- Everything runs on the phone. Pocket Zero has no internet permission; SMS never reach Supabase or anything else.
  Logs contain counts and statuses only.

## History scan (`sms/SmsScanner`)

1. Choose how far back (3, 6, 12 months or everything). Later scans continue from where the last one stopped
   (`smsScannedUpTo` in settings), so the whole inbox is never read twice; "Scan an earlier period" is available.
2. The inbox is read oldest first in batches of 200 (`AndroidSmsInbox`), with progress.
3. Each kept message runs through the **same `TransactionProcessor`** as notifications in a dry run (parse, classify,
   categorise, duplicate checks) and nothing is written.
4. The review shows what's new, already recorded, possibly a duplicate (unticked; importing holds it in Review) or
   unclear (added as a suggestion to confirm).
5. Import processes the chosen messages for real, oldest first, then remembers the scan position.

## Live SMS (`sms/SmsReceiver`)

With "Read new bank SMS" on, new SMS from business senders go into the same queue as notifications.

## Duplicates

- An SMS can reach Pocket Zero twice: as the messaging app's notification and directly. SMS fingerprints use the
  message body only, so both are one message (`SAME_NOTIFICATION`), whatever arrives first and however old it is.
- Against other sources (Google Pay, bank apps, statements) the usual rules apply: same bank reference, or same amount,
  compatible type, close in time and a different reporter. Two reports from the same sender are two payments.
- SMS transactions show "SMS" as the source and the sender (e.g. `HDFCBK`).
