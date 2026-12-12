-- Pending integration migration; apply only in isolated test DB first.
begin;
create table public.th_request_quotas (
  scope text not null check (scope in ('support','telemetry','admin_login')),
  quota_key text not null,
  window_start timestamptz not null,
  hits integer not null check (hits>0),
  primary key(scope,quota_key,window_start)
);
alter table public.th_request_quotas enable row level security;
revoke all on public.th_request_quotas from public,anon,authenticated;
grant select,insert,update,delete on public.th_request_quotas to service_role;
create function public.th_consume_request_quota(p_scope text,p_key text,p_limit integer,p_seconds integer)
returns boolean language plpgsql set search_path='' as $$
declare v_window timestamptz; v_hits integer;
begin
  if p_scope not in ('support','telemetry','admin_login') or p_key is null or length(p_key)>128
     or p_limit not between 1 and 1000 or p_seconds not between 1 and 86400
  then return false; end if;
  v_window := to_timestamp(floor(extract(epoch from statement_timestamp())/p_seconds)*p_seconds);
  insert into public.th_request_quotas(scope,quota_key,window_start,hits)
  values(p_scope,p_key,v_window,1)
  on conflict(scope,quota_key,window_start) do update
    set hits=public.th_request_quotas.hits+1
    where public.th_request_quotas.hits<p_limit
  returning hits into v_hits;
  return v_hits is not null;
end; $$;
revoke all on function public.th_consume_request_quota(text,text,integer,integer) from public,anon,authenticated;
grant execute on function public.th_consume_request_quota(text,text,integer,integer) to service_role;

create function public.th_support_create_atomic(p_installation_id uuid,p_access_hash text,p_subject text,p_message text)
returns jsonb language plpgsql set search_path='' as $$
declare t public.th_support_tickets%rowtype; m public.th_support_messages%rowtype;
begin
  if p_installation_id is null or p_access_hash is null or p_access_hash !~ '^[0-9a-f]{64}$'
    or p_subject is null or length(btrim(p_subject)) not between 1 and 120
    or p_message is null or length(btrim(p_message)) not between 1 and 4000 then
    raise exception 'invalid_payload';
  end if;
  if not exists(select 1 from public.th_app_settings where id=1 and support_enabled and not maintenance_mode)
  then return jsonb_build_object('error','support_unavailable'); end if;
  perform pg_advisory_xact_lock(hashtextextended('th_support:'||p_installation_id::text,0));
  if (select count(*) from public.th_support_tickets where installation_id=p_installation_id
    and created_at>=now()-interval '24 hours')>=5 then
    return jsonb_build_object('error','daily_ticket_limit_reached');
  end if;
  insert into public.th_support_tickets(installation_id,access_token_hash,subject,status)
  values(p_installation_id,p_access_hash,btrim(p_subject),'open') returning * into t;
  insert into public.th_support_messages(ticket_id,sender_role,message)
  values(t.id,'user',btrim(p_message)) returning * into m;
  return jsonb_build_object('success',true,'ticket',to_jsonb(t)-'access_token_hash'-'installation_id','messages',jsonb_build_array(to_jsonb(m)-'sender_user_id'));
end; $$;
revoke all on function public.th_support_create_atomic(uuid,text,text,text) from public,anon,authenticated;
grant execute on function public.th_support_create_atomic(uuid,text,text,text) to service_role;

create function public.th_support_reply_atomic(p_installation_id uuid,p_access_hash text,p_ticket_id uuid,p_message text)
returns jsonb language plpgsql set search_path='' as $$
declare t public.th_support_tickets%rowtype; m public.th_support_messages%rowtype;
begin
  if p_message is null or length(btrim(p_message)) not between 1 and 4000 then raise exception 'invalid_payload'; end if;
  if not exists(select 1 from public.th_app_settings where id=1 and support_enabled and not maintenance_mode)
  then return jsonb_build_object('error','support_unavailable'); end if;
  select * into t from public.th_support_tickets
    where id=p_ticket_id and installation_id=p_installation_id and access_token_hash=p_access_hash for update;
  if not found then return jsonb_build_object('error','ticket_not_found'); end if;
  if t.status='closed' then return jsonb_build_object('error','ticket_closed'); end if;
  if t.last_message_at>clock_timestamp()-interval '3 seconds' then return jsonb_build_object('error','please_wait_before_sending'); end if;
  insert into public.th_support_messages(ticket_id,sender_role,message)
    values(t.id,'user',btrim(p_message)) returning * into m;
  update public.th_support_tickets set status='open',updated_at=m.created_at,last_message_at=m.created_at where id=t.id;
  return jsonb_build_object('success',true,'message',to_jsonb(m)-'sender_user_id');
end; $$;
revoke all on function public.th_support_reply_atomic(uuid,text,uuid,text) from public,anon,authenticated;
grant execute on function public.th_support_reply_atomic(uuid,text,uuid,text) to service_role;

