-- Ajout, limites, modification, confirmations, signalements, blocage, modération, photos, suppression du compte.
begin;
select t.par(n, format('select public.wg_definir_profil(%L, 1)', 'Botaniste ' || n)) from unnest(array['ana', 'bob', 'chloe', 'dan', 'eve']) n;
select t.gbif('Moringa oleifera', 'LC');
create function t.essai(p text) returns text language sql as $$ select 'select public.wg_ajouter(' || p || ')' $$;

select t.refuse('ana', t.essai(format('gen_random_uuid(), %L, 48.1, 2.1, 8, false, ''2026-05-17'', ''sauvage''', n)), 'WG_INTERDITE') from unnest(array['Cannabis sativa', 'Mimosa tenuiflora', 'Mimosa hostilis', 'Anhalonium lewinii', 'Tabernanthe iboga']) n;
select t.refuse('ana', t.essai(format('gen_random_uuid(), %L, 48.1, 2.1, 8, false, ''2026-05-17'', ''sauvage''', n)), 'WG_HORS_CATALOGUE') from unnest(array['Moringa pterygosperma', 'Plantus inventus', 'Moringa', '''; drop table wg.observations; --']) n;
select t.refuse('ana', t.essai('gen_random_uuid(), ''Moringa oleifera'', ' || p), m) from (values
  ('''NaN'', 2, 8, false, ''2026-05-17'', ''sauvage''', 'WG_POSITION'), ('0, 0, 8, false, ''2026-05-17'', ''sauvage''', 'WG_POSITION'), ('91, 2, 8, false, ''2026-05-17'', ''sauvage''', 'WG_POSITION'),
  ('1, ''Infinity'', 8, false, ''2026-05-17'', ''sauvage''', 'WG_POSITION'), ('1, 2, 99999, false, ''2026-05-17'', ''sauvage''', 'WG_POSITION'), ('1, 2, 8, false, ''2126-05-17'', ''sauvage''', 'WG_DATE'),
  ('1, 2, 8, false, ''2026-05-17'', ''autre''', 'WG_GENRE'), ('1, 2, 8, false, ''2026-05-17'', ''sauvage'', repeat(''a'', 281)', 'WG_NOTE'), ('1, 2, 8, false, ''2026-05-17'', ''sauvage'', ''voir 5.43217''', 'WG_NOTE'),
  ('1, 2, 8, false, ''2026-05-17'', ''sauvage'', '''', ''00000000-0000-0000-0000-000000000000.jpg''', 'WG_PHOTO')) v(p, m);
select t.refuse('sans_pseudo', t.essai('gen_random_uuid(), ''Moringa oleifera'', 1, 2, 8, false, ''2026-05-17'', ''sauvage'''), 'WG_PSEUDONYME');

-- Reprise après coupure : un seul enregistrement ; pas de retour d'une observation supprimée.
create temp table r as select 'gen_random_uuid()'::text as x, gen_random_uuid() as c;
select t.vrai(t.par('ana', q)::jsonb = t.par('ana', q)::jsonb, 'envoi répété : même réponse') from (select t.essai(format('%L, ''Moringa oleifera'', 1.23456, 2.34567, 8, false, ''2026-05-17'', ''sauvage''', c)) q from r) y;
select t.vrai(count(*) = 1, 'envoi répété : aucun doublon') from wg.observations;
select t.vrai((t.par('bob', t.essai(format('%L, ''Moringa oleifera'', 9, 9, 8, false, ''2026-05-17'', ''sauvage''', c)))::jsonb ->> 'lat')::float8 = 9, 'même identifiant chez un autre compte : aucun lien') from r;
select t.par('ana', format('select public.wg_supprimer(%L)', o.id)) from wg.observations o join t.comptes c on c.id = o.auteur where c.nom = 'ana';
select t.refuse('ana', t.essai(format('%L, ''Moringa oleifera'', 1.2, 2.3, 8, false, ''2026-05-17'', ''sauvage''', c)), 'WG_SUPPRIMEE') from r;

