-- Qui peut lire quoi. Le but : la position exacte d'une espèce protégée ne sort par aucun chemin.
begin;
select t.vrai((select bool_and(relrowsecurity) and count(*) = 21 from pg_class c join pg_namespace n on n.oid = c.relnamespace where n.nspname = 'wg' and relkind = 'r'), 'RLS activée sur les 21 tables');
select t.vrai(not exists (select 1 from pg_class c join pg_namespace n on n.oid = c.relnamespace where n.nspname in ('wg', 'public') and relkind in ('v', 'm')), 'aucune vue');
select t.vrai(not exists (select 1 from pg_tables where schemaname = 'public'), 'aucune table dans le schéma exposé');
select t.vrai(not exists (select 1 from pg_proc p join pg_namespace n on n.oid = p.pronamespace where (n.nspname = 'wg' or p.proname like 'wg\_%') and (proconfig is null or not 'search_path=""' = any (proconfig))), 'search_path fixé sur toutes les fonctions');
select t.vrai(not exists (select 1 from pg_proc p join pg_namespace n on n.oid = p.pronamespace where n.nspname = 'wg' and p.prosecdef), 'aucune fonction interne privilégiée');
select t.vrai(not exists (select 1 from pg_proc p join pg_namespace n on n.oid = p.pronamespace, unnest(array['anon', 'authenticated']) r where n.nspname = 'wg' and has_function_privilege(r, p.oid, 'execute')), 'fonctions internes inappelables');
select t.vrai((select string_agg(proname, ',' order by proname) from pg_proc p join pg_namespace n on n.oid = p.pronamespace where n.nspname = 'public' and proname like 'wg\_%' and has_function_privilege('anon', p.oid, 'execute')) = 'wg_carte,wg_photo_visible,wg_regle,wg_sig_etat', 'visiteur : 4 fonctions de lecture seulement');

-- Pseudonyme : choisi, jamais repris de Google.
select t.refuse('ana', 'select public.wg_mes_observations()', 'WG_PSEUDONYME');
select t.vrai((t.par('ana', 'select public.wg_profil()')::jsonb ->> 'pseudonyme') is null, 'aucun profil créé à la connexion');
select t.par(n, format('select public.wg_definir_profil(%L, 1)', 'Botaniste ' || n)) from unnest(array['ana', 'bob', 'chloe', 'dan', 'eve']) n;
select t.refuse('sans_pseudo', format('select public.wg_definir_profil(%L, 1)', p), 'WG_PSEUDO%') from unnest(array['botaniste ANA', 'ab', 'x@gmail.com', 'Modérateur', 'WorldGreen', '', 'a<b>c', '0612345678']) p;
select t.refuse('sans_pseudo', 'select public.wg_definir_profil(''Correct'', 0)', 'WG_REGLES');
select t.refuse(null, 'select public.wg_definir_profil(''Correct'', 1)', 'permission denied%');

select t.gbif('Moringa oleifera', 'LC'), t.gbif('Prunus africana', 'VU');
create temp table o as select t.ajout('ana', 'Moringa oleifera', 3.86671, 11.51672, ', p_note => ''Au bord du champ''') as libre,
  t.ajout('ana', 'Prunus africana', 5.43217, 10.12346, ', p_note => ''Derrière la chapelle''') as protegee, t.ajout('bob', 'Prunus africana', 5.48888, 10.18888) as voisine,
  t.ajout('ana', 'Bellis perennis', 47.12345, 7.65432) as pas_lue, t.ajout('ana', 'Prunus africana', 5.43217, 10.12346, ', p_photo => null') as protegee2;
grant select on o to public;

select t.vrai(p ->> 'precision' = 'exacte' and (p ->> 'lat')::float8 = 3.86671 and p ->> 'mois' = '2026-05' and p ->> 'note' = 'Au bord du champ' and p ->> 'statut' = 'non_confirmee', 'espèce courante visible sans compte, tout de suite') from o, t.publique(null, libre) p;
select t.vrai((select array_agg(k order by k) from jsonb_object_keys(p) k) = array['a_moi', 'confirmations', 'confirmee_par_moi', 'famille', 'genre', 'id', 'lat', 'lon', 'mois', 'motif', 'nom', 'note', 'photo', 'precision', 'pseudonyme', 'rayon_m', 'statut'], 'liste fermée des champs publics') from o, t.publique(null, libre) p;
select t.vrai(p ->> 'precision' = 'floue' and (p ->> 'rayon_m')::int > 5000 and p ->> 'note' = '' and round((p ->> 'lat')::numeric, 6) = 5.45 and round((p ->> 'lon')::numeric, 6) = 10.15, 'espèce protégée : centre de maille, sans note') from o, t.publique(null, protegee) p;
select t.vrai(t.publique(null, protegee) - '{id,pseudonyme}'::text[] = t.publique(null, voisine) - '{id,pseudonyme}'::text[], 'deux points de la même maille sont indiscernables') from o;
select t.vrai(p ->> 'precision' = 'floue' and p ->> 'motif' = 'lecture', 'catégorie pas encore lue : floue') from o, t.publique(null, pas_lue) p;

