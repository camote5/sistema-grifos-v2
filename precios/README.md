# ms-precios

Servicio interno de GRIFO v2 que **calcula, revisa y publica solo los precios de combustible de cada sede**. Spring
Boot 4.2, Java 25, PostgreSQL 17 (base propia `grifo_precios`), puerto `8082`. Diseño:
[`../docs/superpowers/specs/2026-11-25-ms-precios-design.md`](../docs/superpowers/specs/2026-11-25-ms-precios-design.md);
cómo se integra con la API: [`../docs/v2/backend.md`](../docs/v2/backend.md), sección 4.17.

```
Fuentes ─► Recolectores ─► Calculador ─► Revisor ─► Publicador ─► bandeja de salida ─► Notificador ─► API
                                                                                          ▲
                                                       la API, cada 30 s: GET /precios/vigentes?desdeVersion=N
```

## Qué hace

- Lee la **lista de precios de Petroperú** (PDF, por posición con PDFBox) cuando sale una nueva y guarda todas sus tablas.
- Calcula, por sede y combustible: `precio = redondear(costo de su planta + flete + margen)`.
- Identifica cada combustible por la **clave del catálogo estándar** (`producto.codigo`) y publica los **ocho**.
  Las rutas con `{producto}` y el campo `producto` de los precios y eventos llevan la clave. Los precios y cálculos
  apuntan al `id` del producto: renombrar el código (migración V5) no los cambia. Catálogo (26/11/26; el de la
  API, sección 4.18 de `docs/v2/backend.md`):

  | Clave | Nombre | Fuente (tabla, columna) |
  |---|---|---|
  | `GLP` | GLP vehicular | `PAGINA_1`, `GLP` (KG) |
  | `GASOHOL_REGULAR` | Gasohol Regular | `ADENDA_1`, `GASOHOL REGULAR` |
  | `GASOHOL_PREMIUM` | Gasohol Premium | `ADENDA_1`, `GASOHOL PREMIUM` |
  | `GNV` | GNV | manual, sin fuente |
  | `DIESEL_B5_S50` | Diésel B5 S-50 | `ADENDA_1`, `DIESEL B5 UV S-50` |
  | `GASOLINA_REGULAR` | Gasolina Regular | `PAGINA_1`, `GASOLINA REGULAR` |
  | `GASOLINA_PREMIUM` | Gasolina Premium | `PAGINA_1`, `GASOLINA PREMIUM` |
  | `DIESEL_B5_S50_ADITIVADO` | Diésel B5 S-50 aditivado | `ADENDA_1`, `DIESEL B5 UV S-50` (mismo costo que el diésel) |

- Un **revisor con reglas fijas** (piso, cambio por publicación, cambio en el día, salto de la lista, dato presente)
  aprueba o **retiene** cada precio con su motivo. Un retenido no se publica: sigue el vigente. El dueño puede forzarlo.
- **Publica** cada precio con una versión global correlativa y un evento en la bandeja de salida (misma transacción).
  El **notificador** avisa a la API (`POST /api/v1/interno/precios/aviso`); si la API está caída reintenta con espera
  creciente y la API se pone al día sola pidiendo `desdeVersion`.
- La API **nunca** llama a `ms-precios` durante una venta o una cotización.

## Fuentes y frecuencia

| Fuente | Qué trae | Frecuencia |
|---|---|---|
| Petroperú, página de listas y su PDF | Costo por planta (se usa en el cálculo) | cada 30 min (y al arrancar); procesa una URL o huella una sola vez |
| SUNAT, BCRP, open.er-api.com | Tipo de cambio (señal; el cálculo v1 no la usa). El primero que responda | cada 2 h |
| OilPriceAPI | Brent y WTI (señal). Sin clave usa la demo | cada 30 min |

Publicación de lo aprobado cuya vigencia ya llegó: cada 30 s. Aviso a la API: cada 5 s.

## Variables de entorno

Ver `.env.example`. Ninguna clave va en el código.

