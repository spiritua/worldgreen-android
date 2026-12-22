#!/usr/bin/env bash
# Applique les migrations dans l'ordre puis charge le catalogue, avec psql. Utilisé par la CI ; possible aussi sur un vrai
# projet si pg_net est indisponible. Usage : BASE_URL='postgresql://…' supabase/scripts/appliquer.sh
set -euo pipefail
cd "$(dirname "$0")/.."
sql() { psql "$BASE_URL" -X -q -v ON_ERROR_STOP=1 "$@"; }
for m in migrations/*.sql; do echo "→ $m ($(stat -c %s "$m") octets)"; sql -1 -o /dev/null -f "$m"; done
for l in catalogue/lot-*.txt; do
  n=$(basename "$l" .txt); n=$((10#${n#lot-}))
  { printf 'begin; create temp table t (x text) on commit drop;\ncopy t from stdin with (format csv, delimiter E'"'\\\\x01'"', quote E'"'\\\\x02'"');\n'; cat "$l"; printf '\\.\n'
    printf "select wg.charger_lot(%d, (select string_agg(x, E'\\\\n' order by ctid) || E'\\\\n' from t)); commit;\n" "$n"; } | sql -o /dev/null
done
sql -At -c "select 'catalogue prêt : ' || wg.catalogue_pret() || ', ' || sum(especes) || ' espèces, ' || pg_size_pretty(pg_total_relation_size('wg.genres')) from wg.lots_catalogue"
