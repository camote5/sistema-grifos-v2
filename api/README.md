# api/ — API REST

Responsable: **Manuel Vega** (Backend y API)

Núcleo de negocio del sistema. Las tres aplicaciones consumen esta API.

- Java 25 · Spring Boot 4.2.0 · Maven
- Web MVC, Data JPA, Validation, Actuator, Flyway y el driver de PostgreSQL

> La VM necesita JDK 25 antes de fusionar: el servicio de despliegue compila con `mvnw`.

## Levantar la API

Primero la base de datos, que vive en `datos/`:

```bash
cd ../datos && docker compose up -d
```

Después la API:

```bash
./mvnw spring-boot:run          # http://localhost:8080
```

### Como celda de una sede

Con `GRIFO_SEDE_CODIGO` la API es la instalación de **una** sede (docs/v2/backend.md 4.19): adopta la estación de
una base nueva, toma sus series (`GRIFO_SEDE_SERIE`) y no admite crear más estaciones. Variables en `.env.example`.

```bash
GRIFO_SEDE_CODIGO=E02 GRIFO_SEDE_NOMBRE="Sede Norte" GRIFO_SEDE_ANEXO=0001 GRIFO_SEDE_SERIE=2 ./mvnw spring-boot:run
```

Si la base tiene más de una estación, o la configuración pide cambiar el código de una estación con ventas o una serie
que ya emitió, la API no arranca y dice por qué.

## Comprobar que está viva

| Endpoint | Qué devuelve |
|---|---|
| `GET /api/salud` | Estado, versión de PostgreSQL y cuántas tablas ve |
| `GET /actuator/health` | Salud del servicio con el detalle de la conexión a la base |

```bash
curl -s localhost:8080/api/salud
```

## Base de datos

**Este proyecto no define el modelo**: lo hace `datos/migraciones/` (GRIFO-12), que es la
fuente única. Maven copia esos scripts a `db/migration` al compilar y Flyway los aplica al
arrancar, así que el jar viaja con las migraciones dentro. Hibernate está en `ddl-auto=none`:
nadie crea tablas desde el código.

Para apuntar a otra base, sin tocar el código:

```bash
GRIFO_DB_URL=jdbc:postgresql://host:5432/grifo GRIFO_DB_USER=usuario GRIFO_DB_PASSWORD=clave ./mvnw spring-boot:run
```

## Seguridad

La API usa tokens JWT (GRIFO-18): `POST /api/v1/auth/login` devuelve un token que dura 8 horas
y se envía en cada petición con la cabecera `Authorization: Bearer <token>`. El token lleva el rol
del usuario, y con él se decide a qué rutas puede entrar (GRIFO-19).

### Permisos por rol

Las reglas están en `comun/SeguridadConfig.java`. **Todo endpoint de negocio nuevo debe ir bajo
uno de estos prefijos**; si no, solo exigirá sesión iniciada, sin control de rol.

| Rutas | Consultar (GET) | Crear, modificar, eliminar |
|---|---|---|
| `/api/v1/productos`, `/api/v1/tanques`, `/api/v1/islas` | ADMIN, CAJERO, PLAYERO | ADMIN |
| `/api/v1/recepciones`, `/api/v1/mediciones` | ADMIN, CAJERO, PLAYERO | ADMIN |
| `/api/v1/lecturas`, `/api/v1/despachos` | ADMIN, CAJERO, PLAYERO | ADMIN, PLAYERO |
| `/api/v1/ventas`, `/api/v1/turnos-caja` | ADMIN, CAJERO | ADMIN, CAJERO |
| `/api/v1/clientes` | ADMIN, CAJERO | ADMIN |
| `/api/v1/reportes`, `/api/v1/usuarios`, `POST /api/v1/auth/registro` | ADMIN | ADMIN |
| `/api/salud`, `POST /api/v1/auth/login` | Público | Público |
| `POST /api/v1/auth/terminal/operadores`, `POST /api/v1/auth/login-pin` (v2) | Público con credencial de terminal | — |
| `/api/v1/jornadas/actual/**` (v2, 4.14) | OPERADOR | OPERADOR |
| `/api/v1/jornadas/**`, `/api/v1/programacion/**`, `/api/v1/personal/**` (v2, 4.14) | ADMIN | ADMIN |
| Cualquier otra ruta, por ejemplo `/api/v1/auth/yo` | Con sesión | Con sesión |

Sin token, o con un token alterado o vencido, la respuesta es **401**; con un rol sin permiso,
**403**. Ambas con el mismo formato RFC 9457 que el resto de errores:

```json
{"type":"about:blank","title":"Acceso denegado","status":403,
 "detail":"Tu rol no tiene permiso para esta operación","instance":"/api/v1/ventas"}
```

## Endpoints

