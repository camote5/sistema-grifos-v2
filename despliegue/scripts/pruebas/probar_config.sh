#!/usr/bin/env bash
# Pruebas de «la configuración sale del repositorio» (README 8) sin máquinas ni Docker: cada máquina es una carpeta
# temporal y docker es un doble. Uso: bash despliegue/scripts/pruebas/probar_config.sh
set -uo pipefail
aqui="$(cd "$(dirname "$0")" && pwd)"
repo="$(cd "$aqui/../.." && pwd)"          # despliegue/
tmp="$(mktemp -d)"; trap 'rm -rf "$tmp"' EXIT
fallos=0
bien() { echo "  ok  $1"; }
mal() { echo "  MAL $1"; fallos=$((fallos + 1)); }
comprobar() { if eval "$2"; then bien "$1"; else mal "$1"; fi; }

# docker de mentira: «compose … config -q» falla si existe el archivo COMPOSE_INVALIDO en la carpeta de la máquina.
mkdir -p "$tmp/bin"
cat > "$tmp/bin/docker" <<'D'
#!/usr/bin/env bash
echo "$*" >> docker.llamadas
[[ -e COMPOSE_INVALIDO ]] && exit 1
exit 0
D
chmod +x "$tmp/bin/docker"
export PATH="$tmp/bin:$PATH"

export GRIFO_DESTINO="$tmp/vm"
# shellcheck source=../vm.sh
source "$aqui/../vm.sh"
en_vm() { shift; bash -c "$*"; }   # la «máquina» es esta misma, en GRIFO_DESTINO

nueva_vm() { rm -rf "$tmp/vm"; mkdir -p "$tmp/vm"; echo "SECRETO_DE_LA_MAQUINA=no-tocar" > "$tmp/vm/.env"; }

echo "1. Cada archivo de config_de existe en el repositorio"
for tipo in celda app borde; do
    while read -r de a; do
        comprobar "$tipo: $de" "[[ -f '$repo/$de' ]]"
    done < <(config_de "$tipo")
done

echo "2. Una sede recibe su compose, su nginx y sus opciones; el .env no se toca y lo anterior queda guardado"
nueva_vm; echo "compose viejo" > "$tmp/vm/compose.yml"
origen="$tmp/origen"; cp -R "$repo" "$origen"; mkdir -p "$origen/maquinas"
printf 'IA_NUBE_URL=https://ejemplo.prueba\nIA_NUBE_MODELO=modelo-de-prueba\n' > "$origen/maquinas/sede-x.env"
enviar_config 10.0.0.1 celda sede-x "$origen"; codigo=$?
comprobar "termina bien" "[[ $codigo == 0 ]]"
comprobar "compose.yml es el del repositorio" "cmp -s '$origen/celda/compose.yml' '$tmp/vm/compose.yml'"
comprobar "nginx y plantillas llegaron" "[[ -f '$tmp/vm/nginx/nginx.conf' && -f '$tmp/vm/nginx/plantillas/admin-ruta.conf.template' ]]"
comprobar "maquina.env trae las opciones" "grep -q '^IA_NUBE_MODELO=modelo-de-prueba' '$tmp/vm/maquina.env'"
comprobar "el .env de la máquina sigue igual" "[[ \"\$(cat '$tmp/vm/.env')\" == 'SECRETO_DE_LA_MAQUINA=no-tocar' ]]"
comprobar "el compose anterior quedó guardado" "[[ \"\$(cat '$tmp/vm/.config-anterior/compose.yml')\" == 'compose viejo' ]]"
comprobar "valida con las opciones primero, las claves después y el .env al final" "grep -q -- '--env-file maquina.env --env-file secretos.env --env-file .env -p grifo -f compose.yml -f compose.vm.yml config -q' '$tmp/vm/docker.llamadas'"

echo "3. Sin archivo de opciones, maquina.env queda vacío"
nueva_vm
enviar_config 10.0.0.1 app app-x "$origen"; codigo=$?
comprobar "termina bien" "[[ $codigo == 0 ]]"
comprobar "maquina.env existe y está vacío" "[[ -f '$tmp/vm/maquina.env' && ! -s '$tmp/vm/maquina.env' ]]"
comprobar "en app el compose es compose.app.yml" "cmp -s '$origen/centro/compose.app.yml' '$tmp/vm/compose.yml'"

