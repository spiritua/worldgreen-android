-- WorldGreen : observations partagées par les utilisateurs.
--
-- Principe : toutes les tables sont dans le schéma « wg », jamais exposé par l'API. L'appli ne peut appeler que les
-- fonctions public.wg_* ci-dessous, et une position exacte protégée ne sort que vers son auteur.
-- Chaque table a en plus la RLS activée SANS AUCUNE règle : un droit accordé par erreur ne donnerait toujours aucune ligne.

create schema if not exists extensions;
create extension if not exists postgis with schema extensions;
create schema if not exists wg;
revoke all on schema wg from public;

-- Lecture du statut UICN par le serveur (pg_net) et tâche régulière (pg_cron). Absents : tout reste flouté, rien ne fuit.
do $$ begin
  if exists (select 1 from pg_available_extensions where name = 'pg_net') then create extension if not exists pg_net with schema extensions; end if;
  if exists (select 1 from pg_available_extensions where name = 'pg_cron') then create extension if not exists pg_cron with schema pg_catalog; end if;
end $$;

------------------------------------------------------------------------------------------------ noms et mailles

-- Même règle que LocationGuard.binomial : « genre espèce » en minuscules, sans accent, auteur ni signe d'hybride.
create function wg.binome(p text) returns text language sql immutable set search_path = '' as $$
  select coalesce(string_agg(m, ' ' order by n), '') from (
    select m, row_number() over (order by i) as n
    from regexp_split_to_table(
      replace(lower(regexp_replace(normalize(coalesce(p, ''), NFD), '[\u0300-\u036f]', '', 'g')), '×', ' '), '\s+'
    ) with ordinality as x(m, i)
    where m not in ('', 'x', '×')
  ) s where n <= 2
$$;

-- Même grille que BlurGrid (domain/GeoGrid.kt), vérifiée par tests/mailles.csv. p_echelle = 1 : maille de floutage
-- (8 à 16 km) ; p_echelle = 10 : position approximative choisie par l'auteur (environ 1 km), emboîtée dans la première.
create function wg.maille(p_lat float8, p_lon float8, p_echelle int default 1, out lat float8, out lon float8, out rayon_m float8)
language plpgsql immutable set search_path = '' as $$
declare
  grande int := floor(p_lat / 0.1 + 1e-9);
  milieu float8 := abs((grande + 0.5) * 0.1);
  pas_lat float8 := 0.1 / p_echelle;
  pas_lon float8 := (case when milieu < 45 then 0.1 when milieu < 65 then 0.2 when milieu < 77 then 0.4 when milieu < 84 then 0.8 else 1.6 end) / p_echelle;
  ligne int := floor(p_lat / pas_lat + 1e-9);
  colonne int := floor(p_lon / pas_lon + 1e-9);
  par_degre constant float8 := 40075016.686 / 360.0;
  dy float8; dx float8;
begin
  dy := pas_lat / 2 * par_degre;
  dx := pas_lon / 2 * par_degre * cos(radians(least(abs(ligne * pas_lat), abs(ligne * pas_lat + pas_lat))));
  lat := ligne * pas_lat + pas_lat / 2;
  lon := colonne * pas_lon + pas_lon / 2;
  rayon_m := sqrt(dy * dy + dx * dx) * 1.02;
end $$;

-- Texte publiable : ni coordonnées, ni lien, ni adresse e-mail, ni téléphone (ils contourneraient le floutage).
create function wg.texte_sur(p text) returns boolean language sql immutable set search_path = '' as $$
  select p !~* '(@|https?:|www\.|\d{1,3}\s*[.,]\s*\d{3,}|\d\s*(°|º|deg)|(\d[ ./-]?){8,})'
     and p !~* '[23456789CFGHJMPQRVWX]{4,8}\+[23456789CFGHJMPQRVWX]{2,}'
     and p !~ '[\x01-\x09\x0b-\x1f\x7f]'
$$;

------------------------------------------------------------------------------------------------ tables

-- Catalogue compact (WCVP) : une ligne par genre. especes = « alba;nigra=Autrea nigra|.obscura;×media », où « = » introduit
-- jusqu'à trois synonymes et « . » reprend le nom du genre. Chargé par la migration « catalogue ».
create table wg.genres (
  genre text not null, famille text not null, especes text not null, lot int not null, primary key (genre, famille)
);
create index genres_min on wg.genres (lower(genre));
create table wg.lots_catalogue (
  lot int primary key, fichier text not null, sha256 text not null, octets int not null, especes int not null,
  requete bigint, demande_le timestamptz, charge_le timestamptz
);

-- Listes tirées de domain/LocationGuard.kt, des fiches et des synonymes WCVP (scripts/generer.py) : aucune saisie à la main.
create table wg.taxons_interdits (
  rang text not null check (rang in ('genre', 'espece')), cle text not null, source text not null, primary key (rang, cle)
);
create table wg.taxons_sensibles (
  rang text not null check (rang in ('famille', 'genre', 'espece')), cle text not null, source text not null, primary key (rang, cle)
);

-- Catégorie UICN lue par le SERVEUR auprès de GBIF. lu_le vide = jamais lue. code vide avec lu_le = aucune catégorie publiée.
create table wg.statuts_uicn (
  nom text primary key,
  code text check (code in ('LC', 'NT', 'VU', 'EN', 'CR', 'EW', 'EX', 'DD', 'NE')),
  gbif_espece text, gbif_famille text,
  lu_le timestamptz,
  etape text check (etape in ('attente', 'nom', 'categorie')),
  rang int not null default 1, requete bigint, envoye_le timestamptz,
  essais int not null default 0, prochain_essai timestamptz not null default now()
);