| Método y ruta | Quién | Historia |
|---|---|---|
| `POST /api/v1/auth/login` | Público | GRIFO-18 |
| `POST /api/v1/auth/terminal/operadores` (operadores con PIN) | Terminal activa | v2, 4.2 |
| `POST /api/v1/auth/login-pin` | Terminal activa | v2, 4.2 |
| `POST /api/v1/usuarios/{id}/pin` | ADMIN | v2, 4.2 |
| `POST /api/v1/auth/renovar` (token de trabajo tras la aprobación) | Con sesión de terminal | v2, 4.2 |
| `POST /api/v1/auth/eventos/ticket` | Con sesión | v2, 4.2 |
| `GET /api/v1/eventos?ticket=` (avisos en vivo, SSE) | Ticket vigente | v2, 4.2 |
| `GET /api/v1/terminales/solicitudes` | ADMIN, DUENO | v2, 4.2 |
| `POST /api/v1/terminales/sesiones/{id}/aprobar`, `…/rechazar` | ADMIN | v2, 4.2 |
| `GET /api/v1/jornadas/actual` (contador de la terminal) · `POST /api/v1/jornadas/actual/cierre` («Cerrar turno») | OPERADOR (la suya) | v2, 4.14 |
| `PUT /api/v1/jornadas/{id}` `{entrada, salida, motivo}` (corrección con motivo) | ADMIN | v2, 4.14 |
| `GET /api/v1/programacion?desde&hasta` · `GET /api/v1/programacion/turnos` · `PUT /api/v1/programacion` `{trabajadorId, fecha, turnoId, motivo}` (motivo obligatorio en un día pasado) · `POST /api/v1/programacion/copiar-semana` `{desde}` | ADMIN | v2, 4.14 |
| `GET /api/v1/personal/resumen?desde&hasta` · `GET /api/v1/personal/{trabajadorId}/jornadas` · `GET /api/v1/personal/anomalias` | ADMIN | v2, 4.14 |
| `GET /api/v1/auth/yo` | Con sesión | GRIFO-18 |
| `POST /api/v1/auth/registro` | ADMIN | GRIFO-18 |
| `GET /api/v1/productos?tipo=COMBUSTIBLE&soloActivos=true` | Todos | GRIFO-24 |
| `GET /api/v1/productos/{id}` | Todos | GRIFO-24 |
| `POST /api/v1/productos` | ADMIN | GRIFO-24 |
| `PUT /api/v1/productos/{id}` (nombre y activo) | ADMIN | GRIFO-24 |
| `PUT /api/v1/productos/{id}/precio` | ADMIN | GRIFO-24 |
| `GET /api/v1/productos/{id}/precios` (historial) | Todos | GRIFO-24 |
| `GET /api/v1/islas?soloActivas=true` (islas → surtidores → mangueras) | Todos | GRIFO-31 |
| `GET /api/v1/islas/{id}` | Todos | GRIFO-31 |
| `POST /api/v1/islas` `{estacionId}` (agrega la isla siguiente con sus 2 terminales, V14) · `PUT /api/v1/islas/{id}` (nombre y activo) | ADMIN | GRIFO-31, v2 4.1 |
| `POST /api/v1/activacion/solicitudes` · `POST /api/v1/activacion/canje` (activar un equipo) | Público | v2 4.1 |
| `GET /api/v1/terminales/activaciones` · `POST …/activaciones/{id}/aprobar` y `…/rechazar` | ADMIN (el dueño solo consulta) | v2 4.1 |
| `POST /api/v1/islas/{id}/surtidores` · `PUT …/surtidores/{surtidorId}` (activo) | ADMIN | GRIFO-31 |
| `POST …/surtidores/{surtidorId}/mangueras` · `PUT …/mangueras/{mangueraId}` | ADMIN | GRIFO-31 |
| `GET /api/v1/tanques?soloActivos=true` · `GET /api/v1/tanques/{id}` | Todos | GRIFO-23 |
| `POST /api/v1/tanques` · `PUT /api/v1/tanques/{id}` (niveles de alerta y activo) | ADMIN | GRIFO-23 |
| `GET /api/v1/lecturas?fecha=&turnoId=&mangueraId=` (sin fecha, las de hoy) | Todos | GRIFO-32 |
| `POST /api/v1/lecturas` (abre el turno con la lectura inicial) | PLAYERO, ADMIN | GRIFO-32 |
| `GET /api/v1/despachos?fecha=&mangueraId=&trabajadorId=` (sin fecha, los de hoy) · `GET …/{id}` | Todos | GRIFO-38 |
| `POST /api/v1/despachos` (201 nuevo; 200 si el `uuidDispositivo` ya existía) | PLAYERO, ADMIN | GRIFO-38 |
| `PUT /api/v1/lecturas/{id}/final` (cierra con la lectura final) | PLAYERO, ADMIN | GRIFO-32 |
| `GET /api/v1/recepciones?desde=&hasta=&tanqueId=` (sin fechas, las de hoy) · `GET …/{id}` | Todos | GRIFO-25 |
| `POST /api/v1/recepciones` (descarga de una cisterna en un tanque) | ADMIN | GRIFO-25 |
| `GET /api/v1/tanques/stock?soloActivos=true` · `GET /api/v1/tanques/{id}/stock` | Todos | GRIFO-26 |
| `GET /api/v1/mediciones?desde=&hasta=&tanqueId=` · `POST /api/v1/mediciones` (medición física) | Todos · ADMIN | GRIFO-27 |
| `GET /api/v1/tanques/merma?fecha=` · `GET /api/v1/tanques/{id}/merma?fecha=` | Todos | GRIFO-27 |

