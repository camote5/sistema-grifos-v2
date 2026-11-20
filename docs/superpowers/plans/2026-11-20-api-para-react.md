# API para React (trabajo 1) — Implementation Plan

**Fecha:** 20/11/26

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Objetivo:** dejar Spring listo para el frontend React: listas por partes sin N+1, ventas sin
duplicar ante envíos simultáneos, monitoreo que no recorre toda la historia, OpenAPI, sesión del
navegador con renovación en cookie y avisos en vivo de la operación.

**Arquitectura:** todo en `api/` más las migraciones V25 (índice) y V26 (sesión). Los contratos que usan la app móvil y la IA no
cambian: lo nuevo se activa con parámetros (`limite`) o con la cabecera `X-Grifo-Cliente: navegador`.

**Stack:** Spring Boot 4.1.1, Java 21, Spring Security (Nimbus RS256), JPA/Hibernate, JdbcTemplate,
SseEmitter, springdoc-openapi, PostgreSQL 17, Flyway.

**Spec:** `docs/superpowers/specs/2026-11-20-frontend-react-design.md`

## Global Constraints (Restricciones globales)

- Rama `api/v2-api-para-react` desde `develop`; commits `V2: …` en minúsculas sin tildes; PR hacia `develop`.
- Pruebas contra `grifo_v2_pruebas` (puerto 5433): `cd api && ./mvnw -Dtest=<Clase> test`; al cerrar
  cada tarea, `./mvnw verify` completo en verde.
- Migraciones nuevas **V25** (índice de `venta_detalle`, Tarea 1) y **V26** (`sesion_renovacion`, Tarea 6); ninguna migración aplicada se toca.
- Sin `limite` ni cabecera `X-Grifo-Cliente`, cada endpoint responde exactamente como hoy (app móvil e IA).
- Cookies: `HttpOnly; SameSite=Strict`, `Secure` según `grifo.cookies.seguras` (`GRIFO_COOKIES_SEGURAS`,
  por defecto `true`).
- Dinero: `BigDecimal` y `numeric`; nunca `double`.
- Cada tarea actualiza la sección que le toca de `docs/v2/backend.md`.

## Review Focus (Foco de revisión)

1. Un cursor alterado a mano (`antesDe=xyz`, base64 válido con fecha rota) → 422, nunca 500.
2. Dos `POST /ventas` con el mismo uuid al mismo tiempo → una sola venta y las dos respuestas con su id.
3. Una cookie de renovación ya usada (copiada) revoca toda la familia: tampoco sirve la última emitida.
4. Desvincular un equipo o desactivar un usuario deja inservibles sus renovaciones al instante.
5. Un aviso en vivo nunca llega por una venta cuya transacción se deshizo.

---

### Task 1 (Tarea 1): Cursor y `GET /ventas` por partes, sin N+1

**Files:** Create `api/.../comun/Cursor.java`, `datos/migraciones/V25__indice_detalle_de_venta.sql`; Modify `api/.../venta/VentaController.java`,
`venta/VentaService.java` (`listar`, `respuesta`), `venta/VentaRepository.java`,
`facturacion/ComprobanteRepository.java`, `src/main/resources/application.properties`;
Test `api/src/test/java/.../comun/CursorTest.java`, `venta/VentaPorPartesTest.java`.

**Interfaces:** Produces `record Cursor(String clave, long id)` con `String codificar()` (base64url
sin relleno de `clave + "|" + id`) y `static Cursor decodificar(String)` que lanza
`ReglaDeNegocioException("El cursor no es válido")` (422) si no se puede leer; `ComprobanteRepository.deVentas(Collection<Long>)`;
cabecera `X-Siguiente`. `GET /api/v1/ventas?limite=1..200&antesDe=<cursor>`.

- [ ] Prueba que falla (`CursorTest`): ida y vuelta conserva `clave` e `id`; `decodificar("xyz")`,
  `decodificar("")` y un base64 sin `|` lanzan `ReglaDeNegocioException`.
