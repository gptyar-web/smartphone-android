create or replace function public.th_publish_release_from_ci(
  p_version_name text,
  p_version_code integer,
  p_release_notes text,
  p_update_policy text,
  p_apk_object_path text,
  p_min_supported_version_code integer default 1
)
returns uuid
language plpgsql
security definer
set search_path = ''
as $function$
declare
  v_release_id uuid;
  v_admin_user_id uuid;
begin
  if coalesce(auth.role(), '') <> 'service_role' then
    raise exception 'not_authorized';
  end if;

  if p_version_name is null or length(btrim(p_version_name)) = 0 or length(btrim(p_version_name)) > 40 then
    raise exception 'invalid_version_name';
  end if;
  if p_version_code is null or p_version_code < 1 then
    raise exception 'invalid_version_code';
  end if;
  if p_update_policy not in ('optional', 'mandatory') then
    raise exception 'invalid_update_policy';
  end if;
  if p_apk_object_path is null or p_apk_object_path not like 'releases/%' or length(p_apk_object_path) > 500 then
    raise exception 'invalid_apk_path';
  end if;
  if p_min_supported_version_code is null or p_min_supported_version_code < 1 or p_min_supported_version_code > p_version_code then
    raise exception 'invalid_min_supported_version';
  end if;
  if exists (select 1 from public.th_app_releases r where r.version_code >= p_version_code) then
    raise exception 'version_code_must_increase';
  end if;

  select a.user_id into v_admin_user_id
  from public.th_admins a
  order by a.created_at asc
  limit 1;

  update public.th_app_releases
  set is_published = false
  where is_published = true;

  insert into public.th_app_releases (
    version_name, version_code, release_notes, update_policy, apk_object_path,
    min_supported_version_code, is_published, published_at, created_by
  ) values (
    btrim(p_version_name), p_version_code, coalesce(p_release_notes, ''),
    p_update_policy, p_apk_object_path, p_min_supported_version_code,
    true, now(), v_admin_user_id
  )
  returning id into v_release_id;

  insert into public.th_app_audit_logs (admin_user_id, action, details)
  values (
    v_admin_user_id,
    'release_published',
    jsonb_build_object(
      'version_name', btrim(p_version_name),
      'version_code', p_version_code,
      'update_policy', p_update_policy,
      'apk_object_path', p_apk_object_path,
      'source', 'github_actions'
    )
  );

  return v_release_id;
end;
$function$;

revoke all on function public.th_publish_release_from_ci(text, integer, text, text, text, integer) from public, anon, authenticated;
grant execute on function public.th_publish_release_from_ci(text, integer, text, text, text, integer) to service_role;