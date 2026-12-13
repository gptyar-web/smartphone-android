-- Local database only. All fixtures and test effects roll back.
\set ON_ERROR_STOP on
begin;
insert into auth.users(id,email,email_confirmed_at) values
 ('00000000-0000-4000-8000-000000000001','owner@example.test',now()),
 ('00000000-0000-4000-8000-000000000002','publisher@example.test',now()),
 ('00000000-0000-4000-8000-000000000003','viewer@example.test',now());
insert into public.th_admins(user_id,username,role,mfa_required) values
 ('00000000-0000-4000-8000-000000000001','test_owner','owner',true),
 ('00000000-0000-4000-8000-000000000002','test_publisher','publisher',true),
 ('00000000-0000-4000-8000-000000000003','test_viewer','viewer',false);

set local role authenticated;
select set_config('request.jwt.claims','{"sub":"00000000-0000-4000-8000-000000000003","role":"authenticated","aal":"aal2"}',true);
do $$ begin
  begin
    insert into storage.objects(bucket_id,name) values('telefon-hooshmand-apks','releases/901/test.apk');
    raise exception 'FAIL viewer uploaded APK';
  exception when insufficient_privilege then null; end;
  begin
    insert into public.th_app_audit_logs(admin_user_id,action) values('00000000-0000-4000-8000-000000000001','fake');
    raise exception 'FAIL viewer forged audit identity';
  exception when insufficient_privilege then null; end;
end; $$;
select set_config('request.jwt.claims','{"sub":"00000000-0000-4000-8000-000000000002","role":"authenticated","aal":"aal1"}',true);
do $$ begin
  begin
    insert into storage.objects(bucket_id,name) values('telefon-hooshmand-apks','releases/902/test.apk');
    raise exception 'FAIL publisher without MFA uploaded APK';
  exception when insufficient_privilege then null; end;
end; $$;
select set_config('request.jwt.claims','{"sub":"00000000-0000-4000-8000-000000000002","role":"authenticated","aal":"aal2"}',true);
insert into storage.objects(bucket_id,name) values('telefon-hooshmand-apks','releases/902/test.apk');
insert into public.th_app_audit_logs(admin_user_id,action,created_at)
values('00000000-0000-4000-8000-000000000002','test_audit','2000-01-01');
do $$ begin
 if not exists(select 1 from public.th_app_audit_logs where action='test_audit' and created_at > '2020-01-01')
 then raise exception 'FAIL audit server timestamp'; end if;
end; $$;
reset role;

-- Stable and Beta must coexist, and the same stable version is idempotent.
insert into storage.objects(bucket_id,name) values('telefon-hooshmand-apks','releases/903/test.apk');
insert into public.th_app_releases(version_name,version_code,update_policy,apk_object_path,channel,is_published,published_at)
values('test-beta',901,'optional','releases/901/test.apk','beta',true,now());
set local role service_role;
select set_config('request.jwt.claims','{"role":"service_role"}',true);
do $$ declare id1 uuid; id2 uuid; begin
 if public.th_admin_user_for_email('OWNER@example.test') is distinct from '00000000-0000-4000-8000-000000000001'::uuid then raise exception 'FAIL admin email lookup'; end if;
 if public.th_admin_user_for_email('missing@example.test') is not null then raise exception 'FAIL missing admin lookup'; end if;
 id1:=public.th_publish_release_from_ci_v2('test-stable',903,'','optional','releases/903/test.apk',1,repeat('a',64));
 id2:=public.th_publish_release_from_ci_v2('test-stable',903,'','optional','releases/903/test.apk',1,repeat('a',64));
 if id1 is null or id1<>id2 then raise exception 'FAIL idempotency'; end if;
 if (select count(*) from public.th_app_releases where is_published)<>2 then raise exception 'FAIL channel isolation'; end if;
 begin
   perform public.th_publish_release_from_ci_v2('test-stable',903,'','optional','releases/903/test.apk',1,repeat('b',64));
   raise exception 'FAIL accepted conflicting digest';
 exception when raise_exception then
   if sqlerrm<>'version_code_already_used' then raise; end if;
 end;
 if not public.th_consume_request_quota('support','test',2,60) then raise exception 'FAIL quota first'; end if;
 if not public.th_consume_request_quota('support','test',2,60) then raise exception 'FAIL quota second'; end if;
 if public.th_consume_request_quota('support','test',2,60) then raise exception 'FAIL quota third'; end if;
end; $$;

