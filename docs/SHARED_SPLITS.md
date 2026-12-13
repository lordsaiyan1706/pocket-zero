# Shared splits (Supabase backend)

Status: **backend schema and API done and tested; the app does not use it yet.** The app still works fully offline;
shared groups are the next step (see "Next steps").

## What syncs and what never does

Only groups you choose to share are stored on the server: the group, its members, expenses (with who paid and each
share), payments between members and an activity log. Your personal transactions, notification text, receipts, the
link between a split and a bank payment, and Insights stay on the phone.

## Model

- **Members, not users.** Each group has member slots. A slot either belongs to a signed-in user or is a *guest*
  (someone without the app, or who hasn't joined yet). Expenses and payments point at member slots, never at user
  accounts.
- **Joining later keeps history.** When a guest signs up and claims their slot (personal invite link, "I'm Ankit"
  from a group link, or a verified phone number), the slot is linked to their account. Every past expense already
  points at it, so nothing is copied or moved.
- **Friend splits** outside a group use a hidden two-person group (`is_direct`).
- **Balances are never stored.** They are recalculated from expenses and payments, as the app already does.
- **Soft deletes.** Deleted groups, expenses and payments stay as tombstones (`deleted_at`) so other phones learn
  about the deletion.

## Tables (`supabase/migrations/20261213000000_shared_splits.sql`)

| Table | Holds |
|---|---|
| `profiles` | Display name per account (created automatically at sign-up) |
| `devices` | Push tokens per account |
| `groups` | Name, kind, icon, currency, simplify setting, `is_direct`, version |
| `members` | Slot per person per group: `user_id` (null for guests), name, optional phone/email, left/claimed/merged |
| `expenses`, `expense_payers`, `expense_shares` | Expenses with who paid and who owes what (minor units) |
| `settlements` | Payments between members |
| `activity` | "Who did what", for the activity feed and notifications |
| `invites` | Invite links (only a SHA-256 hash of the token is stored) |

## Security

- Phones **cannot write tables directly**. Every write is a function that checks the caller is an active member,
  validates the data (totals add up, group currency, whole units for JPY and similar, members belong to the group)
  and logs activity.
- Reads go through **row-level security**: you can read a group's rows only while you're an active member.
- Signed-out (`anon`) callers can't call anything. `invites` can't be read at all.
- Internal helpers live in the `pz_private` schema, which the API doesn't expose.

## API (Postgres functions, called as `POST /rest/v1/rpc/<name>`)

| Function | Purpose |
|---|---|
| `create_group(p)` | Create a group with yourself and guest members (safe to retry with the same id) |
| `update_group(p)` | Rename, change icon/kind/simplify; currency only while empty. Needs `base_version` |
| `delete_group(p_group_id)` | Only when everyone is settled |
| `add_member`, `update_member`, `remove_member` | Guests; removing (or leaving) needs a zero balance |
| `merge_members(p_keep, p_merge)` | Fold a duplicate guest into another member; amounts are combined |
| `save_expense(p)`, `delete_expense(p_id, p_base_version)` | Create/edit/delete with version checks |
| `save_settlement(p)`, `delete_settlement(p_id, p_base_version)` | Same for payments |
| `pull_changes(p_cursors)` | Everything changed since the phone's cursors (see Sync) |
| `create_invite`, `preview_invite`, `accept_invite`, `revoke_invite` | Invite links |
| `claimable_members()`, `claim_member(p_member_id)` | Guest slots added with your verified phone number |
| `update_profile`, `register_device`, `unregister_device`, `delete_my_account` | Account |

Ids for groups, members, expenses and payments are made on the phone (UUIDs), so items can be created offline.
Amounts are minor units; timestamps are epoch milliseconds, like the app's Room database.

**Errors** come back with a human message and a stable code in `hint`: `invalid`, `forbidden`, `not_found`,
`conflict` (someone else changed it; `detail` holds the current version) or `exists`.

## Sync

1. Writes are saved locally first and queued. A background job sends the queue in order.
2. Edits and deletes carry the `base_version` the phone last saw. If someone else changed the item meanwhile, the
   server answers `conflict` and changes nothing; the phone fetches the latest copy and tells the user.
3. A retried create (first response lost) returns `status: exists` and changes nothing.
4. `pull_changes({"<group id>": <seq>, ...})` returns every group, member, expense and payment changed since each
   cursor, the groups you belong to now (`group_ids`), and new cursors. A group missing from the cursors is sent
   whole (new or just joined). A group missing from `group_ids` was left or you were removed: delete its local copy.
5. Every row gets a number from one counter (`seq`) when written. Writes to a group take a lock on the group first,
   so within a group the numbers increase in the order changes are committed. That makes "everything after my
   cursor" safe.

## Invites

- `create_invite(group, member?)` returns a token once. With a member it is a **personal link** that claims that
  guest slot (single use); without, it's a **group link** (optional expiry and use limit).
- The app shares `https://<your domain>/j/<token>` through WhatsApp or the share sheet.
- `preview_invite` shows the group, who invited you and the guest slots you can claim; `accept_invite` joins.
- Tapping a link of a group you're already in just opens the group.

## Phone matching

`claimable_members()` lists guest slots whose phone number equals your **verified** phone number (Supabase Auth), in
groups you're not in yet. The app asks before claiming: phone numbers get reassigned, so nothing is claimed
automatically.

## Account deletion

`delete_my_account()` deletes the account, profile and devices. Your member slots stay (other people's balances depend
on them) but become unlinked guests, so the groups still add up.

## Setting up your Supabase project

1. Create a project at supabase.com (pick a region near your users, e.g. Mumbai).
2. From the repository root:
   ```bash
   npx supabase login
   ```
   ```bash
   npx supabase link --project-ref <your project ref>
   ```
   ```bash
   npx supabase db push
   ```
3. In the dashboard, under Authentication → Providers, turn on **Email** (one-time code) and **Google**.
   Phone sign-in is optional and needs an SMS provider (paid per message).
4. Keep the **service role key** secret: it never goes in the app. The app only needs the project URL and the
   publishable (anon) key.

## Testing locally

`supabase/tests-local/run.sh` creates a throwaway Postgres, loads a small stand-in for Supabase's `auth` schema and
roles (`supabase_stub.sql`), applies the migration and runs `shared_splits_test.sql`: 86 checks covering membership,
validation, versions and conflicts, invites, phone claims, merging, sync cursors, leaving and account deletion.
It needs Postgres 16+ and no Docker. `npx supabase start` (needs Docker) runs the full local stack instead.

## Next steps

1. **App: account and sync groundwork.** Supabase sign-in (email code and Google), split local contacts from group
   members (Room migration), a queue of pending changes, a sync worker using `pull_changes`, and an opt-in
   "Share this group" that uploads an existing local group.
2. **Invites.** Share links over WhatsApp, Android App Links on your domain, a small landing page, the Play install
   referrer for people installing from a link, and claim screens.
3. **Notifications.** An Edge Function that sends "something changed" push messages through Firebase Cloud
   Messaging when activity is logged; the phone fetches and builds the notification itself.
4. **Play Store and privacy.** Internet permission, updated privacy policy and Data safety form, in-app and web
   account deletion.
