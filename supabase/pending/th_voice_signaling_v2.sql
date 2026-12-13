-- Staged migration: apply only after isolated validation and coordinated release.
-- A v2 native pair never uses a public Realtime topic. Legacy clients remain v1.
begin;
alter table public.th_voice_rooms
  add column if not exists host_signal_v2 boolean not null default false,
  add column if not exists guest_signal_v2 boolean not null default false;

create table public.th_voice_signals_v2 (
  id bigint generated always as identity primary key,
  room_id uuid not null references public.th_voice_rooms(id) on delete cascade,
  sender_role text not null check(sender_role in ('host','guest')),
  event text not null check(event in ('offer','answer','ice','peer-ready','hangup')),
  payload jsonb not null check(jsonb_typeof(payload)='object' and octet_length(payload::text)<=98304),
  created_at timestamptz not null default now()
);
create index th_voice_signals_v2_room_cursor on public.th_voice_signals_v2(room_id,sender_role,id);
create unique index th_voice_signals_v2_once on public.th_voice_signals_v2(room_id,sender_role,event)
  where event in ('offer','answer','peer-ready','hangup');
alter table public.th_voice_signals_v2 enable row level security;
revoke all on public.th_voice_signals_v2 from public,anon,authenticated;
grant select,insert,delete on public.th_voice_signals_v2 to service_role;
revoke all on sequence public.th_voice_signals_v2_id_seq from public,anon,authenticated;
grant usage,select on sequence public.th_voice_signals_v2_id_seq to service_role;

create table public.th_voice_signal_limits_v2 (
  room_id uuid not null references public.th_voice_rooms(id) on delete cascade,
  sender_role text not null check(sender_role in ('host','guest')),
  window_start timestamptz not null,
  hits integer not null check(hits>=1),
  primary key(room_id,sender_role)
);
alter table public.th_voice_signal_limits_v2 enable row level security;
revoke all on public.th_voice_signal_limits_v2 from public,anon,authenticated;
grant select,insert,update on public.th_voice_signal_limits_v2 to service_role;

-- The Edge Function hashes the bearer capability. SQL revalidates membership
-- and room state under a row lock, so closure cannot race with a write.
create function public.th_voice_signal_v2(
  p_room uuid,p_token_hash text,p_action text,p_event text,p_payload jsonb,p_after bigint
) returns jsonb language plpgsql security invoker set search_path='' as $$
declare
  r public.th_voice_rooms%rowtype;
  who text;
  result jsonb;
  current_window timestamptz := date_trunc('minute',clock_timestamp());
  hit_count integer;
