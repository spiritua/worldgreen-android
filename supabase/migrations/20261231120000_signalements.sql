-- WorldGreen : signalements d'une plante interdite ou de la destruction d'une espèce protégée.
--
-- À ne pas confondre avec wg.signalements (erreurs sur la carte partagée). Rien ici n'est public : ni le signalement, ni son
-- lieu, ni son auteur, et aucune fonction de la carte ne lit ces tables. Aucune autorité n'est prévenue par ce serveur.
--
-- Même principe que la migration « communaute » : schéma « wg » jamais exposé, RLS activée SANS AUCUNE règle, accès par les
-- seules fonctions public.wg_sig_*. Les coordonnées ne sortent que par wg_sig_admin_contact, qui écrit d'abord au journal.
-- Même un administrateur n'a pas de lecture directe de la table : elle échapperait au journal.

------------------------------------------------------------------------------------------------ tables

-- Une seule ligne, modifiable en SQL (voir README). Les durées affichées par l'appli viennent d'ici.
create table wg.sig_reglages (
  unique_ligne boolean primary key default true check (unique_ligne),
  ouvert boolean not null default true,
  max_jour int not null default 5 check (max_jour between 1 and 50),                          -- par compte et par 24 h
  max_jour_total int not null default 300 check (max_jour_total between 1 and 10000),         -- tous comptes confondus
  jours_non_examine int not null default 365 check (jours_non_examine between 30 and 1095),
  jours_verifie int not null default 365 check (jours_verifie between 30 and 1095),
  jours_rejete int not null default 90 check (jours_rejete between 30 and 1095),
  jours_supprime int not null default 30 check (jours_supprime between 0 and 30),             -- après une demande de suppression
  jours_journal int not null default 730 check (jours_journal between 365 and 1825)
);
insert into wg.sig_reglages default values;

-- Rempli uniquement en SQL par le responsable du projet : aucune fonction n'y écrit.
create table wg.sig_admins (compte uuid primary key references auth.users on delete cascade, nomme_le timestamptz not null default now());

create table wg.sig_dossiers (
  id uuid primary key default gen_random_uuid(),
  compte uuid references auth.users on delete set null,
  id_client uuid not null,
  type text not null check (type in ('plante_interdite', 'espece_protegee')),
  espece text check (length(espece) between 2 and 120),
  lat float8, lon float8, precision_m int check (precision_m between 1 and 5000),
  lieu text check (length(lieu) between 3 and 200),
  jour date not null,
  description text not null check (length(description) between 20 and 1000),
  empreinte text not null,
  etat text not null default 'recu' check (etat in ('recu', 'verifie', 'rejete')),
  motif text check (motif in ('insuffisant', 'hors_sujet', 'doublon', 'errone', 'autre')),
  note text not null default '' check (length(note) <= 280),
  cree_le timestamptz not null default now(),
  decide_le timestamptz,
  decide_par uuid references auth.users on delete set null,
  suppression_demandee_le timestamptz,
  conserve_jusquau timestamptz,
  unique (compte, id_client),
  check ((lat is null) = (lon is null) and (precision_m is null or lat is not null)), -- précision vide : repère posé à la main
  check (lat is not null or lieu is not null),
  check ((etat = 'recu') = (decide_le is null)),
  check ((etat = 'rejete') = (motif is not null))
);
create index sig_dossiers_file on wg.sig_dossiers (etat, cree_le);
create index sig_dossiers_decide_par on wg.sig_dossiers (decide_par);

-- Coordonnées de l'auteur, à part. Seulement l'e-mail du compte : ni nom, ni photo Google.
create table wg.sig_contacts (
  dossier uuid primary key references wg.sig_dossiers on delete cascade,
  email text not null,
  accord_version int not null check (accord_version >= 1),
  accord_le timestamptz not null default now()
);
create index sig_contacts_email on wg.sig_contacts (lower(email));

-- Photo dans la base et non dans Storage : le serveur contrôle les métadonnées, et la purge efface vraiment le fichier
-- (le SQL ne peut pas supprimer un fichier de Storage sans clé secrète).
create table wg.sig_photos (
  dossier uuid primary key references wg.sig_dossiers on delete cascade,
  jpeg bytea not null check (octet_length(jpeg) between 100 and 400000)
);

