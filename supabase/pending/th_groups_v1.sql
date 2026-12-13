-- Isolated v1 group API. No client table grants or legacy voice changes.
begin;
create schema th_groups;
revoke all on schema th_groups from public,anon,authenticated;
grant usage on schema th_groups to service_role;
create table th_groups.rooms(
 id uuid primary key default gen_random_uuid(), code_hash text not null unique,
 chat boolean not null, blocked boolean not null default false,
 closed timestamptz, created timestamptz not null default now(), pin uuid,
 revision bigint not null default 1, bytes_limit int not null default 2097152 check(bytes_limit between 1024 and 3145728)
);
create table th_groups.members(
 id uuid primary key default gen_random_uuid(),room uuid not null references th_groups.rooms on delete cascade,
 secret text unique not null check(secret ~ '^[0-9a-f]{64}$'), label text not null,
 owner boolean not null default false, state text not null check(state in ('pending','active','removed')),
 rights text[] not null default '{}',seen timestamptz, hand timestamptz, session_id uuid,
 joined timestamptz not null default now()
);
create index member_room on th_groups.members(room,state);
create unique index one_creator on th_groups.members(room) where owner;
create table th_groups.messages(
 id uuid primary key default gen_random_uuid(), room uuid not null references th_groups.rooms on delete cascade,
 author uuid not null references th_groups.members, recipient uuid references th_groups.members,
 body text not null check(char_length(body) between 1 and 2000), parent uuid references th_groups.messages on delete set null,
 created timestamptz not null default clock_timestamp(), edited timestamptz, reactions jsonb not null default '{}', readers uuid[] not null default '{}'
);
create index room_history on th_groups.messages(room,created desc);
create table th_groups.polls(
 id uuid primary key default gen_random_uuid(),room uuid not null references th_groups.rooms on delete cascade,
 author uuid not null references th_groups.members,title text not null,choices text[] not null,
 ended boolean not null default false,created timestamptz not null default now()
);
create index room_polls on th_groups.polls(room);
create table th_groups.votes(
 poll uuid not null references th_groups.polls on delete cascade, voter uuid not null references th_groups.members,
 choice int not null, primary key(poll,voter)
);
create table th_groups.signals(
 id bigint generated always as identity primary key, room uuid not null references th_groups.rooms on delete cascade,
 sender uuid not null, recipient uuid not null, source_session uuid not null, target_session uuid not null,
 payload jsonb not null, created timestamptz not null default now()
);
create index addressed_signals on th_groups.signals(recipient,id);
create table th_groups.files(
 id uuid primary key default gen_random_uuid(),room uuid not null references th_groups.rooms on delete cascade,
 author uuid not null references th_groups.members, name text not null, bytes integer not null check(bytes>0),
 sha256 text not null check(sha256 ~ '^[0-9a-f]{64}$'),created timestamptz not null default now(),
 ready boolean not null default false, retired boolean not null default false
);
create index room_files on th_groups.files(room);
do $$
declare t text;
begin
 foreach t in array array['rooms','members','messages','polls','votes','signals','files'] loop
   execute format('alter table th_groups.%I enable row level security',t);
   execute format('revoke all on th_groups.%I from public,anon,authenticated',t);
 end loop;
end$$;
grant select,insert,update,delete on all tables in schema th_groups to service_role;
grant usage on all sequences in schema th_groups to service_role;
insert into storage.buckets(id,name,public,file_size_limit)
 values('th-private-groups','th-private-groups',false,3145728);
create policy th_groups_private on storage.objects as restrictive for all to anon,authenticated
 using(bucket_id<>'th-private-groups') with check(bucket_id<>'th-private-groups');

create function public.th_group_v1(p_secret text, p_action text, p_body jsonb)
returns jsonb language plpgsql security invoker set search_path='' as $$
declare
 r th_groups.rooms%rowtype; m th_groups.members%rowtype; target th_groups.members%rowtype;
 msg th_groups.messages%rowtype; pollrow th_groups.polls%rowtype; f th_groups.files%rowtype;
 b jsonb:=p_body; act text:=p_action; dest uuid:=(b->>'target')::uuid; obj uuid:=(b->>'id')::uuid;
 txt text:=btrim(b->>'text'); opts text[]; result jsonb; can_admit boolean; can_moderate boolean; can_manage boolean;
 clock_at timestamptz:=clock_timestamp(); pos int; filter_day date; last_sync bigint;
