begin;
create table public.th_windows_builds(
 version_code integer primary key check(version_code between 1 and 2100000000),
 version_name text not null check(version_name ~ '^[0-9]+[.][0-9]+[.][0-9]+$'),
 source_commit text not null check(source_commit ~ '^[0-9a-f]{40}$'),
 sha256 text not null unique check(sha256 ~ '^[a-f0-9]{64}$'),
 bytes int not null check(bytes between 65536 and 16777216),
 signature text not null check(signature in ('Valid','NotSigned')),
 arch text not null check(arch='x64'), os text not null check(length(os) between 2 and 120),
 release_notes text not null default '' check(length(release_notes)<=3500),
 channel text not null default 'stable' check(channel in ('stable','beta')),
 update_policy text not null default 'optional' check(update_policy in ('optional','forced')),
 rollout_percent integer not null default 100 check(rollout_percent between 0 and 100),
 is_published boolean not null default false, published_at timestamptz, created_at timestamptz not null default now()
);
create table public.th_windows_config(
 id int primary key check(id=1), maintenance text not null default '' check(length(maintenance)<=400),
 shortcuts jsonb not null default '{}', announcements text[] not null default '{}'
);
insert into public.th_windows_config(id) values(1);
create table public.th_windows_installs(
 installation uuid primary key, build int not null check(build>0), first_seen timestamptz not null default now(),
 last_seen timestamptz not null default now(), upgraded boolean not null default false,
 last_error text check(last_error in ('network','media','file','update','command','startup'))
);
do $$declare t text;
begin
 foreach t in array array['th_windows_builds','th_windows_installs','th_windows_config'] loop
  execute format('alter table public.%I enable row level security',t);
  execute format('revoke all on public.%I from public,anon,authenticated',t);
  execute format('grant select,insert,update,delete on public.%I to service_role',t);
 end loop;
end$$;
insert into storage.buckets(id,name,public,file_size_limit)
 values('th-private-windows','th-private-windows',false,16777216);
create policy th_windows_private on storage.objects as restrictive for all to anon,authenticated
 using(bucket_id<>'th-private-windows') with check(bucket_id<>'th-private-windows');
create function public.th_windows_mutate_v1(p_action text,p_actor uuid,p_body jsonb)
returns jsonb language plpgsql security invoker set search_path='' as $$
declare
 b jsonb:=p_body; v int:=(b->>'version_code')::int; row_build public.th_windows_builds%rowtype;
 arole text; cfg public.th_windows_config%rowtype;
begin
 perform pg_advisory_xact_lock(hashtext('th_windows_publish_v1'));
 if p_actor is not null then
   select role into arole from public.th_admins where user_id=p_actor for share;
   if arole is null or arole not in ('owner','publisher') then raise exception 'access denied';end if;
 elsif p_action not in ('register','ci_publish') then raise exception 'CI operation required';
 end if;
 if p_action='settings' and arole='owner' then
   if jsonb_typeof(b->'shortcuts') is distinct from 'object' or jsonb_typeof(b->'announcements') is distinct from 'array' or
     jsonb_array_length(b->'announcements')>20 or length((b->'shortcuts')::text)>4096 or
     exists(select from jsonb_each_text(b->'shortcuts') as s where s.key!~'^[0-9*#]{1,12}$' or s.key!~'[0-9]' or
        translate(s.key,'*#','')~'^(86|1395|1(0[0-9]|1[0-9]|2[0-7])|911|999|000|190|197|9999|9112)$' or
        s.value is null or s.value not in ('100','101','102','103','104','105','106','108','111','113','114','115','117','118','119','120','122','123','124','126','127','1395','reserved'))
     then raise exception 'invalid config';end if;
   update public.th_windows_config set maintenance=b->>'maintenance',shortcuts=b->'shortcuts',
     announcements=array(select jsonb_array_elements_text(b->'announcements')) where id=1;
 elsif p_action='register' and p_actor is null then
   insert into public.th_windows_builds(version_code,version_name,source_commit,sha256,bytes,signature,arch,os,release_notes)
   values(v,b->>'version_name',b->>'source_commit',b->>'sha256',(b->>'bytes')::int,b->>'signature',b->>'arch',b->>'os',b->>'release_notes')
   on conflict(version_code) do nothing;
   if not exists(select from public.th_windows_builds where version_code=v and sha256=b->>'sha256' and source_commit=b->>'source_commit')
   then raise exception 'immutable build'; end if;
 elsif p_action in ('draft','publish','unpublish','ci_publish','rollout') then
   select * into strict row_build from public.th_windows_builds where version_code=v for update;
   if row_build.sha256 is distinct from b->>'sha256' then raise exception 'digest mismatch';end if;
   if p_action='draft' and not row_build.is_published and row_build.published_at is null then
     if row_build.version_name is distinct from b->>'version_name' or row_build.arch is distinct from b->>'arch'
       or row_build.os is distinct from b->>'os' then raise exception 'metadata mismatch';end if;
     update public.th_windows_builds set release_notes=b->>'release_notes',update_policy=b->>'update_policy',
       channel=b->>'channel',rollout_percent=(b->>'rollout_percent')::int where version_code=v;
   elsif p_action in ('publish','ci_publish') then
     if not exists(select from storage.objects where bucket_id='th-private-windows' and name=row_build.sha256||'.exe'
       and (metadata->>'size')::bigint=row_build.bytes) then raise exception 'missing file';end if;
     if exists(select from public.th_windows_builds where channel=row_build.channel and version_code>v and is_published)
       then raise exception 'unpublish newer first';end if;
     update public.th_windows_builds set is_published=true,published_at=coalesce(published_at,now()) where version_code=v;
   elsif p_action='rollout' and row_build.is_published then
     update public.th_windows_builds set rollout_percent=(b->>'rollout_percent')::int where version_code=v;
   elsif p_action='unpublish' then
     update public.th_windows_builds set is_published=false where version_code=v;
   else raise exception 'invalid state';end if;
 else raise exception 'access denied';end if;
 insert into public.th_app_audit_logs(admin_user_id,action,details)
 values(p_actor,'windows_'||p_action,jsonb_build_object('platform','windows','build',v,'sha256',b->>'sha256'));
 return '{"ok":true}';
end$$;
create function public.th_windows_visit(p_id uuid,p_build integer,p_error text)
returns void language plpgsql security invoker set search_path='' as $$
begin
 insert into public.th_windows_installs as t(installation,build,last_error) values(p_id,p_build,p_error)
 on conflict(installation) do update set last_seen=now(),upgraded=t.upgraded or t.build<excluded.build,
 build=greatest(t.build,excluded.build),last_error=coalesce(excluded.last_error,t.last_error);
 if random()<0.02 then delete from public.th_windows_installs where last_seen<now()-interval '90 days';end if;
end$$;
revoke all on function public.th_windows_mutate_v1(text,uuid,jsonb),public.th_windows_visit(uuid,int,text) from public,anon,authenticated;
grant execute on function public.th_windows_mutate_v1(text,uuid,jsonb),public.th_windows_visit(uuid,int,text) to service_role;
commit;
