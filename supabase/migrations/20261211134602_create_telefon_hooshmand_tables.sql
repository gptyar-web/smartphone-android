
create table if not exists public.th_admins (
  user_id uuid primary key references auth.users(id) on delete cascade,
  username text not null unique,
  created_at timestamptz not null default now()
);

create table if not exists public.th_admin_bootstrap (
  id smallint primary key default 1 check (id = 1),
  token_hash text not null,
  expires_at timestamptz not null,
  used_at timestamptz,
  created_at timestamptz not null default now()
);

create table if not exists public.th_app_settings (
  id smallint primary key default 1 check (id = 1),
  creator_first_name text not null default '',
  creator_last_name text not null default '',
  updated_at timestamptz not null default now(),
  updated_by uuid references auth.users(id) on delete set null
);

create table if not exists public.th_app_releases (
  id uuid primary key default gen_random_uuid(),
  version_name text not null,
  version_code integer not null unique check (version_code > 0),
  release_notes text not null default '',
  update_policy text not null check (update_policy in ('optional','mandatory')),
  apk_object_path text not null,
  min_supported_version_code integer not null default 1,
  is_published boolean not null default false,
  published_at timestamptz,
  created_at timestamptz not null default now(),
  created_by uuid references auth.users(id) on delete set null
);

create index if not exists th_app_releases_published_idx
  on public.th_app_releases (is_published, version_code desc);

create table if not exists public.th_app_audit_logs (
  id bigint generated always as identity primary key,
  admin_user_id uuid references auth.users(id) on delete set null,
  action text not null,
  details jsonb not null default '{}'::jsonb,
  created_at timestamptz not null default now()
);

insert into public.th_app_settings (id) values (1)
on conflict (id) do nothing;

-- Original one-time bootstrap seed excluded intentionally. Provision a fresh secret in each environment.

create or replace function public.th_is_admin()
returns boolean
language sql
stable
security definer
set search_path = ''
as $$
  select exists (
    select 1 from public.th_admins a
    where a.user_id = (select auth.uid())
  );
$$;

revoke all on function public.th_is_admin() from public;
grant execute on function public.th_is_admin() to authenticated;

alter table public.th_admins enable row level security;
alter table public.th_admin_bootstrap enable row level security;
alter table public.th_app_settings enable row level security;
alter table public.th_app_releases enable row level security;
alter table public.th_app_audit_logs enable row level security;

drop policy if exists "th_admins_read_self" on public.th_admins;
create policy "th_admins_read_self" on public.th_admins
for select to authenticated
using (user_id = (select auth.uid()));

drop policy if exists "th_settings_public_read" on public.th_app_settings;
create policy "th_settings_public_read" on public.th_app_settings
for select to anon, authenticated
using (true);

drop policy if exists "th_settings_admin_update" on public.th_app_settings;
create policy "th_settings_admin_update" on public.th_app_settings
for update to authenticated
using (public.th_is_admin())
with check (public.th_is_admin());

drop policy if exists "th_releases_public_read_published" on public.th_app_releases;
create policy "th_releases_public_read_published" on public.th_app_releases
for select to anon, authenticated
using (is_published = true);

drop policy if exists "th_releases_admin_all" on public.th_app_releases;
create policy "th_releases_admin_all" on public.th_app_releases
for all to authenticated
using (public.th_is_admin())
with check (public.th_is_admin());

drop policy if exists "th_audit_admin_read" on public.th_app_audit_logs;
create policy "th_audit_admin_read" on public.th_app_audit_logs
for select to authenticated
using (public.th_is_admin());

drop policy if exists "th_audit_admin_insert" on public.th_app_audit_logs;
create policy "th_audit_admin_insert" on public.th_app_audit_logs
for insert to authenticated
with check (public.th_is_admin());

grant select on public.th_admins to authenticated;
grant select on public.th_app_settings to anon, authenticated;
grant update on public.th_app_settings to authenticated;
grant select, insert, update, delete on public.th_app_releases to authenticated;
grant select on public.th_app_releases to anon;
grant select, insert on public.th_app_audit_logs to authenticated;

insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values (
  'telefon-hooshmand-apks',
  'telefon-hooshmand-apks',
  true,
  157286400,
  array['application/vnd.android.package-archive']
)
on conflict (id) do update
set public = excluded.public,
    file_size_limit = excluded.file_size_limit,
    allowed_mime_types = excluded.allowed_mime_types;

drop policy if exists "th_apk_public_read" on storage.objects;
create policy "th_apk_public_read" on storage.objects
for select to anon, authenticated
using (bucket_id = 'telefon-hooshmand-apks');

drop policy if exists "th_apk_admin_upload" on storage.objects;
create policy "th_apk_admin_upload" on storage.objects
for insert to authenticated
with check (
  bucket_id = 'telefon-hooshmand-apks'
  and public.th_is_admin()
);

drop policy if exists "th_apk_admin_update" on storage.objects;
create policy "th_apk_admin_update" on storage.objects
for update to authenticated
using (
  bucket_id = 'telefon-hooshmand-apks'
  and public.th_is_admin()
)
with check (
  bucket_id = 'telefon-hooshmand-apks'
  and public.th_is_admin()
);

drop policy if exists "th_apk_admin_delete" on storage.objects;
create policy "th_apk_admin_delete" on storage.objects
for delete to authenticated
using (
  bucket_id = 'telefon-hooshmand-apks'
  and public.th_is_admin()
);
