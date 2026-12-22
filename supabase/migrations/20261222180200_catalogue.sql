-- GÉNÉRÉ par supabase/scripts/generer.py. Ne pas modifier à la main.
-- Catalogue des noms acceptés : World Checklist of Vascular Plants (WCVP), Royal Botanic Gardens, Kew — CC BY 4.0.
--
-- Les noms ne sont pas dans ce fichier (trop gros) : la base télécharge elle-même les lots publiés dans le dépôt public et
-- n'accepte que ceux dont l'empreinte SHA-256 est écrite ici. Tant qu'un lot manque, tout ajout est refusé avec
-- « WG_INDISPONIBLE » et l'appli garde le brouillon. Suivi : select * from wg.lots_catalogue;

insert into wg.lots_catalogue (lot, fichier, sha256, octets, especes) values
  (1, 'lot-01.txt', 'b6053746499136d33f3149fb0467c312454f59ead69dcf44c37539a1ee4e5672', 864919, 32279),
  (2, 'lot-02.txt', 'a07444d9f355911065df5c8af4f96b94f38fda79db49fc919e06ec457b3f7ec8', 881803, 33782),
  (3, 'lot-03.txt', '40dc11168f8830c040c3309ceebd2f4c0bc0e57b887c333c4223270d12d37683', 899125, 32538),
  (4, 'lot-04.txt', 'edb29edf1612656e31ba9d5e47c119ce0700813cc1df9318ebdd26dadbdd453a', 897003, 34307),
  (5, 'lot-05.txt', '3d15aa8563c3f7e6eacfdd140c45c9630308159edf4d83c2941e4abf72b2eaa6', 899882, 31512),
  (6, 'lot-06.txt', '63b04b4f3b0eb92a4fc4f9e52bfe5ac690fa5bad23b0b0136e9be3fbe3014be6', 895393, 34928),
  (7, 'lot-07.txt', 'aab53e7d16421bee13f59327e930240f7a44cfb4742d7c8b7d2081ca0aa9c340', 899998, 30656),
  (8, 'lot-08.txt', '406e5976e9b251b69eeaba87bf0239ce09321dd70f6af70d8e5f9cad87938e6d', 892009, 31740),
  (9, 'lot-09.txt', '1228f5c138150eef61b5ed57328481b8fe0f00ca11be1cea03363a8028a49221', 895660, 33499),
  (10, 'lot-10.txt', 'c1e30cd55b2655f6815114f17c2d52f795b27bfeab06fd2152e5a70ba55bab3e', 898407, 34070),
  (11, 'lot-11.txt', 'cf6ed4d30b5a8a68ca9f7feaa1592b785cf4a197fc097c1416ecd29d7861f540', 899899, 33119),
  (12, 'lot-12.txt', 'd344c5c0a26fce1d7dd2fe8dd3054789d4d801fccd3a08a18dade4b7d5874655', 106160, 3376);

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
    update wg.lots_catalogue set demande_le = now(), requete = wg.envoyer('https://raw.githubusercontent.com/spiritua/worldgreen-android/main/supabase/catalogue/' || l.fichier, 60000) where lot = l.lot;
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
