-- Pocket Zero shared splits: groups, members (users or guests), expenses, settlements, activity and invites.
--
-- Design (see docs/SHARED_SPLITS.md):
--  * The server holds the master copy of shared groups. Phones keep a local copy and sync through RPCs.
--  * Expenses point at member slots, never at user accounts. A guest is a member with no user_id; when they sign
--    up and claim the slot, all past expenses are already theirs.
--  * Clients cannot write tables directly. Every write goes through a SECURITY DEFINER function below, which checks
--    membership, validates totals and records an activity line. Reads go through row-level security.
--  * Every write to a group's rows first locks the group row, so the global change sequence (seq) increases in
--    commit order within a group. Phones keep one cursor per group and fetch rows with seq above it.
--  * Personal data never comes here: no bank transactions, notification text, receipts or personal accounting.

-- ---------------------------------------------------------------------------------------------------------------
-- Schemas and helpers
-- ---------------------------------------------------------------------------------------------------------------

create schema if not exists pz_private;
revoke all on schema pz_private from public;

create sequence pz_private.change_seq;

create or replace function pz_private.touch_seq() returns trigger
language plpgsql as $$
begin
  new.seq := nextval('pz_private.change_seq');
  return new;
end $$;

-- Errors: message is for people; hint is a stable code for the app (invalid, forbidden, not_found, conflict, exists).
create or replace function pz_private.fail(p_code text, p_message text, p_detail text default null) returns void
language plpgsql as $$
begin
  raise exception using errcode = 'P0001', message = p_message, hint = p_code, detail = coalesce(p_detail, '');
end $$;

create or replace function pz_private.uid() returns uuid
language plpgsql stable as $$
declare v uuid := auth.uid();
begin
  if v is null then perform pz_private.fail('forbidden', 'Sign in to use shared groups'); end if;
  return v;
end $$;

create or replace function pz_private.ms(t timestamptz) returns bigint
language sql immutable as $$ select (extract(epoch from t) * 1000)::bigint $$;

create or replace function pz_private.ts(ms bigint) returns timestamptz
language sql immutable as $$ select to_timestamp(ms / 1000.0) $$;

-- Mirrors Formatters.hasDecimals in the app: these currencies are split in whole units.
create or replace function pz_private.has_decimals(c text) returns boolean
language sql immutable as $$ select c not in ('JPY', 'KRW', 'VND', 'IDR', 'CLP', 'ISK', 'HUF') $$;

create or replace function pz_private.clean(t text) returns text
language sql immutable as $$ select nullif(btrim(t), '') $$;

-- ---------------------------------------------------------------------------------------------------------------
-- Tables
-- ---------------------------------------------------------------------------------------------------------------

