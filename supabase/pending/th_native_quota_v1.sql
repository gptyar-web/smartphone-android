begin;
create table public.th_native_quotas(
 kind text not null, source text not null, since timestamptz not null default now(), hits integer not null,
 primary key(kind,source)
);
alter table public.th_native_quotas enable row level security;
revoke all on public.th_native_quotas from public,anon,authenticated;
grant select,insert,update,delete on public.th_native_quotas to service_role;
create function public.th_native_quota(p_kind text,p_source text,p_limit integer,p_seconds integer)
returns boolean language plpgsql security invoker set search_path='' as $$
declare n int;
begin
 if length(p_kind)>40 or length(p_source)<>64 or p_limit not between 1 and 1500 or p_seconds not between 1 and 86400 then return false;end if;
 if random()<0.01 then delete from public.th_native_quotas where since<now()-interval '2 days';end if;
 insert into public.th_native_quotas as q(kind,source,hits) values(p_kind,p_source,1)
 on conflict (kind,source) do update set
    hits=case when q.since<=now()-make_interval(secs=>p_seconds) then 1 else q.hits+1 end,
    since=case when q.since<=now()-make_interval(secs=>p_seconds) then now() else q.since end
 returning hits into n;
 return n<=p_limit;
end;$$;
revoke all on function public.th_native_quota(text,text,int,int) from public,anon,authenticated;
grant execute on function public.th_native_quota(text,text,int,int) to service_role;
commit;
