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

## Credit card bills

By default a card bill payment (including CRED) isn't spending: card purchases are counted one by one when made,
and counting the bill too would count the same money twice. Bills appear in Activity but not in totals.

If card purchase alerts aren't captured, that spending is missing. Insights flags this when card bills were paid in
the cycle but no card purchases were recorded in the last 60 days. Settings → Processing → **Count credit card bills
as spending** (or the button on that warning) then counts each bill as spending under "Credit card bill", and leaves
card purchases and card refunds out so nothing is counted twice. A bill is never flagged as an unusual payment, and
it's unclassified for essential vs discretionary.

Statement import recognises bill payments from the CRED merchant and from narrations such as "credit card",
"CC payment", "card bill" or "payment on CRED".

**Card bill rules** (Settings → Processing → Credit card bills): add text that identifies a card bill payment (part of
the payee name, UPI ID or bank description, e.g. "AU SMALL FINANCE" or "nkcc@hdfcbank"; at least 3 letters or
digits). Matching ignores case, spaces and punctuation other than "@" and ".". When added, matching past expenses
become card bill payments (the screen says how many). New notifications and statement imports matching it are
classified as card bills; money coming in from the same payee isn't affected. Removing a rule can change back the past
payments that only that rule explained. Recent larger payees are offered as quick picks.

## Spending cycle ("Month starts")

Settings → Money → **Month starts** decides what "month" means for Home, the budget and every Insights figure
(`domain/insights/Cycle.kt`):

- **On the 1st** (default): calendar months.
- **On a day I choose:** e.g. the 28th gives 28 Nov – 27 Dec. Days 29–31 start on the last day of shorter months
  (31st: 28 Feb – 30 Mar).
- **When my salary arrives:** pick which income is your salary. Each cycle starts the day it's credited, so an early
  (before a weekend) or late salary moves the boundary with it. Credits within 10 days of each other count once (a
  bonus doesn't start a new cycle). Before the first recorded salary, and across gaps over 45 days, cycles start on the
  salary's usual day. If the salary is late, the current cycle stays open until it arrives.

With a custom cycle, "same point of the month" comparisons use the same day of the cycle, history months are the
previous three cycles, the forecast runs to the cycle's end, and recaps name the cycle ("28 Oct – 27 Nov … the previous
cycle"). Chart labels use the month each cycle mostly covers.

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

## Spending calendar

The "Daily" panel lays the selected cycle out as a calendar (`SpendingCalendars.build`). A cycle that starts on the
28th or on salary day is drawn as it runs, so the grid can span two months; the first day of each month is labelled.
Weeks start on the locale's first day.

- **Shade** is one ink in four levels, ranked among the cycle's spending days (lowest day lightest, highest darkest), so
  one big purchase doesn't wash out the rest. With fewer than four spending days, shade is proportional to the highest.
- **Amounts** are the day's spending before refunds, by the same rules as every other figure (card bills, cash and
  splits included or not as set). Refunds appear in the day's list.
- The **highest day** carries an accent dot; **today** has a ring; days ahead are blank and never counted.
- **No-spend days** and the longest run of them count elapsed days only.
- Tapping a day lists its payments; each opens its detail (your share of a Splits-only expense has none to open).

## Spending behaviour

From individual spending transactions in the month (before refunds):

- **Weekday / weekend per day:** total on Monday–Friday ÷ number of weekdays elapsed; same for Saturday–Sunday.
  Difference = weekend per day ÷ weekday per day − 1.
- **Payments, per day, average:** count; count ÷ days counted; total ÷ count.
- **Small purchases:** payments at or below the chosen threshold (₹100, ₹200 or ₹500): count, total, share of total.
- **Patterns** (up to the last 3 months, never before your first transaction): average spend per calendar weekday,
  busiest weekday, busiest day of the month (only with 8+ weeks of data), the category with the most payments, and
  the most common amount range.

## Merchants

- **By amount / by visits:** spending transactions in the month (elapsed days for the current month), grouped by
  merchant. Refunds aren't merchant spending.
- **vs usual:** this month's amount ÷ the average over 2–3 history months up to the same day − 1. Shown as ▲/▼ from
  ±15%, otherwise "≈ usual".
- **Top 5 share:** the top five merchants' total ÷ all spending in the month. Spending without a merchant name is
  counted in the total and mentioned separately.
