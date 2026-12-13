-- Tests for the shared splits migration. Run with supabase/tests-local/run.sh (plain Postgres, no Docker needed).
\set ON_ERROR_STOP on
\set QUIET on
\o /dev/null
set client_min_messages = notice;

-- ---------------------------------------------------------------------------------------------------------------
-- Helpers (test only)
-- ---------------------------------------------------------------------------------------------------------------
create schema t;
grant usage on schema t to anon, authenticated;

create function t.uid(p_name text) returns uuid language sql immutable as $$
  select case p_name
    when 'alice' then '00000000-0000-4000-8000-0000000000a1'
    when 'bob'   then '00000000-0000-4000-8000-0000000000b1'
    when 'carol' then '00000000-0000-4000-8000-0000000000c1'
    when 'dave'  then '00000000-0000-4000-8000-0000000000d1' end::uuid
$$;

-- Signs in as a user for the rest of the session (run "set role authenticated" after it).
create function t.login(p_name text) returns void language sql as $$
  select set_config('request.jwt.claims', json_build_object('sub', t.uid(p_name), 'role', 'authenticated')::text, false)
$$;

create function t.eq(actual anyelement, expected anyelement, label text) returns void language plpgsql as $$
begin
  if actual is distinct from expected then raise exception 'FAIL %: expected %, got %', label, expected, actual; end if;
  raise notice 'ok - %', label;
end $$;

-- Runs sql and expects it to fail with the given hint (or 'denied' for a permission error).
create function t.fails(sql text, expected text, label text) returns void language plpgsql as $$
declare v_hint text; v_state text; v_msg text;
begin
  begin
    execute sql;
  exception when others then
    get stacked diagnostics v_hint = pg_exception_hint, v_state = returned_sqlstate, v_msg = message_text;
    if expected = 'denied' and v_state = '42501' then raise notice 'ok - % (%)', label, v_msg; return; end if;
    if v_hint is distinct from expected then
      raise exception 'FAIL %: expected %, got hint % state % (%)', label, expected, v_hint, v_state, v_msg;
    end if;
    raise notice 'ok - % (%)', label, v_msg;
    return;
  end;
  raise exception 'FAIL %: expected an error', label;
end $$;

-- Equal split of a total across members, payer pays all.
create function t.expense(p_id text, p_group text, p_title text, p_amount bigint, p_currency text, p_payer text, p_members text[], p_base int default null)
returns jsonb language sql as $$
  select jsonb_build_object(
    'id', p_id, 'group_id', p_group, 'base_version', p_base, 'title', p_title, 'amount_minor', p_amount, 'currency', p_currency,
    'category', 'food', 'occurred_at', 1765627200000, 'split_method', 'EQUAL',
    'payers', jsonb_build_array(jsonb_build_object('member_id', p_payer, 'amount_minor', p_amount)),
    'shares', (select jsonb_agg(jsonb_build_object('member_id', m,
                 'amount_minor', p_amount / array_length(p_members, 1) + case when i <= p_amount % array_length(p_members, 1) then 1 else 0 end))
               from unnest(p_members) with ordinality as x(m, i)))
$$;

create function t.nets(p_group uuid) returns jsonb language sql security definer as $$
  select jsonb_object_agg(m.display_name, n.net) from pz_private.group_nets(p_group) n join public.members m on m.id = n.member_id
$$;

create function t.net_sum(p_group uuid) returns numeric language sql security definer as $$
  select sum(net) from pz_private.group_nets(p_group)
$$;

grant execute on all functions in schema t to anon, authenticated;

\set goa    '11111111-1111-4111-8111-111111111111'
\set flat   '22222222-2222-4222-8222-222222222222'
\set tokyo  '33333333-3333-4333-8333-333333333333'
\set m_alice '''aaaaaaaa-0000-4000-8000-000000000001'''
\set m_bob   '''aaaaaaaa-0000-4000-8000-000000000002'''
\set m_dan   '''aaaaaaaa-0000-4000-8000-000000000003'''
\set m_dan2  '''aaaaaaaa-0000-4000-8000-000000000004'''

insert into auth.users (id, email, raw_user_meta_data) values
  (t.uid('alice'), 'alice@example.com', '{"full_name": "Alice Rao"}'),
  (t.uid('bob'),   'bob@example.com',   '{}'),
  (t.uid('carol'), 'carol@example.com', '{"name": "Carol"}'),
  (t.uid('dave'),  'dave@example.com',  '{}');