- [ ] Prueba que falla (`VentaPorPartesTest`, 7 ventas del día): `limite=3` devuelve las 3 más nuevas
  (orden `fecha_hora desc, id desc`) y `X-Siguiente`; con ese cursor, las 3 siguientes; la tercera
  página trae 1 y **no** trae `X-Siguiente`. Sin `limite` devuelve las 7 y sin cabecera.
  `limite=0` y `limite=201` → 400. `antesDe=xyz` → 422. Con `hibernate.generate_statistics=true`,
  listar 7 ventas ejecuta como máximo 5 sentencias (hoy son unas 22).
- [ ] `VentaRepository.buscar` recibe un `Limit` y el cursor (`fechaHora < :f OR (fechaHora = :f AND id < :id)`);
  la clave del cursor es `fechaHora` en ISO-8601.
- [ ] V25: `CREATE INDEX ix_venta_detalle_venta ON venta_detalle (venta_id);` (hoy no existe; lo usan la
  carga por lotes de esta tarea y el monitoreo de la Tarea 4).
- [ ] `respuesta` deja de consultar por venta: `listar` llama una vez a `comprobantes.deVentas(ids)` y
  arma un `Map<Long, List<Comprobante>>`; `spring.jpa.properties.hibernate.default_batch_fetch_size=50`
  para detalle y pagos.
- [ ] Controller: pide `limite + 1` filas; si llegan más de `limite`, corta y pone `X-Siguiente` con el
  cursor de la última devuelta. Documentar en `backend.md` (ventas).
- [ ] `./mvnw verify` en verde. Commit `V2: ventas por partes con cursor y sin consultas por venta`.

### Task 2 (Tarea 2): `GET /comprobantes` y `GET /clientes` por partes

**Files:** Modify `api/.../facturacion/ComprobanteController.java`, `facturacion/ComprobanteService.java`
(`listar`), `facturacion/ComprobanteRepository.java` (`buscar`), `cliente/ClienteController.java`,
`cliente/ClienteService.java` (`listar`), `cliente/ClienteRepository.java`;
Test `facturacion/ComprobantesPorPartesTest.java`, `cliente/ClientesPorPartesTest.java`.

**Interfaces:** Consumes `Cursor` (Tarea 1). Comprobantes: clave = `fechaEmision` ISO, orden
`fecha_emision desc, id desc`. Clientes: clave = `razonSocial`, orden `razon_social asc, id asc`.

- [ ] Pruebas que fallan: mismas reglas que Tarea 1 (páginas, `X-Siguiente`, sin `limite` igual que
  hoy, 400 y 422). En clientes, el filtro `q` se combina con el cursor; dos clientes con la misma
  razón social no se pierden ni se repiten entre páginas.
- [ ] `ClienteService.listar` deja de cargar toda la tabla (`findAll` y ordenar en memoria): filtra y
  ordena en SQL con `Limit`.
- [ ] `./mvnw verify` en verde. Commit `V2: comprobantes y clientes por partes con cursor`.

### Task 3 (Tarea 3): la misma venta enviada dos veces a la vez

**Files:** Modify `api/.../venta/VentaService.java` (`registrar`); Test `venta/VentaSimultaneaTest.java`.

- [ ] Prueba que falla, con transacciones reales (como `BloqueoDeClienteTest`, sin `@Transactional`
  en la prueba): dos hilos envían el mismo `VentaRequest` (mismo uuid) a la vez con el token del
  operador. Resultado: una fila en `venta` con ese uuid, una respuesta 201 y otra 200, las dos con el
  mismo `ventaId`. Hoy la segunda responde 409.
- [ ] Al inicio de `registrar`, antes de `findByUuid`: `SELECT pg_advisory_xact_lock(?)` con
  `uuid.getMostSignificantBits() ^ uuid.getLeastSignificantBits()`. La segunda petición espera al
  commit de la primera y la encuentra.
- [ ] `./mvnw verify` en verde. Commit `V2: la misma venta enviada a la vez se registra una vez`.

### Task 4 (Tarea 4): monitoreo del día sin recorrer la historia, hilos virtuales y pool

