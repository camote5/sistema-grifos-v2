# Funciones comunes para hablar con las máquinas virtuales. Se incluye con «source», no se ejecuta.
VM_SSH=(ssh -i "$HOME/.ssh/grifo_vm" -o BatchMode=yes -o ConnectTimeout=6 -o UserKnownHostsFile="$HOME/.ssh/known_hosts_grifo_vm")
CENTRO="http://10.10.50.40:8090"   # la entrada del centro (máquina «borde»)
maquinas() { grep -vE '^\s*(#|$)' "$(dirname "${BASH_SOURCE[0]}")/../vm/maquinas.txt"; }   # nombre ip tipo prefijo
en_vm() { local ip="$1"; shift; "${VM_SSH[@]}" "grifo@$ip" "$@"; }
# Los archivos de compose de una máquina, según su tipo.
compose_de() { [[ "$1" == celda ]] && echo "-p grifo -f compose.yml -f compose.vm.yml" || echo ""; }
imagenes_de() {
    case "$1" in
        app)   echo "grifo-demo-precios grifo-demo-central grifo-demo-analitica" ;;
        borde) echo "grifo-demo-ia" ;;
        celda) echo "grifo-demo-api grifo-demo-analitica grifo-demo-ia grifo-demo-nginx" ;;
    esac
}
# La dirección de un nodo de la base del centro que responda (cualquiera sirve para leer y para respaldar).
nodo_db() {
    while read -r _ ip tipo _; do
        [[ "$tipo" == db ]] && en_vm "$ip" 'pg_isready -q -h 127.0.0.1' </dev/null 2>/dev/null && { echo "$ip"; return 0; }
    done < <(maquinas)
    return 1
}

# ---------- La configuración sale del repositorio (README 8) ----------
# Solo se usa con GRIFO_CONFIG_DESDE_REPO=si en el .env del equipo de la demo.
DESTINO="${GRIFO_DESTINO:-/srv/grifo}"

# Qué archivos de despliegue/ van a la carpeta de cada tipo de máquina: «origen destino» por línea.
config_de() {
    case "$1" in
        celda) printf '%s\n' \
            "celda/compose.yml compose.yml" \
            "celda/compose.vm.yml compose.vm.yml" \
            "celda/nginx/nginx.conf nginx/nginx.conf" \
            "celda/nginx/seguridad.conf nginx/seguridad.conf" \
            "celda/nginx/plantillas/admin-mapa.conf.template nginx/plantillas/admin-mapa.conf.template" \
            "celda/nginx/plantillas/admin-ruta.conf.template nginx/plantillas/admin-ruta.conf.template" \
            "celda/usuario-analitica.sh usuario-analitica.sh" ;;
        app) printf '%s\n' "centro/compose.app.yml compose.yml" ;;
        borde) printf '%s\n' \
            "centro/compose.borde.yml compose.yml" \
            "centro/nginx.borde.conf nginx/nginx.conf" \
            "celda/nginx/seguridad.conf nginx/seguridad.conf" ;;
    esac
}

# Las opciones por máquina (maquinas/<nombre>.env) no llevan secretos: las claves van solo en el .env de la máquina.
# Devuelve 1 y nombra la variable (nunca su valor) si una línea parece una clave.
sin_secretos() {   # $1 archivo
    local sospechosas
    # Admite espacios delante, «export» y espacios junto al «=»: Docker Compose los acepta, así que también cuentan.
    sospechosas="$(grep -oEi '^[[:space:]]*(export[[:space:]]+)?[A-Z0-9_]*(CLAVE|PASSWORD|SECRET|TOKEN|PRIVADA|_KEY)[A-Z0-9_]*[[:space:]]*=[[:space:]]*[^[:space:]]' "$1" \
        | sed -E 's/^[[:space:]]*([eE][xX][pP][oO][rR][tT][[:space:]]+)?//; s/[[:space:]]*=.*$//' || true)"
    [[ -z "$sospechosas" ]] && return 0
    echo "$1 no puede llevar: $(echo "$sospechosas" | tr '\n' ' ')(las claves van en el .env de la máquina)" >&2
    return 1
}

# Deja en la máquina su compose, su nginx y sus opciones (maquina.env) del commit que se despliega. Guarda lo que había
# en .config-anterior y, si el compose resultante no es válido, lo repone y devuelve 1. Nunca toca el .env.
enviar_config() {   # $1 ip  $2 tipo  $3 nombre  $4 carpeta despliegue/ del commit
    local ip="$1" tipo="$2" nombre="$3" origen="$4" paquete de a
    paquete="$(mktemp -d)"
    while read -r de a; do
        [[ -n "$de" ]] || continue
        [[ -f "$origen/$de" ]] || { echo "falta $origen/$de" >&2; rm -rf "$paquete"; return 1; }
        mkdir -p "$paquete/$(dirname "$a")"
        cp "$origen/$de" "$paquete/$a"
    done < <(config_de "$tipo")
    if [[ -f "$origen/maquinas/$nombre.env" ]]; then
        sin_secretos "$origen/maquinas/$nombre.env" || { rm -rf "$paquete"; return 1; }
        cp "$origen/maquinas/$nombre.env" "$paquete/maquina.env"
    else
        : > "$paquete/maquina.env"
    fi
    if ! tar -C "$paquete" -cf - . | en_vm "$ip" "rm -rf $DESTINO/.config-nueva && mkdir -p $DESTINO/.config-nueva && tar -C $DESTINO/.config-nueva -xf -"; then
        rm -rf "$paquete"; return 1
    fi
    rm -rf "$paquete"
    en_vm "$ip" "cd $DESTINO && rm -rf .config-anterior && mkdir .config-anterior && (cd .config-nueva && find . -type f) | while read -r f; do if [ -e \"\$f\" ]; then mkdir -p \".config-anterior/\$(dirname \"\$f\")\" && cp -p \"\$f\" \".config-anterior/\$f\"; fi; mkdir -p \"\$(dirname \"\$f\")\" && cp \".config-nueva/\$f\" \"\$f\"; done; [ ! -f usuario-analitica.sh ] || chmod +x usuario-analitica.sh" </dev/null || return 1
    if ! en_vm "$ip" "cd $DESTINO && docker compose $(entorno_de_maquina) $(compose_de "$tipo") config -q" </dev/null; then
        restaurar_config "$ip"
        return 1
    fi
}

# Repone la configuración que había antes del último enviar_config.
restaurar_config() {   # $1 ip
    en_vm "$1" "cd $DESTINO && [ -d .config-anterior ] && cp -Rp .config-anterior/. ." </dev/null
}

# Primero las opciones del repositorio y después el .env de la máquina: lo que diga la máquina (sus secretos) gana.
entorno_de_maquina() { echo "--env-file maquina.env --env-file .env"; }
