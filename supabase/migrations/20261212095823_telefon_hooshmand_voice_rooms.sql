create table public.th_voice_rooms (
  id uuid primary key default gen_random_uuid(),
  code_hash text not null unique check (length(code_hash) = 64),
  channel_secret text not null unique check (length(channel_secret) = 64),
  host_token_hash text not null check (length(host_token_hash) = 64),
  guest_token_hash text check (guest_token_hash is null or length(guest_token_hash) = 64),
  created_at timestamptz not null default now(),
  joined_at timestamptz,
  expires_at timestamptz not null default now() + interval '10 minutes',
  closed_at timestamptz
);

create index th_voice_rooms_expires_at_idx
  on public.th_voice_rooms (expires_at)
  where closed_at is null;

alter table public.th_voice_rooms enable row level security;
revoke all on table public.th_voice_rooms from public, anon, authenticated;
grant all on table public.th_voice_rooms to service_role;

create table public.th_voice_room_rate_limits (
  ip_hash text not null check (length(ip_hash) = 64),
  action text not null check (action in ('create', 'join')),
  window_started_at timestamptz not null default now(),
  request_count integer not null default 0 check (request_count >= 0),
  primary key (ip_hash, action)
);

alter table public.th_voice_room_rate_limits enable row level security;
revoke all on table public.th_voice_room_rate_limits from public, anon, authenticated;
grant all on table public.th_voice_room_rate_limits to service_role;

create or replace function public.th_voice_room_take_rate_limit(
  p_ip_hash text,
  p_action text,
  p_limit integer,
  p_window_seconds integer
)
returns boolean
language plpgsql
security invoker
set search_path = public, pg_temp
as $$
declare
  v_count integer;
begin
  if p_limit < 1 or p_window_seconds < 1 or p_action not in ('create', 'join') then
    return false;
  end if;

  insert into public.th_voice_room_rate_limits (ip_hash, action, window_started_at, request_count)
  values (p_ip_hash, p_action, now(), 1)
  on conflict (ip_hash, action) do update
    set window_started_at = case
          when public.th_voice_room_rate_limits.window_started_at <= now() - make_interval(secs => p_window_seconds)
          then now()
          else public.th_voice_room_rate_limits.window_started_at
        end,
        request_count = case
          when public.th_voice_room_rate_limits.window_started_at <= now() - make_interval(secs => p_window_seconds)
          then 1
          else public.th_voice_room_rate_limits.request_count + 1
        end
  returning request_count into v_count;

  return v_count <= p_limit;
end;
$$;

revoke all on function public.th_voice_room_take_rate_limit(text, text, integer, integer) from public, anon, authenticated;
grant execute on function public.th_voice_room_take_rate_limit(text, text, integer, integer) to service_role;