-- Créé seulement quand l'utilisateur choisit un pseudonyme : rien n'est repris du compte Google (nom, photo, e-mail).
create table wg.profils (
  id uuid primary key references auth.users on delete cascade,
  pseudonyme text not null check (pseudonyme ~ '^[[:alnum:]][[:alnum:] _-]{1,22}[[:alnum:]]$'),
  regles_version int not null,
  cree_le timestamptz not null default now()
);
create unique index profils_pseudonyme_min on wg.profils (lower(pseudonyme));

create table wg.observations (
  id uuid primary key default gen_random_uuid(),
  auteur uuid not null references wg.profils on delete cascade,
  id_client uuid not null,
  nom text not null check (length(nom) between 3 and 80),
  famille text not null,
  mois date not null check (extract(day from mois) = 1),
  genre text not null check (genre in ('sauvage', 'cultivee')),
  note text not null default '' check (length(note) <= 280),
  photo text unique check (photo ~ '^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}\.jpg$'),
  approximative boolean not null,
  statut text not null default 'non_confirmee' check (statut in ('non_confirmee', 'confirmee', 'masquee', 'retiree')),
  cree_le timestamptz not null default now(),
  modifie_le timestamptz not null default now(),
  unique (auteur, id_client)
);
create index observations_nom on wg.observations (nom);

-- Position donnée par l'auteur et date du jour : jamais publiques.
create table wg.positions_privees (
  observation uuid primary key references wg.observations on delete cascade,
  point extensions.geometry(Point, 4326) not null,
  precision_m int not null check (precision_m between 1 and 5000),
  jour date not null
);

-- Seule position lue par la carte. Pour une espèce protégée ou menacée : centre d'une maille fixe.
create table wg.positions_publiques (
  observation uuid primary key references wg.observations on delete cascade,
  point extensions.geometry(Point, 4326) not null,
  rayon_m int not null,
  precision text not null check (precision in ('exacte', 'approximative', 'floue')),
  motif text not null
);
create index positions_publiques_point on wg.positions_publiques using gist (point);

create table wg.confirmations (
  observation uuid not null references wg.observations on delete cascade,
  compte uuid not null references wg.profils on delete cascade,
  le timestamptz not null default now(), primary key (observation, compte)
);
create index confirmations_compte on wg.confirmations (compte);

create table wg.signalements (
  observation uuid not null references wg.observations on delete cascade,
  compte uuid not null references wg.profils on delete cascade,
  motif text not null check (motif in ('mauvaise_plante', 'mauvais_lieu', 'lieu_prive', 'contenu_deplace', 'autre')),
  detail text not null default '' check (length(detail) <= 280),
  le timestamptz not null default now(), traite_le timestamptz, primary key (observation, compte)
);
create index signalements_compte on wg.signalements (compte);

create table wg.blocages (
  compte uuid not null references wg.profils on delete cascade,
  bloque uuid not null references wg.profils on delete cascade,
  le timestamptz not null default now(), primary key (compte, bloque), check (compte <> bloque)
);
create index blocages_bloque on wg.blocages (bloque);

-- Rempli uniquement en SQL par l'administrateur du projet : aucune fonction n'y écrit.
create table wg.moderateurs (compte uuid primary key references wg.profils on delete cascade, nomme_le timestamptz not null default now());

create table wg.journal_moderation (
  id bigint generated always as identity primary key, observation uuid not null, moderateur uuid, decision text not null,
  motif text not null default '', le timestamptz not null default now()
);

-- Compteur des limites par jour ; purgé après 7 jours.
create table wg.actions (
  compte uuid not null references wg.profils on delete cascade, genre text not null, id_client uuid, le timestamptz not null default now()
);
create index actions_compte on wg.actions (compte, genre, le);

do $$ declare t record; begin
  for t in select tablename from pg_tables where schemaname = 'wg' loop
    execute format('alter table wg.%I enable row level security', t.tablename);
  end loop;
end $$;

------------------------------------------------------------------------------------------------ catalogue

-- Espèce acceptée du catalogue. nom vide si elle n'y est pas (synonyme, faute, genre seul).
create function wg.espece(p_nom text, out nom text, out famille text, out synonymes text[]) language plpgsql stable set search_path = '' as $$
declare m text[] := regexp_split_to_array(trim(replace(left(coalesce(p_nom, ''), 120), '×', ' × ')), '\s+'); g text; e text; ligne record;
begin
  if m[1] = '×' then g := '× ' || coalesce(m[2], ''); m := m[3:]; else g := m[1]; m := m[2:]; end if;
  if cardinality(m) = 2 and m[1] = '×' then e := '×' || m[2]; elsif cardinality(m) = 1 then e := m[1]; else return; end if;
  select x.genre, x.famille as fam, s into ligne from wg.genres x, string_to_table(x.especes, ';') s
    where lower(x.genre) = lower(g) and lower(split_part(s, '=', 1)) = lower(e) limit 1;
  if ligne.genre is null then return; end if;
  nom := ligne.genre || ' ' || replace(split_part(ligne.s, '=', 1), '×', '× ');
  famille := ligne.fam;
  select coalesce(array_agg(case when y like '.%' then ligne.genre || ' ' || replace(substr(y, 2), '×', '× ') else y end order by i), '{}') into synonymes
    from string_to_table(nullif(split_part(ligne.s, '=', 2), ''), '|') with ordinality z(y, i);
end $$;

create function wg.catalogue_pret() returns boolean language sql stable set search_path = '' as $$
  select exists (select 1 from wg.lots_catalogue) and not exists (select 1 from wg.lots_catalogue where charge_le is null)
$$;

create function wg.nom_interdit(p_nom text) returns boolean language sql stable set search_path = '' as $$
  select exists (select 1 from wg.taxons_interdits i, wg.binome(left(p_nom, 200)) c
    where (i.rang = 'espece' and i.cle = c) or (i.rang = 'genre' and i.cle = split_part(c, ' ', 1)))
$$;

------------------------------------------------------------------------------------------------ règle de localisation