**Lecturas de contómetro:** se registran por manguera, fecha y turno, sin repetir (409). Al
cerrar, la final no puede ser menor que la inicial (422) y la respuesta trae los galones
despachados. No se registran fechas futuras ni mangueras inactivas. El contómetro solo avanza
(GRIFO-33): la inicial no puede ser menor que la final del turno anterior de la misma manguera (o
su inicial, si sigue abierto), y si ya existe un turno posterior, ninguna lectura supera su inicial
(422 con el turno y la lectura de referencia).

**Despachos:** la app envía `uuidDispositivo`, `mangueraId`, `galones` y, si lo registró sin señal,
`fechaHora`. La API pone el precio vigente del producto a esa hora y calcula el monto. Reenviar el
mismo `uuidDispositivo` devuelve el despacho ya guardado (200) y no lo duplica. El trabajador sale
del usuario del token (`usuario.trabajador_id`): sin vínculo, o con trabajador o manguera
inactivos, responde 422. Se aceptan hasta 5 minutos de reloj adelantado.

**Islas:** cada manguera toma combustible de un tanque, y por eso la respuesta indica qué producto
despacha. Los códigos de isla y de surtidor son únicos en todo el grifo; el número de manguera
(de 1 a 8) es único dentro de su surtidor. Una manguera no puede conectarse a un tanque inactivo
(422).

**Tanques:** cada tanque guarda un solo producto, que debe ser de combustible (422 si es de
tienda). Los niveles de alerta cumplen crítico < mínimo < capacidad, igual que el CHECK de la base,
y se rechazan con un mensaje claro (422). La capacidad y el producto no se editan: son físicos y
las recepciones y despachos dependen de ellos. El código es único y se guarda en mayúsculas.

**Precios:** cambiar el precio cierra el vigente y abre el nuevo en el mismo instante, así que el
historial no tiene huecos y siempre hay un solo precio vigente (lo garantiza también el índice
`ux_precio_vigente` de la base). El código, el tipo y la unidad de un producto no se editan,
porque las ventas registradas dependen de ellos. Todas las fechas se responden en hora de Perú.

**Recepciones de cisterna:** registran el combustible que entra a un tanque activo, con su guía de
remisión y su volumen. La hora es opcional (por defecto, la actual) y no puede ser futura. Una
cisterna puede descargar en varios tanques con la misma guía, pero no dos veces en el mismo (409),
y lo recibido no puede superar el espacio libre del tanque (422).

**Stock:** es lo recibido de las cisternas menos lo despachado por todas las mangueras del tanque.
No se guarda: se calcula en cada consulta con SQL sobre los datos base. La respuesta trae el
porcentaje de llenado, el espacio libre y el nivel: `NORMAL`, `BAJO` (en o bajo el mínimo) o
`CRITICO` (en o bajo el crítico).

**Mermas:** la merma es el inventario teórico menos el medido físicamente, en galones y en
porcentaje del teórico. El periodo va de la medición anterior a la última (hasta el cierre del día
`fecha`, si se indica): teórico = medición anterior + recepciones − despachos del periodo. Con una
sola medición, el periodo empieza en cero. Positiva, falta combustible; negativa, sobra. Sin
mediciones, `calculada` es `false` y `mensaje` dice que no hay datos suficientes. Las mediciones
no superan la capacidad del tanque (422) y se registran como `MANUAL`.

Al desplegar (GRIFO-72), dos cosas que en local se dejan abiertas a propósito:

```bash
MANAGEMENT_ENDPOINT_HEALTH_SHOW_DETAILS=when-authorized   # deja de mostrar el detalle de la base
GRIFO_DB_PASSWORD=...                                     # nunca la contraseña de desarrollo
```

## Pruebas

```bash
./mvnw verify
```

Necesitan la base levantada. Comprueban que el contexto arranca y que el modelo de GRIFO-12
está aplicado (28 tablas y los 3 roles), el inicio de sesión (`AuthControllerTest`) y la matriz de
permisos por rol (`PermisosPorRolTest`). En CI, GitHub Actions levanta un PostgreSQL 17 para esto.