-- Tous les chemins, pour un visiteur et un autre compte : ni coordonnée exacte, ni compte, ni identité Google.
create temp table fuites as
  select q, coalesce(t.par(q, s), '') as r from unnest(array[null, 'bob']) q, unnest(array[
    'select public.wg_carte(-90, -180, 90, 180, null, 500)::text', 'select public.wg_carte(5.4321, 10.1234, 5.4322, 10.1235)::text',
    'select public.wg_carte(-90, -180, 90, 180, ''Prunus africana'')::text', 'select public.wg_regle(''Prunus africana'')::text',
    'select string_agg(x::text, '','') from (select x from jsonb_array_elements(public.wg_carte(-90, -180, 90, 180) -> ''observations'') x order by x ->> ''lat'', x -> ''lon'') y']) s
  union all select 'bob', coalesce(t.par('bob', s), '') from unnest(array['select public.wg_mes_observations()::text', 'select public.wg_exporter()::text', 'select public.wg_profil()::text',
    'select public.wg_bloques()::text', 'select public.wg_mes_photos()::text', (select format('select public.wg_confirmer(%L)::text', protegee) from o)]) s;
select t.vrai(not exists (select 1 from fuites, t.comptes c where r ~ '5\.4321|10\.1234|47\.123|7\.654|chapelle' or (r like '%' || c.id || '%') or (c.nom <> 'bob' and r ~* ('vrai nom ' || c.nom || '|' || c.nom || '@'))), 'aucune fuite dans ' || (select count(*) from fuites) || ' réponses');
select t.vrai((t.par(null, 'select public.wg_carte(5.4321, 10.1234, 5.4322, 10.1235)')::jsonb -> 'observations') = '[]', 'chercher autour du vrai point ne trouve rien');

-- Accès direct aux tables, puis avec un droit accordé par erreur : la RLS ne rend toujours rien.
select t.refuse(q, format('select count(*) from wg.%I', tablename), 'permission denied%') from pg_tables, unnest(array[null, 'bob']) q where schemaname = 'wg';
savepoint erreur;
grant usage on schema wg to anon, authenticated; grant all on all tables in schema wg to anon, authenticated;
select t.vrai(bool_and(t.par(q, format('select count(*) from wg.%I', tablename)) = '0'), 'droits accordés par erreur : 0 ligne lue') from pg_tables, unnest(array[null, 'bob', 'ana']) q where schemaname = 'wg';
select t.refuse('bob', 'insert into wg.moderateurs (compte) select auth.uid()', '%row-level security%');
rollback to erreur;
select t.refuse('bob', 'insert into wg.moderateurs (compte) select auth.uid()', 'permission denied%');
select t.refuse('bob', 'select wg.maille(1, 1)', 'permission denied%');
select t.refuse('bob', 'select 1 from auth.users', 'permission denied%');

-- Les refus ne distinguent pas une observation d'autrui d'une observation inexistante.
select t.refuse('bob', format('select public.wg_supprimer(%L)', i), 'WG_INTROUVABLE'), t.refuse('bob', format('select public.wg_modifier(%L, 1, 1, 8, false, ''2026-05-17'', ''sauvage'')', i), 'WG_INTROUVABLE') from o, unnest(array[protegee, gen_random_uuid()]) i;
select t.refuse(null, format('select public.%s', f), 'permission denied%') from o, unnest(array[format('wg_supprimer(%L)', libre), format('wg_confirmer(%L)', libre), format('wg_signaler(%L, ''autre'')', libre), 'wg_mes_observations()', 'wg_exporter()', 'wg_supprimer_compte()', 'wg_moderation_file()']) f;

-- L'auteur, lui, retrouve son point et sa note.
select t.vrai(r ~ '5\.43217' and r ~ 'chapelle', 'l''auteur retrouve sa position') from t.par('ana', 'select public.wg_mes_observations()') r;

-- Espèce devenue menacée après publication : la position publique est aussitôt remplacée.
select t.gbif('Moringa oleifera', 'EN');
select t.vrai(p ->> 'precision' = 'floue' and p ->> 'note' = '' and p::text !~ '3\.8667', 'nouvelle menace : floutée partout') from o, t.publique(null, libre) p;
select t.gbif('Bellis perennis', null);
select t.vrai(p ->> 'precision' = 'exacte', 'catégorie lue, aucune menace : position publiée') from o, t.publique(null, pas_lue) p;

-- Jeton d'un compte anonyme de Supabase, ou d'un compte supprimé.
do $$ declare u uuid := (select id from t.comptes where nom = 'bob'); m text; begin
  perform set_config('request.jwt.claims', jsonb_build_object('sub', u, 'is_anonymous', true)::text, true);
  begin perform public.wg_mes_observations(); exception when others then m := sqlerrm; end;
  perform t.vrai(m = 'WG_CONNEXION', 'compte anonyme refusé');
  perform set_config('request.jwt.claims', jsonb_build_object('sub', gen_random_uuid())::text, true); m := null;
  begin perform public.wg_definir_profil('Fantome', 1); exception when others then m := sqlerrm; end;
  perform t.vrai(m = 'WG_CONNEXION', 'jeton d''un compte supprimé refusé');
end $$;
rollback;
