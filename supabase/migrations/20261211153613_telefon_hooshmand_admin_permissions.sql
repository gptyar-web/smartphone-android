
create or replace function public.th_can_reply_support()
returns boolean language sql stable set search_path = ''
as $$
  select exists (
    select 1 from public.th_admins a
    where a.user_id = (select auth.uid()) and a.role in ('owner','publisher')
  );
$$;

drop policy if exists th_releases_admin_read_all on public.th_app_releases;
create policy th_releases_admin_read_all on public.th_app_releases
  for select to authenticated using (public.th_is_admin());

drop policy if exists th_support_tickets_admin_update on public.th_support_tickets;
create policy th_support_tickets_admin_update on public.th_support_tickets
  for update to authenticated using (public.th_can_reply_support())
  with check (public.th_can_reply_support());

drop policy if exists th_support_messages_admin_insert on public.th_support_messages;
create policy th_support_messages_admin_insert on public.th_support_messages
  for insert to authenticated
  with check (
    sender_role = 'admin'
    and sender_user_id = (select auth.uid())
    and public.th_can_reply_support()
  );

revoke all on function public.th_can_reply_support() from public, anon;
grant execute on function public.th_can_reply_support() to authenticated;
