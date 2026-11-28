#!/usr/bin/env bash
# Respaldo de la base: pg_dump comprimido y cifrado (gpg AES256) en ~/respaldos-grifo.
# Guarda los últimos 14 días. Para restaurar:
#   gpg -d archivo.sql.gz.gpg | gunzip | docker exec -i grifo_demo_db psql -U grifo -d grifo_v2
set -euo pipefail
cd "$(dirname "$0")/.."

destino="${HOME}/respaldos-grifo"
clave="$(grep '^GRIFO_RESPALDO_CLAVE=' .env | cut -d= -f2-)"
[[ -n "$clave" ]] || { echo "falta GRIFO_RESPALDO_CLAVE en .env" >&2; exit 1; }

umask 077
mkdir -p "$destino"
sello="$(date +%Y%m%d-%H%M%S)"
archivo="${destino}/grifo-${sello}.sql.gz.gpg"

# Una base por instalación, cada una dentro de su máquina virtual (vm/maquinas.txt).
source scripts/vm.sh
volcar() {  # $1: dirección de la máquina  $2: contenedor  $3: base  $4: archivo de salida
    if ! en_vm "$1" "docker exec $2 pg_isready -q -U grifo" 2>/dev/null; then
        echo "aviso: $2 en $1 no responde; su base no se respalda" >&2
        return 0
    fi
    en_vm "$1" "docker exec $2 pg_dump -U grifo -d $3 --no-owner" \
        | gzip -9 \
        | gpg --batch --yes --symmetric --cipher-algo AES256 \
              --passphrase-fd 3 -o "$4" 3<<<"$clave"
}

# El historial de conversaciones del asistente (un archivo SQLite en un volumen de su máquina): una copia coherente.
historial() {  # $1: dirección de la máquina  $2: contenedor del asistente  $3: archivo de salida
    local crudo
    crudo="$(mktemp)"
    if en_vm "$1" "docker exec $2 python -m asistente.historial" </dev/null > "$crudo" 2>/dev/null && [[ -s "$crudo" ]]; then
        gzip -9 < "$crudo" | gpg --batch --yes --symmetric --cipher-algo AES256 --passphrase-fd 3 -o "$3" 3<<<"$clave"
    else
        echo "aviso: $2 en $1 no tiene historial que respaldar" >&2
    fi
    rm -f "$crudo"
}

# Las dos bases del centro salen de un nodo cualquiera del clúster (una réplica sirve para respaldar).
if db="$(nodo_db)"; then
    for base in grifo_precios grifo_central; do
        en_vm "$db" "sudo -u postgres pg_dump -d $base --no-owner" </dev/null | gzip -9 \
            | gpg --batch --yes --symmetric --cipher-algo AES256 --passphrase-fd 3 \
                  -o "${destino}/grifo-${sello}-${base#grifo_}.sql.gz.gpg" 3<<<"$clave"
    done
else
    echo "aviso: ningún nodo de la base del centro responde; no se respalda" >&2
fi

while read -r nombre ip tipo prefijo; do
    [[ "$tipo" == celda ]] || continue
    if [[ "$prefijo" == demo ]]; then
        volcar "$ip" grifo_demo_db grifo_v2 "$archivo" </dev/null   # celda E01: conserva el nombre de siempre
    else
        volcar "$ip" "grifo_${prefijo}_db" grifo_v2 "${destino}/grifo-${sello}-${prefijo}.sql.gz.gpg" </dev/null
    fi
    historial "$ip" "grifo_${prefijo}_ia" "${destino}/grifo-${sello}-${prefijo}-historial.db.gz.gpg"
done < <(maquinas)
while read -r nombre ip tipo prefijo; do
    [[ "$tipo" == borde ]] && historial "$ip" grifo_centro_ia "${destino}/grifo-${sello}-centro-historial.db.gz.gpg"
done < <(maquinas)

find "$destino" \( -name 'grifo-*.sql.gz.gpg' -o -name 'grifo-*-historial.db.gz.gpg' \) -mtime +14 -delete
echo "respaldo: $archivo ($(du -h "$archivo" | cut -f1))"
