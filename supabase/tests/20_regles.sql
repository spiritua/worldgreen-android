-- Grille, noms, règle de localisation, lecture UICN.
begin;
create temp table m (lat float8, lon float8, echelle int, clat float8, clon float8, r float8);
\copy m from 'mailles.csv' csv header
select t.vrai((select count(*) > 800 from m) and not exists (select 1 from m, wg.maille(m.lat, m.lon, m.echelle) x
  where abs(x.lat - clat) > 2e-6 or abs(x.lon - clon) > 2e-6 or abs(x.rayon_m - r) > .2), 'maille identique à BlurGrid (mêmes vecteurs que Kotlin)');
select t.vrai(not exists (select 1 from m a, wg.maille(a.lat, a.lon, 10) p, wg.maille(p.lat, p.lon, 1) x, wg.maille(a.lat, a.lon, 1) y where x is distinct from y), 'la maille de 1 km est emboîtée dans la maille de floutage');

select t.vrai((select nom from wg.espece('moringa  OLEIFERA')) = 'Moringa oleifera', 'nom accepté reconnu');
select t.vrai((select nom from wg.espece('Citrus × limon')) = 'Citrus × limon' and (select nom from wg.espece('Citrus ×limon')) = 'Citrus × limon', 'hybride reconnu');
select t.vrai((select 'Acacia hostilis' = any (synonymes) or 'Mimosa hostilis' = any (synonymes) from wg.espece('Mimosa tenuiflora')), 'synonymes lus');
select t.vrai(bool_and((select nom from wg.espece(n)) is null), 'refusé : ' || string_agg(n, ', ')) from unnest(array['Moringa', 'Moringa pterygosperma', 'Plantus inventus', '', 'Moringa oleifera Lam.', 'Taraxacum sect. Taraxacum']) n;

select t.vrai(bool_and(wg.nom_interdit(n)), 'interdites, synonymes compris') from unnest(array['Cannabis sativa', 'CANNABIS indica Lam.', 'Papaver somniferum L.', 'Papaver somniferum subsp. setigerum',
  'Erythroxylum coca var. ipadu', 'Catha edulis', 'Celastrus edulis', 'Mimosa hostilis', 'Mimosa tenuiflora', 'Trichocereus pachanoi', 'Tabernanthe manii', '× Cannabis sativa', 'Iboga vateriana', 'Anhalonium lewinii', 'Lophophora']) n;
select t.vrai(not bool_or(wg.nom_interdit(n)), 'espèces proches permises') from unnest(array['Papaver rhoeas', 'Salvia officinalis', 'Mimosa pudica', 'Psychotria elata', 'Moringa oleifera']) n;
select t.vrai(not exists (select 1 from wg.taxons_interdits i join wg.taxons_interdits g on g.rang = 'genre' and i.rang = 'espece' and split_part(i.cle, ' ', 1) = 'papaver' and i.cle = 'papaver rhoeas'), 'un synonyme de variété n''interdit pas une autre espèce');

select t.vrai((select motif from wg.regle('Moringa oleifera')) = 'lecture', 'catégorie pas encore lue : floue en attendant');
do $$ declare c text; begin
  foreach c in array array['LC', 'DD', 'NE', null] loop
    perform t.gbif('Moringa oleifera', c); perform t.vrai((select regle from wg.regle('Moringa oleifera')) = 'exacte', 'position publiée pour ' || coalesce(c, 'aucune catégorie'));
  end loop;
  foreach c in array array['NT', 'VU', 'EN', 'CR', 'EW', 'EX'] loop
    perform t.gbif('Moringa oleifera', c); perform t.vrai((select regle || motif from wg.regle('Moringa oleifera')) = 'floue' || c, 'floutée pour ' || c);
  end loop;
end $$;
select t.gbif('Ophrys apifera', 'LC'), t.gbif('Prunus africana', 'LC'), t.gbif('Galanthus nivalis', 'LC');
select t.vrai(bool_and((select motif from wg.regle(n)) = 'protegee'), 'CITES floutée même classée LC') from unnest(array['Ophrys apifera', 'Prunus africana', 'Galanthus nivalis']) n;
select t.gbif('Urtica dioica', 'LC', 'Dactylorhiza fausse', 'Orchidaceae');
select t.vrai((select regle from wg.regle('Urtica dioica')) = 'floue', 'la famille donnée par GBIF compte aussi');
select t.gbif('Urtica urens', 'LC', 'Cannabis sativa');
select t.vrai((select regle from wg.regle('Urtica urens')) = 'interdite', 'le nom donné par GBIF compte aussi');

-- Pannes : jamais traduites en « aucune catégorie ».
create function t.panne(p_code int, p_corps text, p_erreur text) returns boolean language plpgsql as $$
begin
  update wg.statuts_uicn set etape = 'attente', lu_le = null, code = null, prochain_essai = now(), gbif_espece = null, gbif_famille = null where nom = 'Bellis perennis';
  perform wg.avancer_statut('Bellis perennis');
  insert into net._http_response (id, status_code, content, error_msg) select requete, p_code, p_corps, p_erreur from wg.statuts_uicn where nom = 'Bellis perennis';
  perform wg.avancer_statut('Bellis perennis');
  return (select lu_le is null and etape = 'attente' and prochain_essai > now() from wg.statuts_uicn where nom = 'Bellis perennis') and (select regle from wg.regle('Bellis perennis')) = 'floue';
end $$;
insert into wg.statuts_uicn (nom, etape) values ('Bellis perennis', 'attente');
select t.vrai(t.panne(500, 'x', null) and t.panne(429, '', null) and t.panne(null, null, 'Timeout') and t.panne(200, '<html>', null) and t.panne(200, '{}', null) and t.panne(200, '', null) and t.panne(302, '', null), 'panne de GBIF : reste floue, nouvel essai prévu');
-- Nom inconnu de GBIF : synonymes essayés, puis « aucune catégorie ».
update wg.statuts_uicn set prochain_essai = now() where nom = 'Bellis perennis';
do $$ declare i int; begin
  for i in 1..8 loop
    perform wg.avancer_statut('Bellis perennis');
    insert into net._http_response (id, status_code, content) select requete, 200, '{"matchType":"NONE"}' from wg.statuts_uicn where nom = 'Bellis perennis' and requete is not null and not exists (select 1 from net._http_response r where r.id = requete);
  end loop;
end $$;
select t.vrai((select lu_le is not null and code is null from wg.statuts_uicn where nom = 'Bellis perennis') and (select regle from wg.regle('Bellis perennis')) = 'exacte', 'absente de GBIF : aucune raison connue de flouter');
select t.vrai(wg.encoder_url('Citrus × limon') = 'Citrus%20%C3%97%20limon', 'nom encodé dans l''adresse');

select t.vrai(bool_and(not wg.texte_sur(n)), 'texte refusé') from unnest(array['48.8566, 2.3522', '48,8566', 'N 48° 51', 'https://x.fr', 'www.x.fr', 'moi@x.fr', '06 12 34 56 78', '8FW4V75V+8Q', E'a\tb']) n;
select t.vrai(bool_and(wg.texte_sur(n)), 'texte accepté') from unnest(array['', 'Au bord du chemin, 3 pieds.', 'Haute de 1,5 m en mai 2026', 'Fleurs blanches (12) & odeur d''ail', 'Troisième année']) n;
rollback;
