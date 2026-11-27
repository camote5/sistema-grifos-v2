#!/usr/bin/env bash
# (Dentro de la máquina de una sede.) Crea o actualiza el usuario de solo lectura de la analítica de la sede.
set -euo pipefail
cd /srv/grifo
celda="$(grep "^GRIFO_CELDA=" .env | cut -d= -f2- || true)"; celda="${celda:-demo}"
clave="$(grep '^GRIFO_ANALITICA_DB_PASSWORD=' .env | cut -d= -f2-)"
[[ -n "$clave" ]] || { echo "falta GRIFO_ANALITICA_DB_PASSWORD" >&2; exit 1; }
docker exec -i "grifo_${celda}_db" psql -U grifo -d grifo_v2 -v ON_ERROR_STOP=1 -q -v clave="$clave" <<'SQL' >/dev/null
SELECT format('CREATE ROLE grifo_analitica_app LOGIN PASSWORD %L IN ROLE grifo_analitica', :'clave')
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'grifo_analitica_app') \gexec
SELECT format('ALTER ROLE grifo_analitica_app PASSWORD %L', :'clave') \gexec
ALTER ROLE grifo_analitica_app SET default_transaction_read_only = on;
SQL
