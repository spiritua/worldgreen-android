-- GÉNÉRÉ par supabase/scripts/generer.py. Ne pas modifier à la main.
-- Catalogue des noms acceptés : World Checklist of Vascular Plants (WCVP), Royal Botanic Gardens, Kew — CC BY 4.0.
--
-- Les noms ne sont pas dans ce fichier (trop gros) : la base télécharge elle-même les lots publiés dans le dépôt public et
-- n'accepte que ceux dont l'empreinte SHA-256 est écrite ici. Tant qu'un lot manque, tout ajout est refusé avec
-- « WG_INDISPONIBLE » et l'appli garde le brouillon. Suivi : select * from wg.lots_catalogue;

insert into wg.lots_catalogue (lot, fichier, sha256, octets, especes) values
@@LOTS@@;

-- Charge un lot dont on fournit le texte (pg_net, ou psql : scripts/appliquer.sh).
create function wg.charger_lot(p_lot int, p_texte text) returns void language plpgsql set search_path = '' as $$
declare l wg.lots_catalogue; n int;
begin
  select * into l from wg.lots_catalogue where lot = p_lot for update;
  if l.lot is null or p_texte is null or encode(sha256(convert_to(p_texte, 'UTF8')), 'hex') <> l.sha256 then
    raise exception 'lot % : empreinte différente de celle attendue', p_lot;
  end if;
  delete from wg.genres where lot = p_lot;
  insert into wg.genres (genre, famille, especes, lot)
    select split_part(x, E'\t', 1), split_part(x, E'\t', 2), split_part(x, E'\t', 3), p_lot from string_to_table(p_texte, E'\n') x where x <> '';
  select coalesce(sum(length(especes) - length(replace(especes, ';', '')) + 1), 0) into n from wg.genres where lot = p_lot;
  if n <> l.especes then raise exception 'lot % : % espèces au lieu de %', p_lot, n, l.especes; end if;
  update wg.lots_catalogue set charge_le = now(), requete = null where lot = p_lot;
end $$;

-- Une étape : charge les lots reçus et (re)demande les manquants. Appelée chaque minute par la tâche de fond.
create function wg.avancer_catalogue() returns void language plpgsql set search_path = '' as $$
declare l wg.lots_catalogue; rep record;
begin
  if to_regnamespace('net') is null then return; end if;
  for l in select * from wg.lots_catalogue where charge_le is null order by lot for update skip locked loop
    if l.requete is not null then
      execute 'select id, status_code, content from net._http_response where id = $1' into rep using l.requete;
      if rep.id is null and l.demande_le > now() - interval '3 minutes' then continue; end if;
      if rep.status_code = 200 then
        begin perform wg.charger_lot(l.lot, rep.content); continue;
        exception when others then raise warning '%', sqlerrm; end;
      end if;
    end if;
    update wg.lots_catalogue set demande_le = now(), requete = wg.envoyer('@@ADRESSE@@' || l.fichier, 60000) where lot = l.lot;
  end loop;
end $$;

-- Tâche de fond : catalogue, lectures UICN en attente, relecture tous les 90 jours des espèces publiées, purge du compteur.
create function wg.tache_de_fond() returns void language plpgsql set search_path = '' as $$
begin
  if not wg.catalogue_pret() then perform wg.avancer_catalogue(); end if;
  update wg.statuts_uicn s set etape = 'attente', prochain_essai = now()
    where etape is null and lu_le < now() - interval '90 days' and exists (select 1 from wg.observations o where o.nom = s.nom);
  perform wg.avancer_statut(nom) from (select nom from wg.statuts_uicn where etape in ('nom', 'categorie')
    or (etape = 'attente' and prochain_essai <= now()) order by prochain_essai limit 25) x;
  delete from wg.actions where le < now() - interval '7 days';
end $$;

revoke all on all functions in schema wg from public;

do $$ begin
  if to_regnamespace('cron') is not null then execute $q$select cron.schedule('worldgreen-communaute', '* * * * *', 'select wg.tache_de_fond()')$q$; end if;
end $$;

select wg.avancer_catalogue(); -- premières demandes, envoyées à la validation de cette migration
