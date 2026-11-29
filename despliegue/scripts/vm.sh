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

# Las opciones por máquina (maquinas/<nombre>.env) no llevan secretos: las claves van cifradas en secretos/ o en el
# .env de la máquina.
# Devuelve 1 y nombra la variable (nunca su valor) si una línea parece una clave.
sin_secretos() {   # $1 archivo
    local sospechosas
    # Admite espacios delante, «export» y espacios junto al «=»: Docker Compose los acepta, así que también cuentan.
    sospechosas="$(grep -oEi '^[[:space:]]*(export[[:space:]]+)?[A-Z0-9_]*(CLAVE|PASSWORD|SECRET|TOKEN|PRIVADA|_KEY)[A-Z0-9_]*[[:space:]]*=[[:space:]]*[^[:space:]]' "$1" \
        | sed -E 's/^[[:space:]]*([eE][xX][pP][oO][rR][tT][[:space:]]+)?//; s/[[:space:]]*=.*$//' || true)"
    [[ -z "$sospechosas" ]] && return 0
    echo "$1 no puede llevar: $(echo "$sospechosas" | tr '\n' ' ')(las claves van cifradas en secretos/ o en el .env de la máquina)" >&2
    return 1
}

# Deja en la máquina su compose, su nginx, sus opciones (maquina.env) y sus claves descifradas (secretos.env) del commit
# que se despliega. Guarda lo que había en .config-anterior y, si el compose resultante no es válido, lo repone y
# devuelve 1. Del .env solo mira qué variables trae; nunca lo cambia.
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
    armar_secretos "$nombre" "$origen" "$paquete/secretos.env" || { rm -rf "$paquete"; return 1; }
    if ! tar -C "$paquete" -cf - . | en_vm "$ip" "rm -rf $DESTINO/.config-nueva && mkdir -p $DESTINO/.config-nueva && tar -C $DESTINO/.config-nueva -xf -"; then
        rm -rf "$paquete"; return 1
    fi
    rm -rf "$paquete"
    # El guion va por la entrada: con «set -e», un archivo que no se puede copiar detiene el envío.
    en_vm "$ip" "cd $DESTINO && sh -s" <<'EN_LA_MAQUINA' || return 1
set -e
rm -rf .config-anterior
mkdir .config-anterior
(cd .config-nueva && find . -type f) | while read -r f; do
    if [ -e "$f" ]; then mkdir -p ".config-anterior/$(dirname "$f")"; cp -p "$f" ".config-anterior/$f"; fi
    mkdir -p "$(dirname "$f")"
    cp ".config-nueva/$f" "$f"
done
[ ! -f usuario-analitica.sh ] || chmod +x usuario-analitica.sh
# El compose de la celda monta ./certificado: sin esta carpeta Docker la crearía de root.
[ ! -f compose.vm.yml ] || mkdir -p certificado
chmod 600 secretos.env
[ ! -f .config-anterior/secretos.env ] || chmod 600 .config-anterior/secretos.env
rm -rf .config-nueva
# Solo los nombres: si la máquina ya trae la variable en su .env, esa gana y la clave del repositorio no se usa.
sed -n 's/^\([A-Z][A-Z0-9_]*\)=.*/\1/p' secretos.env | while read -r v; do
    if grep -q "^$v=" .env 2>/dev/null; then
        echo "aviso: $v ya está en el .env de esta máquina, que gana a la clave del repositorio" >&2
    fi
done
EN_LA_MAQUINA
    if ! en_vm "$ip" "cd $DESTINO && docker compose $(entorno_de_maquina) $(compose_de "$tipo") config -q" </dev/null; then
        restaurar_config "$ip"
        return 1
    fi
}

# Repone la configuración que había antes del último enviar_config.
restaurar_config() {   # $1 ip
    en_vm "$1" "cd $DESTINO && [ -d .config-anterior ] && cp -Rp .config-anterior/. ." </dev/null
}

