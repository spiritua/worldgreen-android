-- Vraies réponses de GBIF (téléchargées par la CI) lues par le serveur. dossier : une ligne « nom<TAB>code<TAB>match<TAB>code<TAB>uicn » par espèce.
begin;
create temp table g (nom text, c1 int, m text, c2 int, u text);
\set commande 'cat ' :dossier '/reponses.tsv'
\set contenu `:commande`
insert into g select x[1], x[2]::int, x[3], x[4]::int, x[5] from string_to_table(:'contenu', E'\n') l, regexp_split_to_array(l, E'\t') x where l <> '';
do $$ declare r record; q bigint; begin
  for r in select * from g loop
    insert into wg.statuts_uicn (nom, etape) values (r.nom, 'attente');
    perform wg.avancer_statut(r.nom); insert into net._http_response (id, status_code, content) select requete, r.c1, r.m from wg.statuts_uicn where nom = r.nom;
    perform wg.avancer_statut(r.nom); insert into net._http_response (id, status_code, content) select requete, r.c2, r.u from wg.statuts_uicn where nom = r.nom;
    perform wg.avancer_statut(r.nom);
  end loop;
end $$;
select s.nom, s.code, s.lu_le is not null as lue, s.gbif_espece, s.gbif_famille, r.* from wg.statuts_uicn s, wg.regle(s.nom) r order by 1;
do $$ begin if exists (select 1 from wg.statuts_uicn where lu_le is null) then raise exception 'réponse de GBIF non comprise'; end if; end $$;
rollback;