begin
  if p_room is null or p_token_hash is null or p_token_hash !~ '^[a-f0-9]{64}$'
     or p_action is null or p_action not in ('send','sync') or p_after is null or p_after<0 then
    return jsonb_build_object('error','invalid_signal');
  end if;
  select * into r from public.th_voice_rooms where id=p_room for update;
  if not found then return jsonb_build_object('error','room_not_found'); end if;
  if r.host_token_hash=p_token_hash then who:='host';
  elsif r.guest_token_hash=p_token_hash then who:='guest';
  else return jsonb_build_object('error','invalid_room_credentials'); end if;
  if r.closed_at is not null then return jsonb_build_object('error','room_closed'); end if;
  if r.expires_at<=clock_timestamp() then return jsonb_build_object('error','room_expired'); end if;
  insert into public.th_voice_signal_limits_v2(room_id,sender_role,window_start,hits)
    values(p_room,who,current_window,1)
  on conflict(room_id,sender_role) do update set
    window_start=excluded.window_start,
    hits=case when public.th_voice_signal_limits_v2.window_start=excluded.window_start
       then least(public.th_voice_signal_limits_v2.hits+1,241) else 1 end
  returning hits into hit_count;
  if hit_count>240 then return jsonb_build_object('error','signal_rate_limit'); end if;
  if r.guest_token_hash is null then
    if p_action='sync' and who='host' and r.host_signal_v2 then
      return jsonb_build_object('success',true,'mode','waiting','signals','[]'::jsonb);
    end if;
    return jsonb_build_object('error','signaling_unavailable');
  end if;
  if not (r.host_signal_v2 and r.guest_signal_v2) then
    if p_action='sync' then return jsonb_build_object('success',true,'mode','legacy','signals','[]'::jsonb); end if;
    return jsonb_build_object('error','signaling_unavailable');
  end if;
  if p_action='send' then
    if p_event is null or p_event not in ('offer','answer','ice','peer-ready','hangup')
       or p_payload is null or jsonb_typeof(p_payload)<>'object'
       or octet_length(p_payload::text)>98304 then
      return jsonb_build_object('error','invalid_signal');
    end if;
    if (p_event='offer' and who<>'host') or (p_event in ('answer','peer-ready') and who<>'guest') then
      return jsonb_build_object('error','invalid_signal_role');
    end if;
    if p_event in ('offer','answer') and
       (coalesce(p_payload->>'type','')<>p_event or jsonb_typeof(p_payload->'sdp') is distinct from 'string'
        or char_length(coalesce(p_payload->>'sdp','')) not between 1 and 65536) then
      return jsonb_build_object('error','invalid_signal');
    end if;
    if p_event='ice' then
      if jsonb_typeof(p_payload->'sdp') is distinct from 'string'
        or char_length(coalesce(p_payload->>'sdp','')) not between 1 and 4096
        or coalesce(p_payload->>'sdpMLineIndex','') !~ '^[0-9]{1,2}$'
        or char_length(coalesce(p_payload->>'sdpMid',''))>128 then
        return jsonb_build_object('error','invalid_signal');
      end if;
      if (p_payload->>'sdpMLineIndex')::integer>32 then return jsonb_build_object('error','invalid_signal'); end if;
      p_payload := jsonb_build_object('sdp',p_payload->>'sdp','sdpMid',coalesce(p_payload->>'sdpMid','audio'),
        'sdpMLineIndex',(p_payload->>'sdpMLineIndex')::integer);
    elsif p_event in ('offer','answer') then
      p_payload := jsonb_build_object('type',p_event,'sdp',p_payload->>'sdp');
    end if;
    if p_event in ('peer-ready','hangup') and p_payload<>'{}'::jsonb then
      return jsonb_build_object('error','invalid_signal');
    end if;
    -- One initial offer/answer/ready/close per direction, with duplicate retries
    -- idempotent. A hard per-room limit bounds storage even for a hostile member.
    if exists(select 1 from public.th_voice_signals_v2 s where s.room_id=p_room
      and s.sender_role=who and s.event=p_event and p_event<>'ice') then
      return jsonb_build_object('success',true,'mode','private');
    end if;
    if (select count(*) from public.th_voice_signals_v2 s where s.room_id=p_room and s.sender_role=who)>=256 then
      return jsonb_build_object('error','signal_limit');
    end if;
    insert into public.th_voice_signals_v2(room_id,sender_role,event,payload)
      values(p_room,who,p_event,p_payload);
    return jsonb_build_object('success',true,'mode','private');
  end if;
  -- Only signals sent by the other authenticated room participant are returned.
  -- Bound the response to two messages, even when both contain large SDP.
  select coalesce(jsonb_agg(jsonb_build_object('id',s.id,'event',s.event,'payload',s.payload) order by s.id),'[]'::jsonb)
    into result from (select id,event,payload from public.th_voice_signals_v2
      where room_id=p_room and sender_role<>who and id>p_after order by id limit 2) s;
  return jsonb_build_object('success',true,'mode','private','signals',result);
end;
$$;
revoke all on function public.th_voice_signal_v2(uuid,text,text,text,jsonb,bigint) from public,anon,authenticated;
grant execute on function public.th_voice_signal_v2(uuid,text,text,text,jsonb,bigint) to service_role;
commit;