-- « interdite », « floue » ou « exacte », avec la raison. Équivalent serveur de LocationGuard.policy : flou seulement
-- pour une menace (NT à EX) ou une protection connue. Absence de catégorie, NE et DD : position publiée. Une catégorie
-- pas encore LUE (réponse de GBIF attendue) reste floutée jusqu'à la lecture, comme LocationGuard.UNREAD dans l'appli.
create function wg.regle(p_nom text, out regle text, out motif text) language plpgsql stable set search_path = '' as $$
declare t record; s wg.statuts_uicn; noms text[];
begin
  select * into t from wg.espece(p_nom);
  select * into s from wg.statuts_uicn x where x.nom = p_nom;
  noms := array[p_nom, s.gbif_espece] || t.synonymes;
  if exists (select 1 from unnest(noms) n where wg.nom_interdit(n)) then regle := 'interdite'; motif := 'interdite'; return; end if;
  if exists (select 1 from unnest(noms) n, wg.binome(n) c join wg.taxons_sensibles x
             on (x.rang = 'espece' and x.cle = c) or (x.rang = 'genre' and x.cle = split_part(c, ' ', 1)))
     or exists (select 1 from wg.taxons_sensibles x where x.rang = 'famille' and x.cle in (wg.binome(t.famille), wg.binome(s.gbif_famille))) then
    regle := 'floue'; motif := 'protegee'; return;
  end if;
  if s.code in ('NT', 'VU', 'EN', 'CR', 'EW', 'EX') then regle := 'floue'; motif := s.code; return; end if;
  if s.lu_le is null or t.nom is null then regle := 'floue'; motif := 'lecture'; return; end if;
  regle := 'exacte'; motif := coalesce(s.code, 'aucun');
end $$;

-- Recalcule la position publique d'une observation. Seul endroit qui écrit dans positions_publiques.
create function wg.publier(p_id uuid) returns void language plpgsql set search_path = '' as $$
declare o wg.observations; p wg.positions_privees; r record; m record; pt extensions.geometry; rayon int; prec text; raison text;
begin
  select * into o from wg.observations where id = p_id;
  select * into p from wg.positions_privees where observation = p_id;
  if o.id is null or p.observation is null then return; end if;
  select * into r from wg.regle(o.nom);
  if r.regle = 'interdite' then
    delete from wg.positions_publiques where observation = p_id;
    update wg.observations set statut = 'retiree' where id = p_id;
    return;
  end if;
  raison := r.motif;
  if r.regle = 'floue' then
    select * into m from wg.maille(extensions.st_y(p.point), extensions.st_x(p.point), 1);
    pt := extensions.st_setsrid(extensions.st_makepoint(m.lon, m.lat), 4326); rayon := ceil(m.rayon_m); prec := 'floue';
  elsif o.approximative then -- point privé déjà ramené au centre de sa maille de 1 km
    pt := p.point; rayon := 1000; prec := 'approximative'; raison := 'choix';
  else
    pt := p.point; rayon := p.precision_m; prec := case when p.precision_m <= 250 then 'exacte' else 'approximative' end;
  end if;
  insert into wg.positions_publiques values (p_id, pt, rayon, prec, raison)
    on conflict (observation) do update set point = excluded.point, rayon_m = excluded.rayon_m, precision = excluded.precision, motif = excluded.motif;
end $$;

-- À appeler après un changement des listes ou du catalogue.
create function wg.republier_tout() returns void language sql set search_path = '' as $$ select wg.publier(id) from wg.observations $$;

create function wg.apres_statut() returns trigger language plpgsql set search_path = '' as $$
begin
  if (old.code, old.lu_le is null, old.gbif_espece, old.gbif_famille) is distinct from (new.code, new.lu_le is null, new.gbif_espece, new.gbif_famille) then
    perform wg.publier(id) from wg.observations where nom = new.nom;
  end if;
  return null;
end $$;
create trigger apres_statut after update on wg.statuts_uicn for each row execute function wg.apres_statut();

------------------------------------------------------------------------------------------------ lecture UICN (GBIF)

create function wg.encoder_url(p text) returns text language sql immutable set search_path = '' as $$
  select string_agg(case when c ~ '^[A-Za-z0-9._~-]$' then c else regexp_replace(upper(encode(convert_to(c, 'UTF8'), 'hex')), '(..)', '%\1', 'g') end, '' order by n)
  from regexp_split_to_table(p, '') with ordinality as x(c, n)
$$;

create function wg.echec_statut(p_nom text) returns void language sql set search_path = '' as $$
  update wg.statuts_uicn set etape = 'attente', requete = null, rang = 1, essais = essais + 1,
    prochain_essai = now() + least(interval '6 hours', interval '1 minute' * power(2, least(essais, 9))) where nom = p_nom
$$;

create function wg.envoyer(p_url text, p_delai_ms int) returns bigint language plpgsql set search_path = '' as $$
declare r bigint;
begin
  if to_regnamespace('net') is null then return null; end if;
  execute 'select net.http_get(url := $1, timeout_milliseconds := $2)' into r using p_url, p_delai_ms;
  return r;
end $$;

create function wg.demander_nom(p_nom text, p_essaye text) returns void language sql set search_path = '' as $$
  update wg.statuts_uicn set etape = 'nom', envoye_le = clock_timestamp(),
    requete = wg.envoyer('https://api.gbif.org/v1/species/match?strict=true&kingdom=Plantae&name=' || wg.encoder_url(p_essaye), 15000) where nom = p_nom
$$;

create function wg.lire_categorie(p text) returns text language sql immutable set search_path = '' as $$
  select case upper(replace(coalesce(p, ''), ' ', '_'))
    when 'LC' then 'LC' when 'LEAST_CONCERN' then 'LC' when 'NT' then 'NT' when 'NEAR_THREATENED' then 'NT'
    when 'VU' then 'VU' when 'VULNERABLE' then 'VU' when 'EN' then 'EN' when 'ENDANGERED' then 'EN'
    when 'CR' then 'CR' when 'CRITICALLY_ENDANGERED' then 'CR' when 'EW' then 'EW' when 'EXTINCT_IN_THE_WILD' then 'EW'
    when 'EX' then 'EX' when 'EXTINCT' then 'EX' when 'DD' then 'DD' when 'DATA_DEFICIENT' then 'DD'
    when 'NE' then 'NE' when 'NOT_EVALUATED' then 'NE' end