# Primero las opciones del repositorio, después sus claves descifradas y al final el .env de la máquina: lo que diga
# la máquina gana.
entorno_de_maquina() { echo "--env-file maquina.env --env-file secretos.env --env-file .env"; }

# ---------- Claves cifradas en el repositorio (README 8, «Claves cifradas») ----------
# secretos/todas/<VARIABLE>.age va a todas las máquinas con servicios; secretos/<nombre>/<VARIABLE>.age, a una. El
# contenido es el valor, cifrado con age para secretos/llave-publica.txt. La llave privada está solo en el equipo de la
# demo: llave-secretos.txt en /proyectos/despliegue, o la ruta de GRIFO_LLAVE_SECRETOS.

# age, también cuando el PATH es el corto del cron.
programa_age() {
    command -v age 2>/dev/null && return 0
    [[ -x "$HOME/.local/bin/age" ]] && { echo "$HOME/.local/bin/age"; return 0; }
    return 1
}

# Los archivos cifrados de una máquina, uno por variable: si está en los dos lados, el de la máquina.
archivos_de_secretos() {   # $1 nombre  $2 carpeta despliegue/ del commit
    local f
    for f in "$2/secretos/$1"/*.age; do
        [[ -e "$f" ]] && echo "$f"
    done
    for f in "$2/secretos/todas"/*.age; do
        [[ -e "$f" ]] || continue
        [[ -e "$2/secretos/$1/$(basename "$f")" ]] || echo "$f"
    done
}

# Escribe en $3 las claves de la máquina, descifradas, como VARIABLE='valor'. Devuelve 1 y nombra el archivo (nunca
# el valor) si alguna no se puede descifrar o no sirve. Sin archivos cifrados deja $3 vacío y no pide llave ni age.
armar_secretos() {   # $1 nombre  $2 carpeta despliegue/ del commit  $3 archivo de salida
    local archivo variable valor age llave="${GRIFO_LLAVE_SECRETOS:-llave-secretos.txt}"
    local LC_ALL=C   # [A-Z] sin letras con tilde, sea cual sea el idioma del equipo
    : > "$3"; chmod 600 "$3"
    while read -r archivo; do
        [[ -n "$archivo" ]] || continue
        variable="$(basename "$archivo" .age)"
        if [[ ! "$variable" =~ ^[A-Z][A-Z0-9_]*$ ]]; then
            echo "$archivo: el nombre del archivo tiene que ser el de la variable (MAYUSCULAS_Y_GUIONES_BAJOS.age)" >&2; return 1
        fi
        age="$(programa_age)" || { echo "$archivo: falta age en este equipo para descifrarlo" >&2; return 1; }
        valor="$("$age" -d -i "$llave" "$archivo" 2>/dev/null </dev/null)" \
            || { echo "$archivo: no se pudo descifrar con la llave privada de este equipo" >&2; return 1; }
        if [[ -z "$valor" || "$valor" == *"'"* || "$valor" == *[[:cntrl:]]* \
              || "$valor" != "${valor#[[:space:]]}" || "$valor" != "${valor%[[:space:]]}" ]]; then
            echo "$archivo: el valor tiene que ser una sola línea, no vacía, sin comilla simple, sin retorno de carro y sin espacios al inicio ni al final" >&2; return 1
        fi
        printf "%s='%s'\n" "$variable" "$valor" >> "$3"
    done < <(archivos_de_secretos "$1" "$2")
}

# Descifra las claves de todas las máquinas sin enviar nada: para saber, antes de construir y de tocar ninguna, que
# todas sirven. Devuelve 1 y nombra cada archivo que falla.
comprobar_secretos() {   # $1 carpeta despliegue/ del commit
    local nombre ip tipo resto paso estado=0
    paso="$(mktemp)"
    while read -r nombre ip tipo resto; do
        [[ "$tipo" == db ]] && continue
        armar_secretos "$nombre" "$1" "$paso" || estado=1
    done < <(maquinas)
    rm -f "$paso"
    return $estado
}
