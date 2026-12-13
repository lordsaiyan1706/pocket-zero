# Bank statement import (developer option)

Imports transactions from a statement downloaded from net banking. It's off by default.

**Turn it on:** Settings → tap **Version** seven times (developer tools) → **Bank statement import**. The row
**Import bank statement** then appears under **Your data**. In debug builds the developer section is always shown.

## Files

| File | Support |
|---|---|
| CSV, tab-separated, semicolon or pipe-delimited text (e.g. HDFC "Delimited") | Yes, delimiter detected |
| Excel `.xlsx` | Yes (first sheet; Excel dates understood) |
| `.xls` that is really an HTML table (several banks) | Yes |
| Old binary `.xls` | No: open and save as `.xlsx` or `.csv` first |
| PDF | No: download Excel or CSV instead |

The file is read on the phone; nothing is uploaded (the app has no internet permission).

## How rows are read

- The header row is found by its column names (title lines above it are skipped). Recognised: transaction/value
  date, narration/description/particulars/remarks, withdrawal/debit and deposit/credit, or a single amount with an
  optional Dr/Cr column, plus reference/cheque number.
- Dates in common Indian formats (`01/04/25`, `01-Apr-2025`, `1 Apr 2025`, `2025-04-01`, with or without time),
  month-first files detected, Excel serial dates. Amounts with Indian grouping, `₹`/`Rs`, `Dr`/`Cr`, brackets or minus.
- Wrapped descriptions (continued on the next line) are joined. Opening balance, totals and footer lines are skipped.
- If the columns aren't recognised, or a bank labels them oddly, **Columns** lets you choose the header row and each
  column.

## What gets recorded

- **Name:** taken from the bank's narration (`UPI-SWIGGY-…` → Swiggy, `NEFT CR-IFSC-ACME TECHNOLOGIES…` → Acme
  Technologies, `POS 4160XX… AMAZON…` → Amazon…). If no name can be read, none is invented: the item shows as
  "Payment" / "Money received" and keeps the narration as its original text.
- **Type:** the same classifier as notifications: refunds, reversals, ATM cash, card bill payments and transfers to
  your own accounts (Settings → Your accounts) are recognised.
- **Category:** learned rules and the built-in merchant map, as for captured payments.
- **Source:** "Bank statement". Imports don't count towards the automation "captured" statistics.
- Date-only lines are placed at noon on that day.

## Duplicates

- A line matching a payment already in Pocket Zero (same amount and direction, same day or a day apart, or up to
  three days apart with the same bank reference) is shown as **Already recorded** and left unticked. Each existing
  payment matches one line at most.
- Every line gets a stable id, so importing the same or an overlapping statement again never adds a line twice.
  Two identical lines in one statement stay two transactions.
