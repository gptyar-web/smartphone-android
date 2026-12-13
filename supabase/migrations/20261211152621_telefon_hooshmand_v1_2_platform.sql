
alter table public.th_admins add column if not exists role text not null default 'owner';
alter table public.th_admins drop constraint if exists th_admins_role_check;
alter table public.th_admins add constraint th_admins_role_check check (role in ('owner','publisher','viewer'));

alter table public.th_app_settings
  add column if not exists app_description text not null default 'شماره‌گیر هوشمند با طراحی مشکی و قرمز',
  add column if not exists support_email text not null default '',
  add column if not exists maintenance_mode boolean not null default false,
  add column if not exists maintenance_message text not null default '',
  add column if not exists feature_flags jsonb not null default '{}'::jsonb,
  add column if not exists support_enabled boolean not null default true;

alter table public.th_app_releases
  add column if not exists channel text not null default 'stable',
  add column if not exists rollout_percent integer not null default 100,
  add column if not exists apk_sha256 text;
alter table public.th_app_releases drop constraint if exists th_app_releases_channel_check;
alter table public.th_app_releases add constraint th_app_releases_channel_check check (channel in ('stable','beta'));
alter table public.th_app_releases drop constraint if exists th_app_releases_rollout_check;
alter table public.th_app_releases add constraint th_app_releases_rollout_check check (rollout_percent between 0 and 100);

create table if not exists public.th_app_shortcuts (
 id uuid primary key default gen_random_uuid(), code text not null unique check (code ~ '^[0-9*#]{1,12}$'),
 package_name text not null check (package_name in ('com.gptyar.application','com.activision.callofduty.shooter','com.garena.game.codm')),
 display_name text not null, is_active boolean not null default true, sort_order integer not null default 0,
 created_by uuid references auth.users(id), created_at timestamptz not null default now(), updated_at timestamptz not null default now()
);
create table if not exists public.th_app_announcements (
 id uuid primary key default gen_random_uuid(), title text not null check (length(btrim(title)) between 1 and 120),
 body text not null check (length(btrim(body)) between 1 and 3000),
 target_channel text not null default 'all' check (target_channel in ('all','stable','beta')),
 min_version_code integer not null default 1, max_version_code integer, is_published boolean not null default false,
 published_at timestamptz, created_by uuid references auth.users(id), created_at timestamptz not null default now()
);
create table if not exists public.th_app_release_drafts (
 id uuid primary key default gen_random_uuid(), version_name text not null, version_code integer not null check (version_code > 0),
 release_notes text not null default '', update_policy text not null check (update_policy in ('optional','mandatory')),
 min_supported_version_code integer not null default 1, channel text not null default 'stable' check (channel in ('stable','beta')),
 rollout_percent integer not null default 100 check (rollout_percent between 0 and 100), apk_object_path text,
 created_by uuid references auth.users(id), created_at timestamptz not null default now(), updated_at timestamptz not null default now()
);
create table if not exists public.th_app_installations (
 install_id uuid primary key, app_version_code integer not null default 1, app_version_name text not null default '',
 android_sdk integer, channel text not null default 'stable' check (channel in ('stable','beta')),
 first_seen_at timestamptz not null default now(), last_seen_at timestamptz not null default now()
);
create table if not exists public.th_app_update_events (
 id bigint generated always as identity primary key, installation_id uuid references public.th_app_installations(install_id) on delete set null,
 event_type text not null check (event_type in ('update_available','download_started','download_completed','install_opened','update_failed','app_opened')),
 from_version_code integer, to_version_code integer, details jsonb not null default '{}'::jsonb, created_at timestamptz not null default now()
);
create table if not exists public.th_app_diagnostics (
 id bigint generated always as identity primary key, installation_id uuid references public.th_app_installations(install_id) on delete set null,
 app_version_code integer not null default 1, android_sdk integer, error_code text not null, message text not null default '',
 created_at timestamptz not null default now()
);
create table if not exists public.th_support_tickets (
 id uuid primary key default gen_random_uuid(), installation_id uuid not null, access_token_hash text not null,
 subject text not null check (length(btrim(subject)) between 1 and 120),
 status text not null default 'open' check (status in ('open','in_progress','answered','closed')),
 created_at timestamptz not null default now(), updated_at timestamptz not null default now(), last_message_at timestamptz not null default now()
);
create table if not exists public.th_support_messages (
 id bigint generated always as identity primary key, ticket_id uuid not null references public.th_support_tickets(id) on delete cascade,
 sender_role text not null check (sender_role in ('user','admin')), sender_user_id uuid references auth.users(id),
 message text not null check (length(btrim(message)) between 1 and 4000), created_at timestamptz not null default now()
);
create index if not exists th_support_tickets_last_message_idx on public.th_support_tickets(last_message_at desc);
create index if not exists th_support_tickets_install_idx on public.th_support_tickets(installation_id,created_at desc);
create index if not exists th_support_messages_ticket_idx on public.th_support_messages(ticket_id,created_at);
create index if not exists th_app_update_events_created_idx on public.th_app_update_events(created_at desc);
create index if not exists th_app_diagnostics_created_idx on public.th_app_diagnostics(created_at desc);