-- Sans lien vers le dossier : la trace d'un accès survit à l'effacement du signalement. Jamais d'e-mail ici.
create table wg.sig_journal (
  id bigint generated always as identity primary key,
  dossier uuid not null, admin uuid not null,
  action text not null check (action in ('coordonnees', 'verifier', 'rejeter', 'prolonger')),
  raison text not null default '', precision text not null default '' check (length(precision) <= 280),
  le timestamptz not null default now()
);
create index sig_journal_dossier on wg.sig_journal (dossier, le);

do $$ declare t record; begin
  for t in select tablename from pg_tables where schemaname = 'wg' and tablename like 'sig\_%' loop
    execute format('alter table wg.%I enable row level security', t.tablename);
  end loop;
end $$;

------------------------------------------------------------------------------------------------ garde-fous

-- Journal : on ajoute, on ne modifie pas, et on n'efface qu'une ligne arrivée au bout de sa durée.
create function wg.sig_journal_fige() returns trigger language plpgsql set search_path = '' as $$
begin
  if tg_op = 'DELETE' and old.le < now() - make_interval(days => (select jours_journal from wg.sig_reglages)) then return old; end if;
  perform wg.refus('WG_JOURNAL');
  return null;
end $$;
create trigger sig_journal_fige before update or delete on wg.sig_journal for each row execute function wg.sig_journal_fige();
create trigger sig_journal_vidage before truncate on wg.sig_journal for each statement execute function wg.sig_journal_fige();

