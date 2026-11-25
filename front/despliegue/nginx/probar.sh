#!/usr/bin/env bash
# Prueba el gateway nginx de GRIFO v2 en un contenedor desechable.
# Uso: bash front/despliegue/nginx/probar.sh [ruta/al/dist-del-panel [ruta/al/dist-de-la-terminal]]
# (sin argumentos compila el panel y la terminal)
set -u
AQUI="$(cd "$(dirname "$0")" && pwd)"
RAIZ="$(cd "$AQUI/../../.." && pwd)"
IMAGEN_NGINX="nginx:1.31.9-alpine"
IMAGEN_CURL="curlimages/curl:8.23.0"
NOMBRE="grifo-nginx-prueba-$$"
CURL_NOMBRE="grifo-curl-prueba-$$"

limpiar() { docker rm -f "$NOMBRE" "$CURL_NOMBRE" >/dev/null 2>&1; }
trap limpiar EXIT

DIST="${1:-}"
if [ -z "$DIST" ]; then
  echo "Compilando el panel..."
  npx -y pnpm@12.21.0 --dir "$RAIZ/front" --filter @grifo/panel build >/dev/null || { echo "No compiló el panel"; exit 1; }
  DIST="$RAIZ/front/panel/dist"
fi
DIST="$(cd "$DIST" && pwd)"
ARCHIVO_JS="$(cd "$DIST/assets" && ls index-*.js | head -n 1)"
DIST_T="${2:-}"
if [ -z "$DIST_T" ]; then
  echo "Compilando la terminal..."
  npx -y pnpm@12.21.0 --dir "$RAIZ/front" --filter @grifo/terminal build >/dev/null || { echo "No compiló la terminal"; exit 1; }
  DIST_T="$RAIZ/front/terminal/dist"
fi
DIST_T="$(cd "$DIST_T" && pwd)"
ARCHIVO_JS_T="$(cd "$DIST_T/assets" && ls index-*.js | head -n 1)"

# El dist va donde lo espera grifo.conf; default.conf (puerto 80) se anula con un archivo vacío.
docker run -d --name "$NOMBRE" \
  -v "$DIST:/srv/grifo/front/panel/dist:ro" \
  -v "$DIST_T:/srv/grifo/front/terminal/dist:ro" \
  -v "$AQUI/grifo.conf:/etc/nginx/conf.d/grifo.conf:ro" \
  -v "$AQUI/prueba-upstream.conf:/etc/nginx/conf.d/prueba-upstream.conf:ro" \
  -v "$AQUI/seguridad.conf:/etc/nginx/grifo/seguridad.conf:ro" \
  -v "$AQUI/proxy-grifo.conf:/etc/nginx/grifo/proxy-grifo.conf:ro" \
  -v /dev/null:/etc/nginx/conf.d/default.conf:ro \
  "$IMAGEN_NGINX" >/dev/null || exit 1
# Archivo que en el servidor genera el servicio de publicación.
docker exec "$NOMBRE" sh -c 'echo "{\"version\":\"prueba\"}" > /srv/grifo/version.json'
# Cliente curl que comparte la red (127.0.0.1) del contenedor de nginx.
docker run -d --name "$CURL_NOMBRE" --network "container:$NOMBRE" --entrypoint sleep "$IMAGEN_CURL" 600 >/dev/null || exit 1
sleep 1

c() { docker exec "$CURL_NOMBRE" curl -s "$@"; }   # cuerpo
h() { docker exec "$CURL_NOMBRE" curl -s -D - -o /dev/null "$@" | tr -d '\r'; }  # cabeceras
codigo() { docker exec "$CURL_NOMBRE" curl -s -o /dev/null -w '%{http_code}' "$@"; }

FALLAS=0
ok() { echo "  ok   $1"; }
mal() { echo "  FALLA $1"; echo "        obtenido: $2" | head -c 400; echo; FALLAS=$((FALLAS+1)); }
contiene() { # descripción, texto obtenido, fragmento esperado
  if printf '%s' "$2" | grep -qiF -- "$3"; then ok "$1"; else mal "$1 (esperaba: $3)" "$2"; fi
}
igual() { if [ "$2" = "$3" ]; then ok "$1"; else mal "$1 (esperaba: $3)" "$2"; fi; }

echo "== configuración"
if docker exec "$NOMBRE" nginx -t >/dev/null 2>&1; then ok "nginx -t"; else mal "nginx -t" "$(docker exec "$NOMBRE" nginx -t 2>&1)"; fi

A=http://127.0.0.1:8088
T=http://127.0.0.1:8089

echo "== canal (reemplaza el del cliente)"
contiene "8088 /api con canal terminal del cliente llega como admin" "$(c -H 'X-Grifo-Canal: terminal' $A/api/v1/x)" "nombre=api canal=admin"
contiene "8088 sin cabecera llega como admin" "$(c $A/api/v1/x)" "nombre=api canal=admin"
contiene "8088 /api/v1/asistente/ llega a la IA con canal admin" "$(c -H 'X-Grifo-Canal: terminal' $A/api/v1/asistente/x)" "nombre=ia canal=admin"
contiene "8088 /analitica/ llega a analítica con canal admin" "$(c -H 'X-Grifo-Canal: terminal' $A/analitica/x)" "nombre=analitica canal=admin"
contiene "8088 /api/v1/eventos con canal terminal llega como admin" "$(c -H 'X-Grifo-Canal: terminal' $A/api/v1/eventos)" "nombre=api canal=admin"
contiene "8089 /api con canal admin del cliente llega como terminal" "$(c -H 'X-Grifo-Canal: admin' $T/api/v1/x)" "nombre=api canal=terminal"
contiene "8089 /api/v1/asistente/ llega a la IA con canal terminal" "$(c -H 'X-Grifo-Canal: admin' $T/api/v1/asistente/x)" "nombre=ia canal=terminal"
contiene "8089 /api/v1/eventos con canal admin llega como terminal" "$(c -H 'X-Grifo-Canal: admin' $T/api/v1/eventos)" "nombre=api canal=terminal"
if c $T/analitica/x | grep -q "nombre=analitica"; then mal "8089 /analitica/ no debe llegar a la analítica" "$(c $T/analitica/x)"; else ok "8089 /analitica/ no llega a la analítica (la resuelve el router de la terminal)"; fi