create or replace function public.th_is_owner() returns boolean language sql stable set search_path = ''
as $$ select exists (select 1 from public.th_admins a where a.user_id=(select auth.uid()) and a.role='owner'); $$;
create or replace function public.th_can_publish() returns boolean language sql stable set search_path = ''
as $$ select exists (select 1 from public.th_admins a where a.user_id=(select auth.uid()) and a.role in ('owner','publisher')); $$;

drop policy if exists th_releases_admin_all on public.th_app_releases;
create policy th_releases_publish_manage on public.th_app_releases for all to authenticated
using (public.th_can_publish()) with check (public.th_can_publish());
drop policy if exists th_settings_admin_update on public.th_app_settings;
create policy th_settings_owner_update on public.th_app_settings for update to authenticated
using (public.th_is_owner()) with check (public.th_is_owner());

alter table public.th_app_shortcuts enable row level security;
alter table public.th_app_announcements enable row level security;
alter table public.th_app_release_drafts enable row level security;
alter table public.th_app_installations enable row level security;
alter table public.th_app_update_events enable row level security;
alter table public.th_app_diagnostics enable row level security;
alter table public.th_support_tickets enable row level security;
alter table public.th_support_messages enable row level security;

drop policy if exists th_shortcuts_public_read on public.th_app_shortcuts;
create policy th_shortcuts_public_read on public.th_app_shortcuts for select to anon,authenticated using (is_active=true);
drop policy if exists th_shortcuts_owner_manage on public.th_app_shortcuts;
create policy th_shortcuts_owner_manage on public.th_app_shortcuts for all to authenticated
using (public.th_is_owner()) with check (public.th_is_owner());
drop policy if exists th_announcements_public_read on public.th_app_announcements;
create policy th_announcements_public_read on public.th_app_announcements for select to anon,authenticated using (is_published=true);
drop policy if exists th_announcements_publish_manage on public.th_app_announcements;
create policy th_announcements_publish_manage on public.th_app_announcements for all to authenticated
using (public.th_can_publish()) with check (public.th_can_publish());
drop policy if exists th_release_drafts_manage on public.th_app_release_drafts;
create policy th_release_drafts_manage on public.th_app_release_drafts for all to authenticated
using (public.th_can_publish()) with check (public.th_can_publish());
drop policy if exists th_installations_admin_read on public.th_app_installations;
create policy th_installations_admin_read on public.th_app_installations for select to authenticated using (public.th_is_admin());
drop policy if exists th_update_events_admin_read on public.th_app_update_events;
create policy th_update_events_admin_read on public.th_app_update_events for select to authenticated using (public.th_is_admin());
drop policy if exists th_diagnostics_admin_read on public.th_app_diagnostics;
create policy th_diagnostics_admin_read on public.th_app_diagnostics for select to authenticated using (public.th_is_admin());
drop policy if exists th_support_tickets_admin_read on public.th_support_tickets;
create policy th_support_tickets_admin_read on public.th_support_tickets for select to authenticated using (public.th_is_admin());
drop policy if exists th_support_tickets_admin_update on public.th_support_tickets;
create policy th_support_tickets_admin_update on public.th_support_tickets for update to authenticated
using (public.th_is_admin()) with check (public.th_is_admin());
drop policy if exists th_support_messages_admin_read on public.th_support_messages;
create policy th_support_messages_admin_read on public.th_support_messages for select to authenticated using (public.th_is_admin());
drop policy if exists th_support_messages_admin_insert on public.th_support_messages;
create policy th_support_messages_admin_insert on public.th_support_messages for insert to authenticated
with check (sender_role='admin' and sender_user_id=(select auth.uid()) and public.th_is_admin());