-- Position approximative : le point exact n'est même pas enregistré.
create temp table a as select (t.par('ana', t.essai('gen_random_uuid(), ''Moringa oleifera'', 1.23456, 2.34567, 8, true, ''2026-05-17'', ''sauvage'''))::jsonb ->> 'id')::uuid as id;
select t.vrai(p ->> 'precision' = 'approximative' and (p ->> 'rayon_m')::int = 1000 and round((p ->> 'lat')::numeric, 5) = 1.235, 'approximative : centre de 1 km') from a, t.publique(null, id) p;
select t.vrai(extensions.st_y(point) = 1.235 and extensions.st_x(point) = 2.345, 'le serveur ne garde pas le point exact') from wg.positions_privees join a on observation = id;

-- Confirmations : 2 autres comptes ; annulées si le lieu change.
create temp table c as select t.ajout('ana', 'Moringa oleifera', 10.5, 20.5) as id; grant select on c to public;
select t.refuse('ana', format('select public.wg_confirmer(%L)', id), 'WG_AUTEUR') from c;
select t.par('bob', format('select public.wg_confirmer(%L)', id)), t.par('bob', format('select public.wg_confirmer(%L)', id)) from c;
select t.vrai(p ->> 'statut' = 'non_confirmee' and p ->> 'confirmations' = '1' and (p ->> 'confirmee_par_moi')::boolean, 'un compte ne compte qu''une fois') from c, t.publique('bob', id) p;
select t.par('chloe', format('select public.wg_confirmer(%L)', id)) from c;
select t.vrai(p ->> 'statut' = 'confirmee', 'confirmée après deux autres comptes') from c, t.publique(null, id) p;
select t.par('ana', format('select public.wg_modifier(%L, 10.5, 20.5, 8, false, ''2026-06-01'', ''cultivee'', ''note'')', id)) from c;
select t.vrai(p ->> 'statut' = 'confirmee' and p ->> 'genre' = 'cultivee' and p ->> 'mois' = '2026-06', 'modification sans déplacement') from c, t.publique(null, id) p;
select t.par('ana', format('select public.wg_modifier(%L, 11.5, 20.5, 8, false, ''2026-06-01'', ''cultivee'', ''note'')', id)) from c;
select t.vrai(p ->> 'statut' = 'non_confirmee' and p ->> 'confirmations' = '0', 'déplacée : confirmations annulées') from c, t.publique(null, id) p;

-- Signalements : masquée au troisième compte, photo comprise, jusqu'à l'examen.
insert into storage.objects (bucket_id, name, owner_id) select 'observations', '11111111-1111-1111-1111-111111111111.jpg', id::text from t.comptes where nom = 'ana';
select t.refuse('bob', t.essai('gen_random_uuid(), ''Moringa oleifera'', 1, 2, 8, false, ''2026-05-17'', ''sauvage'', '''', ''11111111-1111-1111-1111-111111111111.jpg'''), 'WG_PHOTO');
select t.par('ana', format('select public.wg_modifier(%L, 11.5, 20.5, 8, false, ''2026-06-01'', ''cultivee'', ''note'', ''11111111-1111-1111-1111-111111111111.jpg'')', id)) from c;
create function t.voit(p_nom text, p_op text) returns text language sql as $$ select t.par(p_nom, 'select count(*) from storage.objects', p_op) $$;
select t.vrai(t.voit(null, 'storage.object.get_authenticated') = '1' and t.voit('bob', 'storage.object.get_authenticated') = '1', 'photo visible avec l''observation');
select t.vrai(t.voit(null, 'storage.object.list') = '0' and t.voit('bob', 'storage.object.list') = '0' and t.voit(null, '') = '0', 'dossier des photos impossible à lister');
select t.par('bob', format('select public.wg_signaler(%L, ''mauvais_lieu'')', id)), t.par('bob', format('select public.wg_signaler(%L, ''autre'')', id)), t.par('chloe', format('select public.wg_signaler(%L, ''autre'', ''détail'')', id)) from c;
select t.vrai(t.publique(null, id) is not null, 'deux comptes ne suffisent pas à masquer') from c;
select t.par('dan', format('select public.wg_signaler(%L, ''lieu_prive'')', id)) from c;
select t.vrai(t.publique(null, id) is null and t.publique('ana', id) is null and t.voit(null, 'storage.object.get_authenticated') = '0', 'masquée au troisième, photo comprise') from c;
select t.refuse('eve', format('select public.wg_confirmer(%L)', id), 'WG_INTROUVABLE') from c;
select t.refuse('eve', 'select public.wg_moderation_file()', 'permission denied%'), t.refuse('eve', format('select public.wg_moderer(%L, ''retablir'')', id), 'permission denied%') from c;
-- Droit ouvert seulement ici, comme le ferait un futur écran de modération : le rôle est vérifié par la fonction.
grant execute on function public.wg_moderation_file(), public.wg_moderer(uuid, text, text) to authenticated;
select t.refuse('eve', 'select public.wg_moderation_file()', 'WG_INTROUVABLE'), t.refuse('ana', format('select public.wg_moderer(%L, ''retablir'')', id), 'WG_INTROUVABLE') from c;
insert into wg.moderateurs (compte) select id from t.comptes where nom = 'eve';
select t.vrai(jsonb_array_length(f) = 1 and jsonb_array_length(f -> 0 -> 'signalements') = 3 and not exists (select 1 from t.comptes x where f::text like '%' || x.id || '%'), 'file de modération sans identité') from (select t.par('eve', 'select public.wg_moderation_file()')::jsonb f) x;
select t.par('eve', format('select public.wg_moderer(%L, ''retablir'')', id)) from c;
select t.vrai(t.publique(null, id) is not null, 'rétablie par un modérateur') from c;
select t.par('eve', format('select public.wg_moderer(%L, ''retirer'', ''faux'')', id)) from c;
select t.vrai(t.publique(null, id) is null, 'retirée'), t.refuse('ana', format('select public.wg_modifier(%L, 1, 1, 8, false, ''2026-05-17'', ''sauvage'')', id), 'WG_INTROUVABLE') from c;