begin
 if p_secret is null or p_secret !~ '^[a-f0-9]{64}$' or act is null or jsonb_typeof(b)<>'object'
 then return '{"error":"invalid"}'; end if;
 if act in ('create','join','inspect') then
   if coalesce(b->>'code_hash','') !~ '^[a-f0-9]{64}$' then return '{"error":"invalid_code"}'; end if;
   -- A retry with a persisted bearer recovers its original membership.
   if act<>'inspect' then
     perform pg_advisory_xact_lock(hashtextextended('th_groups.entry:'||p_secret,0));
     select * into m from th_groups.members where secret=p_secret;
     if found then
       select * into r from th_groups.rooms where id=m.room and closed is null;
       if not found or m.state='removed' or r.code_hash<>(b->>'code_hash')
          or m.owner<>(act='create') then return '{"error":"revoked"}';end if;
       return jsonb_build_object('room',r.id,'me',m.id,'state',m.state,'chat',r.chat);
     end if;
   end if;
   if act='create' then
     if jsonb_typeof(b->'chat') is distinct from 'boolean' then return '{"error":"chat_required"}'; end if;
     perform pg_advisory_xact_lock(hashtext('th_groups.capacity'));
     if (select count(*) from th_groups.rooms)>=500 then return '{"error":"capacity"}'; end if;
     r.chat:=(b->>'chat')::boolean;
   else
     select * into r from th_groups.rooms where code_hash=b->>'code_hash' and closed is null for update;
     if not found or r.blocked then return '{"error":"unavailable"}'; end if;
     if act='inspect' then return jsonb_build_object('chat',r.chat);end if;
     if (select count(*) from th_groups.members where room=r.id and state<>'removed')>=8 then return '{"error":"capacity"}';end if;
   end if;
   if r.chat and (char_length(coalesce(btrim(b->>'first'),'')) not between 1 and 40 or
                  char_length(coalesce(btrim(b->>'last'),'')) not between 1 and 40) then return '{"error":"name_required"}'; end if;
   if act='create' then
     insert into th_groups.rooms(code_hash,chat) values(b->>'code_hash',r.chat) returning * into r;
   end if;
   insert into th_groups.members(room,secret,label,owner,state,seen)
    values(r.id,p_secret,case when r.chat then btrim(b->>'first')||' '||btrim(b->>'last') else 'عضو '||left(gen_random_uuid()::text,6) end,
           act='create',case when act='create' then 'active' else 'pending' end,clock_at) returning * into m;
   return jsonb_build_object('room',r.id,'me',m.id,'state',m.state,'chat',r.chat);
 end if;
 -- All mutations in a room serialize against closure and revocation.
 select a.* into r from th_groups.rooms a join th_groups.members u on u.room=a.id
   where u.secret=p_secret and a.closed is null for update of a;
 if not found then return '{"error":"revoked"}';end if;
 select * into m from th_groups.members where secret=p_secret and room=r.id;
 if not found or m.state='removed' then return '{"error":"revoked"}';end if;
 if m.state='pending' then
   if act='sync' then return '{"state":"pending"}';end if;
   if act='status' then return jsonb_build_object('state','pending','room',r.id,'me',m.id);end if;
   return '{"error":"pending"}';
 end if;
 if act='status' then return jsonb_build_object('state','active','room',r.id,'me',m.id,'owner',m.owner);end if;
 can_admit:=m.owner or 'admit'=any(m.rights);
 can_moderate:=m.owner or 'moderate'=any(m.rights);
 can_manage:=m.owner or 'manage'=any(m.rights);
 if dest is not null then
   select * into target from th_groups.members where id=dest and room=r.id;
   if not found or dest=m.id or target.state='removed' or (target.state<>'active' and act not in ('accept','reject'))
   then return '{"error":"invalid_target"}'; end if;
 end if;
 if act='close' and m.owner then
   update th_groups.rooms set closed=clock_at where id=r.id;
   update th_groups.files set retired=true where room=r.id;
   delete from th_groups.signals where room=r.id;
 elsif act='block' and can_admit and jsonb_typeof(b->'value')='boolean' then
   update th_groups.rooms set blocked=(b->>'value')::boolean where id=r.id;
 elsif act='limit' and m.owner and (b->>'bytes')::int between 1024 and 3145728 then
   update th_groups.rooms set bytes_limit=(b->>'bytes')::int where id=r.id;
 elsif act='role' and m.owner and target.state='active' and not target.owner and jsonb_typeof(b->'rights')='array' then
   opts:=array(select distinct jsonb_array_elements_text(b->'rights'));
   if array_position(opts,null) is not null or not(opts<@array['admit','manage','moderate']) then return '{"error":"invalid_rights"}';end if;
   update th_groups.members set rights=opts where id=dest;
 elsif act in ('accept','reject') and can_admit and target.state='pending' and (not r.blocked or act='reject') then
   update th_groups.members set state=case when act='accept' then 'active' else 'removed' end,seen=null where id=dest;
 elsif act='revoke' and can_moderate and target.state='active' and not target.owner and (m.owner or cardinality(target.rights)=0) then
   update th_groups.members set state='removed',rights='{}',session_id=null,hand=null where id=dest;
   delete from th_groups.signals where recipient=dest or sender=dest;
 elsif act='rotate' and (b->>'next_hash')~'^[0-9a-f]{64}$' then
   update th_groups.members set secret=b->>'next_hash' where id=m.id;
 elsif act='hand' and jsonb_typeof(b->'value')='boolean' then
   update th_groups.members set hand=case when (b->>'value')::boolean then clock_at end where id=m.id;
 elsif act='lower' and can_manage and dest is not null then
   update th_groups.members set hand=null where id=dest;
 elsif act='leave' then
   -- An old request delayed by a network switch must not disconnect the
   -- same member's newly established media session.
   if b?'session' and m.session_id is distinct from (b->>'session')::uuid
   then return '{"ok":true}';end if;
   update th_groups.members set seen=null,session_id=null,hand=null where id=m.id;
   delete from th_groups.signals where sender=m.id or recipient=m.id;
 elsif act='signal' and target.session_id=(b->>'to')::uuid and m.session_id=(b->>'session')::uuid
   and target.seen>clock_at-interval '25 seconds' and jsonb_typeof(b->'data')='object' and octet_length((b->'data')::text)<20000 then
   if coalesce(b->'data'->>'key','') !~ '^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}
    values(r.id,m.id,dest,m.session_id,target.session_id,b->'data');
   return '{"ok":true}';
 elsif act in ('ice','ping','down','up') then return jsonb_build_object('member',m.id);
 elsif act='send' and r.chat and char_length(txt) between 1 and 2000 then
   if (select count(*) from th_groups.messages where room=r.id)>=2000 then return '{"error":"capacity"}';end if;
   if obj is not null and not exists(select 1 from th_groups.messages x where x.id=obj and x.room=r.id and
        ((x.recipient is null and dest is null) or (x.recipient=m.id and x.author=dest) or (x.author=m.id and x.recipient=dest)))
   then return '{"error":"invalid_parent"}';end if;
   insert into th_groups.messages(room,author,recipient,parent,body) values(r.id,m.id,dest,obj,txt) returning * into msg;
   result:=jsonb_build_object('id',msg.id);
 elsif act='unpin' and can_manage and r.chat then
   update th_groups.rooms set pin=null where id=r.id;
 elsif act in ('edit','delete','read','react','pin') and r.chat then
   select * into msg from th_groups.messages where room=r.id and id=obj and (recipient is null or m.id in(author,recipient));
   if not found then return '{"error":"inaccessible"}';end if;
   if act='edit' and msg.author=m.id and char_length(txt) between 1 and 2000 then
     update th_groups.messages set body=txt,edited=clock_at,readers='{}' where id=obj;
   elsif act='delete' and (msg.author=m.id or (can_moderate and msg.recipient is null)) then
     update th_groups.rooms set pin=null where id=r.id and pin=obj;
     delete from th_groups.messages where id=obj;
   elsif act='read' and msg.author<>m.id then
     if m.id=any(msg.readers) then return '{"ok":true}';end if;
     update th_groups.messages set readers=array_append(readers,m.id) where id=obj;
   elsif act='react' and txt in ('👍','❤️','😂','👏','😢','') then
     update th_groups.messages set reactions=case when txt='' then reactions-m.id::text
       else reactions||jsonb_build_object(m.id::text,txt) end where id=obj;
   elsif act='pin' and can_manage and msg.recipient is null then
     update th_groups.rooms set pin=obj where id=r.id;
   else return '{"error":"denied"}';end if;
 elsif act='history' and r.chat then
   filter_day:=(b->>'day')::date;
   return jsonb_build_object('messages',coalesce((select jsonb_agg(to_jsonb(x) order by x.created) from (
     select q.*,a.label as sender from th_groups.messages q join th_groups.members a on a.id=q.author
     where q.room=r.id and (q.recipient is null or m.id in(q.author,q.recipient))
       and (obj is null or q.id=obj)
       and (not (b?'conversation') or (b->>'conversation' is null and q.recipient is null) or
           (q.recipient is not null and (b->>'conversation')::uuid in (q.author,q.recipient)))
       and (b->>'before' is null or q.created<(b->>'before')::timestamptz)
       and (filter_day is null or (q.created at time zone 'Asia/Tehran')::date=filter_day)
       and (txt is null or strpos(lower(q.body),lower(txt))>0)
       and (b->>'sender' is null or strpos(lower(a.label),lower(b->>'sender'))>0)
     order by q.created desc limit 60) x),'[]'::jsonb));
 elsif act='poll' and char_length(txt) between 1 and 150 and jsonb_typeof(b->'choices')='array' then
   opts:=array(select btrim(jsonb_array_elements_text(b->'choices')));
   if cardinality(opts) not between 2 and 8 or cardinality(opts)<>(select count(distinct o) from unnest(opts)o)
      or exists(select from unnest(opts)o where length(o) not between 1 and 80)
      or (select count(*) from th_groups.polls where room=r.id)>=50 then return '{"error":"invalid_choices"}';end if;
   insert into th_groups.polls(room,author,title,choices)values(r.id,m.id,txt,opts) returning * into pollrow;
   result:=jsonb_build_object('id',pollrow.id);
 elsif act in ('vote','end') then
   select * into pollrow from th_groups.polls where id=obj and room=r.id and not ended;
   if not found then return '{"error":"poll_closed"}';end if;
   if act='end' and (can_manage or pollrow.author=m.id) then update th_groups.polls set ended=true where id=obj;
   elsif act='vote' and (b->>'choice')::int between 0 and cardinality(pollrow.choices)-1 then
     insert into th_groups.votes values(obj,m.id,(b->>'choice')::int) on conflict do nothing;
     if not found then return '{"error":"already_voted"}';end if;
   else return '{"error":"denied"}';end if;
 elsif act='reserve' and length(b->>'name') between 1 and 120 and (b->>'bytes')::int between 1 and r.bytes_limit then
   perform pg_advisory_xact_lock(hashtext('th_groups.files'));
   if (select coalesce(sum(bytes),0) from th_groups.files where room=r.id)>18874368-(b->>'bytes')::int
     or (select coalesce(sum(bytes),0) from th_groups.files)>104857600-(b->>'bytes')::int
     or (select count(*) from th_groups.files where room=r.id)>=60 then return '{"error":"capacity"}';end if;
   insert into th_groups.files(room,author,name,bytes,sha256)values(r.id,m.id,b->>'name',(b->>'bytes')::int,b->>'sha256') returning * into f;
   return jsonb_build_object('id',f.id);
 elsif act in ('commit_file','discard','download') then
   select * into f from th_groups.files where id=obj and room=r.id and not retired;
   if not found then return '{"error":"inaccessible"}';end if;
   if act='commit_file' and f.author=m.id and not f.ready then
     update th_groups.files set ready=true where id=obj;
   elsif act='discard' and (f.author=m.id or can_manage) then update th_groups.files set retired=true where id=obj;
   elsif act='download' and f.ready then return jsonb_build_object('id',obj,'bytes',f.bytes,'sha256',f.sha256);
   else return '{"error":"denied"}';end if;
 elsif act='sync' then
   update th_groups.members set seen=clock_at,session_id=(b->>'session')::uuid where id=m.id;
   delete from th_groups.signals where room=r.id and (created<clock_at-interval '60 seconds'
     or (recipient=m.id and target_session=(b->>'session')::uuid and id<=coalesce((b->>'cursor')::bigint,0)));
   last_sync:=coalesce((b->>'revision')::bigint,0);
   result:=jsonb_build_object('state','active','me',m.id,'owner',m.owner,'rights',m.rights,'chat',r.chat,'blocked',r.blocked,
     'revision',r.revision,'pin',r.pin,'limit',r.bytes_limit,
     'members',coalesce((select jsonb_agg(jsonb_build_object('id',u.id,'label',u.label,'state',u.state,'owner',u.owner,
       'rights',u.rights,'online',coalesce(u.seen>clock_at-interval '25 seconds',false),'session',u.session_id,'hand',u.hand) order by u.hand,u.joined)
       from th_groups.members u where u.room=r.id and (u.state='active' or (u.state='pending' and can_admit))),'[]'::jsonb),
     'signals',coalesce((select jsonb_agg(to_jsonb(s) order by s.id) from (select * from th_groups.signals
       where recipient=m.id and room=r.id and target_session=(b->>'session')::uuid
       and created>clock_at-interval '60 seconds' order by id limit 32) s),'[]'::jsonb));
   if r.revision<>last_sync then
     result:=result||jsonb_build_object(
       'polls',coalesce((select jsonb_agg(to_jsonb(q)||jsonb_build_object('totals',(
          select jsonb_agg((select count(*) from th_groups.votes v where v.poll=q.id and v.choice=i) order by i)
          from generate_series(0,cardinality(q.choices)-1)i),'voted',exists(select 1 from th_groups.votes v where v.poll=q.id and v.voter=m.id)) order by q.created desc)
          from th_groups.polls q where q.room=r.id),'[]'::jsonb),
       'files',coalesce((select jsonb_agg(to_jsonb(z)||jsonb_build_object('sender',a.label) order by z.created desc)
          from th_groups.files z join th_groups.members a on a.id=z.author where z.room=r.id and z.ready and not z.retired),'[]'::jsonb));
   end if;
   return result;
 else return '{"error":"denied"}';end if;
 update th_groups.rooms set revision=revision+1 where id=r.id;
 return coalesce(result,'{"ok":true}'::jsonb);
