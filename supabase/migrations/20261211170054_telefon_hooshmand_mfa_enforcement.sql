
alter table public.th_admins
  add column if not exists mfa_required boolean not null default false;

create or replace function public.th_mfa_access_ok()
returns boolean
language sql
stable
set search_path = ''
as $$
  select
    not exists (
      select 1
      from public.th_admins a
      where a.user_id = (select auth.uid())
        and a.mfa_required = true
    )
    or coalesce((select auth.jwt() ->> 'aal'), 'aal1') = 'aal2';
$$;

revoke all on function public.th_mfa_access_ok() from public, anon;
grant execute on function public.th_mfa_access_ok() to authenticated;

do $$
declare
  t text;
  tables text[] := array[
    'th_app_announcements',
    'th_app_audit_logs',
    'th_app_diagnostics',
    'th_app_installations',
    'th_app_release_drafts',
    'th_app_releases',
    'th_app_settings',
    'th_app_shortcuts',
    'th_app_update_events',
    'th_support_messages',
    'th_support_tickets'
  ];
begin
  foreach t in array tables loop
    execute format('drop policy if exists th_mfa_gate on public.%I', t);
    execute format(
      'create policy th_mfa_gate on public.%I as restrictive for all to authenticated using (public.th_mfa_access_ok()) with check (public.th_mfa_access_ok())',
      t
    );
  end loop;
end
$$;