select t.eq((select display_name from public.profiles where id = t.uid('alice')), 'Alice Rao', 'profile created from sign-in name');
select t.eq((select display_name from public.profiles where id = t.uid('bob')), 'bob', 'profile falls back to the email name');

-- ---------------------------------------------------------------------------------------------------------------
-- Anonymous callers get nothing
-- ---------------------------------------------------------------------------------------------------------------
set role anon;
select t.fails($$ select public.pull_changes('{}') $$, 'denied', 'anon cannot call functions');
select t.fails($$ select * from public.groups $$, 'denied', 'anon cannot read tables');
reset role;

-- ---------------------------------------------------------------------------------------------------------------
-- Creating a group with guests
-- ---------------------------------------------------------------------------------------------------------------
select t.login('alice'); set role authenticated;

select public.create_group(jsonb_build_object(
  'id', :'goa', 'name', 'Goa Trip', 'kind', 'TRIP', 'icon', 'plane', 'currency', 'inr',
  'me', jsonb_build_object('id', :m_alice),
  'members', jsonb_build_array(
    jsonb_build_object('id', :m_bob, 'display_name', 'Bob', 'phone', '+919800000001'),
    jsonb_build_object('id', :m_dan, 'display_name', 'Dan'),
    jsonb_build_object('id', :m_dan2, 'display_name', 'Dan K'))));
select t.eq((select currency from public.groups where id = :'goa'), 'INR', 'group created, currency upper-cased');
select t.eq((select count(*) from public.members where group_id = :'goa'), 4::bigint, 'creator plus three guests');
select t.eq((select display_name from public.members where id = :m_alice), 'Alice Rao', 'creator named from profile');
select t.eq((public.create_group(jsonb_build_object('id', :'goa', 'name', 'Different'))) ->> 'name', 'Goa Trip', 'retrying create returns the existing group');
select t.fails($$ insert into public.groups (id, name, kind, currency) values (gen_random_uuid(), 'x', 'TRIP', 'INR') $$, 'denied', 'no direct inserts');
select t.fails($$ update public.groups set name = 'x' $$, 'denied', 'no direct updates');
select t.fails($$ select * from public.invites $$, 'denied', 'invites are never readable');

-- ---------------------------------------------------------------------------------------------------------------
-- Expenses: validation, versions, retries
-- ---------------------------------------------------------------------------------------------------------------
select t.eq(public.save_expense(t.expense('eeeeeeee-0000-4000-8000-000000000001', :'goa', 'Villa', 1200000, 'INR', :m_alice,
  array[:m_alice, :m_bob, :m_dan])) ->> 'status', 'created', 'expense created');
select t.eq((select string_agg(amount_minor::text, ',' order by amount_minor) from public.expense_shares
             where expense_id = 'eeeeeeee-0000-4000-8000-000000000001'), '400000,400000,400000', 'shares stored');

select t.fails(format($$ select public.save_expense(%L::jsonb) $$,
  t.expense('eeeeeeee-0000-4000-8000-000000000002', :'goa', 'Cab', 1000, 'EUR', :m_alice, array[:m_alice])), 'invalid', 'wrong currency rejected');
select t.fails(format($$ select public.save_expense(%L::jsonb) $$,
  jsonb_set(t.expense('eeeeeeee-0000-4000-8000-000000000002', :'goa', 'Cab', 1000, 'INR', :m_alice, array[:m_alice, :m_bob]),
            '{shares,0,amount_minor}', '1')), 'invalid', 'shares must add up');
select t.fails(format($$ select public.save_expense(%L::jsonb) $$,
  jsonb_set(t.expense('eeeeeeee-0000-4000-8000-000000000002', :'goa', 'Cab', 1000, 'INR', :m_alice, array[:m_alice]),
            '{payers,0,amount_minor}', '999')), 'invalid', 'payers must add up');
select t.fails(format($$ select public.save_expense(%L::jsonb) $$,
  t.expense('eeeeeeee-0000-4000-8000-000000000002', :'goa', '  ', 1000, 'INR', :m_alice, array[:m_alice])), 'invalid', 'description required');