$$;

-- Fait avancer la lecture d'une espèce d'une étape. Noms essayés comme dans GbifRepository.taxon : accepté, puis synonymes.
create function wg.avancer_statut(p_nom text) returns void language plpgsql set search_path = '' as $$
declare s wg.statuts_uicn; noms text[]; rep record; corps text; j jsonb; c text;
begin
  select * into s from wg.statuts_uicn where nom = p_nom for update skip locked;
  if s.nom is null or s.etape is null or to_regnamespace('net') is null then return; end if;
  select array[p_nom] || coalesce(e.synonymes, '{}') into noms from wg.espece(p_nom) e;
  if s.etape = 'attente' then
    if s.prochain_essai <= now() then perform wg.demander_nom(p_nom, noms[1]); end if;
    return;
  end if;
  execute 'select id, status_code, content, coalesce(timed_out, false) or error_msg is not null as echec from net._http_response where id = $1'
    into rep using s.requete;
  if rep.id is null then
    if s.envoye_le < now() - interval '3 minutes' then perform wg.echec_statut(p_nom); end if;
    return;
  end if;
  if rep.echec or rep.status_code is null or (rep.status_code not between 200 and 299 and rep.status_code <> 404) then perform wg.echec_statut(p_nom); return; end if;
  corps := case when rep.status_code = 404 then '' else trim(coalesce(rep.content, '')) end;
  begin j := nullif(corps, '')::jsonb; exception when others then perform wg.echec_statut(p_nom); return; end;

  if s.etape = 'nom' then
    if j ->> 'matchType' = 'EXACT' and j ->> 'kingdom' = 'Plantae' and (j ->> 'speciesKey') ~ '^\d+$' and coalesce(j ->> 'species', '') <> '' then
      update wg.statuts_uicn set gbif_espece = j ->> 'species', gbif_famille = j ->> 'family', etape = 'categorie', envoye_le = clock_timestamp(),
        requete = wg.envoyer('https://api.gbif.org/v1/species/' || (j ->> 'speciesKey') || '/iucnRedListCategory', 15000) where nom = p_nom;
    elsif j ->> 'matchType' is null then
      perform wg.echec_statut(p_nom);
    elsif s.rang < cardinality(noms) then
      update wg.statuts_uicn set rang = s.rang + 1 where nom = p_nom;
      perform wg.demander_nom(p_nom, noms[s.rang + 1]);
    else -- absente de GBIF : aucune catégorie connue
      update wg.statuts_uicn set code = null, lu_le = now(), etape = null, requete = null, rang = 1, essais = 0 where nom = p_nom;
    end if;
    return;
  end if;

  c := coalesce(wg.lire_categorie(j ->> 'code'), wg.lire_categorie(j ->> 'category'));
  -- Une réponse remplie mais illisible n'est pas une absence de catégorie.
  if c is null and j is not null then perform wg.echec_statut(p_nom); return; end if;
  update wg.statuts_uicn set code = c, lu_le = now(), etape = null, requete = null, rang = 1, essais = 0 where nom = p_nom;
end $$;

------------------------------------------------------------------------------------------------ compte et limites

create function wg.refus(p text) returns void language plpgsql set search_path = '' as $$ begin raise exception using message = p, errcode = 'P0001'; end $$;

create function wg.connecte() returns uuid language plpgsql stable set search_path = '' as $$
begin
  if auth.uid() is null or coalesce((auth.jwt() ->> 'is_anonymous')::boolean, false)
     or not exists (select 1 from auth.users where id = auth.uid()) then perform wg.refus('WG_CONNEXION'); end if;
  return auth.uid();
end $$;

-- Compte connecté avec pseudonyme, sinon refus. Le verrou rend les limites sûres même avec des appels simultanés.
create function wg.compte(p_verrou boolean default false) returns uuid language plpgsql set search_path = '' as $$
declare u uuid := wg.connecte();
begin
  if not exists (select 1 from wg.profils where id = u) then perform wg.refus('WG_PSEUDONYME'); end if;
  if p_verrou then perform pg_advisory_xact_lock(hashtextextended(u::text, 42)); end if;
  return u;
end $$;

create function wg.limiter(p_compte uuid, p_genre text, p_max int, p_id_client uuid default null) returns void language plpgsql set search_path = '' as $$
begin
  if (select count(*) from wg.actions where compte = p_compte and genre = p_genre and le > now() - interval '24 hours') >= p_max then
    perform wg.refus('WG_LIMITE');
  end if;
  insert into wg.actions (compte, genre, id_client) values (p_compte, p_genre, p_id_client);
end $$;

------------------------------------------------------------------------------------------------ ce qui est public

-- Unique forme publique d'une observation : mois sans jour, pseudonyme, position publique. Ni identifiant de compte, ni
-- date de publication. La note d'une espèce floutée n'est pas publiée, car elle peut décrire le lieu.
create function wg.public_json(o wg.observations, p_compte uuid) returns jsonb language sql stable set search_path = '' as $$
  select jsonb_build_object(
    'id', o.id, 'nom', o.nom, 'famille', o.famille, 'lat', extensions.st_y(p.point), 'lon', extensions.st_x(p.point),
    'rayon_m', p.rayon_m, 'precision', p.precision, 'motif', p.motif, 'mois', to_char(o.mois, 'YYYY-MM'), 'genre', o.genre,
    'note', case when p.precision = 'floue' then '' else o.note end,
    'photo', o.photo, 'pseudonyme', a.pseudonyme, 'statut', o.statut,
    'confirmations', (select count(*) from wg.confirmations c where c.observation = o.id),
    'a_moi', o.auteur is not distinct from p_compte,
    'confirmee_par_moi', exists (select 1 from wg.confirmations c where c.observation = o.id and c.compte = p_compte))
  from wg.positions_publiques p, wg.profils a
  where p.observation = o.id and a.id = o.auteur
