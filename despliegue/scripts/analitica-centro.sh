#!/usr/bin/env bash
# El usuario de SOLO LECTURA de la analítica del centro y sus permisos (backend 4.22), en el clúster de base del
# centro. ms-central no puede crear roles, así que lo hace este script, y repite los permisos por si una migración
# agregó vistas. Se ejecuta en el nodo PRINCIPAL (Patroni dice cuál es). Idempotente.
set -euo pipefail
cd "$(dirname "$0")/.."
source scripts/vm.sh
db="$(nodo_db)"
principal="$(en_vm "$db" 'sudo -u postgres patronictl -c /etc/patroni/config.yml list -f json' | jq -r '.[] | select(.Role == "Leader").Host')"
[[ -n "$principal" ]] || { echo "el clúster no tiene principal ahora" >&2; exit 1; }
en_vm "$principal" 'sudo -u postgres psql -d grifo_central -v ON_ERROR_STOP=1 -q' <<'SQL' >/dev/null
GRANT grifo_analitica_centro TO grifo_analitica_centro_app;
GRANT CONNECT ON DATABASE grifo_central TO grifo_analitica_centro_app;
GRANT USAGE ON SCHEMA analitica TO grifo_analitica_centro;
GRANT SELECT ON ALL TABLES IN SCHEMA analitica TO grifo_analitica_centro;
SQL
echo "permisos de la analítica del centro al día (principal: $principal)"
