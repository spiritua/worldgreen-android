-- Suppression du compte : depuis l'appli, sur demande par e-mail, et durée du journal de modération.
begin;
select t.par(n, format('select public.wg_definir_profil(%L, 1)', 'Jardinier ' || n)) from unnest(array['ana', 'bob']) n;
create function t.id(p text) returns uuid language sql as $$ select id from t.comptes where nom = p $$;
insert into wg.observations (auteur, id_client, nom, famille, mois, genre, approximative)
  select t.id(n), gen_random_uuid(), 'Moringa oleifera', 'Moringaceae', '2026-05-01', 'sauvage', false from unnest(array['ana', 'bob']) n;
insert into auth.audit_log_entries (id, payload, ip_address) values
  (gen_random_uuid(), json_build_object('actor_id', t.id('ana'), 'actor_username', 'ana@gmail.com'), '192.0.2.1'),
  (gen_random_uuid(), json_build_object('actor_id', t.id('bob'), 'actor_username', 'bob@gmail.com'), '192.0.2.2');

select t.par('ana', 'select public.wg_supprimer_compte()');
select t.vrai(not exists (select 1 from auth.users where id = t.id('ana')) and not exists (select 1 from auth.audit_log_entries where payload ->> 'actor_id' = t.id('ana')::text),
  'compte et journal de connexion effacés depuis l''appli');
select t.vrai(exists (select 1 from auth.users where id = t.id('bob')) and (select count(*) from auth.audit_log_entries) = 1, 'les autres comptes ne changent pas');

select t.vrai((wg.supprimer_sur_demande('inconnu@gmail.com', true) ->> 'trouve') = 'false', 'adresse inconnue : rien');
select t.vrai((wg.supprimer_sur_demande(' BOB@gmail.com ') ->> 'observations') = '1' and exists (select 1 from auth.users where id = t.id('bob')), 'sans confirmation : aperçu seulement');
insert into storage.objects (bucket_id, name, owner_id) values ('observations', '22222222-2222-2222-2222-222222222222.jpg', t.id('bob')::text);
select t.vrai(wg.supprimer_sur_demande('bob@gmail.com') -> 'photos_a_effacer' = '["observations/22222222-2222-2222-2222-222222222222.jpg"]', 'photos à effacer listées');
do $$ declare m text; begin begin perform wg.supprimer_sur_demande('bob@gmail.com', true); exception when others then m := sqlerrm; end;
  perform t.vrai(m = 'WG_PHOTOS_RESTANTES' and exists (select 1 from auth.users where id = t.id('bob')), 'refus tant qu''une photo reste'); end $$;
delete from storage.objects where owner_id = t.id('bob')::text;
select t.vrai((wg.supprimer_sur_demande('bob@gmail.com', true) ->> 'efface') = 'true', 'effacement annoncé');
select t.vrai(not exists (select 1 from auth.users where id = t.id('bob'))
  and not exists (select 1 from wg.observations where auteur = t.id('bob')), 'suppression sur demande');

select t.refuse(n, 'select wg.supprimer_sur_demande(''chloe@gmail.com'', true)::text', 'permission denied%') from unnest(array[null, 'chloe']) n;
select t.refuse('chloe', format('select wg.effacer_compte(%L)::text', t.id('dan')), 'permission denied%');
select t.refuse(null, 'select public.wg_supprimer_compte()::text', 'permission denied%');

insert into wg.journal_moderation (observation, decision, le) values (gen_random_uuid(), 'retirer', now() - interval '13 months'), (gen_random_uuid(), 'retirer', now() - interval '11 months');
select wg.purger_moderation();
select t.vrai((select min(le) > now() - interval '12 months' and bool_or(le < now() - interval '10 months') from wg.journal_moderation), 'journal de modération : 12 mois');
rollback;