do $$ declare result jsonb; tid uuid; begin
 result:=public.th_support_create_atomic('00000000-0000-4000-8000-000000000004',repeat('a',64),'Subject','First message');
 if result->>'success'<>'true' then raise exception 'FAIL create support'; end if;
 tid:=(result->'ticket'->>'id')::uuid;
 result:=public.th_support_reply_atomic('00000000-0000-4000-8000-000000000005',repeat('b',64),tid,'Unauthorized');
 if result->>'error'<>'ticket_not_found' then raise exception 'FAIL support ownership'; end if;
 if jsonb_array_length(public.th_support_list_page('00000000-0000-4000-8000-000000000004',repeat('a',64),0,1,false)->'tickets')<>1 then raise exception 'FAIL ticket pagination'; end if;
 if jsonb_array_length(public.th_support_list_page('00000000-0000-4000-8000-000000000004',repeat('b',64),0,1,false)->'tickets')<>0 then raise exception 'FAIL ticket pagination ownership'; end if;
 result:=public.th_support_message_page('00000000-0000-4000-8000-000000000004',repeat('a',64),tid,0,1);
 if jsonb_array_length(result->'ticket'->'messages')<>1 then raise exception 'FAIL message pagination'; end if;
 result:=public.th_support_message_page('00000000-0000-4000-8000-000000000004',repeat('b',64),tid,0,1);
 if result->>'error'<>'ticket_not_found' then raise exception 'FAIL message pagination ownership'; end if;
 update public.th_app_settings set support_enabled=false where id=1;
 result:=public.th_support_create_atomic('00000000-0000-4000-8000-000000000004',repeat('a',64),'Disabled','Test');
 if result->>'error'<>'support_unavailable' then raise exception 'FAIL support disabled'; end if;
end; $$;

do $$ begin
 begin
   update public.th_admins set role='viewer' where user_id='00000000-0000-4000-8000-000000000001';
   raise exception 'FAIL last owner demoted';
 exception when raise_exception then
   if sqlerrm<>'last_owner_required' then raise; end if;
 end;
end; $$;
reset role;
set local role authenticated;
select set_config('request.jwt.claims','{"sub":"00000000-0000-4000-8000-000000000001","role":"authenticated","aal":"aal2"}',true);
-- Synthetic metadata only, within a rolled-back local test transaction. This
-- session-local switch permits checking RLS independently of the Storage API's
-- direct-SQL-delete guard; never set it in an operational migration.
set local storage.allow_delete_query = 'true';
do $$ declare n integer; begin
 delete from storage.objects where bucket_id='telefon-hooshmand-apks' and name='releases/903/test.apk';
 get diagnostics n = row_count;
 if n<>0 then raise exception 'FAIL published APK deleted'; end if;
 delete from storage.objects where bucket_id='telefon-hooshmand-apks' and name='releases/902/test.apk';
 get diagnostics n = row_count;
 if n<>1 then raise exception 'FAIL owner could not delete unpublished synthetic object'; end if;
end; $$;
reset role;
set local role anon;
select set_config('request.jwt.claims','{"role":"anon"}',true);
do $$ begin
  begin
    perform * from public.th_voice_rooms;
    raise exception 'FAIL anon can read rooms';
  exception when insufficient_privilege then null; end;
  begin
    perform public.th_voice_room_take_rate_limit(repeat('c',64),'join',2,60);
    raise exception 'FAIL anon can invoke voice quota';
  exception when insufficient_privilege then null; end;
end; $$;
reset role;
set local role service_role;
select set_config('request.jwt.claims','{"role":"service_role"}',true);
do $$ declare rid uuid; n integer; begin
 if not public.th_voice_room_take_rate_limit(repeat('c',64),'join',2,60) then raise exception 'FAIL first voice quota'; end if;
 if not public.th_voice_room_take_rate_limit(repeat('c',64),'join',2,60) then raise exception 'FAIL second voice quota'; end if;
 if public.th_voice_room_take_rate_limit(repeat('c',64),'join',2,60) then raise exception 'FAIL third voice quota'; end if;
 insert into public.th_voice_rooms(code_hash,channel_secret,host_token_hash)
 values(repeat('d',64),repeat('e',64),repeat('f',64)) returning id into rid;
 update public.th_voice_rooms set guest_token_hash=repeat('a',64),joined_at=now()
 where id=rid and guest_token_hash is null and closed_at is null and expires_at>now();
 get diagnostics n=row_count;
 if n<>1 then raise exception 'FAIL first guest'; end if;
 update public.th_voice_rooms set guest_token_hash=repeat('b',64)
 where id=rid and guest_token_hash is null and closed_at is null and expires_at>now();
 get diagnostics n=row_count;
 if n<>0 then raise exception 'FAIL third participant'; end if;
 update public.th_voice_rooms set expires_at=now()-interval '1 second' where id=rid;
 update public.th_voice_rooms set expires_at=now()+interval '10 minutes'
 where id=rid and closed_at is null and expires_at>now();
 get diagnostics n=row_count;
 if n<>0 then raise exception 'FAIL expired room resurrected'; end if;
end; $$;
reset role;
rollback;
\echo 'PASS: RLS, audit timestamp, release isolation/idempotency, quotas, support pagination/ownership, voice room lifecycle and last-owner guard'
