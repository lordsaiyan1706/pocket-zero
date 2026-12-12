# Splits

Shared expenses inside Pocket Zero: groups, friends, split expenses, balances, debt simplification and settlements,
connected to automatic capture.

| Dashboard | Group | Simplify debts | Friend |
|---|---|---|---|
| ![](screenshots/splits_dashboard.png) | ![](screenshots/splits_group.png) | ![](screenshots/splits_simplify.png) | ![](screenshots/splits_friend.png) |

## Design decisions

- **Local only, like the rest of Pocket Zero.** Friends are people stored on this phone. "Invite" and "Remind" send
  a message through the share sheet; nothing syncs between phones. Every row has a stable UUID and `createdAt`/`updatedAt`,
  and deletions are soft, so sync can be added later without reworking the schema.
- **Money in paise.** All amounts are `Long` minor units. Splits use largest-remainder rounding, so shares always add
  up exactly. Leftover paise go to the people listed first.
- **"Unequal" and "Exact amounts" are one method (EXACT).** They are the same calculation. The four methods are Equal, Exact, Percentage
  (stored as basis points) and Shares (integer weights). People are excluded by unticking them.
- **History is never rewritten.** Settlements are separate records. Expense deletes, settlement undos and member
  removals are soft, so past expenses still show the right names and amounts.

## Engine (`domain/splits`)

| Piece | Responsibility |
|---|---|
| `SplitCalculator` | Total + participants + method + inputs → per-person paise, with validation (sums, 100%, negatives, empty) |
| `BalanceCalculator.memberBalances` | Paid, share, settlements and net per person; nets always sum to zero |
| `BalanceCalculator.pairwise` | Who owes whom without simplification. Exact matching, no rounding drift, including multiple payers |
| `DebtSimplifier` | Greedy largest-debtor/largest-creditor matching: at most n−1 payments, nets unchanged |
| `SettlementAllocator` | A friend-level payment is spread over the groups where the debt is, so group balances stay right |
| `PersonalAccounting` | The personal-spending view (below) |

Tests include a randomized run over 500 generated groups. In every one, shares sum to the total, nets sum to zero,
pairwise debts agree with nets, and simplified payments settle everyone.

## Accounting rule

- Paying ₹2,400 for a lunch where your share is ₹480 counts **₹480** as your spending. The other ₹1,920 is shown in
  Insights as *paid on behalf of others*. The original ₹2,400 transaction is untouched, for reconciliation.
- Your share of an expense someone else paid is your consumption, and counts once on its date.
- A detected payment recorded as a settlement (for example a UPI payment to a friend) is **not** spending or income.
- When you add an expense you paid, or record a settlement, Pocket Zero suggests matching detected payments of the
  same amount. Linking them prevents the same money being counted twice.
- Group expenses are never created automatically. You choose **Split expense** on a transaction.

## Data model (Room v2, migration `1 → 2`)

`people` (one row is "me"), `split_groups`, `group_members` (with `removedAt`), `split_expenses` (soft delete,
unique `sourceTransactionId` with `ON DELETE SET NULL`), `expense_payers`, `expense_shares` (with the raw input),
`settlements` (soft delete, unique `linkedTransactionId`). Foreign keys enforce integrity. Every financial write
runs in one database transaction and is validated, so payers and shares must sum to the amount.
The migration is generated from the exported schema and verified with `MigrationTestHelper`. Existing tables are unchanged.

Backups include Splits (backup format v2; older files still import). Delete-all removes Splits data and receipt photos.
