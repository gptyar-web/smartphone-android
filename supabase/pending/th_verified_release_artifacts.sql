-- Proposed controlled publication. Only verified CI artifacts may be published.
-- Apply after the existing pending SQL, then switch the CI and panel together.
begin;
create table public.th_verified_release_artifacts (
  version_code integer primary key check(version_code between 1 and 2100000000),
  version_name text not null check(version_name ~ '^[0-9A-Za-z][0-9A-Za-z._+-]{0,39}$'),
  apk_object_path text unique not null,
  apk_sha256 text not null check(apk_sha256 ~ '^[0-9a-f]{64}$'),
  cert_sha256 text not null check(cert_sha256 ~ '^[0-9a-f]{64}$'),
  source_commit text not null check(source_commit ~ '^[0-9a-f]{40}$'),
  verified_at timestamptz not null default now()
);
alter table public.th_verified_release_artifacts enable row level security;
revoke all on public.th_verified_release_artifacts from public,anon,authenticated;
grant select on public.th_verified_release_artifacts to authenticated;
grant select,insert on public.th_verified_release_artifacts to service_role;
create policy th_verified_artifacts_admin_read on public.th_verified_release_artifacts
for select to authenticated using ((select public.th_can_publish()) and (select auth.jwt()->>'aal')='aal2');

create function public.th_register_verified_release_artifact(
  p_version_name text,p_version_code integer,p_path text,p_hash text,p_cert text,p_commit text
) returns void language plpgsql security invoker set search_path='' as $$
declare a public.th_verified_release_artifacts%rowtype;
begin
  if coalesce(auth.jwt()->>'role','')<>'service_role' then raise exception 'not_authorized'; end if;
  if p_version_code is null or p_version_name is null or p_path is null
    or p_path !~ ('^releases/'||p_version_code||'/[A-Za-z0-9._-]+[.]apk$')
    -- The signed bytes stay in the CI artifact until explicit publication.
    -- The publishing transaction below still requires the matching storage object.
    or p_cert is distinct from '826f166a4963e424352ad12624bb333095f6a12d940007796f25db9d79f592d1'
  then raise exception 'invalid_artifact'; end if;
  insert into public.th_verified_release_artifacts(version_code,version_name,apk_object_path,apk_sha256,cert_sha256,source_commit)
  values(p_version_code,p_version_name,p_path,p_hash,p_cert,p_commit)
  on conflict(version_code) do nothing;
  select * into a from public.th_verified_release_artifacts where version_code=p_version_code;
  if a.version_name is distinct from p_version_name or a.apk_object_path is distinct from p_path
    or a.apk_sha256 is distinct from p_hash or a.cert_sha256 is distinct from p_cert
    or a.source_commit is distinct from p_commit then raise exception 'artifact_conflict'; end if;
end; $$;
revoke all on function public.th_register_verified_release_artifact(text,integer,text,text,text,text) from public,anon,authenticated;
grant execute on function public.th_register_verified_release_artifact(text,integer,text,text,text,text) to service_role;

-- Private privileged implementation is callable only through checked public wrappers.
create schema if not exists th_private;
revoke all on schema th_private from public,anon,authenticated;
grant usage on schema th_private to authenticated,service_role;
create function th_private.th_publish_verified_release(
 p_code integer,p_hash text,p_notes text,p_policy text,p_min integer,p_channel text,p_rollout integer
) returns uuid language plpgsql security definer set search_path='' as $$
declare a public.th_verified_release_artifacts%rowtype; r public.th_app_releases%rowtype; actor uuid; v_id uuid;
begin
  if coalesce(auth.jwt()->>'role','')='service_role' then
    select user_id into actor from public.th_admins where role='owner' order by created_at limit 1;
  else
    actor:=auth.uid();
    if actor is null or coalesce(auth.jwt()->>'aal','')<>'aal2'
       or not exists(select 1 from public.th_admins where user_id=actor and role in ('owner','publisher'))
    then raise exception 'not_authorized'; end if;
  end if;
  if actor is null then raise exception 'owner_required'; end if;
  if p_code is null or p_hash is null or p_policy is null or p_policy not in ('optional','mandatory')
     or p_channel is null or p_channel not in ('stable','beta')
     or p_min is null or p_min not between 1 and p_code
     or p_rollout is null or p_rollout not between 0 and 100
     or length(coalesce(p_notes,''))>5000 then raise exception 'invalid_release'; end if;
  lock table public.th_app_releases in share row exclusive mode;
  select * into a from public.th_verified_release_artifacts where version_code=p_code and apk_sha256=p_hash;
  if not found or not exists(select 1 from storage.objects where bucket_id='telefon-hooshmand-apks' and name=a.apk_object_path)
  then raise exception 'verified_artifact_required'; end if;
  select * into r from public.th_app_releases where version_code=p_code;
  if found then
    if r.is_published and r.channel=p_channel and r.apk_object_path=a.apk_object_path and r.apk_sha256=p_hash
       and r.version_name=a.version_name and r.update_policy=p_policy and r.min_supported_version_code=p_min
       and r.rollout_percent=p_rollout and r.release_notes=coalesce(p_notes,'') then return r.id; end if;
    raise exception 'version_code_already_used';
  end if;
  if exists(select 1 from public.th_app_releases where version_code>=p_code) then raise exception 'version_code_must_increase'; end if;
  update public.th_app_releases set is_published=false where channel=p_channel and is_published;
  insert into public.th_app_releases(version_name,version_code,release_notes,update_policy,apk_object_path,
    min_supported_version_code,is_published,published_at,created_by,channel,rollout_percent,apk_sha256)
  values(a.version_name,p_code,coalesce(p_notes,''),p_policy,a.apk_object_path,p_min,true,now(),actor,p_channel,p_rollout,p_hash)
  returning id into v_id;
  insert into public.th_app_audit_logs(admin_user_id,action,details)
  values(actor,'release_published',jsonb_build_object('channel',p_channel,'version_code',p_code,'apk_sha256',p_hash,'source_commit',a.source_commit));
  return v_id;
