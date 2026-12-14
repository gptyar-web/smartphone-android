begin;
insert into auth.users(id,email) values
 ('00000000-0000-4000-8000-000000000033','th-owner@example.test'),
 ('00000000-0000-4000-8000-000000000034','th-viewer@example.test');
insert into public.th_admins(user_id,username,role,mfa_required) values
 ('00000000-0000-4000-8000-000000000033','win_owner','owner',true),
 ('00000000-0000-4000-8000-000000000034','win_viewer','viewer',true);
insert into storage.objects(bucket_id,name,metadata) values
 ('th-private-windows',repeat('c',64)||'.exe','{"size":100000}');
set local role service_role;
do $$
declare
 admin_id uuid:='00000000-0000-4000-8000-000000000033';
 viewer_id uuid:='00000000-0000-4000-8000-000000000034';
 meta jsonb:=jsonb_build_object('version_code',1,'version_name','1.0.0','source_commit',repeat('b',40),'sha256',repeat('c',64),
 'bytes',100000,'os','Windows 10 2004+ / 11','arch','x64','signature','NotSigned','channel','stable','update_policy','optional',
 'rollout_percent',50,'release_notes','test');
begin
 if has_table_privilege('anon','public.th_windows_builds','select') or has_table_privilege('authenticated','public.th_windows_builds','update')
 or has_function_privilege('authenticated','public.th_windows_mutate_v1(text,uuid,jsonb)','execute') then raise exception 'grant';end if;
 perform public.th_windows_mutate_v1('register',null,meta);
 if not exists(select from public.th_windows_builds where version_code=1 and signature='NotSigned') then raise exception 'unsigned build registration';end if;
 if (select is_published from public.th_windows_builds where version_code=1) then raise exception 'public draft';end if;
 perform public.th_windows_mutate_v1('draft',admin_id,meta);
 begin
  perform public.th_windows_mutate_v1('publish',viewer_id,meta);
  raise exception 'viewer published';
 exception when raise_exception then if sqlerrm<>'access denied' then raise;end if;
 end;
 perform public.th_windows_mutate_v1('publish',admin_id,meta);
 if not exists(select from public.th_windows_builds where is_published and rollout_percent=50) then raise exception 'publish'; end if;
 perform public.th_windows_mutate_v1('rollout',admin_id,meta||'{"rollout_percent":100}');
 perform public.th_windows_mutate_v1('unpublish',admin_id,meta);
 if exists(select from public.th_windows_builds where is_published) then raise exception 'unpublish';end if;
 perform public.th_windows_mutate_v1('settings',admin_id,'{"maintenance":"","announcements":["example"],"shortcuts":{"4567":"122"}}');
 perform public.th_windows_visit(viewer_id,1,null);perform public.th_windows_visit(viewer_id,2,'file');
 if not exists(select from public.th_windows_installs where upgraded and last_error='file') then raise exception 'telemetry';end if;
 if (select count(*) from public.th_app_audit_logs where action like 'windows_%')<6 then raise exception 'audit';end if;
end$$;
rollback;