select t.fails(format($$ select public.save_expense(%L::jsonb) $$,
  t.expense('eeeeeeee-0000-4000-8000-000000000002', :'goa', 'Cab', 1000, 'INR', :m_alice, array[:m_alice, '99999999-0000-4000-8000-000000000000'])),
  'invalid', 'members must belong to the group');

select t.eq(public.save_expense(t.expense('eeeeeeee-0000-4000-8000-000000000001', :'goa', 'Villa', 1200000, 'INR', :m_alice,
  array[:m_alice, :m_bob, :m_dan])) ->> 'status', 'exists', 'retried create is a no-op');
select t.eq(public.save_expense(t.expense('eeeeeeee-0000-4000-8000-000000000001', :'goa', 'Villa (2 nights)', 1200000, 'INR', :m_alice,
  array[:m_alice, :m_bob, :m_dan], 1)) ->> 'version', '2', 'edit bumps the version');
select t.fails(format($$ select public.save_expense(%L::jsonb) $$,
  t.expense('eeeeeeee-0000-4000-8000-000000000001', :'goa', 'Stale edit', 1200000, 'INR', :m_alice, array[:m_alice], 1)),
  'conflict', 'edit from an old version is a conflict');
select t.eq((select title from public.expenses where id = 'eeeeeeee-0000-4000-8000-000000000001'), 'Villa (2 nights)', 'conflict left the expense alone');

-- Whole-unit currencies.
select public.create_group(jsonb_build_object('id', :'tokyo', 'name', 'Tokyo', 'kind', 'TRIP', 'currency', 'JPY',
  'members', jsonb_build_array(jsonb_build_object('id', 'bbbbbbbb-0000-4000-8000-000000000001', 'display_name', 'Ken'))));
select t.fails(format($$ select public.save_expense(%L::jsonb) $$,
  t.expense('eeeeeeee-0000-4000-8000-000000000009', :'tokyo', 'Ramen', 100050, 'JPY', (select id::text from public.members where group_id = :'tokyo' and user_id is not null),
            array[(select id::text from public.members where group_id = :'tokyo' and user_id is not null)])), 'invalid', 'JPY has no decimals');
select t.fails(format($$ select public.update_group(%L::jsonb) $$, jsonb_build_object('id', :'goa', 'base_version', 1, 'currency', 'EUR')),
  'invalid', 'currency locked once there are expenses');
select t.eq((public.update_group(jsonb_build_object('id', :'tokyo', 'base_version', 1, 'currency', 'USD'))) ->> 'currency', 'USD', 'empty group can change currency');
select t.fails(format($$ select public.update_group(%L::jsonb) $$, jsonb_build_object('id', :'tokyo', 'base_version', 1, 'name', 'x')),
  'conflict', 'group edit from an old version is a conflict');

-- ---------------------------------------------------------------------------------------------------------------
-- Outsiders see nothing
-- ---------------------------------------------------------------------------------------------------------------
reset role; select t.login('dave'); set role authenticated;
select t.eq((select count(*) from public.groups), 0::bigint, 'outsider sees no groups');
select t.eq((select count(*) from public.expenses), 0::bigint, 'outsider sees no expenses');
select t.eq((select count(*) from public.activity), 0::bigint, 'outsider sees no activity');
select t.eq(public.pull_changes() -> 'group_ids', '[]'::jsonb, 'outsider pulls nothing');
select t.fails(format($$ select public.save_expense(%L::jsonb) $$,
  t.expense('eeeeeeee-0000-4000-8000-000000000003', :'goa', 'Sneaky', 100, 'INR', :m_alice, array[:m_alice])), 'forbidden', 'outsider cannot add expenses');
select t.fails(format($$ select public.create_invite(%L) $$, :'goa'), 'forbidden', 'outsider cannot create invites');

-- ---------------------------------------------------------------------------------------------------------------
-- Invites: a personal link claims Bob's guest slot with its history
-- ---------------------------------------------------------------------------------------------------------------
reset role; select t.login('alice'); set role authenticated;
select (public.create_invite(:'goa', :m_bob)) ->> 'token' as bob_token \gset
select (public.create_invite(:'goa')) ->> 'token' as group_token \gset
select (public.create_invite(:'goa', null, 1, 1)) ->> 'token' as single_use_token \gset
select t.eq(length(:'bob_token'), 64, 'token is 64 hex characters');

