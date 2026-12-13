begin;
do $$
begin
  if has_function_privilege('anon','public.th_group_v1(text,text,jsonb)','execute')
    or has_function_privilege('authenticated','public.th_group_v1(text,text,jsonb)','execute')
    or has_schema_privilege('anon','th_groups','usage')
    or has_schema_privilege('authenticated','th_groups','usage')
    or exists(select 1 from pg_class where relnamespace='th_groups'::regnamespace and relkind='r' and not relrowsecurity)
    or (select public from storage.buckets where id='th-private-groups') is distinct from false
  then raise exception 'Unexpected group access';end if;
end$$;
set local role service_role;
do $$
declare a text:=repeat('1',64); b text:=repeat('2',64); c text:=repeat('3',64);
 x jsonb; y jsonb; z jsonb; q jsonb; mid text; uid text; pid text;
begin
 x:=public.th_group_v1(a,'create',jsonb_build_object('code_hash',repeat('a',64),'chat',true,'first','A','last','Owner'));
 y:=public.th_group_v1(b,'join',jsonb_build_object('code_hash',repeat('a',64),'first','B','last','User'));
 z:=public.th_group_v1(c,'join',jsonb_build_object('code_hash',repeat('a',64),'first','C','last','User'));
 uid:=y->>'me';
 if x->>'state' is distinct from 'active' or uid is null or z->>'state' is distinct from 'pending' then raise exception 'create join failed';end if;
 if public.th_group_v1(b,'sync','{}')<>'{"state":"pending"}'::jsonb then raise exception 'pending data';end if;
 perform public.th_group_v1(a,'accept',jsonb_build_object('target',uid));
 perform public.th_group_v1(a,'accept',jsonb_build_object('target',z->>'me'));
 perform public.th_group_v1(a,'role',jsonb_build_object('target',uid,'rights',array['manage','moderate']));
 if not(public.th_group_v1(b,'close','{}')?'error') or not(public.th_group_v1(b,'role',jsonb_build_object('target',z->>'me','rights',array['manage']))?'error') then raise exception 'privilege';end if;
 mid:=public.th_group_v1(a,'send',jsonb_build_object('target',uid,'text','private'))->>'id';
 if mid is null or jsonb_array_length(public.th_group_v1(c,'history','{}')->'messages')<>0
 or jsonb_array_length(public.th_group_v1(b,'history','{"sender":"Owner","text":"private"}')->'messages')<>1
 or not(public.th_group_v1(c,'read',jsonb_build_object('id',mid))?'error')
 or not(public.th_group_v1(b,'pin',jsonb_build_object('id',mid))?'error') then raise exception 'private visibility';end if;
 mid:=public.th_group_v1(c,'send','{"text":"group"}')->>'id';
 perform public.th_group_v1(b,'pin',jsonb_build_object('id',mid));
 perform public.th_group_v1(a,'read',jsonb_build_object('id',mid));
 perform public.th_group_v1(a,'react',jsonb_build_object('id',mid,'text','👍'));
 perform public.th_group_v1(b,'send',jsonb_build_object('id',mid,'text','reply'));
 q:=public.th_group_v1(c,'history',jsonb_build_object('id',mid))->'messages'->0;
 if jsonb_array_length(q->'readers') is distinct from 1 or q->'reactions'->>(x->>'me') is distinct from '👍' then raise exception 'receipts';end if;
 if not(public.th_group_v1(b,'edit',jsonb_build_object('id',mid,'text','bad'))?'error') then raise exception 'edit';end if;
 perform public.th_group_v1(c,'edit',jsonb_build_object('id',mid,'text','changed'));
 if public.th_group_v1(c,'history',jsonb_build_object('id',mid))->'messages'->0->>'body' is distinct from 'changed' then raise exception 'edit lost';end if;
 perform public.th_group_v1(b,'delete',jsonb_build_object('id',mid));
 if public.th_group_v1(a,'sync','{}')->>'pin' is not null or public.th_group_v1(c,'history','{}')->'messages'->0->>'parent' is not null then raise exception 'delete';end if;
 pid:=public.th_group_v1(c,'poll','{"text":"vote","choices":["one","two"]}')->>'id';
 if pid is null or public.th_group_v1(a,'vote',jsonb_build_object('id',pid,'choice',0))?'error'
   or not(public.th_group_v1(a,'vote',jsonb_build_object('id',pid,'choice',1))?'error')
   or public.th_group_v1(b,'sync','{}')->'polls'->0->'totals'<>'[1,0]'::jsonb then raise exception 'voting';end if;
 perform public.th_group_v1(b,'end',jsonb_build_object('id',pid));
 if not(public.th_group_v1(b,'vote',jsonb_build_object('id',pid,'choice',0))?'error') then raise exception 'vote after end';end if;
 perform public.th_group_v1(b,'revoke',jsonb_build_object('target',z->>'me'));
 if public.th_group_v1(c,'sync','{}')->>'error' is distinct from 'revoked' then raise exception 'revoke';end if;
 perform public.th_group_v1(a,'close','{}');
 if public.th_group_v1(b,'sync','{}')->>'error' is distinct from 'revoked' then raise exception 'closure';end if;
end$$;
rollback;
