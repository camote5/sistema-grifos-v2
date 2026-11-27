#!/usr/bin/env bash
# Devuelve las sedes de prueba al «banco limpio» (la copia guardada en cada máquina antes de las pruebas): borra todo
# lo que vendieron las pruebas, en la sede Y en el centro, y deja que la sede vuelva a enviar su estado.
#   ./reset-demo.sh            → E01 y E02          ./reset-demo.sh e02   → solo una
# BORRA DATOS: todo lo ocurrido en esas sedes después de la copia limpia. No toca E03 ni las cuentas del centro.
# Necesita el acceso por SSH a las máquinas de la demo (/proyectos/despliegue/scripts/vm.sh).
set -euo pipefail
cd "$(dirname "$0")"
source "${DESPLIEGUE:-/proyectos/despliegue}/scripts/vm.sh"
inicio=$(date +%s)

declare -A IP=([e01]=10.10.50.11 [e02]=10.10.50.12) PREFIJO=([e01]=demo [e02]=e02)
sedes=("${@:-e01 e02}"); [[ $# -eq 0 ]] && sedes=(e01 e02)

db="$(nodo_db)"
principal="$(en_vm "$db" 'sudo -u postgres patronictl -c /etc/patroni/config.yml list -f json' </dev/null | jq -r '.[] | select(.Role == "Leader").Host')"

reiniciar() {   # $1 sede
    local sede="$1" ip="${IP[$1]}" p="${PREFIJO[$1]}" codigo="${1^^}"
    en_vm "$ip" "set -e
        test -f /srv/grifo/copia-limpia.dump
        docker stop grifo_${p}_api grifo_${p}_analitica grifo_${p}_ia >/dev/null
        docker cp /srv/grifo/copia-limpia.dump grifo_${p}_db:/tmp/limpia.dump
        docker exec grifo_${p}_db psql -U grifo -d postgres -q -c 'DROP DATABASE grifo_v2 WITH (FORCE)' -c 'CREATE DATABASE grifo_v2 OWNER grifo'
        docker exec grifo_${p}_db pg_restore -U grifo -d grifo_v2 --no-owner /tmp/limpia.dump
        docker exec -u root grifo_${p}_db rm -f /tmp/limpia.dump
        # la sede volverá a enviar al centro todo su estado, desde cero
        docker exec grifo_${p}_db psql -U grifo -d grifo_v2 -q -c 'DELETE FROM evento_salida' -c 'UPDATE sincronizacion_central SET carga_inicial_en = NULL, lote = 0'" </dev/null
    # su copia en el centro: fuera
    en_vm "$principal" "sudo -u postgres psql -d grifo_central -q -v ON_ERROR_STOP=1" <<SQL
DO \$\$
DECLARE t text; s smallint := (SELECT id FROM sede WHERE codigo = '$codigo');
BEGIN
    FOR t IN SELECT table_name FROM information_schema.tables WHERE table_schema = 'consolidado' LOOP
        EXECUTE format('DELETE FROM consolidado.%I WHERE sede_id = \$1', t) USING s;
    END LOOP;
    UPDATE sede SET ultimo_lote = NULL, ultimo_lote_en = NULL, filas_recibidas = 0 WHERE id = s;
END \$\$;
SQL
    en_vm "$ip" "docker start grifo_${p}_api grifo_${p}_analitica grifo_${p}_ia >/dev/null" </dev/null
    rm -f ".estado/turnos-$sede.json"   # los turnos abiertos durante las pruebas ya no existen
}

for sede in "${sedes[@]}"; do reiniciar "$sede" & done
wait
for sede in "${sedes[@]}"; do   # hasta que la sede atienda de nuevo
    for _ in $(seq 1 60); do
        curl -fsS -m 3 -o /dev/null "http://${IP[$sede]}:8088/api/v1/auth/jwks" 2>/dev/null && break
        sleep 1
    done
done
echo "Sedes ${sedes[*]} en su banco limpio y atendiendo: $(( $(date +%s) - inicio )) s. El centro recibe su estado en los segundos siguientes."
