create or replace function public.th_is_admin()
returns boolean
language sql
stable
security invoker
set search_path = ''
as $$
  select exists (
    select 1 from public.th_admins a
    where a.user_id = (select auth.uid())
  );
$$;
revoke all on function public.th_is_admin() from public;
grant execute on function public.th_is_admin() to authenticated;