echo "== panel (8088)"
CSP="Content-Security-Policy: default-src 'self'; script-src 'self'; style-src 'self'; img-src 'self' data:; connect-src 'self'; frame-ancestors 'none'; base-uri 'self'; form-action 'self'"
for ruta in "/" "/index.html" "/assets/$ARCHIVO_JS" "/version.json"; do
  cab="$(h $A$ruta)"
  contiene "CSP en $ruta" "$cab" "$CSP"
  contiene "nosniff en $ruta" "$cab" "X-Content-Type-Options: nosniff"
  contiene "Referrer-Policy en $ruta" "$cab" "Referrer-Policy: same-origin"
done
contiene "/assets/ es immutable" "$(h $A/assets/$ARCHIVO_JS)" "Cache-Control: public, max-age=31536000, immutable"
contiene "/ no se guarda en caché" "$(h $A/)" "Cache-Control: no-cache"
contiene "/comprobantes devuelve index.html" "$(c $A/comprobantes)" '<div id="raiz">'
contiene "/comprobantes sin caché" "$(h $A/comprobantes)" "Cache-Control: no-cache"
igual "/assets/ inexistente es 404 (no cae en index.html)" "$(codigo $A/assets/no-existe.js)" "404"
if h "$A/assets/no-existe.js" | grep -qi immutable; then mal "el 404 de /assets/ no debe ser immutable" "$(h $A/assets/no-existe.js)"; else ok "el 404 de /assets/ no es immutable"; fi
contiene "el 404 de /assets/ conserva la CSP" "$(h $A/assets/no-existe.js)" "Content-Security-Policy"
contiene "/version.json sirve el archivo" "$(c $A/version.json)" "prueba"
contiene "/version.json no-store" "$(h $A/version.json)" "Cache-Control: no-store"

echo "== terminal (8089)"
for ruta in "/" "/index.html" "/assets/$ARCHIVO_JS_T" "/version.json"; do
  cab="$(h $T$ruta)"
  contiene "CSP en 8089 $ruta" "$cab" "$CSP"
  contiene "nosniff en 8089 $ruta" "$cab" "X-Content-Type-Options: nosniff"
done
contiene "8089 / devuelve el index.html de la terminal" "$(c $T/)" '<title>GRIFO — Terminal de playa</title>'
contiene "8089 /espera (ruta de la app) devuelve el index.html de la terminal" "$(c $T/espera)" '<div id="raiz">'
contiene "8089 /espera no distingue de /: es la terminal, no el panel" "$(c $T/espera)" 'Terminal de playa'
contiene "8089 /assets/ es immutable" "$(h $T/assets/$ARCHIVO_JS_T)" "Cache-Control: public, max-age=31536000, immutable"
contiene "8089 / no se guarda en caché" "$(h $T/)" "Cache-Control: no-cache"
igual "8089 /assets/ inexistente es 404 (no cae en index.html)" "$(codigo $T/assets/no-existe.js)" "404"
if h "$T/assets/no-existe.js" | grep -qi immutable; then mal "el 404 de /assets/ del 8089 no debe ser immutable" "$(h $T/assets/no-existe.js)"; else ok "el 404 de /assets/ del 8089 no es immutable"; fi
contiene "8089 /sw.js sirve el service worker" "$(c $T/sw.js)" "grifo-terminal-"
contiene "8089 /sw.js siempre se revalida (no-cache)" "$(h $T/sw.js)" "Cache-Control: no-cache"
contiene "8089 /sw.js lleva la CSP" "$(h $T/sw.js)" "Content-Security-Policy"
contiene "8089 /version.json sirve el archivo" "$(c $T/version.json)" "prueba"
contiene "8089 /version.json no-store" "$(h $T/version.json)" "Cache-Control: no-store"

echo "== avisos en vivo (SSE)"
for bloque in "$(docker exec "$NOMBRE" nginx -T 2>/dev/null | awk '/location \/api\/v1\/eventos/{p=1} p{print} p&&/^    }/{p=0}')"; do
  contiene "eventos sin búfer" "$bloque" "proxy_buffering off"
  contiene "eventos con lectura de 1 h" "$bloque" "proxy_read_timeout 1h"
done

echo "== límite de peticiones"
# realip toma la IP del cliente de X-Forwarded-For (la conexión viene de 127.0.0.1, de confianza);
# una IP propia evita gastar el cupo de las demás pruebas.
LOTE="$(docker exec "$CURL_NOMBRE" curl -s -o /dev/null -w '%{http_code}\n' -H 'X-Forwarded-For: 203.0.113.9' "$A/api/v1/x?[1-300]")"
contiene "ráfaga de 300 peticiones recibe 429" "$(printf '%s\n' "$LOTE" | sort -u | tr '\n' ' ')" "429"
contiene "las primeras peticiones sí pasan" "$(printf '%s\n' "$LOTE" | sort -u | tr '\n' ' ')" "200"

contiene "otro cliente (sin X-Forwarded-For) no se ve afectado por la ráfaga" "$(codigo $A/api/v1/x)" "200"

echo
if [ "$FALLAS" -eq 0 ]; then echo "TODO EN VERDE"; else echo "$FALLAS comprobaciones fallaron"; exit 1; fi
