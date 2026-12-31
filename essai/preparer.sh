#!/usr/bin/env bash
# Base jetable sans la migration des signalements (rangée à part) : l'essai commence comme le vrai projet aujourd'hui.
set -euo pipefail
export PGPASSWORD=local
docker run -d --name pg -e POSTGRES_PASSWORD=local -p 5432:5432 postgis/postgis:17-3.5 >/dev/null
for i in $(seq 60); do psql -h localhost -U postgres -Atc 'select 1' >/dev/null 2>&1 && sleep 3 && psql -h localhost -U postgres -Atc 'select 1' && break; sleep 2; done
psql -h localhost -U postgres -X -q -c "create database essai encoding 'UTF8' template template0"
psql -h localhost -U postgres -d essai -X -q -v ON_ERROR_STOP=1 -f supabase/tests/00_supabase_local.sql
mkdir -p /tmp/migration; mv supabase/migrations/20261231120000_signalements.sql /tmp/migration/
BASE_URL=postgresql://admin_projet:local@localhost:5432/essai supabase/scripts/appliquer.sh
psql -h localhost -U postgres -d essai -X -q -c "insert into auth.users (id, email) values ('00000000-0000-4000-8000-00000000000a', 'ana@exemple.org'), ('00000000-0000-4000-8000-00000000000e', 'eve@exemple.org')"
docker run -d --name rest --network host -e PGRST_DB_URI=postgresql://postgres:local@127.0.0.1:5432/essai -e PGRST_DB_SCHEMAS=public -e PGRST_DB_ANON_ROLE=anon \
  -e PGRST_JWT_SECRET=secret-jetable-de-l-essai-sur-emulateur-0123456789 postgrest/postgrest:v13.0.5 >/dev/null
nohup python3 essai/serveur.py > /tmp/serveur.log 2>&1 &
for i in $(seq 30); do curl -sf http://127.0.0.1:8000/auth/v1/settings && curl -s http://127.0.0.1:3000/ >/dev/null && break; sleep 2; done
echo; curl -s -X POST -H 'Content-Type: application/json' -d '{}' http://127.0.0.1:8000/rest/v1/rpc/wg_sig_etat; echo