-- Blocage d'un auteur.
create temp table b as select t.ajout('ana', 'Moringa oleifera', 12.5, 22.5) as id;
select t.par('bob', format('select public.wg_bloquer(%L)', id)) from b;
select t.vrai(t.publique('bob', id) is null and t.publique('chloe', id) is not null and t.par('bob', 'select public.wg_bloques()') = '["Botaniste ana"]', 'auteur bloqué pour bob seulement') from b;
select t.par('bob', 'select public.wg_debloquer(''botaniste ANA'')');
select t.vrai(t.publique('bob', id) is not null, 'débloqué') from b;

-- Dépôt de photo : nom imposé, pseudonyme obligatoire, suppression par l'auteur seulement.
create function t.depot(p_nom text, p_fichier text) returns text language sql as $$ select format('insert into storage.objects (bucket_id, name, owner_id) values (''observations'', %L, %L)', p_fichier, (select id from t.comptes where nom = p_nom)) $$;
select t.par('bob', t.depot('bob', gen_random_uuid() || '.jpg') || ' returning 1') is not null;
select t.refuse('bob', t.depot('bob', 'chez-moi.jpg'), '%row-level security%'), t.refuse(null, t.depot('bob', gen_random_uuid() || '.jpg'), '%row-level security%'), t.refuse('sans_pseudo', t.depot('sans_pseudo', gen_random_uuid() || '.jpg'), '%row-level security%');
select t.vrai(t.par('bob', 'with d as (delete from storage.objects returning 1) select count(*) from d') = '1', 'photo effacée par son auteur');
select t.vrai(count(*) = 1, 'chacun ne supprime que ses photos') from storage.objects;