**Files:** Modify `api/.../monitoreo/MonitoreoService.java` (`hoy`), `src/main/resources/application.properties`,
`api/.env.example`; Test `monitoreo/MonitoreoDelDiaTest.java`.

- [ ] Prueba que falla: con 300 filas de `venta_detalle` de días anteriores y 3 ventas de hoy,
  `hoy()` da los totales correctos (ventas, total, galones) y `EXPLAIN (ANALYZE, FORMAT JSON)` de
  `MonitoreoService.SQL_HOY` lee de `venta_detalle` como máximo 10 filas (suma de `Actual Rows` ×
  `Actual Loops` de los nodos con `Relation Name` = `venta_detalle`). Hoy lee las 303.
- [ ] La consulta pasa a una constante `static final String SQL_HOY` (visible para la prueba del paquete).
- [ ] Reescribir la subconsulta: `LEFT JOIN LATERAL (SELECT sum(cantidad) … WHERE vd.venta_id = v.id)`
  o agrupar dentro de un `WITH` limitado a las ventas del día.
- [ ] `spring.threads.virtual.enabled=true`; `spring.datasource.hikari.maximum-pool-size=${GRIFO_DB_POOL:20}`
  (y la variable en `.env.example`).
- [ ] `./mvnw verify` en verde (incluye `ConcurrenciaDeJornadaTest`, `BloqueoDeClienteTest` y las de
  avisos, que usan hilos). Commit `V2: monitoreo del dia sin recorrer la historia e hilos virtuales`.

### Task 5 (Tarea 5): OpenAPI

**Files:** Modify `api/pom.xml`, `api/.../comun/SeguridadConfig.java`, `application.properties`,
`api/.env.example`; Test `comun/OpenApiTest.java`.

**Interfaces:** Produces `GET /v3/api-docs` (JSON OpenAPI 3) para `front/compartido/api` (trabajo 2).

- [ ] Prueba que falla: sin token → 401; ADMIN → 200 y el documento trae `/api/v1/ventas` y
  `/api/v1/auth/login`; OPERADOR → 403; con `grifo.openapi.publico=true` → 200 sin token.
- [ ] Dependencia `springdoc-openapi-starter-webmvc-api` en la versión compatible con Spring Boot 4.1
  (confirmar en el repositorio de springdoc; sin Swagger UI). Regla en `SeguridadConfig` según
  `grifo.openapi.publico` (`GRIFO_OPENAPI_PUBLICO`, por defecto `false`).
- [ ] `./mvnw verify` en verde. Commit `V2: documento openapi para generar los tipos del front`.

### Task 6 (Tarea 6): V26 y sesión del navegador con renovación rotada

**Files:** Create `datos/migraciones/V26__sesion_de_navegador.sql`, `api/.../auth/SesionDeNavegador.java`
(entidad), `auth/SesionDeNavegadorRepository.java`, `auth/SesionesDeNavegador.java` (servicio),
`auth/CookiesDeSesion.java`; Modify `auth/AuthController.java`, `auth/AuthService.java`,
`auth/TokenService.java`, `comun/SeguridadConfig.java`, `application.properties`, `api/.env.example`,
`GrifoApiApplicationTests.java` (49 → 50 tablas); Test `auth/SesionDeNavegadorTest.java`.

**Interfaces:**
- Tabla `sesion_renovacion(id bigserial PK, usuario_id int NOT NULL REFERENCES usuario(id),
  sesion_terminal_id bigint REFERENCES sesion_terminal(id), familia uuid NOT NULL, token_hash char(64)
  NOT NULL UNIQUE, creado_en timestamptz NOT NULL, vence_en timestamptz NOT NULL, usado_en timestamptz,
  revocado_en timestamptz)`; índices en `familia` y en `usuario_id` donde `revocado_en IS NULL`.