create table public.profiles (
  id uuid primary key references auth.users (id) on delete cascade,
  display_name text not null check (char_length(display_name) between 1 and 60),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create table public.devices (
  token text primary key,
  user_id uuid not null references auth.users (id) on delete cascade,
  platform text not null default 'android' check (platform in ('android')),
  updated_at timestamptz not null default now()
);
create index devices_user on public.devices (user_id);

create table public.groups (
  id uuid primary key,
  name text not null check (char_length(name) between 1 and 60),
  kind text not null check (kind in ('TRIP', 'HOME', 'COUPLE', 'FRIENDS', 'OFFICE', 'OTHER')),
  icon text not null default 'people' check (char_length(icon) between 1 and 40),
  description text check (char_length(description) <= 200),
  currency text not null check (currency ~ '^[A-Z]{3}$'),
  simplify_debts boolean not null default true,
  -- A hidden two-person group for expenses between friends outside any group.
  is_direct boolean not null default false,
  created_by uuid references auth.users (id) on delete set null,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  deleted_at timestamptz,
  version integer not null default 1,
  seq bigint not null default 0
);

create table public.members (
  id uuid primary key,
  group_id uuid not null references public.groups (id) on delete cascade,
  -- Null for a guest (someone without the app, or not yet joined).
  user_id uuid references auth.users (id) on delete set null,
  display_name text not null check (char_length(display_name) between 1 and 60),
  phone_e164 text check (phone_e164 ~ '^\+[1-9][0-9]{6,14}$'),
  email text check (char_length(email) <= 254),
  added_by uuid references auth.users (id) on delete set null,
  joined_at timestamptz not null default now(),
  left_at timestamptz,
  claimed_at timestamptz,
  merged_into uuid references public.members (id),
  seq bigint not null default 0,
  unique (group_id, user_id)
);
create index members_user on public.members (user_id) where user_id is not null;
create index members_unclaimed_phone on public.members (phone_e164) where user_id is null and left_at is null;
create index members_group_seq on public.members (group_id, seq);

create table public.expenses (
  id uuid primary key,
  group_id uuid not null references public.groups (id) on delete cascade,
  title text not null check (char_length(title) between 1 and 120),
  amount_minor bigint not null check (amount_minor > 0 and amount_minor < 10000000000000),
  currency text not null check (currency ~ '^[A-Z]{3}$'),
  category text not null default 'others' check (char_length(category) between 1 and 40),
  occurred_at timestamptz not null,
  split_method text not null check (split_method in ('EQUAL', 'EXACT', 'PERCENT', 'SHARES')),
  notes text check (char_length(notes) <= 500),
  created_by uuid references auth.users (id) on delete set null,
  updated_by uuid references auth.users (id) on delete set null,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  deleted_at timestamptz,
  version integer not null default 1,
  seq bigint not null default 0
);
create index expenses_group_seq on public.expenses (group_id, seq);

create table public.expense_payers (
  expense_id uuid not null references public.expenses (id) on delete cascade,
  member_id uuid not null references public.members (id),
  amount_minor bigint not null check (amount_minor > 0),
  primary key (expense_id, member_id)
);
create index expense_payers_member on public.expense_payers (member_id);

create table public.expense_shares (
  expense_id uuid not null references public.expenses (id) on delete cascade,
  member_id uuid not null references public.members (id),
  amount_minor bigint not null check (amount_minor >= 0),
  -- What was typed for the member (percent basis points, share count or exact amount), for editing.
  input bigint,
  primary key (expense_id, member_id)
);
create index expense_shares_member on public.expense_shares (member_id);

create table public.settlements (
  id uuid primary key,
  group_id uuid not null references public.groups (id) on delete cascade,
  from_member uuid not null references public.members (id),
  to_member uuid not null references public.members (id),
  amount_minor bigint not null check (amount_minor > 0 and amount_minor < 10000000000000),
  currency text not null check (currency ~ '^[A-Z]{3}$'),
  method text not null check (method in ('CASH', 'UPI', 'BANK', 'OTHER')),
  occurred_at timestamptz not null,
  note text check (char_length(note) <= 300),
  created_by uuid references auth.users (id) on delete set null,
  updated_by uuid references auth.users (id) on delete set null,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  deleted_at timestamptz,
  version integer not null default 1,
  seq bigint not null default 0,
  check (from_member <> to_member)
);
create index settlements_group_seq on public.settlements (group_id, seq);
create index settlements_from on public.settlements (from_member);
create index settlements_to on public.settlements (to_member);

-- Who did what, for the activity feed and notifications.
create table public.activity (
  seq bigint generated always as identity primary key,
  group_id uuid not null references public.groups (id) on delete cascade,
  actor uuid references auth.users (id) on delete set null,
  kind text not null,
  entity_id uuid,
  summary jsonb not null default '{}'::jsonb,
  created_at timestamptz not null default now()
);
create index activity_group on public.activity (group_id, seq);

-- Invite links. Only a SHA-256 hash of the token is stored.
create table public.invites (
  id uuid primary key default gen_random_uuid(),
  group_id uuid not null references public.groups (id) on delete cascade,
  -- Set for a personal invite that claims one guest slot; null for a group link.
  member_id uuid references public.members (id) on delete cascade,
  token_hash text not null unique,
  created_by uuid not null references auth.users (id) on delete cascade,
  created_at timestamptz not null default now(),
  expires_at timestamptz not null,
  max_uses integer check (max_uses is null or max_uses > 0),
  uses integer not null default 0,
  revoked_at timestamptz
);
create index invites_group on public.invites (group_id);

create trigger groups_seq before insert or update on public.groups for each row execute function pz_private.touch_seq();
create trigger members_seq before insert or update on public.members for each row execute function pz_private.touch_seq();
create trigger expenses_seq before insert or update on public.expenses for each row execute function pz_private.touch_seq();
create trigger settlements_seq before insert or update on public.settlements for each row execute function pz_private.touch_seq();

-- New accounts get a profile named from their sign-in details.
create or replace function pz_private.on_auth_user_created() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
  insert into public.profiles (id, display_name)
  values (
    new.id,
    left(coalesce(
      pz_private.clean(new.raw_user_meta_data ->> 'full_name'),
      pz_private.clean(new.raw_user_meta_data ->> 'name'),
      pz_private.clean(split_part(coalesce(new.email, ''), '@', 1)),
      'Pocket Zero user'
    ), 60)
  )
  on conflict (id) do nothing;
  return new;
end $$;

create trigger on_auth_user_created after insert on auth.users
  for each row execute function pz_private.on_auth_user_created();

-- ---------------------------------------------------------------------------------------------------------------
-- Membership and balances
-- ---------------------------------------------------------------------------------------------------------------

-- Used by row-level security, so it must not itself be subject to it (SECURITY DEFINER).
create or replace function pz_private.is_member(p_group uuid) returns boolean
language sql stable security definer set search_path = '' as $$
  select exists (
    select 1 from public.members m
    where m.group_id = p_group and m.user_id = auth.uid() and m.left_at is null
  )
$$;

create or replace function pz_private.my_member(p_group uuid) returns uuid
language plpgsql stable security definer set search_path = '' as $$
declare v uuid;
begin
  select m.id into v from public.members m
  where m.group_id = p_group and m.user_id = pz_private.uid() and m.left_at is null;
  if v is null then perform pz_private.fail('forbidden', 'You are not a member of this group'); end if;
  return v;
end $$;

-- Locks the group for the rest of the transaction (keeps seq in commit order) and checks the caller belongs to it.
create or replace function pz_private.lock_group(p_group uuid, p_allow_deleted boolean default false) returns public.groups
language plpgsql security definer set search_path = '' as $$
declare g public.groups;
begin
  select * into g from public.groups where id = p_group for update;
  if not found then perform pz_private.fail('not_found', 'This group no longer exists'); end if;
  if g.deleted_at is not null and not p_allow_deleted then perform pz_private.fail('not_found', 'This group was deleted'); end if;
  return g;
end $$;

-- Net balance per member: what they paid, minus their shares, plus payments they made, minus payments received.
-- Positive means the others owe them. Mirrors BalanceCalculator in the app.
create or replace function pz_private.group_nets(p_group uuid) returns table (member_id uuid, net bigint)
language sql stable security definer set search_path = '' as $$
  select m.id,
    coalesce((select sum(p.amount_minor) from public.expense_payers p join public.expenses e on e.id = p.expense_id
              where p.member_id = m.id and e.deleted_at is null), 0)
  - coalesce((select sum(s.amount_minor) from public.expense_shares s join public.expenses e on e.id = s.expense_id
              where s.member_id = m.id and e.deleted_at is null), 0)
  + coalesce((select sum(t.amount_minor) from public.settlements t where t.from_member = m.id and t.deleted_at is null), 0)
  - coalesce((select sum(t.amount_minor) from public.settlements t where t.to_member = m.id and t.deleted_at is null), 0)
  from public.members m where m.group_id = p_group
$$;

create or replace function pz_private.log(p_group uuid, p_kind text, p_entity uuid, p_summary jsonb) returns void
language sql security definer set search_path = '' as $$
  insert into public.activity (group_id, actor, kind, entity_id, summary) values (p_group, auth.uid(), p_kind, p_entity, p_summary)
$$;

create or replace function pz_private.profile_name(p_user uuid) returns text
language sql stable security definer set search_path = '' as $$
  select coalesce((select display_name from public.profiles where id = p_user), 'Pocket Zero user')
$$;

-- Turns a guest slot into the caller's membership. Keeps every expense and payment attached to the slot.
create or replace function pz_private.claim(p_member public.members, p_user uuid, p_via text) returns void
language plpgsql security definer set search_path = '' as $$
declare v_name text := pz_private.profile_name(p_user);
begin
  update public.members set user_id = p_user, claimed_at = now(), display_name = v_name where id = p_member.id;
  perform pz_private.log(p_member.group_id, 'member_claimed', p_member.id,
    jsonb_build_object('guest_name', p_member.display_name, 'name', v_name, 'via', p_via));
end $$;

-- ---------------------------------------------------------------------------------------------------------------
-- JSON shapes returned to the app (timestamps as epoch milliseconds, like the app's Room entities)
-- ---------------------------------------------------------------------------------------------------------------

create or replace function pz_private.group_json(g public.groups) returns jsonb
language sql stable as $$
  select jsonb_build_object(
    'id', g.id, 'name', g.name, 'kind', g.kind, 'icon', g.icon, 'description', g.description, 'currency', g.currency,
    'simplify_debts', g.simplify_debts, 'is_direct', g.is_direct, 'created_at', pz_private.ms(g.created_at),
    'updated_at', pz_private.ms(g.updated_at), 'deleted_at', pz_private.ms(g.deleted_at), 'version', g.version, 'seq', g.seq)
$$;

create or replace function pz_private.member_json(m public.members) returns jsonb
language sql stable as $$
  select jsonb_build_object(
    'id', m.id, 'group_id', m.group_id, 'user_id', m.user_id, 'is_me', m.user_id is not null and m.user_id = auth.uid(),
    'display_name', m.display_name, 'phone', m.phone_e164, 'email', m.email, 'joined_at', pz_private.ms(m.joined_at),
    'left_at', pz_private.ms(m.left_at), 'claimed_at', pz_private.ms(m.claimed_at), 'merged_into', m.merged_into, 'seq', m.seq)
$$;

create or replace function pz_private.expense_json(e public.expenses) returns jsonb
language sql stable security definer set search_path = '' as $$
  select jsonb_build_object(
    'id', e.id, 'group_id', e.group_id, 'title', e.title, 'amount_minor', e.amount_minor, 'currency', e.currency,
    'category', e.category, 'occurred_at', pz_private.ms(e.occurred_at), 'split_method', e.split_method, 'notes', e.notes,
    'created_by', e.created_by, 'updated_by', e.updated_by, 'created_at', pz_private.ms(e.created_at),
    'updated_at', pz_private.ms(e.updated_at), 'deleted_at', pz_private.ms(e.deleted_at), 'version', e.version, 'seq', e.seq,
    'payers', coalesce((select jsonb_agg(jsonb_build_object('member_id', p.member_id, 'amount_minor', p.amount_minor) order by p.member_id)
                        from public.expense_payers p where p.expense_id = e.id), '[]'::jsonb),
    'shares', coalesce((select jsonb_agg(jsonb_build_object('member_id', s.member_id, 'amount_minor', s.amount_minor, 'input', s.input) order by s.member_id)
                        from public.expense_shares s where s.expense_id = e.id), '[]'::jsonb))
$$;

create or replace function pz_private.settlement_json(s public.settlements) returns jsonb
language sql stable as $$
  select jsonb_build_object(
    'id', s.id, 'group_id', s.group_id, 'from_member', s.from_member, 'to_member', s.to_member, 'amount_minor', s.amount_minor,
    'currency', s.currency, 'method', s.method, 'occurred_at', pz_private.ms(s.occurred_at), 'note', s.note,
    'created_by', s.created_by, 'updated_by', s.updated_by, 'created_at', pz_private.ms(s.created_at),
    'updated_at', pz_private.ms(s.updated_at), 'deleted_at', pz_private.ms(s.deleted_at), 'version', s.version, 'seq', s.seq)
$$;

-- ---------------------------------------------------------------------------------------------------------------
-- Profile, devices, account
-- ---------------------------------------------------------------------------------------------------------------

create or replace function public.update_profile(p_display_name text) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare v uuid := pz_private.uid(); v_name text := pz_private.clean(p_display_name);
begin
  if v_name is null or char_length(v_name) > 60 then perform pz_private.fail('invalid', 'Enter a name up to 60 characters'); end if;
  insert into public.profiles (id, display_name) values (v, v_name)
  on conflict (id) do update set display_name = excluded.display_name, updated_at = now();
  return jsonb_build_object('id', v, 'display_name', v_name);
end $$;

create or replace function public.register_device(p_token text, p_platform text default 'android') returns void
language plpgsql security definer set search_path = '' as $$
declare v uuid := pz_private.uid();
begin
  if pz_private.clean(p_token) is null or char_length(p_token) > 4096 then perform pz_private.fail('invalid', 'Invalid device token'); end if;
  insert into public.devices (token, user_id, platform) values (p_token, v, p_platform)
  on conflict (token) do update set user_id = excluded.user_id, platform = excluded.platform, updated_at = now();
end $$;

create or replace function public.unregister_device(p_token text) returns void
language sql security definer set search_path = '' as $$
  delete from public.devices where token = p_token and user_id = pz_private.uid()
$$;

-- Deletes the account. Member slots stay (others' balances depend on them) but become unlinked guests.
create or replace function public.delete_my_account() returns void
language plpgsql security definer set search_path = '' as $$
declare v uuid := pz_private.uid();
begin
  delete from auth.users where id = v;
end $$;

-- ---------------------------------------------------------------------------------------------------------------
-- Groups and members
-- ---------------------------------------------------------------------------------------------------------------

-- p: {id, name, kind, icon, description, currency, simplify_debts, is_direct,
--     me: {id}, members: [{id, display_name, phone, email}]}
-- Safe to retry: calling again with the same id returns the existing group.
create or replace function public.create_group(p jsonb) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
  v uuid := pz_private.uid();
  v_id uuid := (p ->> 'id')::uuid;
  v_me uuid := coalesce((p -> 'me' ->> 'id')::uuid, gen_random_uuid());
  v_name text := pz_private.clean(p ->> 'name');
  v_member jsonb;
  v_existing public.groups;
begin
  if v_id is null then perform pz_private.fail('invalid', 'Missing group id'); end if;
  select * into v_existing from public.groups where id = v_id;
  if found then
    if v_existing.created_by is distinct from v then perform pz_private.fail('exists', 'A group with this id already exists'); end if;
    return pz_private.group_json(v_existing);
  end if;
  if v_name is null then perform pz_private.fail('invalid', 'Give the group a name'); end if;
  if coalesce((p ->> 'is_direct')::boolean, false) and jsonb_array_length(coalesce(p -> 'members', '[]'::jsonb)) <> 1 then
    perform pz_private.fail('invalid', 'A direct split is between you and one other person');
  end if;

  insert into public.groups (id, name, kind, icon, description, currency, simplify_debts, is_direct, created_by)
  values (v_id, v_name, coalesce(p ->> 'kind', 'OTHER'), coalesce(pz_private.clean(p ->> 'icon'), 'people'),
          pz_private.clean(p ->> 'description'), upper(p ->> 'currency'),
          coalesce((p ->> 'simplify_debts')::boolean, true), coalesce((p ->> 'is_direct')::boolean, false), v);

  insert into public.members (id, group_id, user_id, display_name, added_by)
  values (v_me, v_id, v, pz_private.profile_name(v), v);

  for v_member in select * from jsonb_array_elements(coalesce(p -> 'members', '[]'::jsonb)) loop
    insert into public.members (id, group_id, display_name, phone_e164, email, added_by)
    values ((v_member ->> 'id')::uuid, v_id, coalesce(pz_private.clean(v_member ->> 'display_name'), 'Guest'),
            pz_private.clean(v_member ->> 'phone'), pz_private.clean(v_member ->> 'email'), v);
  end loop;

  perform pz_private.log(v_id, 'group_created', v_id, jsonb_build_object('name', v_name));
  return pz_private.group_json((select g from public.groups g where g.id = v_id));
end $$;

-- p: {id, base_version, name, kind, icon, description, currency, simplify_debts}
create or replace function public.update_group(p jsonb) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
  v uuid := pz_private.uid();
  g public.groups := pz_private.lock_group((p ->> 'id')::uuid);
  v_currency text := upper(coalesce(p ->> 'currency', g.currency));
  v_name text := pz_private.clean(coalesce(p ->> 'name', g.name));
begin
  perform pz_private.my_member(g.id);
  if (p ->> 'base_version')::int is distinct from g.version then
    perform pz_private.fail('conflict', 'Someone else changed this group. Check the latest version.', g.version::text);
  end if;
  if v_name is null then perform pz_private.fail('invalid', 'Give the group a name'); end if;
  if v_currency <> g.currency and (
       exists (select 1 from public.expenses where group_id = g.id and deleted_at is null)
    or exists (select 1 from public.settlements where group_id = g.id and deleted_at is null)) then
    perform pz_private.fail('invalid', 'The currency can''t change once the group has expenses or payments');
  end if;
  update public.groups set
    name = v_name,
    kind = coalesce(p ->> 'kind', kind),
    icon = coalesce(pz_private.clean(p ->> 'icon'), icon),
    description = case when p ? 'description' then pz_private.clean(p ->> 'description') else description end,
    currency = v_currency,
    simplify_debts = coalesce((p ->> 'simplify_debts')::boolean, simplify_debts),
    updated_at = now(), version = version + 1
  where id = g.id returning * into g;
  perform pz_private.log(g.id, 'group_updated', g.id, jsonb_build_object('name', g.name));
  return pz_private.group_json(g);
end $$;

-- Only a settled group can be deleted (as in the app). The row stays as a tombstone so phones learn of it.
create or replace function public.delete_group(p_group_id uuid) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare g public.groups := pz_private.lock_group(p_group_id);
begin
  perform pz_private.my_member(g.id);
  if exists (select 1 from pz_private.group_nets(g.id) n where n.net <> 0) then
    perform pz_private.fail('invalid', 'Settle all balances before deleting, or archive the group instead');
  end if;
  update public.groups set deleted_at = now(), updated_at = now(), version = version + 1 where id = g.id returning * into g;
  perform pz_private.log(g.id, 'group_deleted', g.id, jsonb_build_object('name', g.name));
  return pz_private.group_json(g);
end $$;

-- Adds a guest. p: {id, display_name, phone, email}
create or replace function public.add_member(p_group_id uuid, p jsonb) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
  v uuid := pz_private.uid();
  g public.groups := pz_private.lock_group(p_group_id);
  m public.members;
  v_name text := pz_private.clean(p ->> 'display_name');
begin
  perform pz_private.my_member(g.id);
  if g.is_direct then perform pz_private.fail('invalid', 'A direct split can''t have more people'); end if;
  if v_name is null then perform pz_private.fail('invalid', 'Enter a name'); end if;
  select * into m from public.members where id = (p ->> 'id')::uuid;
  if found then
    if m.group_id <> g.id then perform pz_private.fail('exists', 'This member id is already used'); end if;
    return pz_private.member_json(m); -- retry
  end if;
  insert into public.members (id, group_id, display_name, phone_e164, email, added_by)
  values (coalesce((p ->> 'id')::uuid, gen_random_uuid()), g.id, v_name, pz_private.clean(p ->> 'phone'), pz_private.clean(p ->> 'email'), v)
  returning * into m;
  perform pz_private.log(g.id, 'member_added', m.id, jsonb_build_object('name', m.display_name));
  return pz_private.member_json(m);
end $$;

-- Edits a guest's details (a joined member's name comes from their profile).
create or replace function public.update_member(p_member_id uuid, p jsonb) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare m public.members; g public.groups;
begin
  select * into m from public.members where id = p_member_id;
  if not found then perform pz_private.fail('not_found', 'This person is no longer in the group'); end if;
  g := pz_private.lock_group(m.group_id);
  perform pz_private.my_member(g.id);
  if m.user_id is not null then perform pz_private.fail('invalid', 'People who joined manage their own name'); end if;
  update public.members set
    display_name = coalesce(pz_private.clean(p ->> 'display_name'), display_name),
    phone_e164 = case when p ? 'phone' then pz_private.clean(p ->> 'phone') else phone_e164 end,
    email = case when p ? 'email' then pz_private.clean(p ->> 'email') else email end
  where id = m.id returning * into m;
  return pz_private.member_json(m);
end $$;

-- Removes someone (or leaves, for your own slot) once their balance is settled. History keeps their name.
create or replace function public.remove_member(p_member_id uuid) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare m public.members; g public.groups; v_net bigint;
begin
  select * into m from public.members where id = p_member_id;
  if not found then perform pz_private.fail('not_found', 'This person is no longer in the group'); end if;
  g := pz_private.lock_group(m.group_id);
  perform pz_private.my_member(g.id);
  if m.left_at is not null then return pz_private.member_json(m); end if;
  select n.net into v_net from pz_private.group_nets(g.id) n where n.member_id = m.id;
  if coalesce(v_net, 0) <> 0 then perform pz_private.fail('invalid', 'Settle this person''s balance first'); end if;
  update public.members set left_at = now() where id = m.id returning * into m;
  perform pz_private.log(g.id, case when m.user_id = auth.uid() then 'member_left' else 'member_removed' end, m.id,
    jsonb_build_object('name', m.display_name));
  return pz_private.member_json(m);
end $$;

-- Folds a duplicate guest slot into another member of the same group (e.g. "Ankit" and "Ankit K").
create or replace function public.merge_members(p_keep uuid, p_merge uuid) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
  keep public.members; dup public.members; g public.groups;
  r record;
begin
  if p_keep = p_merge then perform pz_private.fail('invalid', 'Choose two different people'); end if;
  select * into keep from public.members where id = p_keep;
  select * into dup from public.members where id = p_merge;
  if keep.id is null or dup.id is null or keep.group_id <> dup.group_id then perform pz_private.fail('invalid', 'Both people must be in the same group'); end if;
  g := pz_private.lock_group(keep.group_id);
  perform pz_private.my_member(g.id);
  if dup.user_id is not null then perform pz_private.fail('invalid', 'Only a guest can be merged into someone else'); end if;
  if keep.left_at is not null or dup.left_at is not null then perform pz_private.fail('invalid', 'Both people must still be in the group'); end if;

  for r in select p.expense_id, p.amount_minor from public.expense_payers p where p.member_id = dup.id loop
    insert into public.expense_payers (expense_id, member_id, amount_minor) values (r.expense_id, keep.id, r.amount_minor)
    on conflict (expense_id, member_id) do update set amount_minor = public.expense_payers.amount_minor + excluded.amount_minor;
    delete from public.expense_payers where expense_id = r.expense_id and member_id = dup.id;
    update public.expenses set version = version + 1, updated_at = now(), updated_by = auth.uid() where id = r.expense_id;
  end loop;
  for r in select s.expense_id, s.amount_minor, s.input from public.expense_shares s where s.member_id = dup.id loop
    insert into public.expense_shares (expense_id, member_id, amount_minor, input) values (r.expense_id, keep.id, r.amount_minor, r.input)
    on conflict (expense_id, member_id) do update set
      amount_minor = public.expense_shares.amount_minor + excluded.amount_minor,
      input = case when public.expense_shares.input is null or excluded.input is null then null
                   else public.expense_shares.input + excluded.input end;
    delete from public.expense_shares where expense_id = r.expense_id and member_id = dup.id;
    update public.expenses set version = version + 1, updated_at = now(), updated_by = auth.uid() where id = r.expense_id;
  end loop;
  -- Payments between the two become payments to oneself: they cancel out, so they are deleted.
  update public.settlements set deleted_at = now(), updated_at = now(), updated_by = auth.uid(), version = version + 1
  where deleted_at is null and ((from_member = dup.id and to_member = keep.id) or (from_member = keep.id and to_member = dup.id));
  -- Those stay pointing at the duplicate (they're deleted and would otherwise read as a payment to oneself).
  update public.settlements set from_member = keep.id, updated_at = now(), updated_by = auth.uid(), version = version + 1
  where from_member = dup.id and to_member <> keep.id;
  update public.settlements set to_member = keep.id, updated_at = now(), updated_by = auth.uid(), version = version + 1
  where to_member = dup.id and from_member <> keep.id;

  update public.members set left_at = now(), merged_into = keep.id where id = dup.id;
  perform pz_private.log(g.id, 'members_merged', keep.id, jsonb_build_object('name', keep.display_name, 'merged_name', dup.display_name));
  return pz_private.member_json((select m from public.members m where m.id = keep.id));
end $$;

-- ---------------------------------------------------------------------------------------------------------------
-- Expenses and settlements
-- ---------------------------------------------------------------------------------------------------------------

-- Checks that every member in p_ids belongs to the group and is active, or was already on the edited record.
create or replace function pz_private.check_members(p_group uuid, p_ids uuid[], p_previous uuid[]) returns void
language plpgsql stable security definer set search_path = '' as $$
declare v_bad int;
begin
  select count(*) into v_bad from unnest(p_ids) as x(id)
  where not exists (
    select 1 from public.members m where m.id = x.id and m.group_id = p_group
      and (m.left_at is null or m.id = any (coalesce(p_previous, '{}')))
  );
  if v_bad > 0 then perform pz_private.fail('invalid', 'Someone in this expense is not in the group'); end if;
end $$;

-- p: {id, group_id, base_version (null when new), title, amount_minor, currency, category, occurred_at (ms),
--     split_method, notes, payers: [{member_id, amount_minor}], shares: [{member_id, amount_minor, input}]}
-- Returns {id, version, seq, status: created|updated|exists}.
create or replace function public.save_expense(p jsonb) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
  v uuid := pz_private.uid();
  v_id uuid := (p ->> 'id')::uuid;
  g public.groups := pz_private.lock_group((p ->> 'group_id')::uuid);
  e public.expenses;
  v_amount bigint := (p ->> 'amount_minor')::bigint;
  v_currency text := upper(p ->> 'currency');
  v_title text := pz_private.clean(p ->> 'title');
  v_payers jsonb := coalesce(p -> 'payers', '[]'::jsonb);
  v_shares jsonb := coalesce(p -> 'shares', '[]'::jsonb);
  v_previous uuid[];
  v_status text;
begin
  perform pz_private.my_member(g.id);
  if v_id is null then perform pz_private.fail('invalid', 'Missing expense id'); end if;

  select * into e from public.expenses where id = v_id for update;
  if found then
    if e.group_id <> g.id then perform pz_private.fail('invalid', 'An expense can''t move to another group'); end if;
    if p ->> 'base_version' is null then
      -- A retried create whose first response was lost: nothing to do, the phone will fetch the current copy.
      return jsonb_build_object('id', e.id, 'version', e.version, 'seq', e.seq, 'status', 'exists');
    end if;
    if e.deleted_at is not null then perform pz_private.fail('conflict', 'This expense was deleted', e.version::text); end if;
    if (p ->> 'base_version')::int <> e.version then
      perform pz_private.fail('conflict', 'Someone else edited this expense. Check the latest version.', e.version::text);
    end if;
    select array_agg(member_id) into v_previous from (
      select member_id from public.expense_payers where expense_id = e.id
      union select member_id from public.expense_shares where expense_id = e.id) x;
  elsif p ->> 'base_version' is not null then
    perform pz_private.fail('not_found', 'This expense no longer exists');
  end if;

  -- Same rules as SplitsRepository.validate in the app.
  if v_title is null then perform pz_private.fail('invalid', 'Add a description'); end if;
  if v_currency is distinct from g.currency then perform pz_private.fail('invalid', format('Expenses in %s are in %s', g.name, g.currency)); end if;
  if v_amount is null or v_amount <= 0 then perform pz_private.fail('invalid', 'Enter an amount above zero'); end if;
  if not pz_private.has_decimals(v_currency) and v_amount % 100 <> 0 then perform pz_private.fail('invalid', format('%s amounts have no decimals', v_currency)); end if;
  if jsonb_array_length(v_payers) = 0
     or exists (select 1 from jsonb_array_elements(v_payers) x where (x ->> 'amount_minor')::bigint <= 0) then
    perform pz_private.fail('invalid', 'Choose who paid');
  end if;
  if (select sum((x ->> 'amount_minor')::bigint) from jsonb_array_elements(v_payers) x) <> v_amount then
    perform pz_private.fail('invalid', 'What people paid must add up to the total');
  end if;
  if jsonb_array_length(v_shares) = 0
     or exists (select 1 from jsonb_array_elements(v_shares) x where (x ->> 'amount_minor')::bigint < 0) then
    perform pz_private.fail('invalid', 'Choose who it''s split between');
  end if;
  if (select sum((x ->> 'amount_minor')::bigint) from jsonb_array_elements(v_shares) x) <> v_amount then
    perform pz_private.fail('invalid', 'Shares must add up to the total');
  end if;
  if (select count(*) <> count(distinct x ->> 'member_id') from jsonb_array_elements(v_payers) x)
     or (select count(*) <> count(distinct x ->> 'member_id') from jsonb_array_elements(v_shares) x) then
    perform pz_private.fail('invalid', 'Each person can appear only once');
  end if;
  perform pz_private.check_members(g.id,
    array(select (x ->> 'member_id')::uuid from jsonb_array_elements(v_payers) x
          union select (x ->> 'member_id')::uuid from jsonb_array_elements(v_shares) x),
    v_previous);

  if e.id is null then
    insert into public.expenses (id, group_id, title, amount_minor, currency, category, occurred_at, split_method, notes, created_by, updated_by)
    values (v_id, g.id, v_title, v_amount, v_currency, coalesce(pz_private.clean(p ->> 'category'), 'others'),
            pz_private.ts((p ->> 'occurred_at')::bigint), p ->> 'split_method', pz_private.clean(p ->> 'notes'), v, v)
    returning * into e;
    v_status := 'created';
  else
    update public.expenses set
      title = v_title, amount_minor = v_amount, category = coalesce(pz_private.clean(p ->> 'category'), 'others'),
      occurred_at = pz_private.ts((p ->> 'occurred_at')::bigint), split_method = p ->> 'split_method',
      notes = pz_private.clean(p ->> 'notes'), updated_by = v, updated_at = now(), version = version + 1
    where id = v_id returning * into e;
    delete from public.expense_payers where expense_id = v_id;
    delete from public.expense_shares where expense_id = v_id;
    v_status := 'updated';
  end if;
  insert into public.expense_payers (expense_id, member_id, amount_minor)
    select v_id, (x ->> 'member_id')::uuid, (x ->> 'amount_minor')::bigint from jsonb_array_elements(v_payers) x;
  insert into public.expense_shares (expense_id, member_id, amount_minor, input)
    select v_id, (x ->> 'member_id')::uuid, (x ->> 'amount_minor')::bigint, (x ->> 'input')::bigint from jsonb_array_elements(v_shares) x;

  perform pz_private.log(g.id, case v_status when 'created' then 'expense_added' else 'expense_updated' end, e.id,
    jsonb_build_object('title', e.title, 'amount_minor', e.amount_minor, 'currency', e.currency));
  return jsonb_build_object('id', e.id, 'version', e.version, 'seq', e.seq, 'status', v_status);
end $$;

create or replace function public.delete_expense(p_id uuid, p_base_version int) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare e public.expenses; g public.groups;
begin
  select * into e from public.expenses where id = p_id;
  if not found then perform pz_private.fail('not_found', 'This expense no longer exists'); end if;
  g := pz_private.lock_group(e.group_id);
  perform pz_private.my_member(g.id);
  select * into e from public.expenses where id = p_id for update;
  if e.deleted_at is not null then return jsonb_build_object('id', e.id, 'version', e.version, 'seq', e.seq, 'status', 'deleted'); end if;
  if p_base_version is distinct from e.version then
    perform pz_private.fail('conflict', 'Someone else edited this expense. Check the latest version.', e.version::text);
  end if;
  update public.expenses set deleted_at = now(), updated_at = now(), updated_by = auth.uid(), version = version + 1
  where id = p_id returning * into e;
  perform pz_private.log(g.id, 'expense_deleted', e.id, jsonb_build_object('title', e.title, 'amount_minor', e.amount_minor, 'currency', e.currency));
  return jsonb_build_object('id', e.id, 'version', e.version, 'seq', e.seq, 'status', 'deleted');
end $$;

-- p: {id, group_id, base_version, from_member, to_member, amount_minor, currency, method, occurred_at (ms), note}
create or replace function public.save_settlement(p jsonb) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
  v uuid := pz_private.uid();
  v_id uuid := (p ->> 'id')::uuid;
  g public.groups := pz_private.lock_group((p ->> 'group_id')::uuid);
  s public.settlements;
  v_from uuid := (p ->> 'from_member')::uuid;
  v_to uuid := (p ->> 'to_member')::uuid;
  v_amount bigint := (p ->> 'amount_minor')::bigint;
  v_currency text := upper(p ->> 'currency');
  v_status text;
begin
  perform pz_private.my_member(g.id);
  if v_id is null then perform pz_private.fail('invalid', 'Missing payment id'); end if;
  select * into s from public.settlements where id = v_id for update;
  if found then
    if s.group_id <> g.id then perform pz_private.fail('invalid', 'A payment can''t move to another group'); end if;
    if p ->> 'base_version' is null then return jsonb_build_object('id', s.id, 'version', s.version, 'seq', s.seq, 'status', 'exists'); end if;
    if s.deleted_at is not null then perform pz_private.fail('conflict', 'This payment was undone', s.version::text); end if;
    if (p ->> 'base_version')::int <> s.version then
      perform pz_private.fail('conflict', 'Someone else changed this payment. Check the latest version.', s.version::text);
    end if;
  elsif p ->> 'base_version' is not null then
    perform pz_private.fail('not_found', 'This payment no longer exists');
  end if;

  if v_amount is null or v_amount <= 0 then perform pz_private.fail('invalid', 'Enter an amount above zero'); end if;
  if v_from is null or v_to is null or v_from = v_to then perform pz_private.fail('invalid', 'Choose two different people'); end if;
  if v_currency is distinct from g.currency then perform pz_private.fail('invalid', format('Payments in %s are in %s', g.name, g.currency)); end if;
  if not pz_private.has_decimals(v_currency) and v_amount % 100 <> 0 then perform pz_private.fail('invalid', format('%s amounts have no decimals', v_currency)); end if;
  perform pz_private.check_members(g.id, array[v_from, v_to], case when s.id is null then null else array[s.from_member, s.to_member] end);

  if s.id is null then
    insert into public.settlements (id, group_id, from_member, to_member, amount_minor, currency, method, occurred_at, note, created_by, updated_by)
    values (v_id, g.id, v_from, v_to, v_amount, v_currency, coalesce(p ->> 'method', 'OTHER'), pz_private.ts((p ->> 'occurred_at')::bigint),
            pz_private.clean(p ->> 'note'), v, v)
    returning * into s;
    v_status := 'created';
  else
    update public.settlements set from_member = v_from, to_member = v_to, amount_minor = v_amount, method = coalesce(p ->> 'method', 'OTHER'),
      occurred_at = pz_private.ts((p ->> 'occurred_at')::bigint), note = pz_private.clean(p ->> 'note'),
      updated_by = v, updated_at = now(), version = version + 1
    where id = v_id returning * into s;
    v_status := 'updated';
  end if;
  perform pz_private.log(g.id, case v_status when 'created' then 'settlement_added' else 'settlement_updated' end, s.id,
    jsonb_build_object('from', (select display_name from public.members where id = s.from_member),
                       'to', (select display_name from public.members where id = s.to_member),
                       'amount_minor', s.amount_minor, 'currency', s.currency));
  return jsonb_build_object('id', s.id, 'version', s.version, 'seq', s.seq, 'status', v_status);
end $$;

create or replace function public.delete_settlement(p_id uuid, p_base_version int) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare s public.settlements; g public.groups;
begin
  select * into s from public.settlements where id = p_id;
  if not found then perform pz_private.fail('not_found', 'This payment no longer exists'); end if;
  g := pz_private.lock_group(s.group_id);
  perform pz_private.my_member(g.id);
  select * into s from public.settlements where id = p_id for update;
  if s.deleted_at is not null then return jsonb_build_object('id', s.id, 'version', s.version, 'seq', s.seq, 'status', 'deleted'); end if;
  if p_base_version is distinct from s.version then
    perform pz_private.fail('conflict', 'Someone else changed this payment. Check the latest version.', s.version::text);
  end if;
  update public.settlements set deleted_at = now(), updated_at = now(), updated_by = auth.uid(), version = version + 1
  where id = p_id returning * into s;
  perform pz_private.log(g.id, 'settlement_deleted', s.id, jsonb_build_object('amount_minor', s.amount_minor, 'currency', s.currency));
  return jsonb_build_object('id', s.id, 'version', s.version, 'seq', s.seq, 'status', 'deleted');
end $$;

-- ---------------------------------------------------------------------------------------------------------------
-- Sync
-- ---------------------------------------------------------------------------------------------------------------

-- p_cursors: {"<group id>": <last seq seen>, ...}. Groups missing from it are sent whole.
-- Returns everything changed since each cursor in the caller's groups, the list of groups they belong to now
-- (a group missing from it was left or removed and its local copy can go), and the new cursors.
create or replace function public.pull_changes(p_cursors jsonb default '{}'::jsonb) returns jsonb
language plpgsql stable security definer set search_path = '' as $$
declare
  v uuid := pz_private.uid();
  v_groups uuid[];
begin
  select coalesce(array_agg(m.group_id), '{}') into v_groups from public.members m where m.user_id = v and m.left_at is null;
  return (
    with c as (
      select gid, coalesce((p_cursors ->> gid::text)::bigint, 0) as since from unnest(v_groups) as gid
    )
    select jsonb_build_object(
      'group_ids', to_jsonb(v_groups),
      'groups', coalesce((select jsonb_agg(pz_private.group_json(g)) from public.groups g join c on c.gid = g.id where g.seq > c.since), '[]'::jsonb),
      'members', coalesce((select jsonb_agg(pz_private.member_json(m) order by m.seq) from public.members m join c on c.gid = m.group_id where m.seq > c.since), '[]'::jsonb),
      'expenses', coalesce((select jsonb_agg(pz_private.expense_json(e) order by e.seq) from public.expenses e join c on c.gid = e.group_id where e.seq > c.since), '[]'::jsonb),
      'settlements', coalesce((select jsonb_agg(pz_private.settlement_json(s) order by s.seq) from public.settlements s join c on c.gid = s.group_id where s.seq > c.since), '[]'::jsonb),
      'cursors', coalesce((select jsonb_object_agg(c.gid, greatest(
          (select g.seq from public.groups g where g.id = c.gid),
          coalesce((select max(m.seq) from public.members m where m.group_id = c.gid), 0),
          coalesce((select max(e.seq) from public.expenses e where e.group_id = c.gid), 0),
          coalesce((select max(s.seq) from public.settlements s where s.group_id = c.gid), 0))) from c), '{}'::jsonb)
    )
  );
end $$;

-- ---------------------------------------------------------------------------------------------------------------
-- Invites and claiming
-- ---------------------------------------------------------------------------------------------------------------

create or replace function pz_private.token_hash(p_token text) returns text
language sql immutable as $$ select encode(sha256(convert_to(p_token, 'UTF8')), 'hex') $$;

-- Creates an invite link token. With p_member_id it is a personal link that claims that guest slot.
-- The token is returned once; only its hash is stored.
create or replace function public.create_invite(p_group_id uuid, p_member_id uuid default null, p_days int default 14, p_max_uses int default null)
returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
  v uuid := pz_private.uid();
  g public.groups := pz_private.lock_group(p_group_id);
  m public.members;
  v_token text := replace(gen_random_uuid()::text || gen_random_uuid()::text, '-', '');
  v_expires timestamptz := now() + make_interval(days => least(greatest(coalesce(p_days, 14), 1), 60));
begin
  perform pz_private.my_member(g.id);
  if p_member_id is not null then
    select * into m from public.members where id = p_member_id and group_id = g.id;
    if not found or m.left_at is not null then perform pz_private.fail('not_found', 'This person is no longer in the group'); end if;
    if m.user_id is not null then perform pz_private.fail('invalid', 'This person has already joined'); end if;
  end if;
  insert into public.invites (group_id, member_id, token_hash, created_by, expires_at, max_uses)
  values (g.id, p_member_id, pz_private.token_hash(v_token), v, v_expires, case when p_member_id is null then p_max_uses else 1 end);
  return jsonb_build_object('token', v_token, 'expires_at', pz_private.ms(v_expires));
end $$;

-- Finds an invite by token. With p_check, also rejects revoked, expired and used-up links.
create or replace function pz_private.find_invite(p_token text, p_lock boolean, p_check boolean default true) returns public.invites
language plpgsql security definer set search_path = '' as $$
declare i public.invites;
begin
  if p_lock then
    select * into i from public.invites where token_hash = pz_private.token_hash(coalesce(p_token, '')) for update;
  else
    select * into i from public.invites where token_hash = pz_private.token_hash(coalesce(p_token, ''));
  end if;
  if not found or (p_check and (i.revoked_at is not null or i.expires_at < now() or (i.max_uses is not null and i.uses >= i.max_uses))) then
    perform pz_private.fail('not_found', 'This invite link has expired. Ask for a new one.');
  end if;
  return i;
end $$;

-- What the join screen shows before accepting: the group, who invited you and the guest slots you could claim.
create or replace function public.preview_invite(p_token text) returns jsonb
language plpgsql stable security definer set search_path = '' as $$
declare v uuid := pz_private.uid(); i public.invites := pz_private.find_invite(p_token, false); g public.groups;
begin
  select * into g from public.groups where id = i.group_id;
  if g.deleted_at is not null then perform pz_private.fail('not_found', 'This group was deleted'); end if;
  return jsonb_build_object(
    'group_id', g.id, 'group_name', g.name, 'kind', g.kind, 'icon', g.icon, 'currency', g.currency,
    'invited_by', pz_private.profile_name(i.created_by),
    'member_count', (select count(*) from public.members where group_id = g.id and left_at is null),
    'already_member', pz_private.is_member(g.id),
    'personal', i.member_id is not null,
    'claimable', coalesce((select jsonb_agg(jsonb_build_object('member_id', m.id, 'display_name', m.display_name) order by m.display_name)
                           from public.members m
                           where m.group_id = g.id and m.user_id is null and m.left_at is null
                             and (i.member_id is null or m.id = i.member_id)), '[]'::jsonb));
end $$;

-- Joins through an invite. p_member_id picks a guest slot to claim ("I'm Ankit"); otherwise you join as a new member.
create or replace function public.accept_invite(p_token text, p_member_id uuid default null) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
  v uuid := pz_private.uid();
  i public.invites := pz_private.find_invite(p_token, true, false);
  g public.groups := pz_private.lock_group(i.group_id);
  m public.members;
  v_target uuid := coalesce(i.member_id, p_member_id);
begin
  -- Tapping any link of a group you're already in just opens it, even if the link has since expired.
  select * into m from public.members where group_id = g.id and user_id = v;
  if found and m.left_at is null then
    return jsonb_build_object('group_id', g.id, 'member_id', m.id, 'status', 'already_member');
  end if;
  i := pz_private.find_invite(p_token, true);
  if i.member_id is not null and p_member_id is not null and p_member_id <> i.member_id then
    perform pz_private.fail('invalid', 'This link is for someone else in the group');
  end if;

  if v_target is not null then
    if m.id is not null then
      -- They left earlier with their own slot; a guest slot can't be claimed while that one exists. Rejoin instead.
      perform pz_private.fail('invalid', 'You were in this group before. Ask to be added back.');
    end if;
    select * into m from public.members where id = v_target and group_id = g.id for update;
    if not found or m.left_at is not null then perform pz_private.fail('not_found', 'This person is no longer in the group'); end if;
    if m.user_id is not null then perform pz_private.fail('invalid', 'Someone has already joined as this person'); end if;
    perform pz_private.claim(m, v, 'invite');
  elsif m.id is not null then
    update public.members set left_at = null, joined_at = now(), display_name = pz_private.profile_name(v) where id = m.id;
    perform pz_private.log(g.id, 'member_joined', m.id, jsonb_build_object('name', pz_private.profile_name(v)));
  else
    insert into public.members (id, group_id, user_id, display_name, added_by)
    values (gen_random_uuid(), g.id, v, pz_private.profile_name(v), i.created_by)
    returning * into m;
    perform pz_private.log(g.id, 'member_joined', m.id, jsonb_build_object('name', m.display_name));
  end if;
  update public.invites set uses = uses + 1 where id = i.id;
  return jsonb_build_object('group_id', g.id, 'member_id', coalesce(v_target, m.id), 'status', 'joined');
end $$;

create or replace function public.revoke_invite(p_token text) returns void
language plpgsql security definer set search_path = '' as $$
declare v uuid := pz_private.uid();
begin
  update public.invites set revoked_at = now()
  where token_hash = pz_private.token_hash(p_token) and revoked_at is null
    and (created_by = v or pz_private.is_member(group_id));
end $$;

-- The caller's verified phone number in E.164 form, or null. Supabase stores phone without the '+'.
create or replace function pz_private.my_verified_phone() returns text
language sql stable security definer set search_path = '' as $$
  select '+' || ltrim(u.phone, '+') from auth.users u
  where u.id = auth.uid() and u.phone is not null and u.phone <> '' and u.phone_confirmed_at is not null
$$;

-- Guest slots added with the caller's verified phone number, in groups they aren't in yet.
-- The app asks before claiming: numbers get reassigned, so nothing is claimed automatically.
create or replace function public.claimable_members() returns jsonb
language plpgsql stable security definer set search_path = '' as $$
declare v uuid := pz_private.uid(); v_phone text := pz_private.my_verified_phone();
begin
  if v_phone is null then return '[]'::jsonb; end if;
  return coalesce((
    select jsonb_agg(jsonb_build_object(
      'member_id', m.id, 'group_id', g.id, 'group_name', g.name, 'display_name', m.display_name,
      'added_by', pz_private.profile_name(m.added_by)) order by g.name)
    from public.members m join public.groups g on g.id = m.group_id
    where m.phone_e164 = v_phone and m.user_id is null and m.left_at is null and g.deleted_at is null
      and not exists (select 1 from public.members x where x.group_id = g.id and x.user_id = v)
  ), '[]'::jsonb);
end $$;

create or replace function public.claim_member(p_member_id uuid) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare v uuid := pz_private.uid(); v_phone text := pz_private.my_verified_phone(); m public.members; g public.groups;
begin
  select * into m from public.members where id = p_member_id;
  if not found then perform pz_private.fail('not_found', 'This person is no longer in the group'); end if;
  g := pz_private.lock_group(m.group_id);
  select * into m from public.members where id = p_member_id for update;
  if v_phone is null or m.phone_e164 is distinct from v_phone then
    perform pz_private.fail('forbidden', 'Verify the phone number this person was added with');
  end if;
  if m.user_id is not null or m.left_at is not null then perform pz_private.fail('invalid', 'Someone has already joined as this person'); end if;
  if exists (select 1 from public.members x where x.group_id = g.id and x.user_id = v) then
    perform pz_private.fail('invalid', 'You are already in this group. Merge the two instead.');
  end if;
  perform pz_private.claim(m, v, 'phone');
  return jsonb_build_object('group_id', g.id, 'member_id', m.id, 'status', 'joined');
end $$;

-- ---------------------------------------------------------------------------------------------------------------
-- Access: row-level security for reads, no direct writes
-- ---------------------------------------------------------------------------------------------------------------

alter table public.profiles enable row level security;
alter table public.devices enable row level security;
alter table public.groups enable row level security;
alter table public.members enable row level security;
alter table public.expenses enable row level security;
alter table public.expense_payers enable row level security;
alter table public.expense_shares enable row level security;
alter table public.settlements enable row level security;
alter table public.activity enable row level security;
alter table public.invites enable row level security;

create policy profiles_own on public.profiles for select to authenticated using (id = (select auth.uid()));
create policy devices_own on public.devices for select to authenticated using (user_id = (select auth.uid()));
create policy groups_member on public.groups for select to authenticated using (pz_private.is_member(id));
create policy members_member on public.members for select to authenticated using (pz_private.is_member(group_id));
create policy expenses_member on public.expenses for select to authenticated using (pz_private.is_member(group_id));
create policy payers_member on public.expense_payers for select to authenticated
  using (exists (select 1 from public.expenses e where e.id = expense_id and pz_private.is_member(e.group_id)));
create policy shares_member on public.expense_shares for select to authenticated
  using (exists (select 1 from public.expenses e where e.id = expense_id and pz_private.is_member(e.group_id)));
create policy settlements_member on public.settlements for select to authenticated using (pz_private.is_member(group_id));
create policy activity_member on public.activity for select to authenticated using (pz_private.is_member(group_id));
-- invites: no policy, so no direct access at all.

-- Supabase grants everything on new tables and functions by default; take it back and allow reads only.
revoke all on all tables in schema public from anon, authenticated;
revoke all on all sequences in schema public from anon, authenticated;
grant select on public.profiles, public.devices, public.groups, public.members, public.expenses, public.expense_payers,
  public.expense_shares, public.settlements, public.activity to authenticated;

revoke execute on all functions in schema public from public, anon, authenticated;
revoke execute on all functions in schema pz_private from public, anon, authenticated;
grant usage on schema pz_private to authenticated;
grant execute on function pz_private.is_member(uuid) to authenticated;

grant execute on function
  public.update_profile(text), public.register_device(text, text), public.unregister_device(text), public.delete_my_account(),
  public.create_group(jsonb), public.update_group(jsonb), public.delete_group(uuid),
  public.add_member(uuid, jsonb), public.update_member(uuid, jsonb), public.remove_member(uuid), public.merge_members(uuid, uuid),
  public.save_expense(jsonb), public.delete_expense(uuid, int), public.save_settlement(jsonb), public.delete_settlement(uuid, int),
  public.pull_changes(jsonb),
  public.create_invite(uuid, uuid, int, int), public.preview_invite(text), public.accept_invite(text, uuid), public.revoke_invite(text),
  public.claimable_members(), public.claim_member(uuid)
to authenticated;