-- Compte supprimé (par l'appli ou par le tableau de bord) : vaut demande de suppression de ses signalements.
create function wg.sig_compte_supprime() returns trigger language plpgsql set search_path = '' as $$
begin
  if old.compte is not null and new.compte is null then new.suppression_demandee_le := coalesce(new.suppression_demandee_le, now()); end if;
  return new;
end $$;
create trigger sig_compte_supprime before update on wg.sig_dossiers for each row execute function wg.sig_compte_supprime();

-- Compte connecté avec Google. Pas de pseudonyme demandé : un signalement n'est jamais public.
create function wg.sig_compte() returns uuid language plpgsql stable set search_path = '' as $$
declare u uuid := wg.connecte();
begin
  if not exists (select 1 from auth.users where id = u and email is not null and coalesce(raw_app_meta_data -> 'providers', '[]') ? 'google') then
    perform wg.refus('WG_GOOGLE');
  end if;
  return u;
end $$;

-- Même refus que pour un signalement inconnu : ne dit pas qu'un espace d'administration existe.
create function wg.sig_exiger_admin() returns uuid language plpgsql stable set search_path = '' as $$
declare u uuid := wg.connecte();
begin
  if not exists (select 1 from wg.sig_admins where compte = u) then perform wg.refus('WG_INTROUVABLE'); end if;
  return u;
end $$;

-- Ouvert seulement si quelqu'un peut vérifier.
create function wg.sig_ouvert() returns boolean language sql stable set search_path = '' as $$
  select r.ouvert and exists (select 1 from wg.sig_admins) from wg.sig_reglages r
$$;

create function wg.sig_effacement(d wg.sig_dossiers) returns timestamptz language sql stable set search_path = '' as $$
  select greatest(d.conserve_jusquau, case
    when d.suppression_demandee_le is not null then d.suppression_demandee_le + make_interval(days => r.jours_supprime)
    when d.etat = 'recu' then d.cree_le + make_interval(days => r.jours_non_examine)
    when d.etat = 'verifie' then d.decide_le + make_interval(days => r.jours_verifie)
    else d.decide_le + make_interval(days => r.jours_rejete) end)
  from wg.sig_reglages r
$$;

-- Efface signalement, photo et coordonnées arrivés au bout de leur durée, puis les vieilles lignes du journal.
create function wg.sig_purger() returns int language plpgsql set search_path = '' as $$
declare n int;
begin
  delete from wg.sig_dossiers d where wg.sig_effacement(d) <= now();
  get diagnostics n = row_count;
  delete from wg.sig_journal where le < now() - make_interval(days => (select jours_journal from wg.sig_reglages));
  return n;
end $$;

-- Ni e-mail, ni lien, ni numéro de téléphone : ils désigneraient une personne. Dates et nombres courants acceptés.
create function wg.sig_texte_sur(p text) returns boolean language sql immutable set search_path = '' as $$
  select p !~* '(@|https?:|www\.)' and p !~ '\d([ .-]?\d){8,}' and p !~ '[\x01-\x09\x0b-\x1f\x7f]'
$$;

create function wg.sig_texte(p text, p_min int, p_max int, p_code text) returns text language plpgsql set search_path = '' as $$
declare s text := nullif(trim(coalesce(p, '')), '');
begin
  if s is null then return null; end if;
  if length(s) not between p_min and p_max or not wg.sig_texte_sur(s) then perform wg.refus(p_code); end if;
  return s;
end $$;

-- JPEG entier, sans EXIF, XMP, IPTC, commentaire ni donnée après l'image. Seuls JFIF (E0) et le profil de couleur (E2) passent.
create function wg.sig_photo_sure(b bytea) returns boolean language plpgsql immutable set search_path = '' as $$
declare i int := 2; m int; n int := octet_length(b);
begin
  if n not between 100 and 400000 or substring(b from 1 for 2) <> '\xffd8' or substring(b from n - 1 for 2) <> '\xffd9' then return false; end if;
  if position('\x457869660000'::bytea in b) > 0 or position(convert_to('http://ns.adobe.com/x', 'UTF8') in b) > 0 then return false; end if;
  while i + 3 < n loop
    if get_byte(b, i) <> 255 then return false; end if;
    m := get_byte(b, i + 1);
    if m = 255 then i := i + 1; continue; end if;
    if m = 218 then return true; end if;                                                      -- début de l'image
    if m = 254 or (m between 224 and 239 and m not in (224, 226)) or m < 192 then return false; end if;
    i := i + 2 + get_byte(b, i + 2) * 256 + get_byte(b, i + 3);
  end loop;
  return false;
end $$;

create function wg.sig_photo(p text) returns bytea language plpgsql set search_path = '' as $$
declare b bytea;
begin
  if p is null then return null; end if;
  if length(p) > 560000 then perform wg.refus('WG_PHOTO'); end if;
  begin b := decode(p, 'base64'); exception when others then b := null; end;
  if b is null or not wg.sig_photo_sure(b) then perform wg.refus('WG_PHOTO'); end if;
  return b;
end $$;

-- Ce que l'auteur voit de son signalement. Ni l'administrateur, ni un éventuel accès aux coordonnées.
create function wg.sig_json(d wg.sig_dossiers) returns jsonb language sql stable set search_path = '' as $$
  select jsonb_build_object('id', d.id, 'type', d.type, 'espece', d.espece, 'lat', d.lat, 'lon', d.lon, 'precision_m', d.precision_m,
    'lieu', d.lieu, 'jour', d.jour, 'description', d.description, 'photo', exists (select 1 from wg.sig_photos p where p.dossier = d.id),
    'etat', d.etat, 'motif', d.motif, 'note', d.note, 'cree_le', d.cree_le, 'decide_le', d.decide_le,
    'suppression_demandee_le', d.suppression_demandee_le, 'effacement_le', wg.sig_effacement(d))
$$;

------------------------------------------------------------------------------------------------ API : tous

-- Service ouvert ou non, limites et durées. Aucune donnée personnelle : lisible sans compte, avant de remplir le formulaire.
create function public.wg_sig_etat() returns jsonb language sql stable security definer set search_path = '' as $$
  select jsonb_build_object('ouvert', wg.sig_ouvert(), 'max_jour', max_jour, 'jours_non_examine', jours_non_examine, 'jours_verifie', jours_verifie,
    'jours_rejete', jours_rejete, 'jours_supprime', jours_supprime, 'jours_journal', jours_journal) from wg.sig_reglages
$$;

------------------------------------------------------------------------------------------------ API : auteur

-- Envoi. Le même p_id_client renvoyé après une coupure rend le signalement déjà créé, sans doublon.
create function public.wg_sig_envoyer(p_id_client uuid, p_type text, p_jour date, p_description text, p_accord_version int, p_espece text default null,
  p_lat float8 default null, p_lon float8 default null, p_precision_m int default null, p_lieu text default null, p_photo text default null)
returns jsonb language plpgsql security definer set search_path = '' as $$
declare u uuid := wg.sig_compte(); mail text; r wg.sig_reglages; d wg.sig_dossiers; e text; l text; t text; ph bytea; em text;
begin
  -- Un seul envoi à la fois : les limites restent exactes même avec des appels simultanés.
  perform pg_advisory_xact_lock(hashtextextended('wg_sig_envoyer', 42));
  perform wg.sig_purger();
  if p_id_client is null then perform wg.refus('WG_ID'); end if;
  select * into d from wg.sig_dossiers where compte = u and id_client = p_id_client;
  if d.id is not null then
    if d.suppression_demandee_le is not null then perform wg.refus('WG_SUPPRIMEE'); end if;
    return wg.sig_json(d);
  end if;
  if not wg.sig_ouvert() then perform wg.refus('WG_SIG_FERME'); end if;
  if coalesce(p_accord_version, 0) < 1 then perform wg.refus('WG_ACCORD'); end if;
  if p_type is null or p_type not in ('plante_interdite', 'espece_protegee') then perform wg.refus('WG_TYPE'); end if;
  perform wg.verifier_jour(p_jour);
  e := wg.sig_texte(p_espece, 2, 120, 'WG_ESPECE');
  l := wg.sig_texte(p_lieu, 3, 200, 'WG_LIEU');
  t := wg.sig_texte(p_description, 20, 1000, 'WG_DESCRIPTION');
  if t is null then perform wg.refus('WG_DESCRIPTION'); end if;
  if p_lat is not null or p_lon is not null or p_precision_m is not null then perform wg.verifier_position(p_lat, p_lon, coalesce(p_precision_m, 50));
  elsif l is null then perform wg.refus('WG_LIEU'); end if;
  ph := wg.sig_photo(p_photo);

  select * into r from wg.sig_reglages;
  select lower(email) into mail from auth.users where id = u;
  -- Compté par compte ET par e-mail : supprimer son compte puis le recréer ne remet pas la limite à zéro.
  if (select count(*) from wg.sig_dossiers x join wg.sig_contacts c on c.dossier = x.id
      where (x.compte = u or lower(c.email) = mail) and x.cree_le > now() - interval '24 hours') >= r.max_jour then perform wg.refus('WG_LIMITE'); end if;
  if (select count(*) from wg.sig_dossiers where cree_le > now() - interval '24 hours') >= r.max_jour_total then perform wg.refus('WG_SIG_SATURE'); end if;
  -- Mêmes faits déjà signalés par la même personne : type, plante, jour et lieu (à environ 100 m près).
  em := md5(jsonb_build_array(p_type, lower(coalesce(e, '')), p_jour, round(p_lat::numeric, 3), round(p_lon::numeric, 3),
    case when p_lat is null then lower(regexp_replace(l, '\s+', ' ', 'g')) end)::text);
  if exists (select 1 from wg.sig_dossiers where compte = u and empreinte = em and suppression_demandee_le is null) then perform wg.refus('WG_SIG_DOUBLON'); end if;

  insert into wg.sig_dossiers (compte, id_client, type, espece, lat, lon, precision_m, lieu, jour, description, empreinte)
    values (u, p_id_client, p_type, e, round(p_lat::numeric, 5), round(p_lon::numeric, 5), p_precision_m, l, p_jour, t, em) returning * into d;
  insert into wg.sig_contacts (dossier, email, accord_version) values (d.id, mail, p_accord_version);
  if ph is not null then insert into wg.sig_photos values (d.id, ph); end if;
  return wg.sig_json(d);
end $$;

create function public.wg_sig_miens() returns jsonb language plpgsql stable security definer set search_path = '' as $$
declare u uuid := wg.connecte();
begin
  return (select coalesce(jsonb_agg(wg.sig_json(d) order by d.cree_le desc), '[]') from wg.sig_dossiers d where d.compte = u);
end $$;

-- Demande de suppression : le signalement quitte la file de vérification et s'efface au bout du délai affiché.
create function public.wg_sig_supprimer(p_id uuid) returns jsonb language plpgsql security definer set search_path = '' as $$
declare u uuid := wg.connecte(); d wg.sig_dossiers;
begin
  update wg.sig_dossiers set suppression_demandee_le = coalesce(suppression_demandee_le, now()) where id = p_id and compte = u returning * into d;
  if d.id is null then perform wg.refus('WG_INTROUVABLE'); end if;
  return wg.sig_json(d);
end $$;

------------------------------------------------------------------------------------------------ API : administrateur

-- Seule source du rôle pour l'appli.
create function public.wg_sig_role() returns boolean language plpgsql stable security definer set search_path = '' as $$
declare u uuid := wg.connecte();
begin return exists (select 1 from wg.sig_admins where compte = u); end $$;

-- p_filtre : recu, verifie, rejete ou retire (suppression demandée). 50 par page ; p_apres = « cree_le » du dernier reçu.
create function public.wg_sig_admin_liste(p_filtre text default 'recu', p_apres timestamptz default null) returns jsonb
language plpgsql stable security definer set search_path = '' as $$
begin
  perform wg.sig_exiger_admin();
  return jsonb_build_object(
    'nombres', (select jsonb_build_object('recu', count(*) filter (where f = 'recu'), 'verifie', count(*) filter (where f = 'verifie'),
        'rejete', count(*) filter (where f = 'rejete'), 'retire', count(*) filter (where f = 'retire'))
      from (select case when suppression_demandee_le is null then etat else 'retire' end f from wg.sig_dossiers) x),
    'signalements', (select coalesce(jsonb_agg(jsonb_build_object('id', id, 'type', type, 'espece', espece, 'lieu', lieu, 'position', lat is not null,
        'jour', jour, 'cree_le', cree_le, 'etat', etat, 'photo', ph) order by cree_le desc), '[]')
      from (select d.*, exists (select 1 from wg.sig_photos p where p.dossier = d.id) ph from wg.sig_dossiers d
        where case when d.suppression_demandee_le is null then d.etat else 'retire' end = p_filtre and (p_apres is null or d.cree_le < p_apres)
        order by d.cree_le desc limit 50) y));
end $$;

-- Tout le signalement, sauf l'identité de son auteur. « meme_auteur » aide à repérer un abus sans rien révéler.
create function public.wg_sig_admin_detail(p_id uuid) returns jsonb language plpgsql stable security definer set search_path = '' as $$
declare d wg.sig_dossiers;
begin
  perform wg.sig_exiger_admin();
  select * into d from wg.sig_dossiers where id = p_id;
  if d.id is null then perform wg.refus('WG_INTROUVABLE'); end if;
  return wg.sig_json(d) || jsonb_build_object('conserve_jusquau', d.conserve_jusquau,
    'meme_auteur', (select jsonb_build_object('total', count(*), 'rejetes', count(*) filter (where x.etat = 'rejete')) from wg.sig_dossiers x where x.compte = d.compte and x.id <> d.id),
    'journal', (select coalesce(jsonb_agg(jsonb_build_object('action', j.action, 'raison', j.raison, 'precision', j.precision, 'le', j.le) order by j.le desc), '[]')
      from wg.sig_journal j where j.dossier = d.id));
end $$;

create function public.wg_sig_admin_photo(p_id uuid) returns text language plpgsql stable security definer set search_path = '' as $$
begin
  perform wg.sig_exiger_admin();
  return (select translate(encode(jpeg, 'base64'), E'\n', '') from wg.sig_photos where dossier = p_id);
end $$;

create function public.wg_sig_admin_decider(p_id uuid, p_decision text, p_motif text default null, p_note text default '') returns jsonb
language plpgsql security definer set search_path = '' as $$
declare u uuid := wg.sig_exiger_admin(); d wg.sig_dossiers; n text;
begin
  if p_decision is null or p_decision not in ('verifier', 'rejeter') then perform wg.refus('WG_DECISION'); end if;
  if p_decision = 'rejeter' and (p_motif is null or p_motif not in ('insuffisant', 'hors_sujet', 'doublon', 'errone', 'autre')) then perform wg.refus('WG_MOTIF'); end if;
  n := coalesce(wg.sig_texte(p_note, 1, 280, 'WG_NOTE'), '');
  if p_decision = 'rejeter' and p_motif = 'autre' and n = '' then perform wg.refus('WG_MOTIF'); end if;
  update wg.sig_dossiers set etat = case p_decision when 'verifier' then 'verifie' else 'rejete' end, motif = case when p_decision = 'rejeter' then p_motif end,
    note = n, decide_le = now(), decide_par = u where id = p_id and suppression_demandee_le is null returning * into d;
  if d.id is null then perform wg.refus('WG_INTROUVABLE'); end if;
  insert into wg.sig_journal (dossier, admin, action, raison, precision) values (p_id, u, p_decision, coalesce(d.motif, ''), n);
  return public.wg_sig_admin_detail(p_id);
end $$;

-- SEUL chemin vers les coordonnées. La ligne du journal est écrite dans la même transaction, avant la lecture : sans trace, pas de réponse.
create function public.wg_sig_admin_contact(p_id uuid, p_raison text, p_precision text) returns jsonb language plpgsql volatile security definer set search_path = '' as $$
declare u uuid := wg.sig_exiger_admin(); p text := trim(coalesce(p_precision, ''));
begin
  if p_raison is null or p_raison not in ('demande_autorite', 'abus_avere') or length(p) not between 10 and 280 then perform wg.refus('WG_RAISON'); end if;
  if not exists (select 1 from wg.sig_contacts where dossier = p_id) then perform wg.refus('WG_INTROUVABLE'); end if;
  insert into wg.sig_journal (dossier, admin, action, raison, precision) values (p_id, u, 'coordonnees', p_raison, p);
  return (select jsonb_build_object('email', email, 'accord_version', accord_version, 'accord_le', accord_le) from wg.sig_contacts where dossier = p_id);
end $$;

-- Garder plus longtemps un signalement demandé par une autorité ou preuve d'un abus. Toujours limité dans le temps.
create function public.wg_sig_admin_prolonger(p_id uuid, p_jours int, p_raison text, p_precision text) returns jsonb language plpgsql security definer set search_path = '' as $$
declare u uuid := wg.sig_exiger_admin(); p text := trim(coalesce(p_precision, ''));
begin
  if p_raison is null or p_raison not in ('demande_autorite', 'abus_avere') or length(p) not between 10 and 280 or p_jours is null or p_jours not between 0 and 365 then perform wg.refus('WG_RAISON'); end if;
  update wg.sig_dossiers set conserve_jusquau = now() + make_interval(days => p_jours) where id = p_id;
  if not found then perform wg.refus('WG_INTROUVABLE'); end if;
  insert into wg.sig_journal (dossier, admin, action, raison, precision) values (p_id, u, 'prolonger', p_raison, left(p_jours || ' j · ' || p, 280));
  return public.wg_sig_admin_detail(p_id);
end $$;

------------------------------------------------------------------------------------------------ droit d'accès

-- Export du compte : identique à la version précédente, plus les signalements avec photo et e-mail conservé.
create or replace function public.wg_exporter() returns jsonb language plpgsql stable security definer set search_path = '' as $$
declare u uuid := wg.connecte();
begin
  return jsonb_build_object(
    'compte', (select jsonb_build_object('email', a.email, 'cree_le', a.created_at, 'recu_a_la_connexion', a.raw_user_meta_data) from auth.users a where a.id = u),
    'profil', (select jsonb_build_object('pseudonyme', pseudonyme, 'regles_version', regles_version, 'cree_le', cree_le) from wg.profils where id = u),
    'observations', case when exists (select 1 from wg.profils where id = u) then public.wg_mes_observations() else '[]' end,
    'confirmations', (select coalesce(jsonb_agg(jsonb_build_object('observation', observation, 'le', le)), '[]') from wg.confirmations where compte = u),
    'signalements', (select coalesce(jsonb_agg(jsonb_build_object('observation', observation, 'motif', motif, 'detail', detail, 'le', le)), '[]') from wg.signalements where compte = u),
    'auteurs_bloques', (select coalesce(jsonb_agg(p.pseudonyme), '[]') from wg.blocages b join wg.profils p on p.id = b.bloque where b.compte = u),
    'signalements_proteges', (select coalesce(jsonb_agg(wg.sig_json(d) || jsonb_build_object('email_conserve', c.email, 'accord_version', c.accord_version, 'accord_le', c.accord_le,
        'photo_jpeg_base64', (select translate(encode(p.jpeg, 'base64'), E'\n', '') from wg.sig_photos p where p.dossier = d.id)) order by d.cree_le), '[]')
      from wg.sig_dossiers d join wg.sig_contacts c on c.dossier = d.id where d.compte = u));
end $$;

------------------------------------------------------------------------------------------------ droits et purge

revoke all on all functions in schema wg from public;
revoke all on all tables in schema wg from public, anon, authenticated;
do $$ declare f record; begin
  for f in select p.oid::regprocedure as sig, p.proname from pg_proc p join pg_namespace n on n.oid = p.pronamespace where n.nspname = 'public' and p.proname like 'wg\_sig\_%' loop
    execute format('revoke all on function %s from public, anon, authenticated', f.sig);
    execute format('grant execute on function %s to authenticated', f.sig);
    if f.proname = 'wg_sig_etat' then execute format('grant execute on function %s to anon', f.sig); end if;
  end loop;
end $$;

do $$ begin
  if to_regnamespace('cron') is not null then execute $q$select cron.schedule('worldgreen-signalements-purge', '17 3 * * *', 'select wg.sig_purger()')$q$; end if;
end $$;