reset role;
select t.eq((select count(*) from public.invites where token_hash = :'bob_token'), 0::bigint, 'token is not stored in plain text');
select t.login('bob'); set role authenticated;
select t.eq((public.preview_invite(:'bob_token')) ->> 'group_name', 'Goa Trip', 'preview shows the group');
select t.eq((public.preview_invite(:'bob_token')) -> 'claimable' -> 0 ->> 'display_name', 'Bob', 'personal link offers only Bob''s slot');
select t.eq((public.preview_invite(:'group_token')) -> 'claimable', jsonb_build_array(
  jsonb_build_object('member_id', :m_bob, 'display_name', 'Bob'),
  jsonb_build_object('member_id', :m_dan, 'display_name', 'Dan'),
  jsonb_build_object('member_id', :m_dan2, 'display_name', 'Dan K')), 'group link lists unclaimed guests');
select t.fails(format($$ select public.accept_invite(%L, %L) $$, :'bob_token', :m_dan), 'invalid', 'personal link cannot claim another slot');
select t.eq((public.accept_invite(:'bob_token')) ->> 'member_id', :m_bob, 'Bob claims his slot');
select t.eq((public.accept_invite(:'bob_token')) ->> 'status', 'already_member', 'accepting again is harmless');
select t.eq((select user_id from public.members where id = :m_bob), t.uid('bob'), 'slot linked to Bob''s account');
select t.eq((select display_name from public.members where id = :m_bob), 'bob', 'slot now shows Bob''s profile name');
select t.eq((select count(*) from public.expense_shares where member_id = :m_bob), 1::bigint, 'Bob sees his past share');
select t.eq((select count(*) from public.activity where kind = 'member_claimed'), 1::bigint, 'claim recorded in activity');

reset role; select t.login('carol'); set role authenticated;
select t.fails(format($$ select public.accept_invite(%L) $$, :'bob_token'), 'not_found', 'used personal link is dead');
select t.fails(format($$ select public.accept_invite(%L, %L) $$, :'group_token', :m_bob), 'invalid', 'cannot claim a slot someone joined as');
select t.eq((public.accept_invite(:'single_use_token')) ->> 'status', 'joined', 'group link joins as a new member');
select t.eq((select display_name from public.members where user_id = t.uid('carol') and group_id = :'goa'), 'Carol', 'new member named from profile');
reset role; select t.login('dave'); set role authenticated;
select t.fails(format($$ select public.accept_invite(%L) $$, :'single_use_token'), 'not_found', 'single-use link stops after one use');
select t.fails($$ select public.accept_invite('nope') $$, 'not_found', 'unknown token');
reset role;
update public.invites set expires_at = now() - interval '1 minute' where token_hash = pz_private.token_hash(:'group_token');
select t.login('dave'); set role authenticated;
select t.fails(format($$ select public.accept_invite(%L) $$, :'group_token'), 'not_found', 'expired link');

-- ---------------------------------------------------------------------------------------------------------------
-- Claiming by verified phone number
-- ---------------------------------------------------------------------------------------------------------------
reset role; select t.login('alice'); set role authenticated;
select public.create_group(jsonb_build_object('id', :'flat', 'name', 'Flat', 'kind', 'HOME', 'currency', 'INR',
  'members', jsonb_build_array(jsonb_build_object('id', 'cccccccc-0000-4000-8000-000000000001', 'display_name', 'Dave', 'phone', '+919800000004'))));
reset role; select t.login('dave'); set role authenticated;
select t.eq(public.claimable_members(), '[]'::jsonb, 'no suggestions without a verified phone');
select t.fails($$ select public.claim_member('cccccccc-0000-4000-8000-000000000001') $$, 'forbidden', 'cannot claim without the verified number');
reset role;
update auth.users set phone = '919800000004', phone_confirmed_at = now() where id = t.uid('dave');
select t.login('dave'); set role authenticated;
select t.eq(public.claimable_members() -> 0 ->> 'group_name', 'Flat', 'verified phone finds the guest slot');
select t.eq((public.claim_member('cccccccc-0000-4000-8000-000000000001')) ->> 'status', 'joined', 'Dave claims it');
select t.eq(public.claimable_members(), '[]'::jsonb, 'nothing left to claim');

