-- WorldGreen : ne pas conserver le nom ni la photo du compte Google. PROPOSITION, PAS ENCORE APPLIQUÉE au projet réel.
--
-- Le service de connexion de Supabase réécrit ces informations à CHAQUE connexion, dans auth.users et dans auth.identities : un
-- nettoyage unique ne tiendrait pas. Deux déclencheurs les retirent donc au moment même de l'écriture.
-- Gardés, car la connexion s'en sert : sub, provider_id, iss, email, email_verified, phone_verified.
-- Limite : le jeton remis au téléphone juste après la connexion peut encore les contenir ; il est chiffré et expire.
--
-- Retour en arrière : drop trigger wg_google_minimal on auth.users; drop trigger wg_google_minimal on auth.identities;

-- Tourne pendant la connexion, avec les droits du service de connexion : ne lit aucune table, n'appelle rien dans « wg » (ce
-- service n'y a aucun droit) et laisse passer toute valeur inattendue, pour ne jamais empêcher une connexion.
create function wg.google_minimal() returns trigger language plpgsql set search_path = '' as $$
declare inutiles constant text[] := array['name', 'full_name', 'given_name', 'family_name', 'middle_name', 'nickname',
  'preferred_username', 'user_name', 'picture', 'avatar_url', 'profile', 'gender', 'birthdate', 'locale', 'custom_claims'];
begin
  if tg_table_name = 'users' then
    if jsonb_typeof(new.raw_user_meta_data) = 'object' then new.raw_user_meta_data := new.raw_user_meta_data - inutiles; end if;
  elsif jsonb_typeof(new.identity_data) = 'object' then new.identity_data := new.identity_data - inutiles;
  end if;
  return new;
end $$;
revoke all on function wg.google_minimal() from public;

create trigger wg_google_minimal before insert or update of raw_user_meta_data on auth.users for each row execute function wg.google_minimal();
create trigger wg_google_minimal before insert or update of identity_data on auth.identities for each row execute function wg.google_minimal();

-- Comptes déjà créés : une réécriture suffit, les déclencheurs font le reste.
update auth.users set raw_user_meta_data = raw_user_meta_data;
update auth.identities set identity_data = identity_data;
