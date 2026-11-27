#!/usr/bin/env bash
# Despliegue continuo desde GitHub, como en un servidor real. Lo corre cron cada minuto:
#   * * * * * /proyectos/despliegue/scripts/autodesplegar.sh >> /proyectos/despliegue/logs/autodespliegue.log 2>&1
# Si la rama de GRIFO_RAMA (en .env) tiene commits nuevos: guarda las imágenes actuales, construye EN ESTE EQUIPO,
# respalda las bases, pasa las imágenes a cada máquina virtual (vm/maquinas.txt), reemplaza sus contenedores y espera
# a que estén sanos. Primero el centro, después las sedes una por una. Si la construcción falla,
# sigue la versión anterior; si la nueva no arranca sana, vuelve sola a la anterior.
# Manual: ./scripts/autodesplegar.sh --forzar   (vuelve a desplegar aunque no haya cambios)
set -euo pipefail
cd "$(dirname "$0")/.."
# Entre llaves: bash lee el script entero antes de ejecutarlo. Así puede correr desde codigo/despliegue/scripts aunque
# el propio despliegue cambie este archivo a mitad de camino.
{

exec 9>.autodespliegue.lock
flock -n 9 || exit 0  # ya hay un despliegue en curso

log() { echo "$(date '+%F %T') $*"; }
rama="$(grep '^GRIFO_RAMA=' .env | cut -d= -f2-)"
rama="${rama:-develop}"
forzar="${1:-}"
# Con GRIFO_CONFIG_DESDE_REPO=si cada máquina recibe su compose, su nginx y sus opciones desde codigo/despliegue/
# (README 8). Sin esa línea todo sigue como antes: se usa lo que ya está en /srv/grifo de cada máquina.
config_desde_repo="$(grep '^GRIFO_CONFIG_DESDE_REPO=' .env | cut -d= -f2- || true)"
# La llave privada de las claves cifradas (README 8): llave-secretos.txt en esta carpeta, u otra ruta en el .env.
llave_secretos="$(grep '^GRIFO_LLAVE_SECRETOS=' .env | cut -d= -f2- || true)"
[[ -n "$llave_secretos" ]] && export GRIFO_LLAVE_SECRETOS="$llave_secretos"

timeout 60 git -C codigo fetch -q --prune origin
nuevo="$(git -C codigo rev-parse "origin/$rama")"
desplegado="$(cat estado/desplegado 2>/dev/null || true)"
if [[ "$forzar" != "--forzar" ]]; then
    [[ "$nuevo" == "$desplegado" ]] && exit 0
    [[ "$nuevo" == "$(cat estado/fallido 2>/dev/null || true)" ]] && exit 0  # ya falló; espera otro commit
fi

anterior="$(git -C codigo rev-parse HEAD)"
log "== desplegando $rama: $(git -C codigo log --oneline -1 "$nuevo")"
git -C codigo checkout -q --detach "$nuevo"

source scripts/vm.sh
# Antes de construir y de tocar ninguna máquina: que todas las claves cifradas de esta versión se puedan descifrar.
if [[ "$config_desde_repo" == si ]] && ! comprobar_secretos codigo/despliegue; then
    log "!! las claves cifradas de esta versión no sirven: la demo sigue con $(git -C codigo log --oneline -1 "$anterior")"
    git -C codigo checkout -q --detach "$anterior"
    echo "$nuevo" > estado/fallido
    exit 1
fi
IMAGENES="grifo-demo-api grifo-demo-analitica grifo-demo-ia grifo-demo-nginx grifo-demo-precios grifo-demo-central"

# Respaldo de las imágenes actuales, para volver atrás sin reconstruir.
for imagen in $IMAGENES; do
    docker image inspect "$imagen:latest" >/dev/null 2>&1 && docker tag "$imagen:latest" "$imagen:anterior"
done

if ! { docker compose build --quiet api analitica ia nginx && docker compose -f compose.centro.yml build --quiet precios central; }; then
    log "!! la construcción falló: la demo sigue con $(git -C codigo log --oneline -1 "$anterior")"
    git -C codigo checkout -q --detach "$anterior"
    echo "$nuevo" > estado/fallido
    exit 1
fi

./scripts/respaldo.sh

# Pasa las imágenes a una máquina y levanta ahí sus servicios. Los nodos de la base no llevan nada de esto.
desplegar_en() {   # $1 ip  $2 tipo  $3 versión  $4 nombre
    local ip="$1" tipo="$2" version="$3" lista="" entorno=""
    [[ "$tipo" == db ]] && return 0
    for imagen in $(imagenes_de "$tipo"); do lista="$lista $imagen:latest"; done
    # shellcheck disable=SC2086
    docker save $lista | en_vm "$ip" 'docker load' >/dev/null
    [[ "$tipo" == app ]] || "${VM_SSH[@]}" "grifo@$ip" 'cat > /srv/grifo/estado/version.json' < estado/version.json
    if [[ "$config_desde_repo" == si ]]; then
        enviar_config "$ip" "$tipo" "$4" codigo/despliegue || { log "!! $4: la configuración del repositorio no se pudo aplicar"; return 1; }
        entorno="$(entorno_de_maquina)"
    fi
    en_vm "$ip" "cd /srv/grifo && GRIFO_VERSION=$version docker compose $entorno $(compose_de "$tipo") up -d --no-build --remove-orphans" >/dev/null 2>&1
    # Las dos máquinas de servicios se actualizan de a una: se espera a que esta quede sana antes de tocar la otra.
    if [[ "$tipo" == app ]]; then
        for _ in $(seq 1 40); do
            [[ "$(en_vm "$ip" "docker ps --filter health=healthy --format '{{.Names}}' | wc -l" </dev/null 2>/dev/null)" == 3 ]] && return 0
            sleep 5
        done
        log "!! $ip: sus servicios no quedaron sanos: $(en_vm "$ip" "docker ps -a --format '{{.Names}} {{.Status}}'" </dev/null 2>/dev/null | tr '\n' ';')"
        return 1
    fi
}

# Todo sano: cada máquina con sus servicios y el centro respondiendo por su entrada.
sano() {
    for _ in $(seq 1 36); do  # hasta 3 minutos: Flyway puede tardar si hay migraciones
        todo=si; motivo=""
        if db="$(nodo_db)"; then ./scripts/analitica-centro.sh >/dev/null 2>&1 || true; else todo=no; motivo="$motivo base-del-centro"; fi
        curl -fsS -m 5 -o /dev/null "$CENTRO/central/api/v1/auth/jwks" || { todo=no; motivo="$motivo central"; }
        curl -fsS -m 5 -o /dev/null "http://10.10.50.40:8082/actuator/health/readiness" || { todo=no; motivo="$motivo borde"; }
        while read -r nombre ip tipo prefijo; do
            case "$tipo" in
                app) [[ "$(en_vm "$ip" "docker ps --filter health=healthy --format '{{.Names}}' | wc -l" </dev/null 2>/dev/null)" == 3 ]] || { todo=no; motivo="$motivo $nombre"; } ;;
                celda)
                    en_vm "$ip" 'cd /srv/grifo && ./usuario-analitica.sh' >/dev/null 2>&1 </dev/null || true
                    curl -fsS -m 5 -o /dev/null "http://$ip:8088/" && curl -fsS -m 5 -o /dev/null "http://$ip:8088/api/v1/auth/jwks" || { todo=no; motivo="$motivo $nombre"; }
                    [[ "$(en_vm "$ip" "docker inspect -f '{{.State.Health.Status}}' grifo_${prefijo}_analitica" </dev/null 2>/dev/null)" == healthy ]] || { todo=no; motivo="$motivo $nombre-analitica"; } ;;
            esac
        done < <(maquinas)
        [[ "$todo" == si ]] && return 0
        sleep 5
    done
    log "!! sin responder sano:$motivo"
    return 1
}

