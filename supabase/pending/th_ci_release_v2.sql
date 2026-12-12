-- Pending deployment: test together with th-ci-release-upload before promotion.
begin;

create unique index th_releases_one_active_per_channel
on public.th_app_releases(channel) where is_published;

create or replace function public.th_publish_release_from_ci_v2(
  p_version_name text, p_version_code integer, p_release_notes text,
  p_update_policy text, p_apk_object_path text,
  p_min_supported_version_code integer, p_apk_sha256 text
) returns uuid
language plpgsql security definer set search_path = ''
as $$
declare
  v_release_id uuid;
  v_existing public.th_app_releases%rowtype;
  v_admin uuid;
begin
  if coalesce(auth.jwt()->>'role', '') <> 'service_role' then
    raise exception 'not_authorized';
  end if;
  if p_version_name is null or p_version_name !~ '^[0-9A-Za-z][0-9A-Za-z._+-]{0,39}$'
     or p_version_code is null or p_version_code not between 1 and 2100000000
     or p_update_policy is null or p_update_policy not in ('optional','mandatory')
     or p_min_supported_version_code is null or p_min_supported_version_code not between 1 and p_version_code
     or p_apk_sha256 is null or p_apk_sha256 !~ '^[0-9a-f]{64}$'
     or p_apk_object_path is null or p_apk_object_path not like ('releases/' || p_version_code || '/%')
     or length(p_apk_object_path) > 500 or length(coalesce(p_release_notes,'')) > 5000
  then raise exception 'invalid_release'; end if;

  lock table public.th_app_releases in share row exclusive mode;
  select * into v_existing from public.th_app_releases where version_code=p_version_code;
  if found then
    if v_existing.is_published and v_existing.channel='stable'
       and v_existing.version_name=p_version_name
       and v_existing.apk_object_path=p_apk_object_path
       and v_existing.apk_sha256=p_apk_sha256 then
      return v_existing.id;
    end if;
    raise exception 'version_code_already_used';
  end if;
  if exists(select 1 from public.th_app_releases where version_code >= p_version_code) then
    raise exception 'version_code_must_increase';
  end if;
  if not exists(select 1 from storage.objects
    where bucket_id='telefon-hooshmand-apks' and name=p_apk_object_path) then
    raise exception 'apk_missing';
  end if;
  select user_id into v_admin from public.th_admins
    where role='owner' order by created_at asc limit 1;
  if v_admin is null then raise exception 'owner_required'; end if;

  update public.th_app_releases set is_published=false where is_published and channel='stable';
  insert into public.th_app_releases (
    version_name,version_code,release_notes,update_policy,apk_object_path,
    min_supported_version_code,is_published,published_at,created_by,channel,rollout_percent,apk_sha256
  ) values (p_version_name,p_version_code,coalesce(p_release_notes,''),p_update_policy,p_apk_object_path,
    p_min_supported_version_code,true,now(),v_admin,'stable',100,p_apk_sha256)
  returning id into v_release_id;

  insert into public.th_app_audit_logs(admin_user_id,action,details)
  values(v_admin,'release_published',jsonb_build_object('source','github_actions','channel','stable',
    'version_code',p_version_code,'version_name',p_version_name,'apk_sha256',p_apk_sha256));
  return v_release_id;
end;
$$;
revoke all on function public.th_publish_release_from_ci_v2(text,integer,text,text,text,integer,text) from public, anon, authenticated;
grant execute on function public.th_publish_release_from_ci_v2(text,integer,text,text,text,integer,text) to service_role;
commit;