grant select on public.th_app_shortcuts to anon,authenticated;
grant select on public.th_app_announcements to anon,authenticated;
grant select,insert,update,delete on public.th_app_shortcuts to authenticated;
grant select,insert,update,delete on public.th_app_announcements to authenticated;
grant select,insert,update,delete on public.th_app_release_drafts to authenticated;
grant select on public.th_app_installations to authenticated;
grant select on public.th_app_update_events to authenticated;
grant select on public.th_app_diagnostics to authenticated;
grant select,update on public.th_support_tickets to authenticated;
grant select,insert on public.th_support_messages to authenticated;
revoke all on public.th_support_tickets from anon;
revoke all on public.th_support_messages from anon;
grant all on public.th_support_tickets to service_role;
grant all on public.th_support_messages to service_role;
grant all on public.th_app_installations to service_role;
grant all on public.th_app_update_events to service_role;
grant all on public.th_app_diagnostics to service_role;

insert into public.th_app_shortcuts(code,package_name,display_name,is_active,sort_order)
values ('110','com.gptyar.application','GPTYAR',true,10),('86','com.activision.callofduty.shooter','Call of Duty: Mobile',true,20)
on conflict (code) do nothing;

create or replace function public.th_publish_release_v2(
 p_version_name text,p_version_code integer,p_release_notes text,p_update_policy text,p_apk_object_path text,
 p_min_supported_version_code integer,p_channel text default 'stable',p_rollout_percent integer default 100,p_apk_sha256 text default null
) returns uuid language plpgsql security invoker set search_path = ''
as $$
declare v_id uuid;
begin
 if auth.uid() is null or not public.th_can_publish() then raise exception 'not_authorized'; end if;
 if p_version_name is null or length(btrim(p_version_name)) not between 1 and 40 then raise exception 'invalid_version_name'; end if;
 if p_version_code is null or p_version_code < 1 then raise exception 'invalid_version_code'; end if;
 if p_update_policy not in ('optional','mandatory') then raise exception 'invalid_update_policy'; end if;
 if p_channel not in ('stable','beta') then raise exception 'invalid_channel'; end if;
 if p_rollout_percent not between 0 and 100 then raise exception 'invalid_rollout_percent'; end if;
 if p_min_supported_version_code not between 1 and p_version_code then raise exception 'invalid_min_supported_version'; end if;
 if p_apk_object_path is null or p_apk_object_path not like 'releases/%' then raise exception 'invalid_apk_path'; end if;
 if exists(select 1 from public.th_app_releases r where r.version_code >= p_version_code and r.channel = p_channel) then raise exception 'version_code_must_increase'; end if;
 update public.th_app_releases set is_published=false where is_published=true and channel=p_channel;
 insert into public.th_app_releases(version_name,version_code,release_notes,update_policy,apk_object_path,min_supported_version_code,is_published,published_at,created_by,channel,rollout_percent,apk_sha256)
 values(btrim(p_version_name),p_version_code,coalesce(p_release_notes,''),p_update_policy,p_apk_object_path,p_min_supported_version_code,true,now(),auth.uid(),p_channel,p_rollout_percent,p_apk_sha256)
 returning id into v_id;
 insert into public.th_app_audit_logs(admin_user_id,action,details)
 values(auth.uid(),'release_published',jsonb_build_object('version_name',p_version_name,'version_code',p_version_code,'channel',p_channel,'rollout_percent',p_rollout_percent));
 return v_id;
end;
$$;
revoke all on function public.th_publish_release_v2(text,integer,text,text,text,integer,text,integer,text) from public,anon;
grant execute on function public.th_publish_release_v2(text,integer,text,text,text,integer,text,integer,text) to authenticated;