$$;

-- Observation visible par l'appelant, sinon le même refus dans tous les cas (inconnue, masquée ou retirée).
create function wg.visible(p_id uuid) returns wg.observations language plpgsql stable set search_path = '' as $$
declare o wg.observations;
begin
  select * into o from wg.observations where id = p_id and statut in ('non_confirmee', 'confirmee');
  if o.id is null then perform wg.refus('WG_INTROUVABLE'); end if;
  return o;
end $$;

create function wg.mienne(p_id uuid, p_compte uuid) returns wg.observations language plpgsql set search_path = '' as $$
declare o wg.observations;
begin
  select * into o from wg.observations where id = p_id and auteur = p_compte for update;
  if o.id is null then perform wg.refus('WG_INTROUVABLE'); end if;
  return o;
end $$;

create function wg.compter_confirmations(p_id uuid) returns void language sql set search_path = '' as $$
  update wg.observations o set statut = case when (select count(*) from wg.confirmations c where c.observation = o.id) >= 2 then 'confirmee' else 'non_confirmee' end
  where o.id = p_id and o.statut in ('non_confirmee', 'confirmee')
$$;
create function wg.apres_confirmation() returns trigger language plpgsql set search_path = '' as $$
begin perform wg.compter_confirmations(coalesce(new.observation, old.observation)); return null; end $$;
create trigger apres_confirmation after insert or delete on wg.confirmations for each row execute function wg.apres_confirmation();

create function wg.verifier_position(p_lat float8, p_lon float8, p_precision int) returns void language plpgsql set search_path = '' as $$
begin
  if p_lat is null or p_lon is null or not (p_lat >= -84 and p_lat < 84) or not (p_lon >= -180 and p_lon < 180) or (p_lat = 0 and p_lon = 0)
     or p_precision is null or p_precision not between 1 and 5000 then perform wg.refus('WG_POSITION'); end if;
end $$;

create function wg.point_a_garder(p_lat float8, p_lon float8, p_approx boolean) returns extensions.geometry language plpgsql set search_path = '' as $$
declare m record; la float8 := p_lat; lo float8 := p_lon;
begin
  -- Position approximative : même le serveur ne garde pas le point exact.
  if p_approx then select * into m from wg.maille(p_lat, p_lon, 10); la := m.lat; lo := m.lon; end if;
  return extensions.st_setsrid(extensions.st_makepoint(round(lo::numeric, 5)::float8, round(la::numeric, 5)::float8), 4326);
end $$;

create function wg.verifier_note(p text) returns text language plpgsql set search_path = '' as $$
declare n text := trim(coalesce(p, ''));
begin
  if length(n) > 280 or not wg.texte_sur(n) then perform wg.refus('WG_NOTE'); end if;
  return n;
end $$;

create function wg.verifier_photo(p text, p_compte uuid, p_observation uuid) returns text language plpgsql set search_path = '' as $$
begin
  if p is null then return null; end if;
  if not exists (select 1 from storage.objects where bucket_id = 'observations' and name = p and owner_id = p_compte::text)
     or exists (select 1 from wg.observations where photo = p and id is distinct from p_observation) then perform wg.refus('WG_PHOTO'); end if;
  return p;
end $$;

create function wg.verifier_jour(p date) returns date language plpgsql set search_path = '' as $$
begin
  if p is null or p > (now() + interval '14 hours')::date or p < date '1950-01-01' then perform wg.refus('WG_DATE'); end if;
  return p;
end $$;

------------------------------------------------------------------------------------------------ API publique

-- Carte : observations visibles dans une emprise, 500 au plus. Le filtre et l'ordre ne portent que sur des valeurs publiques.
create function public.wg_carte(p_sud float8, p_ouest float8, p_nord float8, p_est float8, p_nom text default null, p_limite int default 300)
returns jsonb language plpgsql stable security definer set search_path = '' as $$
declare moi uuid := auth.uid(); maxi int := least(greatest(coalesce(p_limite, 300), 1), 500); r jsonb; total int;
begin
  if p_sud is null or p_ouest is null or p_nord is null or p_est is null or not (p_sud >= -90 and p_nord <= 90 and p_sud <= p_nord)
     or not (p_ouest >= -180 and p_est <= 180 and p_ouest <= p_est) then perform wg.refus('WG_ZONE'); end if;
  select coalesce(jsonb_agg(wg.public_json(x.o, moi)) filter (where x.n <= maxi), '[]'), count(*) into r, total from (
    select o, row_number() over (order by o.id) as n
    from wg.positions_publiques p join wg.observations o on o.id = p.observation
    where p.point operator(extensions.&&) extensions.st_makeenvelope(p_ouest, p_sud, p_est, p_nord, 4326)
      and o.statut in ('non_confirmee', 'confirmee')
      and (p_nom is null or o.nom = p_nom)
      and not exists (select 1 from wg.blocages b where b.compte = moi and b.bloque = o.auteur)
    order by o.id limit maxi + 1) x;
  return jsonb_build_object('observations', r, 'tronque', total > maxi);
end $$;