-- ---------------------------------------------------------------------------------------------------------------
-- Balances, removal, settlements
-- ---------------------------------------------------------------------------------------------------------------
reset role; select t.login('alice'); set role authenticated;
select public.save_expense(t.expense('eeeeeeee-0000-4000-8000-000000000004', :'goa', 'Dinner', 60000, 'INR', :m_dan2, array[:m_alice, :m_dan2]));
select t.eq(t.nets(:'goa'), '{"Alice Rao": 770000, "bob": -400000, "Dan": -400000, "Dan K": 30000, "Carol": 0}'::jsonb, 'nets add up to zero');
select t.fails(format($$ select public.remove_member(%L) $$, :m_dan), 'invalid', 'cannot remove someone who owes');
select public.save_settlement(jsonb_build_object('id', 'ffffffff-0000-4000-8000-000000000001', 'group_id', :'goa', 'from_member', :m_dan,
  'to_member', :m_alice, 'amount_minor', 400000, 'currency', 'INR', 'method', 'UPI', 'occurred_at', 1765627200000));
select public.save_settlement(jsonb_build_object('id', 'ffffffff-0000-4000-8000-000000000002', 'group_id', :'goa', 'from_member', :m_alice,
  'to_member', :m_dan2, 'amount_minor', 10000, 'currency', 'INR', 'method', 'CASH', 'occurred_at', 1765627200000));
select t.fails(format($$ select public.save_settlement(%L::jsonb) $$, jsonb_build_object('id', 'ffffffff-0000-4000-8000-000000000003', 'group_id', :'goa',
  'from_member', :m_alice, 'to_member', :m_alice, 'amount_minor', 1, 'currency', 'INR', 'occurred_at', 1)), 'invalid', 'payment to oneself rejected');
select t.fails(format($$ select public.save_settlement(%L::jsonb) $$, jsonb_build_object('id', 'ffffffff-0000-4000-8000-000000000003', 'group_id', :'goa',
  'from_member', :m_bob, 'to_member', :m_alice, 'amount_minor', 100, 'currency', 'USD', 'occurred_at', 1)), 'invalid', 'payment in another currency rejected');
select t.eq((t.nets(:'goa') ->> 'Dan')::bigint, 0::bigint, 'Dan settled');
select t.eq((public.remove_member(:m_dan)) ->> 'left_at' is not null, true, 'settled member can be removed');
select t.fails(format($$ select public.delete_group(%L) $$, :'goa'), 'invalid', 'unsettled group cannot be deleted');

-- ---------------------------------------------------------------------------------------------------------------
-- Merging a duplicate guest keeps every amount
-- ---------------------------------------------------------------------------------------------------------------
select public.add_member(:'goa', jsonb_build_object('id', 'aaaaaaaa-0000-4000-8000-000000000005', 'display_name', 'Danny'));
select public.save_expense(t.expense('eeeeeeee-0000-4000-8000-000000000005', :'goa', 'Snacks', 900, 'INR', 'aaaaaaaa-0000-4000-8000-000000000005',
  array[:m_alice, 'aaaaaaaa-0000-4000-8000-000000000005', :m_dan2]));
-- Payments involving the duplicate: one with the person kept (cancels out), one with someone else (moves over).
select public.save_settlement(jsonb_build_object('id', 'ffffffff-0000-4000-8000-000000000004', 'group_id', :'goa', 'from_member', :m_dan2,
  'to_member', 'aaaaaaaa-0000-4000-8000-000000000005', 'amount_minor', 100, 'currency', 'INR', 'method', 'CASH', 'occurred_at', 1765627200000));
select public.save_settlement(jsonb_build_object('id', 'ffffffff-0000-4000-8000-000000000005', 'group_id', :'goa', 'from_member', :m_alice,
  'to_member', 'aaaaaaaa-0000-4000-8000-000000000005', 'amount_minor', 200, 'currency', 'INR', 'method', 'CASH', 'occurred_at', 1765627200000));
select t.nets(:'goa') ->> 'Danny' as danny, t.nets(:'goa') ->> 'Dan K' as dank \gset
select public.merge_members(:m_dan2, 'aaaaaaaa-0000-4000-8000-000000000005');
select t.eq((t.nets(:'goa') ->> 'Dan K')::bigint, :danny::bigint + :dank::bigint, 'merged balance is the sum of both');
select t.eq((select amount_minor from public.expense_shares where expense_id = 'eeeeeeee-0000-4000-8000-000000000005' and member_id = :m_dan2), 600::bigint,
  'shares on one expense are combined');