end;$$;
revoke all on function public.th_group_v1(text,text,jsonb) from public,anon,authenticated;
grant execute on function public.th_group_v1(text,text,jsonb) to service_role;

create function public.th_group_gc(p_done uuid[] default '{}') returns setof uuid language plpgsql security invoker set search_path='' as $$
begin
 delete from th_groups.signals where created<now()-interval '1 minute';
 delete from th_groups.members where state='pending' and joined<now()-interval '7 days';
 update th_groups.files set retired=true where not ready and created<now()-interval '15 minutes';
 delete from th_groups.files where retired and id=any(p_done);
 delete from th_groups.rooms r where r.closed<now()-interval '7 days' and not exists(select from th_groups.files f where f.room=r.id);
 return query select id from th_groups.files where retired limit 20;
end$$;
revoke all on function public.th_group_gc(uuid[]) from public,anon,authenticated;
grant execute on function public.th_group_gc(uuid[]) to service_role;
commit;

      or ((b->'data'?'sdp')=(b->'data'?'candidate')) then return '{"error":"invalid_signal"}';end if;
   if b->'data'?'sdp' then
     if jsonb_typeof(b->'data'->'sdp') is distinct from 'object'
        or coalesce(b->'data'->'sdp'->>'type','') not in ('offer','answer')
        or jsonb_typeof(b->'data'->'sdp'->'sdp') is distinct from 'string'
        or length(coalesce(b->'data'->'sdp'->>'sdp','')) not between 1 and 18000
     then return '{"error":"invalid_signal"}';end if;
   else
     if jsonb_typeof(b->'data'->'candidate') is distinct from 'object'
        or jsonb_typeof(b->'data'->'candidate'->>'candidate') is distinct from 'string'
        or length(coalesce(b->'data'->'candidate'->>'candidate','')) not between 1 and 4096
     then return '{"error":"invalid_signal"}';end if;
   end if;
   if (select count(*) from th_groups.signals s where s.room=r.id and s.sender=m.id
       and s.recipient=dest and s.created>clock_at-interval '60 seconds')>=128
   then return '{"error":"signal_limit"}';end if;
   insert into th_groups.signals(room,sender,recipient,source_session,target_session,payload)
    values(r.id,m.id,dest,m.session_id,target.session_id,b->'data');
   return '{"ok":true}';
 elsif act in ('ice','ping','down','up') then return jsonb_build_object('member',m.id);
 elsif act='send' and r.chat and char_length(txt) between 1 and 2000 then
   if (select count(*) from th_groups.messages where room=r.id)>=2000 then return '{"error":"capacity"}';end if;
   if obj is not null and not exists(select 1 from th_groups.messages x where x.id=obj and x.room=r.id and
        ((x.recipient is null and dest is null) or (x.recipient=m.id and x.author=dest) or (x.author=m.id and x.recipient=dest)))
   then return '{"error":"invalid_parent"}';end if;
   insert into th_groups.messages(room,author,recipient,parent,body) values(r.id,m.id,dest,obj,txt) returning * into msg;
   result:=jsonb_build_object('id',msg.id);
 elsif act='unpin' and can_manage and r.chat then
   update th_groups.rooms set pin=null where id=r.id;
 elsif act in ('edit','delete','read','react','pin') and r.chat then
   select * into msg from th_groups.messages where room=r.id and id=obj and (recipient is null or m.id in(author,recipient));
   if not found then return '{"error":"inaccessible"}';end if;
   if act='edit' and msg.author=m.id and char_length(txt) between 1 and 2000 then
     update th_groups.messages set body=txt,edited=clock_at,readers='{}' where id=obj;
   elsif act='delete' and (msg.author=m.id or (can_moderate and msg.recipient is null)) then
     update th_groups.rooms set pin=null where id=r.id and pin=obj;
     delete from th_groups.messages where id=obj;
   elsif act='read' and msg.author<>m.id then
     if m.id=any(msg.readers) then return '{"ok":true}';end if;
     update th_groups.messages set readers=array_append(readers,m.id) where id=obj;
   elsif act='react' and txt in ('👍','❤️','😂','👏','😢','') then
     update th_groups.messages set reactions=case when txt='' then reactions-m.id::text
       else reactions||jsonb_build_object(m.id::text,txt) end where id=obj;
   elsif act='pin' and can_manage and msg.recipient is null then
     update th_groups.rooms set pin=obj where id=r.id;
   else return '{"error":"denied"}';end if;
 elsif act='history' and r.chat then
   filter_day:=(b->>'day')::date;
   return jsonb_build_object('messages',coalesce((select jsonb_agg(to_jsonb(x) order by x.created) from (
     select q.*,a.label as sender from th_groups.messages q join th_groups.members a on a.id=q.author
     where q.room=r.id and (q.recipient is null or m.id in(q.author,q.recipient))
       and (obj is null or q.id=obj)
       and (not (b?'conversation') or (b->>'conversation' is null and q.recipient is null) or
           (q.recipient is not null and (b->>'conversation')::uuid in (q.author,q.recipient)))
       and (b->>'before' is null or q.created<(b->>'before')::timestamptz)
       and (filter_day is null or (q.created at time zone 'Asia/Tehran')::date=filter_day)
       and (txt is null or strpos(lower(q.body),lower(txt))>0)
       and (b->>'sender' is null or strpos(lower(a.label),lower(b->>'sender'))>0)
     order by q.created desc limit 60) x),'[]'::jsonb));
 elsif act='poll' and char_length(txt) between 1 and 150 and jsonb_typeof(b->'choices')='array' then
   opts:=array(select btrim(jsonb_array_elements_text(b->'choices')));
   if cardinality(opts) not between 2 and 8 or cardinality(opts)<>(select count(distinct o) from unnest(opts)o)
      or exists(select from unnest(opts)o where length(o) not between 1 and 80)
      or (select count(*) from th_groups.polls where room=r.id)>=50 then return '{"error":"invalid_choices"}';end if;
   insert into th_groups.polls(room,author,title,choices)values(r.id,m.id,txt,opts) returning * into pollrow;
   result:=jsonb_build_object('id',pollrow.id);
 elsif act in ('vote','end') then
   select * into pollrow from th_groups.polls where id=obj and room=r.id and not ended;
   if not found then return '{"error":"poll_closed"}';end if;
   if act='end' and (can_manage or pollrow.author=m.id) then update th_groups.polls set ended=true where id=obj;
   elsif act='vote' and (b->>'choice')::int between 0 and cardinality(pollrow.choices)-1 then
     insert into th_groups.votes values(obj,m.id,(b->>'choice')::int) on conflict do nothing;
     if not found then return '{"error":"already_voted"}';end if;
   else return '{"error":"denied"}';end if;
 elsif act='reserve' and length(b->>'name') between 1 and 120 and (b->>'bytes')::int between 1 and r.bytes_limit then
   perform pg_advisory_xact_lock(hashtext('th_groups.files'));
   if (select coalesce(sum(bytes),0) from th_groups.files where room=r.id)>18874368-(b->>'bytes')::int
     or (select coalesce(sum(bytes),0) from th_groups.files)>104857600-(b->>'bytes')::int
     or (select count(*) from th_groups.files where room=r.id)>=60 then return '{"error":"capacity"}';end if;
   insert into th_groups.files(room,author,name,bytes,sha256)values(r.id,m.id,b->>'name',(b->>'bytes')::int,b->>'sha256') returning * into f;
   return jsonb_build_object('id',f.id);
 elsif act in ('commit_file','discard','download') then
   select * into f from th_groups.files where id=obj and room=r.id and not retired;
   if not found then return '{"error":"inaccessible"}';end if;
   if act='commit_file' and f.author=m.id and not f.ready then
     update th_groups.files set ready=true where id=obj;
   elsif act='discard' and (f.author=m.id or can_manage) then update th_groups.files set retired=true where id=obj;
   elsif act='download' and f.ready then return jsonb_build_object('id',obj,'bytes',f.bytes,'sha256',f.sha256);
   else return '{"error":"denied"}';end if;
 elsif act='sync' then
   update th_groups.members set seen=clock_at,session_id=(b->>'session')::uuid where id=m.id;
   delete from th_groups.signals where room=r.id and (created<clock_at-interval '60 seconds'
     or (recipient=m.id and id<=coalesce((b->>'cursor')::bigint,0)));
   last_sync:=coalesce((b->>'revision')::bigint,0);
   result:=jsonb_build_object('state','active','me',m.id,'owner',m.owner,'rights',m.rights,'chat',r.chat,'blocked',r.blocked,
     'revision',r.revision,'pin',r.pin,'limit',r.bytes_limit,
     'members',coalesce((select jsonb_agg(jsonb_build_object('id',u.id,'label',u.label,'state',u.state,'owner',u.owner,
       'rights',u.rights,'online',coalesce(u.seen>clock_at-interval '25 seconds',false),'session',u.session_id,'hand',u.hand) order by u.hand,u.joined)
       from th_groups.members u where u.room=r.id and (u.state='active' or (u.state='pending' and can_admit))),'[]'::jsonb),
     'signals',coalesce((select jsonb_agg(to_jsonb(s) order by s.id) from th_groups.signals s where s.recipient=m.id
       and s.target_session=(b->>'session')::uuid and s.created>clock_at-interval '60 seconds'),'[]'::jsonb));
   if r.revision<>last_sync then
     result:=result||jsonb_build_object(
       'polls',coalesce((select jsonb_agg(to_jsonb(q)||jsonb_build_object('totals',(
          select jsonb_agg((select count(*) from th_groups.votes v where v.poll=q.id and v.choice=i) order by i)
          from generate_series(0,cardinality(q.choices)-1)i),'voted',exists(select 1 from th_groups.votes v where v.poll=q.id and v.voter=m.id)) order by q.created desc)
          from th_groups.polls q where q.room=r.id),'[]'::jsonb),
       'files',coalesce((select jsonb_agg(to_jsonb(z)||jsonb_build_object('sender',a.label) order by z.created desc)
          from th_groups.files z join th_groups.members a on a.id=z.author where z.room=r.id and z.ready and not z.retired),'[]'::jsonb));
   end if;
   return result;
 else return '{"error":"denied"}';end if;
 update th_groups.rooms set revision=revision+1 where id=r.id;
 return coalesce(result,'{"ok":true}'::jsonb);
end;$$;
revoke all on function public.th_group_v1(text,text,jsonb) from public,anon,authenticated;
grant execute on function public.th_group_v1(text,text,jsonb) to service_role;

create function public.th_group_gc(p_done uuid[] default '{}') returns setof uuid language plpgsql security invoker set search_path='' as $$
begin
 delete from th_groups.signals where created<now()-interval '1 minute';
 delete from th_groups.members where state='pending' and joined<now()-interval '7 days';
 update th_groups.files set retired=true where not ready and created<now()-interval '15 minutes';
 delete from th_groups.files where retired and id=any(p_done);
 delete from th_groups.rooms r where r.closed<now()-interval '7 days' and not exists(select from th_groups.files f where f.room=r.id);
 return query select id from th_groups.files where retired limit 20;
end$$;
revoke all on function public.th_group_gc(uuid[]) from public,anon,authenticated;
grant execute on function public.th_group_gc(uuid[]) to service_role;
commit;
