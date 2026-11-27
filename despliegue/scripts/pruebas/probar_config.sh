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
comprobar "valida con las opciones primero y el .env después" "grep -q -- '--env-file maquina.env --env-file .env -p grifo -f compose.yml -f compose.vm.yml config -q' '$tmp/vm/docker.llamadas'"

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

echo
if [[ $fallos == 0 ]]; then echo "Todo bien."; else echo "$fallos comprobaciones fallaron."; exit 1; fi
