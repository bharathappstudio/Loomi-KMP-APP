create table if not exists public.user_profiles (
  firebase_uid text primary key
);

alter table public.user_profiles
  add column if not exists name text,
  add column if not exists email text,
  add column if not exists photo text,
  add column if not exists fcm_id text,
  add column if not exists storage_used_bytes bigint,
  add column if not exists storage_total_bytes bigint,
  add column if not exists app_used_bytes bigint;

-- needed for on_conflict=firebase_uid
create unique index if not exists user_profiles_firebase_uid_key
  on public.user_profiles (firebase_uid);

alter table public.user_profiles enable row level security;
grant select, insert, update on public.user_profiles to authenticated;

-- each user can read and write only their own row
drop policy if exists "own row select" on public.user_profiles;
create policy "own row select" on public.user_profiles for select to authenticated
  using ((select auth.jwt()->>'sub') = firebase_uid);

drop policy if exists "own row insert" on public.user_profiles;
create policy "own row insert" on public.user_profiles for insert to authenticated
  with check ((select auth.jwt()->>'sub') = firebase_uid);

drop policy if exists "own row update" on public.user_profiles;
create policy "own row update" on public.user_profiles for update to authenticated
  using ((select auth.jwt()->>'sub') = firebase_uid)
  with check ((select auth.jwt()->>'sub') = firebase_uid);
