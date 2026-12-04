# ms-central

Servicio del **centro** de GRIFO v2: lo que es de toda la empresa y no de una sede. Spring Boot 4.2, Java 25,
PostgreSQL 17 (base propia `grifo_central`), puerto `8083`. Diseño:
[`../docs/superpowers/specs/2026-11-26-reestructuracion-en-celdas-design.md`](../docs/superpowers/specs/2026-11-26-reestructuracion-en-celdas-design.md);
cómo se integra con cada sede: [`../docs/v2/backend.md`](../docs/v2/backend.md), sección 4.20.

```
App del dueño ──► ms-central ◄── latido cada 30 s ── celda E01 (API + base de la sede)
   (token DUENO)      │        ◄── latido cada 30 s ── celda E02
                      └─ órdenes (bloquear, desbloquear) en la respuesta al latido
```

## Qué hace

- **Cuenta e ingreso del dueño.** Es el único que firma sus tokens (RS256, emisor `grifo-central`, rol `DUENO`) y
  publica la llave en `/api/v1/auth/jwks`. Las celdas y `ms-precios` los verifican con esa llave. Ninguna sede guarda
  la contraseña del dueño. Cinco ingresos fallidos seguidos hacen esperar 15 minutos. El usuario tiene 33 caracteres
  como mucho (cada sede le crea una cuenta espejo `usuario@centro`) y la contraseña, entre 8 y 72.
- **Registro de sedes.** Código, nombre, dirección, anexo SUNAT, URL pública y **número de serie** de comprobantes
  (`F00n`, `B00n`, `FC0n`, `BC0n`): lo reparte el centro para que dos sedes no coincidan.
- **Clave de cada celda.** Se genera al registrar la sede y se muestra **una sola vez**; aquí se guarda su SHA-256.
  Renovarla invalida la anterior en el acto.
- **Latido.** Cada celda informa cada 30 s su versión, su última venta, si está bloqueada y qué serie usa. Con eso el
  dueño ve qué sedes están en línea y sus alertas.
- **Órdenes.** El dueño bloquea o desbloquea una sede; la orden viaja en la respuesta al siguiente latido y se cierra
  cuando la celda confirma. **El centro nunca llama a una celda**: siempre empieza la celda.

## Endpoints

Todos bajo `/api/v1`. Errores en RFC 9457.

| Quién | Endpoint | Qué hace |
|---|---|---|
| Público | `POST /auth/login` `{username, password}` | `{token, expiraEn, usuario}` |
| Público | `GET /auth/jwks` | Llave pública de firma |
| Dueño | `GET /auth/yo`, `POST /auth/renovar`, `POST /auth/clave` `{actual, nueva}` | Su sesión |
| Dueño | `GET /sedes`, `GET /sedes/{codigo}` | Sedes con su estado (`enLinea`, `ultimoLatido`, `alertas`, …) |
| Dueño | `POST /sedes` `{codigo, nombre, direccion?, anexo?, numeroSerie?, urlPublica?}` | Registra; responde `{sede, clave}` |
| Dueño | `PUT /sedes/{codigo}` | Corrige nombre, dirección, anexo, URL o la da de baja (`activa`); lo que no se envía no cambia. Una sede de baja no late ni recibe órdenes |
| Dueño | `POST /sedes/{codigo}/clave` | Renueva la clave de la celda |
| Dueño | `POST /sedes/{codigo}/bloqueo` `{bloquear, motivo}` | Deja la orden; bloquear exige motivo |
| Dueño | `GET /sedes/{codigo}/ordenes` | Las últimas 50 órdenes y su estado |
| Dueño | `GET /sedes/{codigo}/sincronizacion` | Último lote recibido y cuántas filas de la sede tiene el centro |
| Dueño | `GET /novedades?despuesDe=&limite=&sede=` | Las novedades de todas las sedes, con el número del centro (4.29); `sede` filtra la lista, `ultimo` y `total` |
| Dueño | `GET /precios/panorama` | Alertas y pronóstico de precios que calcula ms-precios (solo lectura; 4.17): caché de 60 s, el último bueno de menos de 10 min con `desactualizado=true` o `disponible=false`; variables `GRIFO_CENTRAL_PRECIOS_URL` y `GRIFO_CENTRAL_PRECIOS_CLAVE_SERVICIO` |
| Celda | `POST /celdas/latido` (cabeceras `X-Grifo-Celda`, `X-Grifo-Celda-Clave`) | Informa y recibe órdenes |
| Celda | `POST /celdas/eventos` `{version, lote, filas:[{tabla, id, borrada?, datos}]}` | Envía lo que pasó en su sede; responde `{version, recibidas, ignoradas}` |

