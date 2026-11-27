#!/usr/bin/env bash
# Corre algo de las pruebas dentro del contenedor de Locust, con acceso a la red de las máquinas.
#   ./correr.sh locust <nombre> <usuarios> <por-segundo> <duración> [opciones de locust]   → salidas/<nombre>*
#   ./correr.sh python rafaga.py e01 20
# Las credenciales de los administradores salen del entorno: ADMIN_E01_USUARIO, ADMIN_E01_CLAVE, ADMIN_E02_…
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p salidas
# Mientras corre una prueba, el autodespliegue de la demo espera (toma el mismo candado): si recrea los servicios a
# mitad de una corrida, la corrida no vale. CANDADO vacío lo desactiva.
CANDADO="${CANDADO-/proyectos/despliegue/.autodespliegue.lock}"
if [[ -n "$CANDADO" && -e "$CANDADO" && -z "${CON_CANDADO:-}" ]]; then
    CON_CANDADO=1 exec flock "$CANDADO" "$0" "$@"
fi
base=(docker run --rm -i --network host --user "$(id -u):$(id -g)" -v "$PWD:/pruebas" -w /pruebas
      -e SEDES="${SEDES:-e01,e02}" -e REUSAR_TURNOS="${REUSAR_TURNOS:-si}" -e DOMINIO="${DOMINIO:-}" -e ADMIN_E01_USUARIO -e ADMIN_E01_CLAVE -e ADMIN_E02_USUARIO -e ADMIN_E02_CLAVE
      -e HOME=/tmp)
if [[ "$1" == locust ]]; then
    nombre="$2"; usuarios="$3"; ritmo="$4"; duracion="$5"; shift 5
    "${base[@]}" locustio/locust:2.32.4 -f locustfile.py --headless -u "$usuarios" -r "$ritmo" -t "$duracion" \
        --csv "salidas/$nombre" --csv-full-history --html "salidas/$nombre.html" --only-summary "$@"
else
    "${base[@]}" --entrypoint "$1" locustio/locust:2.32.4 "${@:2}"
fi