- **First time:** merchants with no spending before this month. Only shown when the ledger reaches back two months
  before the month, so a new install doesn't call everything new.
- **Merchant screen:** all payments at the merchant. Shows this month, last month, the average of the three months
  before this one (empty months count as zero), count, average, largest, first payment and a six-month chart. This
  month isn't shown as a percentage of last month, since it's usually still in progress.

## Recurring payments

- **Detection** (unchanged rules): 3+ charges at regular weekly, monthly, quarterly or yearly intervals with amounts
  within 15%, or two identical monthly-or-longer charges. A single price change is now allowed: 2+ charges at the old
  price, then a steady new price between ⅔ and 1.5× the old one. Irregular repeat purchases are never recurring.
- **Expected amount:** the latest charge after a price change, otherwise the typical (median) amount.
- **Next date:** the last charge plus one calendar week, month, quarter or year, rolled forward past today.
- **Per month:** weekly × 52 ÷ 12, monthly × 1, quarterly ÷ 3, yearly ÷ 12. Per year = per month × 12.
- **Price change:** the last charge differs from the previous one by at least 3% (and ₹1).
- **Match strength:** *strong match* = 4+ charges, all at the expected interval and within 5% of the median;
  *likely* = 3+ charges; *possible* = two identical charges.
- **Confirm** marks the latest charge as recurring, as on the payment's detail screen. **Not recurring** hides the
  merchant from recurring payments, forecasts and fixed costs (and clears your marks); it can be restored.

## Financial health

- **Savings rate:** as above, plus the same calculation over the history months combined.
- **Fixed vs variable:** this month's spending (gross) that belongs to a recurring payment is fixed; the rest is
  variable.
- **Essential vs discretionary:** by category. Defaults: rent, bills, groceries, health, education, transport and fuel
  are essential; you can change this with *Edit categories*. Cash, "Others", transfers and income are unclassified.
- **Monthly commitments:** the sum of all recurring payments' monthly costs.
- **Emergency fund:** savings you enter ÷ average monthly net spending over the history months. It needs at least one
  full month of history. Pocket Zero never reads bank balances; the figure uses only what you enter, stored on the
  phone.
- **Net worth** is not built; it would need assets and liabilities entered by hand.

## Interactions

- Tap a category to open Activity filtered to that category and month.
- Tap a merchant for the merchant screen; tap an unusual payment to open it.

## Monthly recap

Written on the phone from figures the sections above already calculate (`domain/insights/Recap.kt`). No AI service
is called: the app has no internet access. An optional AI rewrite could be added later as an opt-in that sends only
these aggregated figures, never transactions.

- **Headline:** spent this month. It's compared with the previous month only when that month is fully recorded: the
  same days for the current month ("so far … by this point in November"), the whole month for past months. Under 3% is
  "about the same".
- **Key observations** (up to four, most significant first). Each appears only when its figure exists:
  - the largest category and its share (skipped when that category is already reported as above its average);
  - the biggest category increase against its 3-month average;
  - the five largest merchants' share, when 60%+ across 6+ merchants;
  - savings kept, or how much more was spent than received;
  - unusual payments;
  - weekend vs weekday cost, when 30%+ apart;
  - a recurring price rise this month;
  - change in daily average, at 10%+, ranked low because it mostly restates the headline.
- **One thing to review:** the only recommendation, chosen in this order:
  1. a category ₹1,000+ above its average;
  2. a subscription price rise;
  3. spending above income;
  4. small purchases at 20%+ of spending (10+ of them);
  5. otherwise none ("Nothing stands out").
- **Caching:** recaps are cached by a fingerprint of every input (totals, categories, comparisons, unusual payments,
  merchants, behaviour, recurring payments). Any relevant change produces a new fingerprint and a fresh recap.

## Spending personality (just for fun, can be hidden)

Computed from the last three months (needs 30+ days and 20+ payments). Each label has a threshold; the one passed by
the widest margin wins:

| Label | Threshold |
|---|---|
| The Foodie | food & dining is 25%+ of spending |
| The Weekend Spender | weekend days cost 1.5× weekdays or more |
| The Online Shopper | shopping is 20%+ of spending, over 6+ payments |
| The Frequent Transactor | 3+ payments a day |
| The Planner | 50%+ recurring and monthly totals vary under 15% |
| The Minimalist | under 0.7 payments a day |
| The All-Rounder | none of the above |

The card shows the deciding figure and says it isn't a financial assessment.
