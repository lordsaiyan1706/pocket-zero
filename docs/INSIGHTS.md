# Insights: definitions

All figures are calculated on the phone from stored transactions (`domain/insights/InsightsCalculator.kt` and
`SpendingAnalytics.kt`). Nothing is sent anywhere and no AI service is used.

## Common rules

- **Spending transaction:** a confirmed EXPENSE, or a cash withdrawal when "Count cash withdrawals as spending" is on,
  in your main currency. Suggested items (including probable duplicates) are not counted until approved.
- **Spent:** spending − refunds and reversals (never below zero). Transfers, card bill payments and other currencies
  are excluded. Split expenses count only your share.
- **Income:** INCOME transactions only. Refunds, reversals and transfers are not income.
- **Dates** are local dates in your time zone. The current month counts elapsed days only.
- **History months:** up to three full months before the month shown, used only if the ledger covers the whole month
  (first transaction on or before its 3rd). A partial first month would understate the baseline.

## Monthly overview

| Figure | Calculation |
|---|---|
| Saved / Overspent | Income − spent |
| Savings rate | (Income − spent) ÷ income × 100. Shown as "—" without income |
| Daily average | Spent ÷ days counted |
| Pace (current month) | Spent so far ÷ average net spend by the same day in the history months − 1. "Faster" from +10%, "slower" from −10% |
| Likely month-end (current month) | Spent so far + everyday rate × remaining days + recurring payments still due (see below) |
| Budget (only when set) | Spent ÷ budget; the tick marks even pace (budget × day ÷ days in month); over/under uses the month-end estimate |

**Month-end estimate.** The everyday rate leaves out recurring charges and one-off large payments (above 3 × the 90th
percentile of the last 90 days, at least ₹5,000). It blends this month's everyday rate with the history months'
everyday rate, weighting this month by d ÷ (d + 10) after d days. With no history it is this month's rate alone, and
it isn't shown in the first two days. Recurring payments still due are those whose next charge (stepped by calendar
week, month, quarter or year from the last one) falls before month end, including one expected earlier this month
that hasn't arrived. Labels: *good estimate* (3 history months, day 10+), *early estimate* (no history, first week),
otherwise *rough estimate*.

## Smart insights

- **Unusual payment:** a payment of ₹1,000+ this month, judged against the 12 months before (needs 15+ payments).
  With 3+ earlier payments at the same merchant: at least 3 × that merchant's median. Otherwise: log-amount 3+ robust
  standard deviations (median absolute deviation) above your median payment, at least 5 × the median and above
  the 95th percentile. Merchants with a recurring pattern are skipped. Tap to open the payment.
- **Category up:** a category's net spend at least 30% and ₹1,000 above its average in 2–3 history months. In the
  current month both are cut at today's day of the month. Transfers, income and cash are left out.
- **Potential saving:** the sum of those categories' amounts above their average: "up to ₹X less if … returned to
  the recent average". It is a comparison with your own history, not a promise.
- **Observations** are the existing factual lines. A category already shown against its 3-month average, and the
  overall month-to-month change when the pace line is shown, aren't repeated.

## Spending behaviour

From individual spending transactions in the month (before refunds):

- **Weekday / weekend per day:** total on Monday–Friday ÷ number of weekdays elapsed; same for Saturday–Sunday.
  Difference = weekend per day ÷ weekday per day − 1.
- **Payments, per day, average:** count; count ÷ days counted; total ÷ count.
- **Small purchases:** payments at or below the chosen threshold (₹100, ₹200 or ₹500): count, total, share of total.
- **Patterns** (up to the last 3 months, never before your first transaction): average spend per calendar weekday,
  busiest weekday, busiest day of the month (only with 8+ weeks of data), the category with the most payments, and
  the most common amount range.

## Not yet built (later phases)

Merchant analytics and merchant screens, recurring-payment management (confirm, dismiss, price changes, annual
cost), financial health (fixed vs variable, essential vs discretionary, commitments, emergency fund), monthly recap
and spending personality.
