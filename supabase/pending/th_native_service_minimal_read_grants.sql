-- Required on hosted Supabase projects that do not auto-grant new/legacy
-- public table access to the service_role PostgREST API role.
-- The Android personal command endpoint reads ONLY reserved code identifiers.
-- Group membership checks ONLY maintenance and feature flags.
-- Never grant anonymous users broader access or reveal app package targets.
begin;
grant select (code) on public.th_app_shortcuts to service_role;
grant select (id,maintenance_mode,feature_flags) on public.th_app_settings to service_role;
commit;
