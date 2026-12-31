-- Signalements (plante interdite, espèce protégée) : jamais publics, chacun les siens, coordonnées à part et accès tracé.
begin;
-- JPEG minimal et variantes interdites, pour le contrôle fait par le serveur.
create function t.jpeg(p_segment bytea default '') returns text language sql as $$
  select translate(encode('\xffd8ffe000104a46494600010100000100010000'::bytea || p_segment || '\xffdb0043'::bytea || decode(repeat('01', 65), 'hex') || '\xffda0008010100003f00'::bytea || decode(repeat('55', 80), 'hex') || '\xffd9'::bytea, 'base64'), E'\n', '') $$;
create function t.env(p_reste text default '', p_id uuid default gen_random_uuid(), p_type text default 'espece_protegee', p_desc text default 'Trois grands arbres abattus près de la piste ' || translate(md5(random()::text), '0123456789', 'ghijklmnop')) returns text language sql volatile as $$
  select format('select public.wg_sig_envoyer(p_id_client => %L, p_type => %L, p_jour => ''2026-05-17'', p_description => %L, p_accord_version => 1%s)', p_id, p_type, p_desc, p_reste) $$;
create function t.envoi(p_nom text, p_reste text default '', p_id uuid default gen_random_uuid()) returns uuid language sql as $$ select (t.par(p_nom, t.env(p_reste, p_id))::jsonb ->> 'id')::uuid $$;

------------------------------------------------ ouverture
select t.vrai(not (t.par(null, 'select public.wg_sig_etat()')::jsonb ->> 'ouvert')::boolean, 'fermé tant qu''aucun administrateur n''existe');
select t.refuse('ana', t.env(', p_lieu => ''Forêt de Mbalmayo'''), 'WG_SIG_FERME');
insert into wg.sig_admins (compte) select id from t.comptes where nom = 'eve';
select t.vrai((t.par(null, 'select public.wg_sig_etat()')::jsonb ->> 'ouvert')::boolean, 'ouvert avec un administrateur');
update wg.sig_reglages set ouvert = false;
select t.refuse('ana', t.env(', p_lieu => ''Forêt de Mbalmayo'''), 'WG_SIG_FERME');
update wg.sig_reglages set ouvert = true;