echo "4. Unas opciones con una clave detienen el envío, sin tocar la máquina y sin mostrar el valor"
nueva_vm; echo "compose viejo" > "$tmp/vm/compose.yml"
printf 'IA_NUBE_URL=https://ejemplo.prueba\nIA_NUBE_CLAVE=valor-super-secreto\n' > "$origen/maquinas/sede-x.env"
salida="$(enviar_config 10.0.0.1 celda sede-x "$origen" 2>&1)"; codigo=$?
comprobar "devuelve error" "[[ $codigo != 0 ]]"
comprobar "nombra la variable" "[[ \"\$salida\" == *IA_NUBE_CLAVE* ]]"
comprobar "no muestra el valor" "[[ \"\$salida\" != *valor-super-secreto* ]]"
comprobar "la máquina no cambió" "[[ \"\$(cat '$tmp/vm/compose.yml')\" == 'compose viejo' && ! -e '$tmp/vm/maquina.env' ]]"
comprobar "una clave vacía sí se admite" "printf 'IA_NUBE_CLAVE=\n' > '$tmp/vacia.env' && sin_secretos '$tmp/vacia.env'"
printf ' IA_NUBE_CLAVE=valor-super-secreto\n' > "$tmp/espacio.env"
salida="$(sin_secretos "$tmp/espacio.env" 2>&1)"; codigo=$?
comprobar "una clave con espacios delante también se rechaza" "[[ $codigo != 0 && \"\$salida\" == *IA_NUBE_CLAVE* && \"\$salida\" != *valor-super-secreto* ]]"
printf 'export IA_NUBE_CLAVE = valor-super-secreto\n' > "$tmp/export.env"
salida="$(sin_secretos "$tmp/export.env" 2>&1)"; codigo=$?
comprobar "una clave con «export» y espacios junto al = también se rechaza" "[[ $codigo != 0 && \"\$salida\" == *IA_NUBE_CLAVE* && \"\$salida\" != *valor-super-secreto* ]]"
comprobar "un comentario que nombra una clave se admite" "printf '# IA_NUBE_CLAVE=va en la máquina\n' > '$tmp/comentario.env' && sin_secretos '$tmp/comentario.env'"

echo "5. Si el compose resultante no es válido, se repone lo anterior"
nueva_vm; echo "compose viejo" > "$tmp/vm/compose.yml"; touch "$tmp/vm/COMPOSE_INVALIDO"
printf 'IA_NUBE_URL=https://ejemplo.prueba\n' > "$origen/maquinas/sede-x.env"
enviar_config 10.0.0.1 celda sede-x "$origen" 2>/dev/null; codigo=$?
comprobar "devuelve error" "[[ $codigo != 0 ]]"
comprobar "volvió el compose anterior" "[[ \"\$(cat '$tmp/vm/compose.yml')\" == 'compose viejo' ]]"