-- Serialize owner removals using a single-row guard. Updating the guard also
-- prevents stale-snapshot races at higher isolation levels.
create table public.th_owner_guard(id integer primary key check(id=1), revision bigint not null default 0);
insert into public.th_owner_guard(id) values(1);
alter table public.th_owner_guard enable row level security;
revoke all on public.th_owner_guard from public,anon,authenticated;
grant select,update on public.th_owner_guard to service_role;
create function public.th_preserve_last_owner() returns trigger
language plpgsql set search_path='' as $$
begin
  if old.role='owner' then
    if tg_op='UPDATE' and new.role='owner' then return new; end if;
    update public.th_owner_guard set revision=revision+1 where id=1;
    if not exists(select 1 from public.th_admins where role='owner' and user_id<>old.user_id)
    then raise exception 'last_owner_required'; end if;
  end if;
  if tg_op='DELETE' then return old; end if;
  return new;
end; $$;
revoke all on function public.th_preserve_last_owner() from public,anon,authenticated;
create trigger th_preserve_last_owner before delete or update of role on public.th_admins
for each row execute function public.th_preserve_last_owner();

create index if not exists th_installations_last_seen_idx on public.th_app_installations(last_seen_at);
create index if not exists th_audit_created_at_idx on public.th_app_audit_logs(created_at);
create index if not exists th_announcements_published_idx on public.th_app_announcements(published_at);
create index if not exists th_support_install_created_idx on public.th_support_tickets(installation_id,created_at);
create index if not exists th_support_messages_ticket_time_idx on public.th_support_messages(ticket_id,created_at,id);

create function public.th_support_list_page(p_installation_id uuid,p_access_hash text,p_offset integer,p_limit integer,p_include_messages boolean)
returns jsonb language sql stable set search_path='' as $$
  with page as (
    select id,subject,status,created_at,updated_at,last_message_at
    from public.th_support_tickets
    where installation_id=p_installation_id and access_token_hash=p_access_hash
    order by last_message_at desc,id
    limit least(greatest(coalesce(p_limit,25),1),50)+1
    offset greatest(coalesce(p_offset,0),0)
  ), bounded as (
    select * from page limit least(greatest(coalesce(p_limit,25),1),50)
  )
  select jsonb_build_object('success',true,'has_more',
    (select count(*) from page)>least(greatest(coalesce(p_limit,25),1),50),
    'tickets',coalesce(jsonb_agg(to_jsonb(t)||jsonb_build_object('messages',
      case when p_include_messages then coalesce((
        select jsonb_agg(to_jsonb(m) order by m.created_at,m.id)
        from (select id,ticket_id,sender_role,message,created_at
          from public.th_support_messages where ticket_id=t.id
          order by created_at desc,id desc limit 100) m
      ),'[]'::jsonb) else '[]'::jsonb end)
      order by t.last_message_at desc,t.id),'[]'::jsonb))
  from bounded t;
$$;
revoke all on function public.th_support_list_page(uuid,text,integer,integer,boolean) from public,anon,authenticated;
grant execute on function public.th_support_list_page(uuid,text,integer,integer,boolean) to service_role;
create function public.th_support_message_page(p_installation_id uuid,p_access_hash text,p_ticket_id uuid,p_offset integer,p_limit integer)
returns jsonb language plpgsql stable set search_path='' as $$
declare t public.th_support_tickets%rowtype; items jsonb; more boolean; n integer;
begin
  select * into t from public.th_support_tickets
    where id=p_ticket_id and installation_id=p_installation_id and access_token_hash=p_access_hash;
  if not found then return jsonb_build_object('error','ticket_not_found'); end if;
  n:=least(greatest(coalesce(p_limit,50),1),100);
  with page as (
    select id,ticket_id,sender_role,message,created_at from public.th_support_messages
    where ticket_id=t.id order by created_at desc,id desc limit n+1 offset greatest(coalesce(p_offset,0),0)
  ), bounded as (select * from page limit n)
  select coalesce(jsonb_agg(to_jsonb(b) order by b.created_at,b.id),'[]'::jsonb),
    (select count(*) from page)>n into items,more from bounded b;
  return jsonb_build_object('success',true,'ticket',to_jsonb(t)-'access_token_hash'-'installation_id'
     ||jsonb_build_object('messages',items,'has_more',more));
end; $$;
revoke all on function public.th_support_message_page(uuid,text,uuid,integer,integer) from public,anon,authenticated;
grant execute on function public.th_support_message_page(uuid,text,uuid,integer,integer) to service_role;


-- Only the server can resolve an administrator email. Other projects' users are excluded.
create schema if not exists th_private;
revoke all on schema th_private from public,anon,authenticated;
grant usage on schema th_private to service_role;
create function th_private.th_admin_user_for_email(p_email text)
returns uuid language sql stable security definer set search_path='' as $$
  select a.user_id from public.th_admins a join auth.users u on u.id=a.user_id
  where (select auth.jwt()->>'role')='service_role'
    and lower(u.email)=lower(p_email) and u.email_confirmed_at is not null
  limit 1
$$;
revoke all on function th_private.th_admin_user_for_email(text) from public,anon,authenticated;
grant execute on function th_private.th_admin_user_for_email(text) to service_role;
create function public.th_admin_user_for_email(p_email text)
returns uuid language sql stable security invoker set search_path='' as $$
  select th_private.th_admin_user_for_email(p_email)
$$;
revoke all on function public.th_admin_user_for_email(text) from public,anon,authenticated;
grant execute on function public.th_admin_user_for_email(text) to service_role;

commit;
