#!/usr/bin/env bash
# Base jetable, avec toutes les migrations de la branche. Une observation avec photo est déjà publiée pour « ana ».
set -euo pipefail
export PGPASSWORD=local
docker run -d --name pg -e POSTGRES_PASSWORD=local -p 5432:5432 postgis/postgis:17-3.5 >/dev/null
for i in $(seq 60); do psql -h localhost -U postgres -Atc 'select 1' >/dev/null 2>&1 && sleep 3 && psql -h localhost -U postgres -Atc 'select 1' && break; sleep 2; done
psql -h localhost -U postgres -X -q -c "create database essai encoding 'UTF8' template template0"
psql -h localhost -U postgres -d essai -X -q -v ON_ERROR_STOP=1 -f supabase/tests/00_supabase_local.sql
BASE_URL=postgresql://admin_projet:local@localhost:5432/essai supabase/scripts/appliquer.sh
psql -h localhost -U postgres -d essai -X -q -v ON_ERROR_STOP=1 <<'S'
insert into auth.users (id, email) values ('00000000-0000-4000-8000-00000000000a', 'ana@exemple.org'), ('00000000-0000-4000-8000-00000000000e', 'eve@exemple.org');
insert into wg.profils values ('00000000-0000-4000-8000-00000000000a', 'Botaniste ana', 1);
insert into storage.objects (bucket_id, name, owner_id) select 'observations', n || '.jpg', '00000000-0000-4000-8000-00000000000a' from unnest(array['11111111-1111-1111-1111-111111111111', '22222222-2222-2222-2222-222222222222']) n;
insert into wg.statuts_uicn (nom, code, lu_le) values ('Moringa oleifera', 'LC', now()), ('Mangifera indica', 'LC', now());
insert into wg.observations (id, auteur, id_client, nom, famille, mois, genre, photo, approximative, cree_le) values
  ('aaaaaaaa-0000-4000-8000-000000000001', '00000000-0000-4000-8000-00000000000a', gen_random_uuid(), 'Moringa oleifera', 'Moringaceae', '2026-05-01', 'cultivee', '11111111-1111-1111-1111-111111111111.jpg', false, now()),
  ('aaaaaaaa-0000-4000-8000-000000000002', '00000000-0000-4000-8000-00000000000a', gen_random_uuid(), 'Mangifera indica', 'Anacardiaceae', '2026-05-01', 'cultivee', '22222222-2222-2222-2222-222222222222.jpg', false, now() - interval '1 day');
insert into wg.positions_privees select id, extensions.st_setsrid(extensions.st_makepoint(9.7, 4.05), 4326), 8, '2026-05-12' from wg.observations;
select wg.publier(id) from wg.observations;
S
docker run -d --name rest --network host -e PGRST_DB_URI=postgresql://postgres:local@127.0.0.1:5432/essai -e PGRST_DB_SCHEMAS=public -e PGRST_DB_ANON_ROLE=anon \
  -e PGRST_JWT_SECRET=secret-jetable-de-l-essai-sur-emulateur-0123456789 postgrest/postgrest:v13.0.5 >/dev/null
nohup python3 essai/serveur.py > /tmp/serveur.log 2>&1 &
for i in $(seq 30); do curl -sf http://127.0.0.1:8000/auth/v1/settings && curl -s http://127.0.0.1:3000/ >/dev/null && break; sleep 2; done; echo