-- Règle appliquée à une plante, pour l'aperçu avant publication. Un compte connecté déclenche la lecture de la catégorie UICN.
create function public.wg_regle(p_nom text) returns jsonb language plpgsql security definer set search_path = '' as $$
declare t record; r record; u uuid := auth.uid();
begin
  if wg.nom_interdit(p_nom) then return jsonb_build_object('regle', 'interdite', 'motif', 'interdite'); end if;
  if not wg.catalogue_pret() then perform wg.refus('WG_INDISPONIBLE'); end if;
  select * into t from wg.espece(p_nom);
  if t.nom is null then return jsonb_build_object('regle', 'inconnue', 'motif', 'hors_catalogue'); end if;
  select * into r from wg.regle(t.nom);
  if r.motif = 'lecture' and exists (select 1 from wg.profils where id = u) then
    if not exists (select 1 from wg.statuts_uicn where nom = t.nom) then
      perform wg.limiter(u, 'lecture', 100);
      insert into wg.statuts_uicn (nom, etape) values (t.nom, 'attente') on conflict do nothing;
    end if;
    perform wg.avancer_statut(t.nom);
    select * into r from wg.regle(t.nom);
  end if;
  return jsonb_build_object('regle', r.regle, 'motif', r.motif, 'nom', t.nom);
end $$;

create function public.wg_profil() returns jsonb language plpgsql stable security definer set search_path = '' as $$
declare u uuid := wg.connecte(); p wg.profils;
begin
  select * into p from wg.profils where id = u;
  return jsonb_build_object('pseudonyme', p.pseudonyme, 'regles_version', p.regles_version,
    'moderateur', exists (select 1 from wg.moderateurs where compte = u));
end $$;

create function public.wg_definir_profil(p_pseudonyme text, p_regles_version int) returns jsonb language plpgsql security definer set search_path = '' as $$
declare u uuid := wg.connecte(); n text := regexp_replace(trim(coalesce(p_pseudonyme, '')), '\s+', ' ', 'g');
begin
  if coalesce(p_regles_version, 0) < 1 then perform wg.refus('WG_REGLES'); end if;
  if n !~ '^[[:alnum:]][[:alnum:] _-]{1,22}[[:alnum:]]$' or n ~* '(world ?green|moderat|modérat|admin)' or not wg.texte_sur(n) then perform wg.refus('WG_PSEUDO_INVALIDE'); end if;
  begin
    insert into wg.profils (id, pseudonyme, regles_version) values (u, n, p_regles_version)
      on conflict (id) do update set pseudonyme = excluded.pseudonyme, regles_version = excluded.regles_version;
  exception when unique_violation then perform wg.refus('WG_PSEUDO_PRIS');
  end;
  return public.wg_profil();
end $$;

-- Ajout. Le même p_id_client renvoyé après une coupure rend l'observation déjà créée, sans doublon.
create function public.wg_ajouter(p_id_client uuid, p_nom text, p_lat float8, p_lon float8, p_precision_m int, p_approximative boolean,
  p_jour date, p_genre text, p_note text default '', p_photo text default null)
returns jsonb language plpgsql security definer set search_path = '' as $$
declare u uuid := wg.compte(true); o wg.observations; t record; r record; approx boolean := coalesce(p_approximative, true);
begin
  if p_id_client is null then perform wg.refus('WG_ID'); end if;
  select * into o from wg.observations where auteur = u and id_client = p_id_client;
  if o.id is not null then
    if o.statut = 'retiree' then perform wg.refus('WG_SUPPRIMEE'); end if;
    return wg.public_json(o, u);
  end if;
  if exists (select 1 from wg.actions where compte = u and genre = 'ajout' and id_client = p_id_client) then perform wg.refus('WG_SUPPRIMEE'); end if;

  if wg.nom_interdit(p_nom) then perform wg.refus('WG_INTERDITE'); end if;
  if not wg.catalogue_pret() then perform wg.refus('WG_INDISPONIBLE'); end if;
  select * into t from wg.espece(p_nom);
  if t.nom is null then perform wg.refus('WG_HORS_CATALOGUE'); end if;
  select * into r from wg.regle(t.nom);
  if r.regle = 'interdite' then perform wg.refus('WG_INTERDITE'); end if;

  perform wg.verifier_position(p_lat, p_lon, p_precision_m);
  if p_genre is null or p_genre not in ('sauvage', 'cultivee') then perform wg.refus('WG_GENRE'); end if;
  perform wg.verifier_note(p_note);
  perform wg.verifier_photo(p_photo, u, null);
  perform wg.verifier_jour(p_jour);
  perform wg.limiter(u, 'ajout', 30, p_id_client);

  insert into wg.statuts_uicn (nom, etape) values (t.nom, 'attente') on conflict do nothing;
  insert into wg.observations (auteur, id_client, nom, famille, mois, genre, note, photo, approximative)
    values (u, p_id_client, t.nom, t.famille, date_trunc('month', p_jour)::date, p_genre, wg.verifier_note(p_note), p_photo, approx) returning * into o;
  insert into wg.positions_privees values (o.id, wg.point_a_garder(p_lat, p_lon, approx), p_precision_m, p_jour);
  perform wg.publier(o.id);
  return wg.public_json(o, u);
end $$;

-- Modification par l'auteur (tous les champs sont renvoyés). La plante ne change pas. Changer le lieu ou la photo annule les confirmations.
create function public.wg_modifier(p_id uuid, p_lat float8, p_lon float8, p_precision_m int, p_approximative boolean,
  p_jour date, p_genre text, p_note text default '', p_photo text default null)
returns jsonb language plpgsql security definer set search_path = '' as $$
declare u uuid := wg.compte(true); o wg.observations := wg.mienne(p_id, u); approx boolean := coalesce(p_approximative, true); neuf extensions.geometry; vieux extensions.geometry;
begin
  if o.statut = 'retiree' then perform wg.refus('WG_INTROUVABLE'); end if;
  perform wg.verifier_position(p_lat, p_lon, p_precision_m);
  if p_genre is null or p_genre not in ('sauvage', 'cultivee') then perform wg.refus('WG_GENRE'); end if;
  perform wg.verifier_photo(p_photo, u, p_id);
  perform wg.verifier_jour(p_jour);
  perform wg.limiter(u, 'modification', 60);
  neuf := wg.point_a_garder(p_lat, p_lon, approx);
  select point into vieux from wg.positions_privees where observation = p_id;
  update wg.observations set mois = date_trunc('month', p_jour)::date, genre = p_genre, note = wg.verifier_note(p_note), photo = p_photo,
    approximative = approx, modifie_le = now() where id = p_id;
  update wg.positions_privees set point = neuf, precision_m = p_precision_m, jour = p_jour where observation = p_id;
  if not extensions.st_equals(neuf, vieux) or o.photo is distinct from p_photo then delete from wg.confirmations where observation = p_id; end if;
  perform wg.publier(p_id);
  select * into o from wg.observations where id = p_id;
  return wg.public_json(o, u);