-- Limites par jour et plafond de résultats.
create function t.jusqua(p_nom text, p_sql text, p_max int) returns int language plpgsql as $$
declare n int := 0; begin loop begin perform t.par(p_nom, p_sql); exception when others then reset role; if sqlerrm <> 'WG_LIMITE' then raise; end if; exit; end; n := n + 1; exit when n > p_max; end loop; return n; end $$;
select t.vrai(t.jusqua('dan', t.essai('gen_random_uuid(), ''Moringa oleifera'', 30.5, 30.5, 8, false, ''2026-05-17'', ''sauvage'''), 30) = 30, '30 ajouts par jour, pas un de plus');
select t.par('dan', format('select public.wg_supprimer(%L)', o.id)) from wg.observations o join t.comptes c on c.id = o.auteur where c.nom = 'dan' limit 5;
select t.refuse('dan', t.essai('gen_random_uuid(), ''Moringa oleifera'', 30.5, 30.5, 8, false, ''2026-05-17'', ''sauvage'''), 'WG_LIMITE');
select t.vrai(jsonb_array_length(x -> 'observations') = 7 and (x ->> 'tronque')::boolean, 'plafond de résultats annoncé') from t.carte(null, ', null, 7') x;
insert into wg.observations (auteur, id_client, nom, famille, mois, genre, approximative) select id, gen_random_uuid(), 'Moringa oleifera', 'Moringaceae', '2026-05-01', 'sauvage', false from t.comptes, generate_series(1, 5000) where nom = 'dan';
insert into wg.positions_publiques select id, extensions.st_setsrid(extensions.st_makepoint(random() * 360 - 180, random() * 160 - 80), 4326), 8, 'exacte', 'LC' from wg.observations where not exists (select 1 from wg.positions_publiques where observation = id);
analyze wg.positions_publiques; analyze wg.observations;
select t.vrai(jsonb_array_length(t.carte(null, ', null, 100000') -> 'observations') = 500, 'jamais plus de 500 observations');
do $$ declare p text := ''; l text; begin
  for l in execute 'explain select 1 from wg.positions_publiques p where p.point operator(extensions.&&) extensions.st_makeenvelope(2, 48, 2.1, 48.1, 4326)' loop p := p || l; end loop;
  perform t.vrai(p like '%positions_publiques_point%', 'l''index spatial sert');
end $$;

-- Export et suppression du compte.
select t.vrai(e -> 'compte' ->> 'email' = 'ana@gmail.com' and jsonb_array_length(e -> 'observations') = 3 and e -> 'compte' -> 'recu_a_la_connexion' ->> 'email' = 'ana@gmail.com' and e::text not like '%Vrai Nom%', 'export complet de ses données') from (select t.par('ana', 'select public.wg_exporter()')::jsonb e) x;
select t.refuse('ana', 'select public.wg_supprimer_compte()', 'WG_PHOTOS_RESTANTES');
select t.vrai(t.par('ana', 'select public.wg_mes_photos()')::jsonb = '["11111111-1111-1111-1111-111111111111.jpg"]', 'photos à effacer listées');
select t.par('ana', 'with d as (delete from storage.objects returning 1) select count(*) from d');
select t.par('ana', 'select public.wg_supprimer_compte()');
select t.vrai(not exists (select 1 from auth.users where id = c.id) and not exists (select 1 from wg.profils where id = c.id) and not exists (select 1 from wg.observations where auteur = c.id)
  and not exists (select 1 from wg.actions where compte = c.id) and (select count(*) from wg.positions_privees p left join wg.observations o on o.id = p.observation where o.id is null) = 0, 'compte supprimé avec toutes ses données') from t.comptes c where nom = 'ana';

-- Catalogue : lot altéré refusé ; tant qu'il manque un lot, l'ajout est refusé sans perdre le brouillon.
do $$ declare m text; begin begin perform wg.charger_lot(1, 'Faux' || E'\t' || 'Fauxaceae' || E'\t' || 'plantus'); exception when others then m := sqlerrm; end; perform t.vrai(m like '%empreinte%', 'lot altéré refusé'); end $$;
update wg.lots_catalogue set charge_le = null where lot = 3;
select t.refuse('chloe', t.essai('gen_random_uuid(), ''Moringa oleifera'', 1, 2, 8, false, ''2026-05-17'', ''sauvage'''), 'WG_INDISPONIBLE');
update wg.lots_catalogue set requete = null; select wg.avancer_catalogue();
select t.vrai((select url like 'https://raw.githubusercontent.com/%/lot-03.txt' from net.demandes order by id desc limit 1), 'lot manquant demandé au dépôt');
insert into net._http_response (id, status_code, content) select requete, 200, 'altéré' from wg.lots_catalogue where lot = 3; select wg.avancer_catalogue();
select t.vrai(not wg.catalogue_pret(), 'réponse altérée ignorée, nouvelle demande');
select wg.tache_de_fond();
rollback;
