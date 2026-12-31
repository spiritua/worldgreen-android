-- Imite, sur un Postgres nu, ce que Supabase fournit : rôles, auth, storage, pg_net, et ses droits par défaut trop larges.
-- À lancer en superutilisateur. Les migrations tournent ensuite avec « admin_projet », propriétaire non superutilisateur.
create role anon nologin; create role authenticated nologin; create role service_role nologin bypassrls;
create role admin_projet login createrole bypassrls password 'local';
grant anon, authenticated, service_role to admin_projet;
do $$ begin execute format('grant create on database %I to admin_projet', current_database()); end $$;
create schema extensions; grant usage on schema extensions to public;
create extension postgis with schema extensions;
grant usage, create on schema public to admin_projet; grant usage on schema public to anon, authenticated, service_role;
alter default privileges for role admin_projet in schema public grant all on tables to anon, authenticated, service_role;
alter default privileges for role admin_projet in schema public grant all on functions to anon, authenticated, service_role;

create schema auth; grant usage on schema auth to public;
create table auth.users (id uuid primary key, email text, raw_user_meta_data jsonb not null default '{}',
  raw_app_meta_data jsonb default '{"provider": "google", "providers": ["google"]}', created_at timestamptz default now());
create function auth.jwt() returns jsonb language sql stable as $$ select coalesce(nullif(current_setting('request.jwt.claims', true), ''), '{}')::jsonb $$;
create function auth.uid() returns uuid language sql stable as $$ select nullif(auth.jwt() ->> 'sub', '')::uuid $$;
grant select, insert, update, delete, references on auth.users to admin_projet;
create table auth.audit_log_entries (id uuid primary key, payload json, created_at timestamptz default now(), ip_address text not null default '');
grant select, insert, delete on auth.audit_log_entries to admin_projet;
create table auth.identities (id uuid primary key default gen_random_uuid(), provider text not null, provider_id text not null, user_id uuid not null references auth.users on delete cascade,
  identity_data jsonb not null, last_sign_in_at timestamptz, email text generated always as (lower(identity_data ->> 'email')) stored, unique (provider_id, provider));
grant select, insert, update, delete, trigger on auth.identities to admin_projet; grant trigger on auth.users to admin_projet;
grant select, insert, update on auth.users, auth.identities to service_role; -- joue le service de connexion, sans droit sur « wg »

create schema storage; grant usage on schema storage to public;
create table storage.buckets (id text primary key, name text, public boolean, file_size_limit bigint, allowed_mime_types text[]);
create table storage.objects (id uuid primary key default gen_random_uuid(), bucket_id text, name text, owner_id text, created_at timestamptz default now(), unique (bucket_id, name));
create function storage.allow_only_operation(o text) returns boolean language sql stable as $$ select replace(current_setting('storage.operation', true), 'storage.', '') = replace(o, 'storage.', '') $$;
alter table storage.buckets owner to admin_projet; alter table storage.objects owner to admin_projet;
alter table storage.objects enable row level security;
grant all on storage.objects, storage.buckets to anon, authenticated;

create schema net; grant usage on schema net to public;
create table net.demandes (id bigint generated always as identity primary key, url text);
create table net._http_response (id bigint, status_code int, content_type text, headers jsonb, content text, timed_out boolean, error_msg text, created timestamptz default now());
create function net.http_get(url text, params jsonb default '{}', headers jsonb default '{}', timeout_milliseconds int default 2000) returns bigint
  language sql security definer as $$ insert into net.demandes (url) values (url) returning id $$;
grant all on all tables in schema net to admin_projet;