| Variable | Para qué |
|---|---|
| `GRIFO_PRECIOS_DB_URL`, `GRIFO_PRECIOS_DB_USER`, `GRIFO_PRECIOS_DB_PASSWORD` | Base propia `grifo_precios` (nunca la de la API) |
| `GRIFO_PRECIOS_PORT` | Puerto (8082) |
| `GRIFO_JWKS_URL` | JWKS de quien firma los tokens de usuario (RS256, rol en la claim `rol`): una API o, con `ms-central`, el centro |
| `GRIFO_JWT_EMISOR` | El emisor que se exige: `grifo-api` (por defecto) o `grifo-central` cuando los tokens del dueño los firma `ms-central` (backend 4.20). Se acepta **uno** solo |
| `GRIFO_PRECIOS_CLAVE_SERVICIO` | Clave compartida con la API (cabecera `X-Grifo-Servicio`); la misma en los dos lados |
| `GRIFO_API_URL` | Dónde avisar a la API. Con varias celdas (una API por sede), sus URL separadas por coma: se avisa a todas. Vacía: la bandeja de salida solo acumula |
| `GRIFO_PRECIOS_PROGRAMACION` | `false` apaga los procesos programados |
| `GRIFO_OILPRICE_CLAVE` | Clave gratuita de OilPriceAPI (opcional) |

## Precio de emergencia: el dueño es la última instancia

El automático resuelve primero (retiene, conserva el precio anterior, reintenta, reanuda solo); el dueño interviene
cuando todo lo demás falla.

- `GET /api/v1/intervencion` (DUENO): los combustibles por sede que **requieren intervención** (último cálculo
  `RETENIDO` con su motivo y desde cuándo, o una lista de Petroperú `ILEGIBLE` que sigue así pasada una hora de
  reintentos automáticos, configurable con `grifo.precios.intervencion.ilegible-minutos`) y los precios de emergencia en
  vigor.
- `POST /api/v1/precios/emergencia` (DUENO): `{sede, producto, precio, motivo}` fija a mano el precio de CUALQUIER
  combustible (motivo de 10 a 200 caracteres; precio > 0 con 2 decimales). Se publica por la vía normal (versión y evento)
  con origen `MANUAL_EMERGENCIA` y queda auditado (`precio_emergencia`: quién, cuándo, motivo, precio anterior, cómo
  terminó). Los topes de cambio del revisor no lo bloquean; si se aleja más del máximo del último publicado, la respuesta
  trae una `advertencia`.
- **Se queda en vigor** hasta que llegue una lista NUEVA que pase el revisor: entonces **el modo automático vuelve
  solo** y el evento y la auditoría lo dicen («Reanuda el modo automático…»). Recalcular la misma lista (por ejemplo al
  cambiar un parámetro) no lo pisa.
- **Reglas del revisor al reanudar** (el precio del dueño no sirve de referencia, pero la lista nueva no pasa sin
  control):
  - Los topes «Cambio por publicación» y «Cambio en el día» se miden contra el **último precio automático publicado**
    (origen `AUTOMATICO` o `FORZADO`) de esa sede y combustible, no contra el de emergencia; los cambios del día cuentan
    desde cero.
  - El «Salto de la lista» se mide contra el costo de la **última lista anterior que traía el dato**, aunque la lista
    inmediata anterior no lo trajera (el caso típico que lleva a la emergencia: Petroperú cambió el diseño).
  - Si no hay precio automático previo, solo rige ese salto de lista; y si no existe **ninguna referencia** (ni precio
    automático ni costo conocido) el cálculo queda `RETENIDO` con el motivo «Sin referencia para comparar tras una
    emergencia»: aparece en `/intervencion` y el precio de emergencia sigue en vigor hasta que el dueño lo libere o lo
    fuerce.
- `POST /api/v1/precios/emergencia/{sede}/{producto}/liberar` (DUENO): lo libera; el automático recalcula con la lista que
  rige y el revisor decide (la respuesta trae el cálculo: publicado o retenido con su motivo). Un precio manual (GNV) o una
  segunda emergencia también lo terminan.

## Límites conocidos

- **Columnas fundidas sin palabra común (m1).** Si dos encabezados de la lista de Petroperú quedan a menos de 6 pt sin
  una palabra común (p. ej. `GASOHOL REGULAR` y `GLP`) y una de las dos columnas está vacía en TODA la tabla, la
  columna fundida contiene las palabras de ambos combustibles y el buscador da a los dos el mismo valor. Es raro y el
  salto de la lista y los topes lo frenan cuando hay un precio vigente (no en el primer precio). Posible defensa futura:
  rechazar una columna cuyo nombre contenga dos `fuente_producto` distintos.
- **Reconciliación «con autoridad» y relojes desfasados (m2).** Con dos réplicas de ms-precios y relojes desfasados, una
  réplica atrasada puede informar una `version` menor que el cursor de la API; la reconciliación con autoridad contra
  ella revierte el precio unos 30 s (con un error en el registro) hasta que la siguiente consulta lo corrige. `Consultas`
  filtra con el reloj de la aplicación (`vigente_desde <= ahora`); la defensa sería usar la hora de la base o exigir dos
  observaciones seguidas antes de actuar. Con una sola réplica y NTP no ocurre.

