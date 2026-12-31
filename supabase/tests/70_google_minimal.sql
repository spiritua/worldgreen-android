-- Nom et photo Google : jamais enregistrés, ni à la première connexion, ni aux suivantes. Mêmes écritures que le service de
-- connexion de Supabase (createAccountFromExternalIdentity), avec un rôle sans aucun droit sur le schéma « wg ».
begin;
create function t.google() returns jsonb language sql as $$ select '{"iss": "https://accounts.google.com", "sub": "1234", "provider_id": "1234", "email": "Fanny@gmail.com", "email_verified": true,
  "phone_verified": false, "name": "Vrai Nom", "full_name": "Vrai Nom", "picture": "https://lh3.googleusercontent.com/x", "avatar_url": "https://lh3.googleusercontent.com/x", "custom_claims": {"hd": "ecole.fr"}}'::jsonb $$;
create function t.propre() returns boolean language sql as $$
  select (select u.raw_user_meta_data = i.identity_data and i.identity_data = '{"iss": "https://accounts.google.com", "sub": "1234", "provider_id": "1234", "email": "Fanny@gmail.com", "email_verified": true, "phone_verified": false}'::jsonb
    and i.email = 'fanny@gmail.com' from auth.users u join auth.identities i on i.user_id = u.id where u.email = 'fanny@gmail.com') $$;
grant execute on function t.google() to service_role;
select t.vrai(not has_schema_privilege('service_role', 'wg', 'usage'), 'le service de connexion n''a aucun droit sur wg');

set local role service_role;
insert into auth.users (id, email, raw_user_meta_data) values ('99999999-9999-9999-9999-999999999999', 'fanny@gmail.com', t.google());
insert into auth.identities (provider, provider_id, user_id, identity_data) values ('google', '1234', '99999999-9999-9999-9999-999999999999', t.google());
reset role;
select t.vrai(t.propre(), 'première connexion : ni nom ni photo, identité et e-mail gardés');

set local role service_role;
update auth.identities set identity_data = t.google(), last_sign_in_at = now() where provider = 'google' and provider_id = '1234';
update auth.users set raw_user_meta_data = t.google() where id = '99999999-9999-9999-9999-999999999999';
reset role;
select t.vrai(t.propre(), 'reconnexion : toujours ni nom ni photo');

set local role service_role;
update auth.identities set last_sign_in_at = now() where provider_id = '1234';
insert into auth.users (id, email) values ('88888888-8888-8888-8888-888888888888', 'code@example.org');
reset role;
select t.vrai((select raw_user_meta_data = '{}' from auth.users where email = 'code@example.org'), 'connexion par e-mail inchangée');
update auth.users set raw_user_meta_data = '[]' where email = 'code@example.org';
select t.vrai((select raw_user_meta_data = '[]' from auth.users where email = 'code@example.org'), 'valeur inattendue : aucune erreur');
select t.vrai(not exists (select 1 from auth.users where raw_user_meta_data ?| array['full_name', 'avatar_url']), 'aucun compte n''a de nom ni de photo');
rollback;