**Alertas de una sede:** `SIN_CONEXION` (sin latido en 90 s), `SERIE_DISTINTA` (la celda usa otro número de serie que el
asignado), `BLOQUEO_SIN_APLICAR` (la sede no está como el dueño la dejó) y `SINCRONIZACION_ATRASADA` (tiene envíos
pendientes y el centro no recibe un lote suyo hace más de 10 minutos).

**Contrato del latido (versión 1).** Envía `{version, versionApi, ultimaVentaEn, pendientesDeEnvio, bloqueada,
numeroSerie, confirmaciones:[{orden, resultado}]}` y recibe `{version, sede:{codigo, numeroSerie, bloqueada},
ordenes:[{id, tipo, motivo, creadaPor}]}`. Solo crece: los campos desconocidos se ignoran en los dos lados.

## La puerta del dueño

`ms-central` responde también las rutas que la app del dueño ya usaba contra una sede (`/api/v1/monitoreo/…`,
`/api/v1/estaciones/{id}/bloqueo`, `/api/v1/reportes/serie…`, `/api/v1/productos…`), reuniendo todas las sedes: la
app solo cambia de dirección. Lo que es en vivo se le pide a cada sede con el token del dueño
(`GRIFO_CENTRAL_CELDAS=E01=http://…,E02=…`); si una no responde, se muestra lo último que sincronizó. Además, solo
en el centro, `GET /api/v1/reportes/meses?desde=AAAA-MM&hasta=AAAA-MM[&sede=E01]` da las ventas por mes y sede del
consolidado para comparar (hasta 24 meses, con ceros donde no hubo ventas). Detalle y tabla de rutas: sección 4.23
del backend.

## Modelo consolidado

El esquema `consolidado` es una **copia de solo lectura** de cada sede (ventas, cajas, comprobantes, catálogo de
playa y stock), con `sede_id` en cada fila y llave `(sede_id, id)`. Tiene las mismas columnas que las vistas del
esquema `analitica` de una sede. No hay claves foráneas entre sus tablas (las filas llegan en cualquier orden) y todo
salvo la llave admite nulo (una celda de otra versión puede no enviar una columna). Recibir dos veces la misma fila
deja lo mismo. Detalle: sección 4.21 del backend.

## Esquema `analitica`

Las mismas vistas que el esquema `analitica` de una sede, sobre el consolidado: la analítica (Django) del centro usa
las mismas consultas. Cada id es único en la empresa (`sede × 10¹² + id`); `estacion` es la sede. El usuario de la
analítica hereda el rol `grifo_analitica_centro`, que **crea el despliegue** (ms-central no puede crear roles; los
comandos están en 4.22) y que solo lee estas vistas. `consolidado.estacion` no se usa en ellas: la estación es la sede. Detalle: sección 4.22 del backend.

## Ejecutar y probar

```bash
createdb -h localhost -p 5433 -U grifo grifo_central      # una vez, en el Postgres de datos/docker-compose.yml
GRIFO_CENTRAL_DUENO_USERNAME=dueno GRIFO_CENTRAL_DUENO_PASSWORD=<8 o más> ./mvnw spring-boot:run

# pruebas: contra una base temporal y vacía, nunca la de desarrollo
GRIFO_CENTRAL_DB_URL=jdbc:postgresql://localhost:5434/grifo_central_pruebas ./mvnw test
```

Variables: [`.env.example`](.env.example). Una celda se conecta con `GRIFO_CENTRAL_URL` y `GRIFO_CELDA_CLAVE`
(sección 4.20 del backend).

## Operación

Sumar o retirar una sede, respaldos, alertas y qué pasa cuando algo cae: [`../docs/v2/operacion-de-celdas.md`](../docs/v2/operacion-de-celdas.md).

## Reglas

- Escribe solo en `grifo_central`. No lee ni escribe la base de ninguna sede ni la de `ms-precios`.
- Migraciones nuevas en `src/main/resources/db/migration/`; nunca se edita una existente.
- El contrato del latido solo crece; lo que se quita, una versión después.