escribir_version() {
    git -C codigo log -1 --format='%h%x00%s%x00%an%x00%cI' | RAMA="$rama" python3 -c '
import json, os, sys, datetime
commit, mensaje, autor, fecha = sys.stdin.read().rstrip("\n").split("\0")
print(json.dumps({"rama": os.environ["RAMA"], "commit": commit, "mensaje": mensaje, "autor": autor,
                  "fecha_commit": fecha, "desplegado": datetime.datetime.now().astimezone().isoformat(timespec="seconds")},
                 ensure_ascii=False))' > estado/version.json
}

desplegar_todo() {
    local version; version="$(git -C codigo rev-parse --short HEAD)"
    while read -r nombre ip tipo prefijo; do
        desplegar_en "$ip" "$tipo" "$version" "$nombre" </dev/null || return 1
    done < <(maquinas)   # el centro va primero en vm/maquinas.txt
}

escribir_version
if desplegar_todo && sano; then
    echo "$nuevo" > estado/desplegado
    rm -f estado/fallido
    log "== listo: $(git -C codigo log --oneline -1)"
else
    log "!! la versión nueva no arrancó sana; vuelvo a la anterior"
    for imagen in $IMAGENES; do
        docker image inspect "$imagen:anterior" >/dev/null 2>&1 && docker tag "$imagen:anterior" "$imagen:latest"
    done
    git -C codigo checkout -q --detach "$anterior"
    escribir_version
    desplegar_todo || true
    echo "$nuevo" > estado/fallido
    exit 1
fi
exit 0
}
