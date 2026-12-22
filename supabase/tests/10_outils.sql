-- Outils de test : agir comme l'API le ferait (rôle + jeton), et vérifier un refus.
create schema t; grant usage on schema t to public;
create table t.comptes (nom text primary key, id uuid not null default gen_random_uuid());
insert into t.comptes (nom) values ('ana'), ('bob'), ('chloe'), ('dan'), ('eve'), ('sans_pseudo');
insert into auth.users (id, email, raw_user_meta_data) select id, nom || '@gmail.com',
  jsonb_build_object('full_name', 'Vrai Nom ' || nom, 'avatar_url', 'https://lh3.googleusercontent.com/' || nom, 'email', nom || '@gmail.com') from t.comptes;

-- Exécute une requête comme un compte (null : visiteur sans compte) et rend son premier résultat en texte.
create function t.par(p_nom text, p_sql text, p_operation text default '') returns text language plpgsql as $$
declare r text; u uuid := (select id from t.comptes where nom = p_nom);
begin
  perform set_config('request.jwt.claims', case when u is null then '{"role":"anon"}' else jsonb_build_object('sub', u, 'role', 'authenticated')::text end, true);
  perform set_config('storage.operation', p_operation, true);
  execute 'set local role ' || case when u is null then 'anon' else 'authenticated' end;
  execute p_sql into r;
  reset role; perform set_config('request.jwt.claims', '', true);
  return r;
end $$;
create function t.refuse(p_nom text, p_sql text, p_motif text) returns void language plpgsql as $$
declare m text;
begin
  begin perform t.par(p_nom, p_sql); exception when others then m := sqlerrm; end;
  reset role;
  if m is null then raise exception 'AURAIT DÛ ÊTRE REFUSÉ (%) : %', coalesce(p_nom, 'visiteur'), p_sql; end if;
  if m not like p_motif then raise exception 'mauvais refus « % » au lieu de « % » : %', m, p_motif, p_sql; end if;
end $$;
create function t.vrai(p boolean, p_quoi text) returns void language plpgsql as $$ begin if p is not true then raise exception 'ÉCHEC : %', p_quoi; end if; raise info 'ok  %', p_quoi; end $$;
create function t.ajout(p_nom text, p_plante text, p_lat float8, p_lon float8, p_reste text default '') returns uuid language sql as $$
  select (t.par(p_nom, format('select public.wg_ajouter(p_id_client => %L, p_nom => %L, p_lat => %s, p_lon => %s, p_precision_m => 8, p_approximative => false, p_jour => ''2026-05-17'', p_genre => ''sauvage''%s)',
    gen_random_uuid(), p_plante, p_lat, p_lon, p_reste))::jsonb ->> 'id')::uuid $$;
create function t.carte(p_nom text, p_reste text default '') returns jsonb language sql as $$ select t.par(p_nom, 'select public.wg_carte(-90, -180, 90, 180' || p_reste || ')')::jsonb $$;
create function t.publique(p_nom text, p_id uuid) returns jsonb language sql as $$ select o from jsonb_array_elements(t.carte(p_nom, ', null, 500') -> 'observations') o where (o ->> 'id')::uuid = p_id $$;
-- Réponse de GBIF fournie par le test, sans réseau.
create function t.gbif(p_plante text, p_iucn text, p_espece text default null, p_famille text default 'Testaceae') returns void language plpgsql as $$
begin
  insert into wg.statuts_uicn (nom, etape) values (p_plante, 'attente') on conflict (nom) do update set etape = 'attente', prochain_essai = now();
  perform wg.avancer_statut(p_plante);
  insert into net._http_response (id, status_code, content) select requete, 200, jsonb_build_object('matchType', 'EXACT', 'kingdom', 'Plantae', 'speciesKey', 1, 'species', coalesce(p_espece, p_plante), 'family', p_famille)::text from wg.statuts_uicn where nom = p_plante;
  perform wg.avancer_statut(p_plante);
  insert into net._http_response (id, status_code, content) select requete, case when p_iucn is null then 204 else 200 end, case when p_iucn is null then '' else jsonb_build_object('code', p_iucn)::text end from wg.statuts_uicn where nom = p_plante;
  perform wg.avancer_statut(p_plante);
end $$;