select t.eq((select count(*) from public.expense_shares where member_id = 'aaaaaaaa-0000-4000-8000-000000000005'), 0::bigint, 'nothing left on the duplicate');
select t.eq((select deleted_at is not null from public.settlements where id = 'ffffffff-0000-4000-8000-000000000004'), true, 'payment between the two is cancelled');
select t.eq((select to_member from public.settlements where id = 'ffffffff-0000-4000-8000-000000000005'), :m_dan2::uuid, 'payment from someone else moves to the person kept');
select t.eq(t.net_sum(:'goa'), 0::numeric, 'group still balances after merge');
select t.fails(format($$ select public.merge_members(%L, %L) $$, :m_dan2, :m_bob), 'invalid', 'a joined member cannot be merged away');

-- ---------------------------------------------------------------------------------------------------------------
-- Sync: per-group cursors
-- ---------------------------------------------------------------------------------------------------------------
reset role; select t.login('bob'); set role authenticated;
select public.pull_changes() as first \gset
select t.eq((:'first'::jsonb -> 'group_ids'), jsonb_build_array(:'goa'), 'Bob is in one group');
select t.eq(jsonb_array_length(:'first'::jsonb -> 'expenses'), 3, 'first pull has every expense');
select t.eq((select count(*)::int from jsonb_array_elements(:'first'::jsonb -> 'members') m where (m ->> 'is_me')::boolean), 1, 'Bob''s own slot is marked');
select t.eq(:'first'::jsonb -> 'expenses' -> 0 -> 'payers' -> 0 ->> 'member_id' is not null, true, 'expenses include payers');
select (:'first'::jsonb -> 'cursors')::text as cursors \gset
select public.pull_changes(:'cursors'::jsonb) as second \gset
select t.eq(jsonb_array_length(:'second'::jsonb -> 'expenses') + jsonb_array_length(:'second'::jsonb -> 'members')
  + jsonb_array_length(:'second'::jsonb -> 'groups') + jsonb_array_length(:'second'::jsonb -> 'settlements'), 0, 'nothing new since the cursor');
select public.delete_expense('eeeeeeee-0000-4000-8000-000000000004', (select version from public.expenses where id = 'eeeeeeee-0000-4000-8000-000000000004'));
select public.pull_changes(:'cursors'::jsonb) as third \gset
select t.eq(jsonb_array_length(:'third'::jsonb -> 'expenses'), 1, 'only the changed expense comes back');
select t.eq(:'third'::jsonb -> 'expenses' -> 0 ->> 'deleted_at' is not null, true, 'deletion arrives as a tombstone');
select t.fails(format($$ select public.delete_expense(%L, 1) $$, 'eeeeeeee-0000-4000-8000-000000000001'), 'conflict', 'delete from an old version is a conflict');

-- Leaving drops the group from the list so the phone can remove its copy.
reset role; select t.login('carol'); set role authenticated;
select public.remove_member((select id from public.members where user_id = t.uid('carol') and group_id = :'goa'));
select t.eq(public.pull_changes() -> 'group_ids', '[]'::jsonb, 'after leaving, the group is gone from the list');
select t.eq((select count(*) from public.expenses), 0::bigint, 'and its expenses are no longer readable');

-- ---------------------------------------------------------------------------------------------------------------
-- Devices and account deletion
-- ---------------------------------------------------------------------------------------------------------------
reset role; select t.login('bob'); set role authenticated;
select public.register_device('fcm-token-bob');
select t.eq((select count(*) from public.devices), 1::bigint, 'device registered');
select public.update_profile('Bob Mehta');
select t.eq((select display_name from public.profiles), 'Bob Mehta', 'profile renamed');
select public.delete_my_account();
reset role;
select t.eq((select user_id from public.members where id = :m_bob), null::uuid, 'deleted account leaves an unlinked guest slot');
select t.eq((select count(*) from public.expense_shares where member_id = :m_bob), 1::bigint, 'and the history stays');
select t.eq((select count(*) from public.devices where user_id = t.uid('bob')), 0::bigint, 'devices removed with the account');
select t.eq(t.net_sum(:'goa'), 0::numeric, 'group still balances');

\echo 'ALL TESTS PASSED'