## Despliegue en dos hosts (red, relojes, accesos)

Cuando `ms-precios` corre en otra máquina que la API:

- **El canal entre hosts debe ir cifrado** (una red privada tipo Tailscale/WireGuard o `https://` en `GRIFO_API_URL`,
  `GRIFO_JWKS_URL` y `GRIFO_PRECIOS_URL`; el código acepta ambos): por él viajan la clave de servicio y los tokens del
  dueño.
- **`/api/v1/interno/` de la API solo debe ser alcanzable desde el host de ms-precios** (firewall o el nginx de la red
  privada), nunca desde internet. El JWKS (`/api/v1/auth/jwks`) tiene que llegar también a ms-precios.
- **Los relojes de los dos hosts deben estar sincronizados (NTP):** la hora de publicación (00:00 de Lima) la decide el
  reloj de ms-precios, y la validez de los tokens JWT depende de ambos.
- Toda llamada saliente tiene tiempos de espera (fuentes 5 s/20 s; aviso a la API 2 s/5 s; descarga del JWKS 2 s/5 s,
  con las llaves ya conocidas guardadas: una caída corta de la API no rechaza tokens válidos; la caché de llaves se
  refresca cada 10 min y ante un `kid` desconocido, de modo que una llave retirada deja de valer en minutos).
- Si `GRIFO_API_URL` está definida y `GRIFO_PRECIOS_CLAVE_SERVICIO` vacía, el arranque registra un error: sin la clave la
  API rechaza todo.

## API REST

Usuarios: token de la API; **escritura solo `DUENO`, lectura `DUENO` y `ADMIN`** (las sedes, solo `DUENO`). La API:
cabecera `X-Grifo-Servicio`, solo para leer vigentes. Errores en RFC 9457.

| Ruta | Quién |
|---|---|
| `GET /api/v1/precios/vigentes?desdeVersion=N` | Servicio (API), DUENO, ADMIN |
| `GET /api/v1/precios/vigentes?sede=E01` | DUENO, ADMIN |
| `POST /api/v1/precios/manual` | DUENO (precio del GNV de una sede; `producto` es la clave) |
| `GET /api/v1/calculos?sede=&resultado=&limite=` | DUENO, ADMIN |
| `POST /api/v1/calculos/{id}/forzar` (motivo de 5 a 200 caracteres) | DUENO |
| `GET /api/v1/parametros`, `PUT /api/v1/parametros/{sede}/{producto}` (`{producto}` es la clave) | lectura DUENO, ADMIN; cambio DUENO |
| `GET/POST /api/v1/sedes`, `PUT /api/v1/sedes/{codigo}` | DUENO |
| `GET /api/v1/fuentes`, `POST /api/v1/fuentes/petroperu/revisar` | lectura DUENO, ADMIN; revisar DUENO |
| `GET /actuator/health/readiness` | público interno |

Cambiar un parámetro recalcula con la lista vigente y **publica al instante** lo aprobado; si el revisor lo retiene,
la respuesta trae el cálculo con su motivo.

## Correr y probar

```bash
# Base temporal y vacía para las pruebas (nunca una base de desarrollo)
docker exec grifo2_db createdb -U grifo grifo_precios_pruebas
cd precios && ./mvnw -B verify       # usa GRIFO_PRECIOS_DB_URL o localhost:5433/grifo_precios_pruebas
```

Las pruebas no usan internet: cada fuente tiene su archivo guardado en `src/test/resources/fuentes/` (el PDF
COMB-84-2026, la página de la lista y los JSON) y un servidor HTTP falso (`MockRestServiceServer`). Los tokens de las
pruebas se firman con una llave RSA propia (`TokensDePrueba`).

Para correrlo con la API en local: `docker exec grifo2_db createdb -U grifo grifo_precios`, luego en `precios/`
`GRIFO_JWKS_URL=http://localhost:8081/api/v1/auth/jwks GRIFO_PRECIOS_CLAVE_SERVICIO=<clave> GRIFO_API_URL=http://localhost:8081 ./mvnw spring-boot:run`
y en la API `GRIFO_PRECIOS_URL=http://localhost:8082 GRIFO_PRECIOS_CLAVE_SERVICIO=<la misma clave>`.
La semilla `../datos/semillas/precios_iniciales.py` revisa la lista y muestra los precios.
