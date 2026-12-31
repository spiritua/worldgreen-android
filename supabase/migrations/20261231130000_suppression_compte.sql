-- WorldGreen : suppression de compte complétée. PROPOSITION, PAS ENCORE APPLIQUÉE au projet réel.
--
-- La suppression depuis l'appli existe déjà (public.wg_supprimer_compte, migration « communaute »). Cette migration ajoute :
--   1. l'effacement des lignes du journal de connexion de Supabase (e-mail, adresse IP) qui parlent du compte ;
--   2. la suppression à la demande, pour une personne qui n'a plus l'appli (page « Supprimer mon compte »). SQL seulement ;
--   3. une durée pour le journal de modération, qui n'en avait pas : 12 mois, à confirmer par le responsable.
-- Compatible avec la migration « signalements », appliquée ou non : son déclencheur transforme la suppression du compte en
-- demande de suppression des signalements.

-- Commun aux deux chemins. Les fichiers photo passent par l'API Storage : tant qu'il en reste, rien n'est supprimé.
create function wg.effacer_compte(p_compte uuid) returns void language plpgsql set search_path = '' as $$
begin
  if exists (select 1 from storage.objects where owner_id = p_compte::text) then perform wg.refus('WG_PHOTOS_RESTANTES'); end if;
  -- Table de Supabase : absente, ou fermée un jour, elle ne doit pas empêcher la suppression du compte.
  if to_regclass('auth.audit_log_entries') is not null then
    begin
      execute 'delete from auth.audit_log_entries where payload ->> ''actor_id'' = $1 or payload -> ''traits'' ->> ''user_id'' = $1' using p_compte::text;
    exception when insufficient_privilege or undefined_column then raise warning 'journal de connexion non effacé : %', sqlerrm;
    end;
  end if;
  delete from auth.users where id = p_compte;
end $$;

create or replace function public.wg_supprimer_compte() returns void language plpgsql security definer set search_path = '' as $$
begin perform wg.effacer_compte(wg.connecte()); end $$;

-- Demande reçue par e-mail, à traiter dans l'éditeur SQL après avoir vérifié qu'elle vient bien de l'adresse du compte :
--   select wg.supprimer_sur_demande('adresse');          -- montre ce qui serait effacé, et les photos à effacer dans Storage
--   select wg.supprimer_sur_demande('adresse', true);    -- efface, définitivement
create function wg.supprimer_sur_demande(p_email text, p_confirmer boolean default false) returns jsonb language plpgsql set search_path = '' as $$
declare ids uuid[]; u uuid; r jsonb;
begin
  select array_agg(id) into ids from auth.users where lower(email) = lower(trim(p_email));
  if ids is null then return jsonb_build_object('trouve', false); end if;
  if cardinality(ids) > 1 then raise exception 'plusieurs comptes ont cette adresse : à examiner à la main'; end if;
  u := ids[1];
  r := jsonb_build_object('trouve', true,
    'observations', (select count(*) from wg.observations where auteur = u),
    'photos_a_effacer', (select coalesce(jsonb_agg(bucket_id || '/' || name order by name), '[]') from storage.objects where owner_id = u::text));
  if coalesce(p_confirmer, false) then perform wg.effacer_compte(u); end if;
  return r || jsonb_build_object('efface', coalesce(p_confirmer, false));
end $$;

create function wg.purger_moderation() returns void language sql set search_path = '' as $$
  delete from wg.journal_moderation where le < now() - interval '12 months'
$$;

-- Aucune de ces fonctions n'est ouverte à l'appli. Les droits de public.wg_supprimer_compte sont inchangés.
revoke all on function wg.effacer_compte(uuid), wg.supprimer_sur_demande(text, boolean), wg.purger_moderation() from public;

do $$ begin
  if to_regnamespace('cron') is not null then execute $q$select cron.schedule('worldgreen-moderation-purge', '37 3 * * *', 'select wg.purger_moderation()')$q$; end if;
end $$;