------------------------------------------------ envoi (sans pseudonyme : un signalement n'est jamais public)
create temp table d as select t.envoi('ana', ', p_lat => 5.432178, p_lon => 10.123461, p_precision_m => 8, p_espece => ''Prunus africana'', p_photo => ''' || t.jpeg() || '''') as a,
  t.envoi('bob', ', p_lieu => ''Marché de Villebrune''') as b;
grant select on d to public;
select t.vrai((select lat = 5.43218 and lon = 10.12346 from wg.sig_dossiers where id = a), 'position enregistrée') from d;

------------------------------------------------ visiteur sans compte
select t.refuse(null, 'select public.' || f, 'permission denied%') from d, unnest(array['wg_sig_miens()', 'wg_sig_role()', 'wg_sig_admin_liste()', format('wg_sig_admin_detail(%L)', a), format('wg_sig_admin_photo(%L)', a),
  format('wg_sig_admin_contact(%L, ''abus_avere'', ''raison valable'')', a), format('wg_sig_supprimer(%L)', a), format('wg_sig_admin_decider(%L, ''verifier'')', a), format('wg_sig_admin_prolonger(%L, 9, ''abus_avere'', ''raison valable'')', a)]) f;
select t.refuse(null, t.env(', p_lieu => ''Forêt'''), 'permission denied%');
select t.refuse(q, format('select count(*) from wg.%I', tablename), 'permission denied%') from pg_tables, unnest(array[null, 'bob', 'eve']) q where schemaname = 'wg' and tablename like 'sig\_%';
select t.vrai(true, 'visiteur : aucune fonction ni table de signalement');

------------------------------------------------ A ne lit pas B
select t.vrai(jsonb_array_length(m) = 1 and m -> 0 ->> 'id' = a::text and m::text !~ 'Villebrune', 'ana ne voit que le sien') from d, lateral (select t.par('ana', 'select public.wg_sig_miens()')::jsonb m) x;
select t.vrai(m::text !~ '5\.432|10\.123|Prunus' and jsonb_array_length(m) = 1, 'bob ne voit pas celui d''ana') from (select t.par('bob', 'select public.wg_sig_miens()')::jsonb m) x;
select t.vrai(t.par('chloe', 'select public.wg_sig_miens()') = '[]', 'chloe ne voit rien');
select t.refuse('bob', format('select public.wg_sig_supprimer(%L)', i), 'WG_INTROUVABLE') from d, unnest(array[a, gen_random_uuid()]) i;
select t.vrai(suppression_demandee_le is null, 'bob ne peut pas supprimer celui d''ana') from wg.sig_dossiers, d where id = a;
select t.vrai(t.par('bob', 'select public.wg_exporter()') !~ '5\.432|ana@', 'l''export de bob ne contient rien d''ana');
select t.vrai(e -> 'signalements_proteges' -> 0 ->> 'email_conserve' = 'ana@gmail.com' and e -> 'signalements_proteges' -> 0 ->> 'photo_jpeg_base64' = t.jpeg(), 'l''export d''ana contient son signalement et sa photo') from (select t.par('ana', 'select public.wg_exporter()')::jsonb e) x;

------------------------------------------------ jamais public
select t.vrai(not exists (select 1 from unnest(array[null, 'bob']) q where t.carte(q)::text ~ '5\.43|Prunus|Villebrune'), 'rien sur la carte partagée');
select t.vrai(not exists (select 1 from storage.objects), 'aucun fichier dans Storage');

------------------------------------------------ un compte ordinaire n'atteint ni l'administration, ni les coordonnées
select t.refuse('bob', 'select public.' || f, 'WG_INTROUVABLE') from d, unnest(array['wg_sig_admin_liste()', format('wg_sig_admin_detail(%L)', a), format('wg_sig_admin_detail(%L)', b), format('wg_sig_admin_photo(%L)', a),
  format('wg_sig_admin_contact(%L, ''abus_avere'', ''raison valable'')', a), format('wg_sig_admin_contact(%L, ''abus_avere'', ''raison valable'')', b), format('wg_sig_admin_decider(%L, ''verifier'')', a),
  format('wg_sig_admin_prolonger(%L, 9, ''abus_avere'', ''raison valable'')', a)]) f;
select t.vrai(t.par('bob', 'select public.wg_sig_role()') = 'false' and t.par('eve', 'select public.wg_sig_role()') = 'true', 'rôle dit par le serveur');
select t.vrai(not exists (select 1 from wg.sig_journal), 'les tentatives refusées n''ont rien ouvert');
insert into wg.profils (id, pseudonyme, regles_version) select id, 'Moderateur bob', 1 from t.comptes where nom = 'bob';
insert into wg.moderateurs (compte) select id from t.comptes where nom = 'bob';
select t.refuse('bob', 'select public.wg_sig_admin_liste()', 'WG_INTROUVABLE');
select t.vrai(true, 'modérateur de la carte : pas administrateur des signalements');

------------------------------------------------ personne ne s'attribue le rôle
select t.refuse(q, s, 'permission denied%') from unnest(array['bob', 'ana', null]) q, unnest(array['insert into wg.sig_admins (compte) select auth.uid()', 'update wg.sig_admins set compte = auth.uid()',
  'delete from wg.sig_journal', 'update wg.sig_reglages set ouvert = false', 'select wg.sig_purger()', 'select wg.sig_exiger_admin()']) s;
select t.vrai(not exists (select 1 from pg_proc p join pg_namespace n on n.oid = p.pronamespace where n.nspname in ('public', 'wg') and p.prosrc ~* '(insert\s+into|update|delete\s+from|merge\s+into)\s+wg\.sig_admins'), 'aucune fonction n''écrit dans la liste des administrateurs');
-- Jeton dont les métadonnées prétendent au rôle : ignoré.
do $$ declare u uuid := (select id from t.comptes where nom = 'bob'); m text; begin
  perform set_config('request.jwt.claims', jsonb_build_object('sub', u, 'role', 'authenticated', 'user_metadata', '{"admin": true, "role": "admin"}'::jsonb, 'app_metadata', '{"role": "admin"}'::jsonb)::text, true);
  begin perform public.wg_sig_admin_liste(); exception when others then m := sqlerrm; end;
  perform t.vrai(m = 'WG_INTROUVABLE' and not public.wg_sig_role(), 'rôle inventé dans le jeton : sans effet');
  perform set_config('request.jwt.claims', jsonb_build_object('sub', (select id from t.comptes where nom = 'eve'), 'is_anonymous', true)::text, true); m := null;
  begin perform public.wg_sig_admin_liste(); exception when others then m := sqlerrm; end;
  perform t.vrai(m = 'WG_CONNEXION', 'jeton anonyme refusé');
  perform set_config('request.jwt.claims', '', true);
end $$;
-- Droits accordés par erreur sur les tables : la RLS ne rend rien et n'écrit rien, même pour l'administrateur.
savepoint erreur;
grant usage on schema wg to anon, authenticated; grant all on all tables in schema wg to anon, authenticated;
select t.vrai(bool_and(t.par(q, format('select count(*) from wg.%I', tablename)) = '0'), 'droits accordés par erreur : 0 ligne lue, administrateur compris') from pg_tables, unnest(array[null, 'bob', 'ana', 'eve']) q where schemaname = 'wg' and tablename like 'sig\_%';
select t.refuse('bob', 'insert into wg.sig_admins (compte) select auth.uid()', '%row-level security%');
rollback to erreur;

------------------------------------------------ administrateur : examen sans identité, coordonnées par action motivée et tracée
select t.vrai((l -> 'nombres' ->> 'recu')::int = 2 and l::text !~ '@' and not exists (select 1 from t.comptes c where l::text like '%' || c.id || '%'), 'file : aucune identité') from (select t.par('eve', 'select public.wg_sig_admin_liste()')::jsonb l) x;
select t.vrai(r ~ '5\.43218' and r !~ '@' and not exists (select 1 from t.comptes c where r like '%' || c.id || '%'), 'détail : le lieu, aucune identité') from d, lateral (select t.par('eve', format('select public.wg_sig_admin_detail(%L)', a)) r) x;
select t.vrai(t.par('eve', format('select public.wg_sig_admin_photo(%L)', a)) = t.jpeg() and t.par('eve', format('select public.wg_sig_admin_photo(%L)', b)) is null, 'photo lisible par l''administrateur') from d;
select t.vrai(not exists (select 1 from wg.sig_journal), 'aucun accès aux coordonnées jusqu''ici');
select t.refuse('eve', format('select public.wg_sig_admin_contact(%L, %s)', a, r), 'WG_RAISON') from d, unnest(array['null, ''raison valable''', '''curiosite'', ''raison valable''', '''abus_avere'', ''''', '''abus_avere'', ''  court  ''']) r;
select t.vrai(not exists (select 1 from wg.sig_journal), 'sans motif : refus, rien au journal');
select t.vrai(r ->> 'email' = 'ana@gmail.com', 'coordonnées rendues avec un motif') from d, lateral (select t.par('eve', format('select public.wg_sig_admin_contact(%L, ''demande_autorite'', ''Courrier n° 12 du parquet'')', a))::jsonb r) x;
select t.vrai(count(*) = 1 and bool_and(j.dossier = a and j.admin = c.id and j.action = 'coordonnees' and j.raison = 'demande_autorite'), 'accès inscrit au journal, avec l''administrateur et le motif') from wg.sig_journal j, d, t.comptes c where c.nom = 'eve';
select t.vrai(t.par('eve', format('select public.wg_sig_admin_detail(%L)', a))::jsonb -> 'journal' -> 0 ->> 'action' = 'coordonnees', 'accès visible sur le signalement') from d;
select t.vrai(not exists (select 1 from pg_proc p join pg_namespace n on n.oid = p.pronamespace where n.nspname in ('public', 'wg') and p.prosrc ~ 'sig_contacts' and p.proname not in ('wg_sig_envoyer', 'wg_sig_admin_contact', 'wg_exporter')), 'coordonnées : trois fonctions seulement y touchent');
-- Journal en panne : la trace ne peut pas s'écrire, donc rien ne sort.
do $$ declare m text; x text; begin
  begin
    alter table wg.sig_journal add constraint panne check (precision <> 'journal en panne') not valid;
    x := t.par('eve', format('select public.wg_sig_admin_contact(%L, ''abus_avere'', ''journal en panne'')', (select a from d)));
  exception when others then m := sqlerrm; end;
  reset role; perform set_config('request.jwt.claims', '', true);
  perform t.vrai(x is null and m like '%panne%', 'journal impossible à écrire : aucune coordonnée rendue');
end $$;
do $$ declare q text; m text; begin
  foreach q in array array['update wg.sig_journal set precision = ''effacé''', 'delete from wg.sig_journal', 'truncate wg.sig_journal'] loop
    m := null; begin execute q; exception when others then m := sqlerrm; end;
    perform t.vrai(m = 'WG_JOURNAL', 'journal infalsifiable : ' || split_part(q, ' ', 1));
  end loop;
end $$;

------------------------------------------------ décision, vue par l'auteur
select t.refuse('eve', format('select public.wg_sig_admin_decider(%L, %s)', a, r), m) from d, (values ('''rejeter''', 'WG_MOTIF'), ('''rejeter'', ''laid''', 'WG_MOTIF'), ('''rejeter'', ''autre''', 'WG_MOTIF'), ('''publier''', 'WG_DECISION'), ('''verifier'', null, ''écrire à x@y.fr''', 'WG_NOTE')) v(r, m);
select t.par('eve', format('select public.wg_sig_admin_decider(%L, ''verifier'')', a)), t.par('eve', format('select public.wg_sig_admin_decider(%L, ''rejeter'', ''insuffisant'', ''Précisez le lieu'')', b)) from d;
select t.vrai(m -> 0 ->> 'etat' = 'verifie', 'ana voit « vérifié »') from (select t.par('ana', 'select public.wg_sig_miens()')::jsonb m) x;
select t.vrai(m -> 0 ->> 'etat' = 'rejete' and m -> 0 ->> 'motif' = 'insuffisant' and m -> 0 ->> 'note' = 'Précisez le lieu', 'bob voit « rejeté » et le motif') from (select t.par('bob', 'select public.wg_sig_miens()')::jsonb m) x;
select t.vrai(m::text not like '%' || c.id || '%' and m::text !~ 'journal|coordonnees', 'l''auteur ne voit pas qui a décidé') from t.comptes c, lateral (select t.par('ana', 'select public.wg_sig_miens()')::jsonb m) x where c.nom = 'eve';
select t.vrai(count(*) = 2, 'décisions au journal') from wg.sig_journal where action in ('verifier', 'rejeter');

------------------------------------------------ contrôle du contenu
select t.refuse('chloe', t.env(r), m) from (values
  ('', 'WG_LIEU'), (', p_lieu => ''ab''', 'WG_LIEU'), (', p_lieu => ''voir www.exemple.fr''', 'WG_LIEU'), (', p_lat => 5.1', 'WG_POSITION'), (', p_lat => 0, p_lon => 0, p_precision_m => 5', 'WG_POSITION'), (', p_lat => 1, p_lon => 2, p_precision_m => 9999', 'WG_POSITION'), (', p_lieu => ''Forêt'', p_precision_m => 5', 'WG_POSITION'),
  (', p_lat => ''NaN'', p_lon => 2, p_precision_m => 5', 'WG_POSITION'), (', p_lieu => ''Forêt'', p_espece => repeat(''a'', 121)', 'WG_ESPECE'),
  (', p_lieu => ''Forêt'', p_photo => ''pas du base64 !''', 'WG_PHOTO'), (', p_lieu => ''Forêt'', p_photo => encode(''GIF89a''::bytea, ''base64'')', 'WG_PHOTO'),
  (', p_lieu => ''Forêt'', p_photo => ''' || t.jpeg('\xffe1000a457869660000abcd') || '''', 'WG_PHOTO'), (', p_lieu => ''Forêt'', p_photo => ''' || t.jpeg('\xffed0006abcdabcd') || '''', 'WG_PHOTO'),
  (', p_lieu => ''Forêt'', p_photo => ''' || t.jpeg('\xfffe0006abcdabcd') || '''', 'WG_PHOTO'), (', p_lieu => ''Forêt'', p_photo => ''' || t.jpeg('\xffe2000c457869660000abcdabcd') || '''', 'WG_PHOTO'),
  (', p_lieu => ''Forêt'', p_photo => repeat(''A'', 600000)', 'WG_PHOTO')) v(r, m);
select t.refuse('chloe', t.env(', p_lieu => ''Forêt''', gen_random_uuid(), 'espece_protegee', x), 'WG_DESCRIPTION') from unnest(array['', 'trop court', repeat('a', 1001), 'Appelez le 06 12 34 56 78 pour en savoir plus', 'Écrire à quelqu''un@exemple.fr pour la suite']) x;
select t.refuse('chloe', t.env(', p_lieu => ''Forêt''', gen_random_uuid(), 'vol'), 'WG_TYPE');
select t.refuse('chloe', 'select public.wg_sig_envoyer(gen_random_uuid(), ''espece_protegee'', ''2126-01-01'', ''Une description assez longue'', 1, p_lieu => ''Forêt'')', 'WG_DATE');
select t.refuse('chloe', 'select public.wg_sig_envoyer(gen_random_uuid(), ''espece_protegee'', ''2026-01-01'', ''Une description assez longue'', 0, p_lieu => ''Forêt'')', 'WG_ACCORD');
select t.vrai(not exists (select 1 from wg.sig_dossiers x join t.comptes c on c.id = x.compte where c.nom = 'chloe'), 'contenu refusé : rien n''est enregistré');
update auth.users set raw_app_meta_data = '{"provider": "email", "providers": ["email"]}' where email = 'chloe@gmail.com';
select t.refuse('chloe', t.env(', p_lieu => ''Forêt'''), 'WG_GOOGLE');
update auth.users set raw_app_meta_data = '{"provider": "email", "providers": ["email", "google"]}' where email = 'chloe@gmail.com';
select t.vrai(true, 'compte sans Google refusé');

------------------------------------------------ doublons et limites
create temp table k as select gen_random_uuid() as c; grant select on k to public;
select t.vrai(t.envoi('chloe', ', p_lat => 1.23456, p_lon => 2.34567, p_precision_m => 9', c) = t.envoi('chloe', ', p_lat => 1.23456, p_lon => 2.34567, p_precision_m => 9', c), 'envoi répété : même signalement') from k;
select t.refuse('chloe', t.env(', p_lat => 1.23461, p_lon => 2.34571, p_precision_m => 30'), 'WG_SIG_DOUBLON');
select t.vrai(t.envoi('dan', ', p_lat => 1.23456, p_lon => 2.34567', c) is not null, 'même lieu signalé par une autre personne : accepté') from k;
select t.vrai(count(*) = 1, 'aucun doublon') from wg.sig_dossiers x join t.comptes c on c.id = x.compte where c.nom = 'chloe';
create function t.combien(p_nom text) returns int language plpgsql as $$
declare n int := 0; begin loop begin perform t.envoi(p_nom, format(', p_lieu => ''Lieu %s''', chr(65 + n) || 'bis')); exception when others then reset role; if sqlerrm <> 'WG_LIMITE' then raise; end if; exit; end; n := n + 1; exit when n > 20; end loop; return n; end $$;
select t.vrai(t.combien('chloe') = 4, '5 signalements par jour et par compte, pas un de plus');
select t.par('chloe', format('select public.wg_sig_supprimer(%L)', x.id)) from wg.sig_dossiers x join t.comptes c on c.id = x.compte where c.nom = 'chloe';
select t.refuse('chloe', t.env(', p_lieu => ''Encore un'''), 'WG_LIMITE');
select t.refuse('chloe', t.env(', p_lat => 1.23456, p_lon => 2.34567, p_precision_m => 9', c), 'WG_SUPPRIMEE') from k;
update wg.sig_reglages set max_jour_total = 3;
select t.refuse('dan', t.env(', p_lieu => ''Saturation'''), 'WG_SIG_SATURE');
update wg.sig_reglages set max_jour_total = 300;

------------------------------------------------ suppression, compte supprimé, purge
select t.vrai(bool_and(m ->> 'suppression_demandee_le' is not null and (m ->> 'effacement_le')::timestamptz = (m ->> 'suppression_demandee_le')::timestamptz + interval '30 days'), 'date d''effacement annoncée : 30 jours') from (select jsonb_array_elements(t.par('chloe', 'select public.wg_sig_miens()')::jsonb) m) x;
select t.vrai((t.par('eve', 'select public.wg_sig_admin_liste()')::jsonb -> 'nombres' ->> 'retire')::int = 5, 'retirés de la file d''examen');
select t.refuse('eve', format('select public.wg_sig_admin_decider(%L, ''verifier'')', x.id), 'WG_INTROUVABLE') from wg.sig_dossiers x where suppression_demandee_le is not null limit 1;
select t.par('chloe', 'select public.wg_supprimer_compte()');
select t.vrai(count(*) = 5 and bool_and(x.compte is null), 'compte supprimé : lien coupé, coordonnées gardées pour le délai annoncé') from wg.sig_dossiers x join wg.sig_contacts c on c.dossier = x.id where c.email = 'chloe@gmail.com';
insert into auth.users (id, email) select gen_random_uuid(), 'Chloe@gmail.com'; update t.comptes set id = (select id from auth.users where email = 'Chloe@gmail.com') where nom = 'chloe';
select t.refuse('chloe', t.env(', p_lieu => ''Compte recréé'''), 'WG_LIMITE');
select t.par('ana', 'select public.wg_supprimer_compte()');
select t.vrai(suppression_demandee_le is not null and compte is null, 'compte supprimé : vaut demande de suppression') from wg.sig_dossiers, d where id = a;

select t.vrai(wg.sig_purger() = 0, 'rien n''est purgé avant l''échéance');
update wg.sig_dossiers set suppression_demandee_le = now() - interval '31 days' where suppression_demandee_le is not null;
select t.refuse('eve', format('select public.wg_sig_admin_prolonger(%L, %s)', a, r), 'WG_RAISON') from d, unnest(array['400, ''abus_avere'', ''raison valable''', '30, ''abus_avere'', ''''', '30, ''autre'', ''raison valable''']) r;
select t.par('eve', format('select public.wg_sig_admin_prolonger(%L, 60, ''demande_autorite'', ''Réquisition en cours'')', a)) from d;
select t.vrai(wg.sig_purger() = 5, 'suppression demandée : effacée après 30 jours');
select t.vrai(not exists (select 1 from wg.sig_contacts where lower(email) = 'chloe@gmail.com') and exists (select 1 from wg.sig_dossiers, d where id = a), 'coordonnées effacées avec le signalement ; conservation prolongée respectée');
update wg.sig_dossiers set conserve_jusquau = now() - interval '1 minute' from d where id = a;
update wg.sig_dossiers set decide_le = now() - interval '91 days' from d where id = b;
select t.vrai(wg.sig_purger() = 2, 'rejeté après 90 jours, prolongation échue : effacés');
select t.vrai(not exists (select 1 from wg.sig_photos) and exists (select 1 from wg.sig_journal, d where dossier = a), 'photo effacée aussi ; le journal reste');
create temp table v as select t.envoi('bob', ', p_lieu => ''Vieux un''') as x, t.envoi('bob', ', p_lieu => ''Vieux deux''') as y, t.envoi('bob', ', p_lieu => ''Récent''') as z;
update wg.sig_dossiers set cree_le = now() - interval '366 days' from v where id = x;
update wg.sig_dossiers set etat = 'verifie', cree_le = now() - interval '700 days', decide_le = now() - interval '364 days' from v where id = y;
select t.vrai(wg.sig_purger() = 1, 'une seule échéance atteinte');
select t.vrai(not exists (select 1 from wg.sig_dossiers where id = x) and exists (select 1 from wg.sig_dossiers where id = y), 'jamais examiné : 365 jours ; vérifié : 365 jours après la décision') from v;
insert into wg.sig_journal (dossier, admin, action, le) values (gen_random_uuid(), gen_random_uuid(), 'verifier', now() - interval '731 days');
select wg.sig_purger();
select t.vrai(not exists (select 1 from wg.sig_journal where le < now() - interval '730 days') and exists (select 1 from wg.sig_journal), 'journal : effacé après 730 jours seulement');
rollback;