end $$;

create function public.wg_supprimer(p_id uuid) returns void language plpgsql security definer set search_path = '' as $$
declare u uuid := wg.compte(true);
begin
  perform wg.mienne(p_id, u);
  delete from wg.observations where id = p_id;
end $$;

create function public.wg_confirmer(p_id uuid, p_oui boolean default true) returns jsonb language plpgsql security definer set search_path = '' as $$
declare u uuid := wg.compte(true); o wg.observations := wg.visible(p_id);
begin
  if o.auteur = u then perform wg.refus('WG_AUTEUR'); end if;
  if coalesce(p_oui, true) then
    if not exists (select 1 from wg.confirmations where observation = p_id and compte = u) then
      perform wg.limiter(u, 'confirmation', 200);
      insert into wg.confirmations (observation, compte) values (p_id, u);
    end if;
  else delete from wg.confirmations where observation = p_id and compte = u;
  end if;
  select * into o from wg.observations where id = p_id;
  return wg.public_json(o, u);
end $$;

create function public.wg_signaler(p_id uuid, p_motif text, p_detail text default '') returns void language plpgsql security definer set search_path = '' as $$
declare u uuid := wg.compte(true); o wg.observations := wg.visible(p_id);
begin
  if o.auteur = u then perform wg.refus('WG_AUTEUR'); end if;
  if p_motif is null or p_motif not in ('mauvaise_plante', 'mauvais_lieu', 'lieu_prive', 'contenu_deplace', 'autre') then perform wg.refus('WG_MOTIF'); end if;
  if exists (select 1 from wg.signalements where observation = p_id and compte = u) then return; end if;
  perform wg.limiter(u, 'signalement', 30);
  perform 1 from wg.observations where id = p_id for update;
  insert into wg.signalements (observation, compte, motif, detail) values (p_id, u, p_motif, left(trim(coalesce(p_detail, '')), 280));
  -- Trois comptes distincts depuis le dernier examen : masquée jusqu'à la décision d'un modérateur.
  if (select count(*) from wg.signalements where observation = p_id and traite_le is null) >= 3 then
    update wg.observations set statut = 'masquee' where id = p_id and statut in ('non_confirmee', 'confirmee');
  end if;
end $$;

-- L'auteur est désigné par l'une de ses observations : son identifiant de compte n'est jamais connu de l'appli.
create function public.wg_bloquer(p_id uuid) returns void language plpgsql security definer set search_path = '' as $$
declare u uuid := wg.compte(true); o wg.observations := wg.visible(p_id);
begin
  if o.auteur = u then perform wg.refus('WG_AUTEUR'); end if;
  perform wg.limiter(u, 'blocage', 100);
  insert into wg.blocages (compte, bloque) values (u, o.auteur) on conflict do nothing;
end $$;

create function public.wg_bloques() returns jsonb language plpgsql stable security definer set search_path = '' as $$
declare u uuid := wg.compte();
begin
  return (select coalesce(jsonb_agg(p.pseudonyme order by p.pseudonyme), '[]') from wg.blocages b join wg.profils p on p.id = b.bloque where b.compte = u);
end $$;

create function public.wg_debloquer(p_pseudonyme text) returns void language plpgsql security definer set search_path = '' as $$
declare u uuid := wg.compte();
begin
  delete from wg.blocages b using wg.profils p where b.compte = u and p.id = b.bloque and lower(p.pseudonyme) = lower(trim(p_pseudonyme));
end $$;

-- Ses propres observations, avec la position donnée : seul endroit d'où elle sort.
create function public.wg_mes_observations() returns jsonb language plpgsql stable security definer set search_path = '' as $$
declare u uuid := wg.compte();
begin
  return (select coalesce(jsonb_agg(jsonb_build_object(
      'id', o.id, 'nom', o.nom, 'jour', p.jour, 'genre', o.genre, 'note', o.note, 'photo', o.photo, 'statut', o.statut,
      'lat', extensions.st_y(p.point), 'lon', extensions.st_x(p.point), 'precision_m', p.precision_m, 'approximative', o.approximative,
      'publique', wg.public_json(o, u)) order by o.cree_le desc), '[]')
    from wg.observations o join wg.positions_privees p on p.observation = o.id where o.auteur = u);
end $$;