echo "6. Las opciones que están en el repositorio no llevan claves"
for archivo in "$repo"/maquinas/*.env; do
    [[ -e "$archivo" ]] || continue
    comprobar "$(basename "$archivo")" "sin_secretos '$archivo'"
done

echo "7. Las claves cifradas (secretos/**.age) llegan descifradas a secretos.env"
if age="$(programa_age 2>/dev/null)"; then
    generar="$(dirname "$age")/age-keygen"
    "$generar" -o "$tmp/llave.txt" 2>/dev/null; publica="$("$generar" -y "$tmp/llave.txt")"
    "$generar" -o "$tmp/otra-llave.txt" 2>/dev/null
    cifrar() { mkdir -p "$(dirname "$1")"; printf '%s' "$2" | "$age" -r "$publica" -o "$1"; }
    permiso() { ls -l "$1" | cut -c1-10; }
    export GRIFO_LLAVE_SECRETOS="$tmp/llave.txt"
    printf 'IA_NUBE_URL=https://ejemplo.prueba\n' > "$origen/maquinas/sede-x.env"
    rm -rf "$origen/secretos"
    cifrar "$origen/secretos/todas/IA_NUBE_CLAVE.age" 'clave-de-todas'
    cifrar "$origen/secretos/todas/OTRA_CLAVE.age" 'va$lor #con espacio'
    cifrar "$origen/secretos/sede-x/IA_NUBE_CLAVE.age" 'clave-de-la-sede'

    nueva_vm
    enviar_config 10.0.0.1 celda sede-x "$origen"; codigo=$?
    comprobar "termina bien" "[[ $codigo == 0 ]]"
    comprobar "la clave de la máquina gana a la de todas, en una sola línea" "[[ \"\$(grep '^IA_NUBE_CLAVE=' '$tmp/vm/secretos.env')\" == \"IA_NUBE_CLAVE='clave-de-la-sede'\" ]]"
    comprobar "un valor con \$, # y espacios llega intacto" "grep -qF \"OTRA_CLAVE='va\\\$lor #con espacio'\" '$tmp/vm/secretos.env'"
    comprobar "secretos.env solo lo lee su dueño" "[[ \"\$(permiso '$tmp/vm/secretos.env')\" == '-rw-------' ]]"
    comprobar "no queda la copia de paso (.config-nueva)" "[[ ! -e '$tmp/vm/.config-nueva' ]]"
    comprobar "el .env de la máquina sigue igual" "[[ \"\$(cat '$tmp/vm/.env')\" == 'SECRETO_DE_LA_MAQUINA=no-tocar' ]]"

    nueva_vm
    enviar_config 10.0.0.1 app app-x "$origen"; codigo=$?
    comprobar "otra máquina recibe solo las de todas" "[[ $codigo == 0 ]] && grep -qx \"IA_NUBE_CLAVE='clave-de-todas'\" '$tmp/vm/secretos.env'"

    nueva_vm; echo "compose viejo" > "$tmp/vm/compose.yml"
    salida="$(GRIFO_LLAVE_SECRETOS="$tmp/otra-llave.txt" enviar_config 10.0.0.1 celda sede-x "$origen" 2>&1)"; codigo=$?
    comprobar "con otra llave devuelve error y nombra el archivo" "[[ $codigo != 0 && \"\$salida\" == *IA_NUBE_CLAVE.age* ]]"
    comprobar "la máquina no cambió" "[[ \"\$(cat '$tmp/vm/compose.yml')\" == 'compose viejo' && ! -e '$tmp/vm/secretos.env' ]]"
    salida="$(GRIFO_LLAVE_SECRETOS="$tmp/no-existe.txt" enviar_config 10.0.0.1 celda sede-x "$origen" 2>&1)"; codigo=$?
    comprobar "sin la llave devuelve error" "[[ $codigo != 0 && \"\$salida\" == *.age* ]]"

    cifrar "$origen/secretos/todas/minuscula.age" 'valor-super-secreto'
    salida="$(enviar_config 10.0.0.1 celda sede-x "$origen" 2>&1)"; codigo=$?
    comprobar "un nombre que no es una variable se rechaza" "[[ $codigo != 0 && \"\$salida\" == *minuscula.age* && \"\$salida\" != *valor-super-secreto* ]]"
    rm "$origen/secretos/todas/minuscula.age"

    for caso in "$(printf 'valor-super-secreto\notra-linea')" "con'comilla-valor-super-secreto" "" \
                "$(printf 'valor-super-secreto\r')" "valor-super-secreto " " valor-super-secreto"; do
        cifrar "$origen/secretos/todas/MALA_CLAVE.age" "$caso"
        salida="$(enviar_config 10.0.0.1 celda sede-x "$origen" 2>&1)"; codigo=$?
        comprobar "un valor vacío, de dos líneas, con comilla, con retorno de carro o con espacios en los bordes se rechaza sin mostrarlo" "[[ $codigo != 0 && \"\$salida\" == *MALA_CLAVE.age* && \"\$salida\" != *valor-super-secreto* ]]"
    done
    rm "$origen/secretos/todas/MALA_CLAVE.age"

    nueva_vm; echo "IA_NUBE_CLAVE=" >> "$tmp/vm/.env"
    salida="$(enviar_config 10.0.0.1 celda sede-x "$origen" 2>&1)"; codigo=$?
    comprobar "si la máquina ya trae la variable en su .env, avisa con el nombre y sin el valor" "[[ $codigo == 0 && \"\$salida\" == *aviso*IA_NUBE_CLAVE* && \"\$salida\" != *clave-de-la-sede* && \"\$salida\" != *OTRA_CLAVE* ]]"

    nueva_vm; echo "viejo" > "$tmp/vm/secretos.env"; chmod 644 "$tmp/vm/secretos.env"
    enviar_config 10.0.0.1 celda sede-x "$origen" && enviar_config 10.0.0.1 celda sede-x "$origen"; codigo=$?
    comprobar "tras dos envíos, secretos.env y su copia anterior solo los lee su dueño" "[[ $codigo == 0 && \"\$(permiso '$tmp/vm/secretos.env')\" == '-rw-------' && \"\$(permiso '$tmp/vm/.config-anterior/secretos.env')\" == '-rw-------' ]]"

    nueva_vm; touch "$tmp/vm/nginx"
    enviar_config 10.0.0.1 celda sede-x "$origen" 2>/dev/null; codigo=$?
    comprobar "si un archivo no se puede copiar en la máquina, devuelve error" "[[ $codigo != 0 ]]"

    nueva_vm; echo "compose viejo" > "$tmp/vm/compose.yml"
    salida="$( programa_age() { return 1; }; enviar_config 10.0.0.1 celda sede-x "$origen" 2>&1)"; codigo=$?
    comprobar "sin age en el equipo devuelve error, lo dice y no toca la máquina" "[[ $codigo != 0 && \"\$salida\" == *age* && \"\$(cat '$tmp/vm/compose.yml')\" == 'compose viejo' ]]"

    maquinas() { printf 'db-a 10.0.0.2 db -\nsede-x 10.0.0.1 celda x\napp-x 10.0.0.3 app centro\n'; }
    comprobar "comprobar_secretos pasa con claves buenas" "comprobar_secretos '$origen' 2>/dev/null"
    salida="$(GRIFO_LLAVE_SECRETOS="$tmp/otra-llave.txt" comprobar_secretos "$origen" 2>&1)"; codigo=$?
    comprobar "comprobar_secretos falla antes de desplegar si una clave no se descifra" "[[ $codigo != 0 && \"\$salida\" == *.age* ]]"
    unset -f maquinas; source "$aqui/../vm.sh"; en_vm() { shift; bash -c "$*"; }

    rm -rf "$origen/secretos"; nueva_vm
    GRIFO_LLAVE_SECRETOS="$tmp/no-existe.txt" enviar_config 10.0.0.1 celda sede-x "$origen"; codigo=$?
    comprobar "sin claves cifradas no hace falta la llave y secretos.env queda vacío" "[[ $codigo == 0 && -f '$tmp/vm/secretos.env' && ! -s '$tmp/vm/secretos.env' ]]"
    unset GRIFO_LLAVE_SECRETOS
else
    mal "falta age para probar las claves cifradas"
fi

echo "8. Las claves cifradas del repositorio están bien puestas, están cifradas y hay llave pública"
comprobar "llave-publica.txt es una llave de age" "grep -q '^age1' '$repo/secretos/llave-publica.txt'"
while read -r archivo; do
    [[ -n "$archivo" ]] || continue
    comprobar "${archivo#"$repo"/}" "[[ \"\$(basename '$archivo' .age)\" =~ ^[A-Z][A-Z0-9_]*\$ ]]"
    comprobar "${archivo#"$repo"/} está cifrado con age" "[[ \"\$(head -n 1 '$archivo')\" == 'age-encryption.org/v1' ]]"
done < <(find "$repo/secretos" -name '*.age' 2>/dev/null)
comprobar "no hay claves cifradas sueltas en secretos/" "[[ -z \"\$(find '$repo/secretos' -maxdepth 1 -name '*.age')\" ]]"
for carpeta in "$repo"/secretos/*/; do
    [[ -d "$carpeta" ]] || continue
    nombre="$(basename "$carpeta")"
    comprobar "secretos/$nombre es «todas» o una máquina con servicios" "[[ '$nombre' == todas ]] || grep -vE '^[[:space:]]*#' '$repo/vm/maquinas.txt' | awk -v n='$nombre' '\$1 == n && \$3 != \"db\" { ok = 1 } END { exit !ok }'"
done
privada='AGE-SECRET''-KEY-'
comprobar "ninguna llave privada de age en despliegue/" "! grep -rIlq -- \"\$privada\" '$repo'"
comprobar "llave-secretos.txt está ignorado por git" "grep -qx 'llave-secretos.txt' '$repo/../.gitignore'"

echo
if [[ $fallos == 0 ]]; then echo "Todo bien."; else echo "$fallos comprobaciones fallaron."; exit 1; fi
