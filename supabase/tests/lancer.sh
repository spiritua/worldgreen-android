#!/usr/bin/env bash
# Crée une base neuve, y applique les migrations et lance tous les tests. ADMIN_URL : superutilisateur d'un Postgres + PostGIS.
set -euo pipefail
cd "$(dirname "$0")"
: "${ADMIN_URL:=postgresql://postgres@localhost:5432/postgres}"
B=wg_test_$$
psql "$ADMIN_URL" -X -q -c "create database $B encoding 'UTF8' template template0"
trap 'psql "$ADMIN_URL" -X -q -c "drop database if exists $B with (force)" -c "drop owned by anon, authenticated, service_role, admin_projet cascade" -c "drop role if exists admin_projet, anon, authenticated, service_role"' EXIT
SU=$(python3 -c "import sys,urllib.parse as u; p=u.urlsplit(sys.argv[1]); print(u.urlunsplit(p._replace(path='/'+sys.argv[2])))" "$ADMIN_URL" "$B")
AP=$(python3 -c "import sys,urllib.parse as u; p=u.urlsplit(sys.argv[1]); print(u.urlunsplit(p._replace(netloc='admin_projet:local@'+p.netloc.split('@')[-1])))" "$SU")
psql "$SU" -X -q -v ON_ERROR_STOP=1 -f 00_supabase_local.sql
BASE_URL="$AP" ../scripts/appliquer.sh
[ -n "${SEUL_MIGRATIONS:-}" ] && exit 0
for t in [1-9]*.sql; do echo "== $t"; psql "$AP" -X -q -v ON_ERROR_STOP=1 -o /dev/null -f "$t" 2>&1 | sed -E 's/^psql:[^ ]+ (NOTICE|INFO): +//'; done
if [ -n "${REPONSES_GBIF:-}" ]; then echo "== réponses réelles de GBIF"; psql "$AP" -X -v ON_ERROR_STOP=1 -v dossier="$REPONSES_GBIF" -f gbif_reel.sql; fi
echo "TOUS LES TESTS SERVEUR PASSENT"
