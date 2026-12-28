create table if not exists public.user_profiles (
    firebase_uid text primary key,
    name text not null default '',
    email text not null default '',
    photo text not null default '',
    fcm_id text
);

alter table public.user_profiles enable row level security;

grant select, insert, update on public.user_profiles to authenticated;

create policy "Users can read their own profile"
    on public.user_profiles
    for select
    to authenticated
    using ((select auth.uid()::text) = firebase_uid);

create policy "Users can insert their own profile"
    on public.user_profiles
    for insert
    to authenticated
    with check ((select auth.uid()::text) = firebase_uid);

create policy "Users can update their own profile"
    on public.user_profiles
    for update
    to authenticated
    using ((select auth.uid()::text) = firebase_uid)
    with check ((select auth.uid()::text) = firebase_uid);