end; $$;
revoke all on function th_private.th_publish_verified_release(integer,text,text,text,integer,text,integer) from public,anon,authenticated;
grant execute on function th_private.th_publish_verified_release(integer,text,text,text,integer,text,integer) to authenticated,service_role;
create function public.th_publish_verified_release(p_code integer,p_hash text,p_notes text,p_policy text,p_min integer,p_channel text,p_rollout integer)
returns uuid language sql security invoker set search_path='' as $$
  select th_private.th_publish_verified_release(p_code,p_hash,p_notes,p_policy,p_min,p_channel,p_rollout)
$$;
revoke all on function public.th_publish_verified_release(integer,text,text,text,integer,text,integer) from public,anon,authenticated;
grant execute on function public.th_publish_verified_release(integer,text,text,text,integer,text,integer) to authenticated,service_role;

create function th_private.th_unpublish_verified_release(p_id uuid)
returns void language plpgsql security definer set search_path='' as $$
declare actor uuid:=auth.uid();
begin
  if actor is null or coalesce(auth.jwt()->>'aal','')<>'aal2'
    or not exists(select 1 from public.th_admins where user_id=actor and role in ('owner','publisher'))
  then raise exception 'not_authorized'; end if;
  update public.th_app_releases set is_published=false where id=p_id and is_published;
  if not found then raise exception 'active_release_not_found'; end if;
  insert into public.th_app_audit_logs(admin_user_id,action,details) values(actor,'release_unpublished',jsonb_build_object('release_id',p_id));
end; $$;
revoke all on function th_private.th_unpublish_verified_release(uuid) from public,anon,authenticated;
grant execute on function th_private.th_unpublish_verified_release(uuid) to authenticated;
create function public.th_unpublish_verified_release(p_id uuid)
returns void language sql security invoker set search_path='' as $$
  select th_private.th_unpublish_verified_release(p_id)
$$;
revoke all on function public.th_unpublish_verified_release(uuid) from public,anon,authenticated;
grant execute on function public.th_unpublish_verified_release(uuid) to authenticated;

-- Prevent direct client release writes and legacy browser RPC bypass.
revoke insert,update,delete on public.th_app_releases from anon,authenticated;
revoke execute on function public.th_publish_release_v2(text,integer,text,text,text,integer,text,integer,text) from authenticated;
revoke execute on function public.th_publish_release_from_ci_v2(text,integer,text,text,text,integer,text) from service_role;
revoke execute on function public.th_publish_release_from_ci(text,integer,text,text,text,integer) from service_role;

-- Only the server can write to releases/; clients may manage drafts/ under the existing role checks.
-- This closes the race between CI hash verification and candidate registration.
alter policy th_apk_admin_upload on storage.objects
 with check(bucket_id='telefon-hooshmand-apks' and name like 'drafts/%' and (select public.th_can_publish())
 and (select public.th_mfa_access_ok()) and (select auth.jwt()->>'aal')='aal2');
-- Verified staged APKs are protected even before publication.
alter policy th_apk_admin_update on storage.objects
 using(bucket_id='telefon-hooshmand-apks' and name like 'drafts/%' and (select public.th_is_owner()) and (select public.th_mfa_access_ok())
 and (select auth.jwt()->>'aal')='aal2'
 and not exists(select 1 from public.th_app_releases r where r.apk_object_path=storage.objects.name and (r.is_published or r.published_at is not null))
 and not exists(select 1 from public.th_verified_release_artifacts a where a.apk_object_path=storage.objects.name))
 with check(bucket_id='telefon-hooshmand-apks' and name like 'drafts/%' and (select public.th_is_owner()) and (select public.th_mfa_access_ok())
 and (select auth.jwt()->>'aal')='aal2'
 and not exists(select 1 from public.th_app_releases r where r.apk_object_path=storage.objects.name and (r.is_published or r.published_at is not null))
 and not exists(select 1 from public.th_verified_release_artifacts a where a.apk_object_path=storage.objects.name));
alter policy th_apk_admin_delete on storage.objects
 using(bucket_id='telefon-hooshmand-apks' and name like 'drafts/%' and (select public.th_is_owner()) and (select public.th_mfa_access_ok())
 and (select auth.jwt()->>'aal')='aal2'
 and not exists(select 1 from public.th_app_releases r where r.apk_object_path=storage.objects.name and (r.is_published or r.published_at is not null))
 and not exists(select 1 from public.th_verified_release_artifacts a where a.apk_object_path=storage.objects.name));
commit;
