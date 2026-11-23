# Gateway nginx de GRIFO v2

Configuración del nginx que está delante de la API, el panel y la analítica. Antes vivía solo en el
servidor de la demo; ahora entra al repositorio. Decisiones y porqué:
adenda del 22/11/26 de [`docs/superpowers/specs/2026-11-20-frontend-react-design.md`](../../../docs/superpowers/specs/2026-11-20-frontend-react-design.md).

## Archivos

| Archivo | Qué es |
|---|---|
| `grifo.conf` | La configuración real (va en `conf.d/`, contexto `http`). |
| `prueba-upstream.conf` | Solo para la prueba: servidores de mentira en 8081, 8099 y 8090. **No se despliega.** |
| `probar.sh` | Levanta un nginx 1.31.9 en Docker y comprueba el gateway con `curl`. |

## Puertos

Todos escuchan solo en `127.0.0.1`; delante va Tailscale Funnel.

| Enlace | Puerto | Hace |
|---|---|---|
| Administrador (443 en Funnel) | 8088 (el de la demo) | `X-Grifo-Canal: admin`; `/` panel compilado, `/api/` API, `/api/v1/asistente/` IA, `/api/v1/eventos` SSE, `/analitica/` Django, `/version.json` |
| Terminales | **8089 (por confirmar con el servidor)** | `X-Grifo-Canal: terminal`; `/api/`, `/api/v1/asistente/`, `/api/v1/eventos`; `/` responde 404 hasta el trabajo 3 |

Upstreams: API `127.0.0.1:8081`, IA (FastAPI) `127.0.0.1:8099`, analítica (Django) `127.0.0.1:8090`.

Puntos que importan:

- nginx **reemplaza** `X-Grifo-Canal`; la API restringe el ingreso por canal y depende de eso. nginx no
  hereda `proxy_set_header` ni `add_header` a un `location` que declara los suyos, por eso se repiten en cada
  uno. `probar.sh` lo comprueba (también con un cliente que envía el canal contrario).
- CSP, `nosniff` y `Referrer-Policy` salen en `/`, `index.html`, `/assets/` y `/version.json`.
- `index.html` va con `no-cache`; `/assets/` con `public, max-age=31536000, immutable`.
- Límite de peticiones: 20 r/s por cliente, ráfaga 40, responde 429. La clave es `X-Forwarded-For` (detrás de
  Funnel todos pueden llegar como 127.0.0.1) y, si falta, la IP de la conexión. **Son valores conservadores
  puestos sin ver los del servidor: compararlos con los que corren hoy.**
- Rutas que debe poner el servidor: panel compilado en `/srv/grifo/front/panel/dist` y el archivo de versión
  en `/srv/grifo/version.json` (ambas están al principio de `grifo.conf`; ajustarlas si el servidor usa otras).
- Los nombres `$clave_limite`, `$proto_cliente` y la zona `grifo` no deben chocar con los de la configuración actual.

## Probar

Requiere Docker (colima sirve) y Node 26.13.1 con pnpm 12.21.0 si hay que compilar el panel.

```bash
bash front/despliegue/nginx/probar.sh              # compila el panel y prueba
bash front/despliegue/nginx/probar.sh ruta/al/dist  # usa un dist ya compilado
```

Termina con `TODO EN VERDE` (código 0) o con la lista de comprobaciones que fallaron. El contenedor se borra solo.

## Lista para desplegar en el servidor

1. **Comparar primero** con la configuración que corre hoy (no estaba versionada): `nginx -T` en el servidor
   contra `grifo.conf`. Rescatar lo que haya de más (límites reales, puertos, TLS local, otras rutas).
2. Confirmar el puerto del enlace de terminales y cambiar 8089 en `grifo.conf` si es otro.
3. El servicio que publica `develop` ahora también debe correr, con Node 26.13.1 y pnpm 12.21.0:
   `pnpm install --frozen-lockfile && pnpm --filter @grifo/panel build` dentro de `front/`.
   Sin ese paso `/` da 404 porque `dist` no existe.
4. La VM necesita JDK 25 (la API pasó a Java 25; ya está instalado).
5. Copiar `grifo.conf` a `conf.d/`, `nginx -t` y `nginx -s reload`.
6. Verificar: `/version.json`, `/` carga el panel, el ingreso por el enlace de terminales con un
   administrador da 403 y los avisos en vivo siguen llegando.

## Presupuesto de tamaño

`front/panel/.size-limit.json` mide el JavaScript inicial del panel (`index-*.js` y el fragmento `ui-*.js` que
`index.html` precarga) en gzip, con tope de 250 KB; `pnpm tamano` (desde `front/`) falla si se pasa. Si Vite
agrega otro fragmento precargado en `index.html`, hay que sumarlo a esa lista.