- `TokenService.emitir(Usuario, SesionTerminal, Duration)` (las firmas actuales delegan con `grifo.jwt.duracion`).
- `SesionesDeNavegador`: `String abrir(Usuario, SesionTerminal)` → valor de la cookie;
  `Renovada rotar(String valor)` → `record Renovada(Usuario usuario, SesionTerminal sesion, String nuevoValor)`;
  `void revocarFamiliaDe(String valor)`; `void revocarDeSesionTerminal(Long sesionId)`;
  `void revocarDeUsuario(Integer usuarioId)`.
- `POST /api/v1/auth/renovar-sesion` (público para Spring Security; exige cookie y cabecera).
- Propiedades `grifo.sesion.acceso-navegador=${GRIFO_ACCESO_NAVEGADOR:15m}`,
  `grifo.sesion.renovacion=${GRIFO_RENOVACION_DURACION:12h}`, `grifo.cookies.seguras=${GRIFO_COOKIES_SEGURAS:true}`.

- [ ] Prueba que falla (`SesionDeNavegadorTest`):
  - login sin cabecera: igual que hoy (`expiraEnSegundos` = 28800, sin `Set-Cookie`);
  - login con `X-Grifo-Cliente: navegador`: `expiraEnSegundos` = 900 y `Set-Cookie: grifo_renovacion=…;
    Path=/api/v1/auth; HttpOnly; SameSite=Strict`; en la base solo está el SHA-256 del valor;
  - `renovar-sesion` con cookie y cabecera → 200, token nuevo y cookie distinta;
  - sin la cabecera → 403; sin cookie → 401; cookie vencida (`vence_en` en el pasado) → 401;
  - usar **otra vez** la cookie anterior → 401 y la familia queda revocada: la cookie nueva tampoco sirve;
  - `login-pin` con cabecera: la fila guarda `sesion_terminal_id`; un ingreso **pendiente** no
    recibe cookie, y `POST /auth/renovar` con cabecera, ya aprobado, sí la entrega.
- [ ] Migración V26; actualizar `GrifoApiApplicationTests` a 50 tablas con el comentario `sesion_renovacion (V26)`.
- [ ] `SesionesDeNavegador.rotar` bloquea la fila (`PESSIMISTIC_WRITE`), y si `usado_en` o
  `revocado_en` no son nulos revoca la familia (en una transacción aparte, `REQUIRES_NEW`, para que
  quede aunque la respuesta sea 401) y lanza `CredencialesInvalidasException`.
- [ ] `CookiesDeSesion`: arma y borra cookies con `ResponseCookie` (nombre, ruta, `maxAge`, flags de
  las restricciones globales).
- [ ] Documentar en `backend.md` (4.1, sesión del navegador). `./mvnw verify` en verde. Commit
  `V2: sesion del navegador con renovacion rotada en cookie (v26)`.

### Task 7 (Tarea 7): cerrar la sesión revoca las renovaciones

**Files:** Modify `auth/AuthController.java` (`salir`), `terminal/TerminalService.java`
(`rechazar`, `cerrarSesion`, `cerrarSesionesDe`, `desvincularEquipo`), `usuario/UsuarioService.java`
(`actualizar` cuando `activo` pasa a false, `cambiarMiClave`); Test `auth/RevocacionDeSesionTest.java`.

**Interfaces:** Consumes `SesionesDeNavegador.revocarDeSesionTerminal` y `revocarDeUsuario` (Tarea 6).

- [ ] Prueba que falla: en cada caso, `renovar-sesion` con la cookie vigente responde 401 después de:
  `POST /auth/salir` (que además responde `Set-Cookie` con `Max-Age=0`); rechazar la sesión de terminal;
  cerrar la sesión; desvincular el equipo; desactivar el usuario; cambiar la contraseña. Una sesión
  del panel de **otro** usuario sigue renovando.
- [ ] Llamar a la revocación en cada punto, dentro de la misma transacción.
- [ ] `./mvnw verify` en verde. Commit `V2: cerrar o desvincular revoca las renovaciones del navegador`.

### Task 8 (Tarea 8): credencial del equipo y activación en cookie