-- Toutes les données du compte (droit d'accès et de portabilité), y compris ce que Google a transmis à la connexion.
create function public.wg_exporter() returns jsonb language plpgsql stable security definer set search_path = '' as $$
declare u uuid := wg.connecte();
begin
  return jsonb_build_object(
    'compte', (select jsonb_build_object('email', a.email, 'cree_le', a.created_at, 'recu_a_la_connexion', a.raw_user_meta_data) from auth.users a where a.id = u),
    'profil', (select jsonb_build_object('pseudonyme', pseudonyme, 'regles_version', regles_version, 'cree_le', cree_le) from wg.profils where id = u),
    'observations', case when exists (select 1 from wg.profils where id = u) then public.wg_mes_observations() else '[]' end,
    'confirmations', (select coalesce(jsonb_agg(jsonb_build_object('observation', observation, 'le', le)), '[]') from wg.confirmations where compte = u),
    'signalements', (select coalesce(jsonb_agg(jsonb_build_object('observation', observation, 'motif', motif, 'detail', detail, 'le', le)), '[]') from wg.signalements where compte = u),
    'auteurs_bloques', (select coalesce(jsonb_agg(p.pseudonyme), '[]') from wg.blocages b join wg.profils p on p.id = b.bloque where b.compte = u));
end $$;

create function public.wg_mes_photos() returns jsonb language plpgsql stable security definer set search_path = '' as $$
declare u uuid := wg.connecte();
begin
  return (select coalesce(jsonb_agg(name), '[]') from storage.objects where bucket_id = 'observations' and owner_id = u::text);
end $$;

-- Suppression du compte et de toutes ses données. L'appli efface d'abord les photos par l'API Storage, qui seule peut
-- supprimer les fichiers ; tant qu'il en reste, le compte n'est pas supprimé et l'appli le dit.
create function public.wg_supprimer_compte() returns void language plpgsql security definer set search_path = '' as $$
declare u uuid := wg.connecte();
begin
  if exists (select 1 from storage.objects where owner_id = u::text) then perform wg.refus('WG_PHOTOS_RESTANTES'); end if;
  delete from auth.users where id = u;
end $$;

------------------------------------------------------------------------------------------------ modération

create function wg.appliquer_moderation(p_id uuid, p_decision text, p_motif text default '', p_moderateur uuid default null) returns void language plpgsql set search_path = '' as $$
begin
  if p_decision is null or p_decision not in ('retablir', 'retirer') then perform wg.refus('WG_DECISION'); end if;
  if not exists (select 1 from wg.observations where id = p_id) then perform wg.refus('WG_INTROUVABLE'); end if;
  update wg.signalements set traite_le = now() where observation = p_id and traite_le is null;
  update wg.observations set statut = case p_decision when 'retirer' then 'retiree' else 'non_confirmee' end where id = p_id;
  if p_decision = 'retablir' then perform wg.compter_confirmations(p_id); perform wg.publier(p_id); end if;
  insert into wg.journal_moderation (observation, moderateur, decision, motif) values (p_id, p_moderateur, p_decision, left(coalesce(p_motif, ''), 500));
end $$;

create function wg.exiger_moderateur() returns uuid language plpgsql set search_path = '' as $$
declare u uuid := wg.compte();
begin
  if not exists (select 1 from wg.moderateurs where compte = u) then perform wg.refus('WG_INTROUVABLE'); end if;
  return u;
end $$;

-- File d'examen : forme publique seulement, même pour un modérateur (pas de position exacte protégée).
create function public.wg_moderation_file() returns jsonb language plpgsql stable security definer set search_path = '' as $$
declare u uuid := wg.exiger_moderateur();
begin
  return (select coalesce(jsonb_agg(jsonb_build_object('observation', wg.public_json(o, u), 'signalements',
      (select jsonb_agg(jsonb_build_object('motif', s.motif, 'detail', s.detail)) from wg.signalements s where s.observation = o.id and s.traite_le is null))), '[]')
    from wg.observations o where o.statut = 'masquee');
end $$;

create function public.wg_moderer(p_id uuid, p_decision text, p_motif text default '') returns void language plpgsql security definer set search_path = '' as $$
declare u uuid := wg.exiger_moderateur();
begin perform wg.appliquer_moderation(p_id, p_decision, p_motif, u); end $$;

------------------------------------------------------------------------------------------------ photos

insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
  values ('observations', 'observations', false, 512000, array['image/jpeg'])
  on conflict (id) do update set public = false, file_size_limit = 512000, allowed_mime_types = array['image/jpeg'];

create function public.wg_photo_visible(p_photo text) returns boolean language sql stable security definer set search_path = '' as $$
  select exists (select 1 from wg.observations where photo = p_photo and statut in ('non_confirmee', 'confirmee'))
$$;
create function public.wg_photo_depot() returns boolean language sql stable security definer set search_path = '' as $$
  select exists (select 1 from wg.profils where id = auth.uid()) and not coalesce((auth.jwt() ->> 'is_anonymous')::boolean, false)
     and (select count(*) from storage.objects where bucket_id = 'observations' and owner_id = auth.uid()::text and created_at > now() - interval '24 hours') < 40
$$;

-- Lecture d'une photo d'observation visible, sans jamais permettre de lister le dossier (la liste donne l'heure de dépôt).
create policy wg_photo_lecture on storage.objects for select to anon, authenticated
  using (bucket_id = 'observations' and storage.allow_only_operation('object.get_authenticated') and public.wg_photo_visible(name));
create policy wg_photo_auteur on storage.objects for select to authenticated
  using (bucket_id = 'observations' and owner_id = (select auth.uid()::text));
create policy wg_photo_depot on storage.objects for insert to authenticated
  with check (bucket_id = 'observations' and name ~ '^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}\.jpg$' and public.wg_photo_depot());
create policy wg_photo_suppression on storage.objects for delete to authenticated
  using (bucket_id = 'observations' and owner_id = (select auth.uid()::text));

------------------------------------------------------------------------------------------------ droits

-- Supabase donne par défaut l'exécution des fonctions à tous : tout est retiré, puis accordé fonction par fonction.
revoke all on all functions in schema wg from public;
revoke all on all tables in schema wg from public;
do $$ declare f record; lecture text[] := array['wg_carte', 'wg_regle', 'wg_photo_visible']; ecran_absent text[] := array['wg_moderation_file', 'wg_moderer']; begin
  for f in select p.oid::regprocedure as sig, p.proname from pg_proc p join pg_namespace n on n.oid = p.pronamespace where n.nspname = 'public' and p.proname like 'wg\_%' loop
    execute format('revoke all on function %s from public, anon, authenticated', f.sig);
    -- Modération : fermée tant que l'appli n'a pas d'écran pour elle (décisions dans l'éditeur SQL, voir README).
    if f.proname = any (ecran_absent) then continue; end if;
    execute format('grant execute on function %s to authenticated', f.sig);
    if f.proname = any (lecture) then execute format('grant execute on function %s to anon', f.sig); end if;
  end loop;
end $$;
