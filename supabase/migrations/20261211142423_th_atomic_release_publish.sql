create or replace function public.th_publish_release(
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
as $$
declare
  v_release_id uuid;
begin
  if auth.uid() is null or not public.th_is_admin() then
    raise exception 'not_authorized';
  end if;

  if p_version_name is null or length(btrim(p_version_name)) = 0
     or length(btrim(p_version_name)) > 40 then
    raise exception 'invalid_version_name';
  end if;

  if p_version_code is null or p_version_code < 1 then
    raise exception 'invalid_version_code';
  end if;

  if p_update_policy not in ('optional', 'mandatory') then
    raise exception 'invalid_update_policy';
  end if;

  if p_apk_object_path is null
     or p_apk_object_path not like 'releases/%'
     or length(p_apk_object_path) > 500 then
    raise exception 'invalid_apk_path';
  end if;

  if p_min_supported_version_code is null
     or p_min_supported_version_code < 1
     or p_min_supported_version_code > p_version_code then
    raise exception 'invalid_min_supported_version';
  end if;

  if exists (
    select 1
    from public.th_app_releases r
    where r.version_code >= p_version_code
  ) then
    raise exception 'version_code_must_increase';
  end if;

  update public.th_app_releases
  set is_published = false
  where is_published = true;

  insert into public.th_app_releases (
    version_name,
    version_code,
    release_notes,
    update_policy,
    apk_object_path,
    min_supported_version_code,
    is_published,
    published_at,
    created_by
  ) values (
    btrim(p_version_name),
    p_version_code,
    coalesce(p_release_notes, ''),
    p_update_policy,
    p_apk_object_path,
    p_min_supported_version_code,
    true,
    now(),
    auth.uid()
  )
  returning id into v_release_id;

  insert into public.th_app_audit_logs (
    admin_user_id,
    action,
    details
  ) values (
    auth.uid(),
    'release_published',
    jsonb_build_object(
      'version_name', btrim(p_version_name),
      'version_code', p_version_code,
      'update_policy', p_update_policy,
      'apk_object_path', p_apk_object_path
    )
  );

  return v_release_id;
end;
$$;

revoke all on function public.th_publish_release(text, integer, text, text, text, integer) from public;
grant execute on function public.th_publish_release(text, integer, text, text, text, integer) to authenticated;