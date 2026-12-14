-- Local disposable stack only; rollback all fixtures.
\set ON_ERROR_STOP on
begin;
insert into auth.users(id,email) values
 ('00000000-0000-4000-8000-000000000011','verified-owner@example.test'),
 ('00000000-0000-4000-8000-000000000012','verified-publisher@example.test'),
 ('00000000-0000-4000-8000-000000000013','verified-viewer@example.test');
insert into public.th_admins(user_id,username,role,mfa_required) values
 ('00000000-0000-4000-8000-000000000011','verified_owner','owner',true),
 ('00000000-0000-4000-8000-000000000012','verified_publisher','publisher',true),
 ('00000000-0000-4000-8000-000000000013','verified_viewer','viewer',false);
insert into storage.objects(bucket_id,name) values
 ('telefon-hooshmand-apks','releases/991/test.apk'),
 ('telefon-hooshmand-apks','releases/992/test.apk');
set local role service_role;
select set_config('request.jwt.claims','{"role":"service_role"}',true);
select public.th_register_verified_release_artifact('test-stable',991,'releases/991/test.apk',repeat('a',64),'826f166a4963e424352ad12624bb333095f6a12d940007796f25db9d79f592d1',repeat('d',40));
select public.th_register_verified_release_artifact('test-beta',992,'releases/992/test.apk',repeat('b',64),'826f166a4963e424352ad12624bb333095f6a12d940007796f25db9d79f592d1',repeat('d',40));
do $$ begin
  begin
    perform public.th_register_verified_release_artifact('wrong-cert',993,'releases/993/test.apk',repeat('a',64),repeat('f',64),repeat('d',40));
    raise exception 'FAIL wrong signing certificate accepted';
  exception when raise_exception then if sqlerrm<>'invalid_artifact' then raise; end if;
  end;
  begin
    perform public.th_register_verified_release_artifact('test-stable',991,'releases/991/test.apk',repeat('f',64),'826f166a4963e424352ad12624bb333095f6a12d940007796f25db9d79f592d1',repeat('d',40));
    raise exception 'FAIL conflicting artifact registered';
  exception when raise_exception then if sqlerrm<>'artifact_conflict' then raise; end if;
  end;
end; $$;
reset role;
set local role authenticated;
select set_config('request.jwt.claims','{"sub":"00000000-0000-4000-8000-000000000012","role":"authenticated","aal":"aal1"}',true);
do $$ begin
 begin
  perform public.th_publish_verified_release(991,repeat('a',64),'','optional',1,'stable',100);
  raise exception 'FAIL MFA bypass';
 exception when raise_exception then if sqlerrm<>'not_authorized' then raise; end if;
 end;
end; $$;
select set_config('request.jwt.claims','{"sub":"00000000-0000-4000-8000-000000000013","role":"authenticated","aal":"aal2"}',true);
do $$ begin
 begin
  perform public.th_publish_verified_release(991,repeat('a',64),'','optional',1,'stable',100);
  raise exception 'FAIL viewer published';
 exception when raise_exception then if sqlerrm<>'not_authorized' then raise; end if;
 end;
end; $$;
select set_config('request.jwt.claims','{"sub":"00000000-0000-4000-8000-000000000012","role":"authenticated","aal":"aal2"}',true);
do $$ declare stable_id uuid; beta_id uuid; begin
 begin
  insert into public.th_app_releases(version_name,version_code,apk_object_path,update_policy)
  values('invalid',990,'releases/990/test.apk','optional');
  raise exception 'FAIL direct release insert';
 exception when insufficient_privilege then null;
 end;
 begin
  perform public.th_publish_verified_release(991,repeat('f',64),'','optional',1,'stable',100);
  raise exception 'FAIL unverified digest';
 exception when raise_exception then if sqlerrm<>'verified_artifact_required' then raise; end if;
 end;
 stable_id:=public.th_publish_verified_release(991,repeat('a',64),'','optional',1,'stable',100);
 if stable_id is distinct from public.th_publish_verified_release(991,repeat('a',64),'','optional',1,'stable',100) then raise exception 'FAIL idempotency'; end if;
 beta_id:=public.th_publish_verified_release(992,repeat('b',64),'','optional',1,'beta',50);
 if (select count(*) from public.th_app_releases where is_published)<>2 then raise exception 'FAIL channel isolation'; end if;
 begin
  update public.th_app_releases set apk_sha256=repeat('f',64) where id=stable_id;
  raise exception 'FAIL direct update';
 exception when insufficient_privilege then null;
 end;
 perform public.th_unpublish_verified_release(beta_id);
 if (select count(*) from public.th_app_releases where is_published)<>1 then raise exception 'FAIL controlled unpublish'; end if;
end; $$;
select set_config('request.jwt.claims','{"sub":"00000000-0000-4000-8000-000000000011","role":"authenticated","aal":"aal2"}',true);
set local storage.allow_delete_query='true';
do $$ declare n integer; begin
 delete from storage.objects where bucket_id='telefon-hooshmand-apks' and name='releases/992/test.apk';
 get diagnostics n=row_count;
 if n<>0 then raise exception 'FAIL archived verified APK deleted'; end if;
 begin
  insert into storage.objects(bucket_id,name) values('telefon-hooshmand-apks','releases/993/test.apk');
  raise exception 'FAIL owner inserted directly into release namespace';
 exception when insufficient_privilege then null;
 end;
end; $$;
reset role;
rollback;
\echo 'PASS: verified release staging, AAL2, viewer rejection, immutable storage, direct write rejection, channel isolation, idempotency and unpublish'
