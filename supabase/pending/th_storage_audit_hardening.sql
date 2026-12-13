-- Stage only: deploy after MFA enrollment and release-path integration tests.
-- Existing shared storage policies and public downloads are intentionally unchanged.
begin;

alter policy th_apk_admin_upload on storage.objects
  with check (bucket_id = 'telefon-hooshmand-apks'
    and (select public.th_can_publish())
    and (select public.th_mfa_access_ok())
    and (select auth.jwt()->>'aal') = 'aal2');

-- Only owners with a verified second factor may manage unpublished draft objects.
-- A release with published_at set is protected even when no longer active.
alter policy th_apk_admin_update on storage.objects
  using (bucket_id = 'telefon-hooshmand-apks'
    and (select public.th_is_owner())
    and (select public.th_mfa_access_ok())
    and (select auth.jwt()->>'aal') = 'aal2'
    and not exists (select 1 from public.th_app_releases r
      where r.apk_object_path = storage.objects.name
        and (r.is_published or r.published_at is not null)))
  with check (bucket_id = 'telefon-hooshmand-apks'
    and (select public.th_is_owner())
    and (select public.th_mfa_access_ok())
    and (select auth.jwt()->>'aal') = 'aal2'
    and not exists (select 1 from public.th_app_releases r
      where r.apk_object_path = storage.objects.name
        and (r.is_published or r.published_at is not null)));

alter policy th_apk_admin_delete on storage.objects
  using (bucket_id = 'telefon-hooshmand-apks'
    and (select public.th_is_owner())
    and (select public.th_mfa_access_ok())
    and (select auth.jwt()->>'aal') = 'aal2'
    and not exists (select 1 from public.th_app_releases r
      where r.apk_object_path = storage.objects.name
        and (r.is_published or r.published_at is not null)));

alter policy th_audit_admin_insert on public.th_app_audit_logs
  with check ((select public.th_is_admin())
    and (select public.th_mfa_access_ok())
    and admin_user_id = (select auth.uid()));

create or replace function public.th_audit_set_server_time()
returns trigger language plpgsql set search_path = '' as $$
begin
  new.created_at := statement_timestamp();
  return new;
end;
$$;
revoke all on function public.th_audit_set_server_time() from public, anon, authenticated;
create trigger th_audit_set_server_time
before insert on public.th_app_audit_logs
for each row execute function public.th_audit_set_server_time();

commit;
