# Gateway nginx de GRIFO v2

Configuración del nginx que está delante de la API, el panel y la analítica. Antes vivía solo en el
servidor de la demo; ahora entra al repositorio. Decisiones y porqué:
adenda del 22/11/26 de [`docs/superpowers/specs/2026-11-20-frontend-react-design.md`](../../../docs/superpowers/specs/2026-11-20-frontend-react-design.md).

## Archivos

| Archivo | Qué es |
|---|---|
| `grifo.conf` | La configuración real (va en `conf.d/`, contexto `http`). |
| `seguridad.conf` | CSP, `nosniff` y `Referrer-Policy`; se incluye en cada location con `add_header`. |
| `proxy-grifo.conf` | Cabeceras comunes de todo `proxy_pass` (canal, host, IP, esquema). |
| `prueba-upstream.conf` | Solo para la prueba: servidores de mentira en 8081, 8099 y 8090. **No se despliega.** |
| `probar.sh` | Levanta un nginx 1.31.9 en Docker y comprueba el gateway con `curl`. |

## Puertos

Todos escuchan solo en `127.0.0.1`; delante va Tailscale Funnel.

| Enlace | Puerto | Hace |
|---|---|---|
| Administrador (443 en Funnel) | 8088 (el de la demo) | `X-Grifo-Canal: admin`; `/` panel compilado, `/api/` API, `/api/v1/asistente/` IA, `/api/v1/eventos` SSE, `/analitica/` Django, `/version.json` |
| Terminales | **8089 (por confirmar con el servidor)** | `X-Grifo-Canal: terminal`; `/` terminal compilada (`front/terminal/dist`), `/api/`, `/api/v1/asistente/`, `/api/v1/eventos`, `/version.json`; sin `/analitica/` |

Upstreams: API `127.0.0.1:8081`, IA (FastAPI) `127.0.0.1:8099`, analítica (Django) `127.0.0.1:8090`.

Puntos que importan:

- nginx **reemplaza** `X-Grifo-Canal`; la API restringe el ingreso por canal y depende de eso. Cada server
  fija `set $canal_grifo admin|terminal;` y `proxy-grifo.conf` lo pone en cada location. nginx no hereda
  `proxy_set_header` ni `add_header` a un `location` que declara los suyos, por eso los snippets se incluyen
  en cada uno (así no se desalinean). `probar.sh` lo comprueba, también con un cliente que envía el canal contrario.
- **Los snippets se leen de `/etc/nginx/grifo/`** (ruta absoluta en `grifo.conf`): en el servidor copiar
  `seguridad.conf` y `proxy-grifo.conf` ahí y `grifo.conf` a `conf.d/`. `probar.sh` los monta en esa misma ruta.
- CSP, `nosniff` y `Referrer-Policy` salen en `/`, `index.html`, `/assets/` y `/version.json`.
- `index.html` va con `no-cache`; `/assets/` con `public, max-age=31536000, immutable` **solo en respuestas
  exitosas** (sin `always`): un 404 o 429 de un archivo con hash no se guarda un año.
- Límite de peticiones: 20 r/s por cliente, ráfaga 40, responde 429. Detrás de Funnel la conexión llega desde
  127.0.0.1, así que se usa `realip` (`set_real_ip_from 127.0.0.1`, `real_ip_header X-Forwarded-For`,
  `real_ip_recursive on`): se toma la dirección más a la derecha que no sea de loopback, de modo que un
  cliente no puede falsear su IP escribiendo la cabecera aunque Funnel la agregue en vez de reemplazarla.
  La clave es `$binary_remote_addr`. Hacia la API se envía `X-Forwarded-For` con esa IP real.
  **Los valores son conservadores y se pusieron sin ver los del servidor: compararlos con los que corren hoy.**
- Rutas que debe poner el servidor: panel compilado en `/srv/grifo/front/panel/dist`, terminal compilada en
  `/srv/grifo/front/terminal/dist` y el archivo de versión
  en `/srv/grifo/version.json` (ambas están al principio de `grifo.conf`; ajustarlas si el servidor usa otras).
- Los nombres `$canal_grifo`, `$proto_cliente` y la zona `grifo` no deben chocar con los de la configuración actual.

## Probar

En CI corre en el job `nginx` de `.github/workflows/front.yml`. Requiere Docker (colima sirve) y Node 26.13.1 con pnpm 12.21.0 si hay que compilar el panel y la terminal.

```bash
bash front/despliegue/nginx/probar.sh                          # compila el panel y la terminal y prueba
bash front/despliegue/nginx/probar.sh dist-panel dist-terminal  # usa los dist ya compilados
```

Termina con `TODO EN VERDE` (código 0) o con la lista de comprobaciones que fallaron. El contenedor se borra solo.

## Lista para desplegar en el servidor

1. **Comparar primero** con la configuración que corre hoy (no estaba versionada): `nginx -T` en el servidor
   contra `grifo.conf`. Rescatar lo que haya de más (límites reales, puertos, TLS local, otras rutas).
2. Confirmar el puerto del enlace de terminales y cambiar 8089 en `grifo.conf` si es otro.
3. Confirmar que la API (8081), la IA (8099) y la analítica (8090) escuchan **solo en 127.0.0.1** en la VM; si
   no, alguien podría saltarse el gateway y el canal.
4. El servicio que publica `develop` ahora también debe correr, con Node 26.13.1 y pnpm 12.21.0:
   `pnpm install --frozen-lockfile && pnpm --filter @grifo/panel build && pnpm --filter @grifo/terminal build`
   dentro de `front/`, dejando la terminal en `/srv/grifo/front/terminal/dist`.
   Sin ese paso `/` da 404 porque `dist` no existe. Compilar a una carpeta temporal y cambiarla de golpe
   (`mv` o enlace simbólico), no compilar en sitio: durante la compilación los usuarios verían archivos a medias.
5. La VM necesita JDK 25 (la API pasó a Java 25; ya está instalado).
6. Copiar `grifo.conf` a `conf.d/` y los dos snippets a `/etc/nginx/grifo/`; `nginx -t` y `nginx -s reload`.
7. Verificar: `/version.json`, `/` carga el panel, el ingreso por el enlace de terminales con un
   administrador da 403 y los avisos en vivo siguen llegando.

## Presupuesto de tamaño

`front/panel/.size-limit.json` mide el JavaScript inicial del panel (`index-*.js` y el fragmento `ui-*.js` que
`index.html` precarga) en gzip, con tope de 250 KB, y `front/terminal/.size-limit.json` el de la terminal, con tope
de 150 KB; `pnpm tamano` (desde `front/`) corre los dos y falla si alguno se pasa. Si Vite
agrega otro fragmento precargado en `index.html`, hay que sumarlo a esa lista.