**Files:** Modify `terminal/ActivacionController.java` (`solicitar`, `canjear`), `auth/AuthController.java`
(`operadoresDeTerminal`, `loginConPin`), `auth/dto/LoginPinRequest.java` y `auth/dto/CredencialDeTerminal.java`
(`terminal` deja de ser obligatorio en el DTO; se valida que llegue por cuerpo o cookie),
`auth/CookiesDeSesion.java`; Test `terminal/CredencialEnCookieTest.java`.

**Interfaces:** cookies `grifo_activacion` (`Path=/api/v1/activacion`, vence con la solicitud, 30 min)
y `grifo_terminal` (`Path=/api/v1/auth`, sin vencimiento: vive hasta que se desvincula).

- [ ] Prueba que falla: con `X-Grifo-Cliente: navegador`, `solicitar` deja `grifo_activacion`; `canje`
  sin `secreto` en el cuerpo lo toma de la cookie y deja `grifo_terminal`; `operadores` y `login-pin`
  sin `terminal` en el cuerpo la toman de la cookie; sin cuerpo ni cookie → 400 con el mensaje de
  hoy. Sin la cabecera, todo igual que hoy (la respuesta sigue trayendo `secreto` y `credencial`).
  Con la cabecera, las respuestas **no** traen `secreto` ni `credencial` en el cuerpo.
- [ ] `./mvnw verify` en verde. Commit `V2: credencial del equipo y activacion en cookie para el navegador`.

### Task 9 (Tarea 9): avisos en vivo de la operación

**Files:** Create `aviso/EventosDeOperacion.java`; Modify `aviso/AvisosEnVivo.java`,
`venta/VentaService.java` (`registrar`), `facturacion/EmisorComprobantes.java` (`intentar`),
`caja/CajaService.java` (`abrir`, `entregar`, `cerrar`), `producto/ProductoService.java`
(`cambiarPrecio`), `estacion/EstacionService.java` (`cambiarBloqueo`); Test `aviso/AvisosDeOperacionTest.java`.

**Interfaces:** `EventosDeOperacion` con los records `VentaRegistrada(Long ventaId, Short estacionId,
Integer islaId, Integer cajaId, BigDecimal total, String medio)`, `ComprobanteActualizado(Long comprobanteId,
Long ventaId, Short estacionId, String estado)`, `CajaCambiada(Integer cajaId, Short estacionId,
Integer operadorId, String estado)`, `PrecioCambiado(Integer productoId, BigDecimal precio)`,
`EstacionBloqueada(Short estacionId, boolean bloqueada, String motivo)`. Nombres SSE: `venta`,
`comprobante`, `caja`, `precio`, `bloqueo`. `medio` = el medio de mayor monto, o `MIXTO`.

- [ ] Prueba que falla (suscriptores reales como en las pruebas de avisos existentes): al registrar una
  venta, un administrador recibe `venta` con su `ventaId` y `total`; un operador de **otra** estación
  no la recibe. Un operador recibe `precio` y `bloqueo` de su estación y `caja` solo de su caja. Si
  la transacción de la venta falla (crédito sin línea, por ejemplo), no llega ningún `venta`.
- [ ] Los servicios publican con `ApplicationEventPublisher`; `AvisosEnVivo` escucha con
  `@TransactionalEventListener(phase = AFTER_COMMIT)` y envía a los suscriptores que correspondan
  (`Suscriptor` gana `estacionId`, que se toma al canjear el ticket).
- [ ] Documentar en `backend.md` (4.2, eventos). `./mvnw verify` en verde. Commit
  `V2: avisos en vivo de ventas, comprobantes, cajas, precios y bloqueos`.

---

## Cobertura de la spec

| Spec | Tarea |
|---|---|
| 4. Sesión (opción A) | 6, 7, 8 |
| 5. Avisos en vivo | 9 |
| 6. Ventas sin duplicar | 3 |
| 7. Listas por partes | 1, 2 |
| 8. Rendimiento | 1, 4 |
| 9. OpenAPI | 5 |
| 3, 10, 11 (nginx, réplica, pantallas) | Trabajos 2 y 3 |
