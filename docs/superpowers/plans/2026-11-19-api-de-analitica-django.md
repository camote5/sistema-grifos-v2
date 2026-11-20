# API de analítica en Django — Implementation Plan

**Fecha:** 19/11/26

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Objetivo:** Django + DRF sirve los reportes con los mismos números que Spring, en solo lectura y sin
datos sensibles; Spring firma los tokens con RS256; `web/` se retira.

**Arquitectura:** Spring publica una JWKS y Flyway (V24) crea el esquema `analitica` de vistas y el rol
de solo lectura. `analitica/` consulta esas vistas con SQL directo y responde con la forma del DTO
`Reporte` de Spring, sin `inventario`.

**Stack:** Spring Boot 4.1 (Nimbus, RSA), PostgreSQL 17, Django 6.1, DRF, psycopg 3, PyJWT[crypto],
simplejson.

**Spec:** `docs/superpowers/specs/2026-11-19-api-de-analitica-django-design.md`

## Global Constraints (Restricciones globales)

- Rama `analitica/v2-api-de-analitica`, commits `V2: …` en minúsculas sin tildes, PR hacia `develop`.
- Pruebas de `api/` contra `grifo_v2_pruebas` (puerto 5433); las de `analitica/` crean y borran su
  propia base temporal aplicando `datos/migraciones` en orden de versión.
- Migración nueva **V24**; ninguna migración aplicada se toca.
- Sin credenciales en el repositorio; `.env.example` con nombres, sin valores reales.
- Dinero y volúmenes: `numeric` en SQL y `Decimal` en Python; nunca `float`.

## Review Focus (Foco de revisión)

1. Un token HS256 viejo o firmado con otra llave RSA debe ser rechazado por Spring y por Django.
2. El rol `grifo_analitica` no debe poder leer `public.usuario` ni escribir en `analitica` (vistas).
3. Un usuario desactivado o un ingreso pendiente no lee reportes aunque su token no venza.
4. Periodo mal escrito (`semana=43`, `mes=2026-13`, `fecha=x`) → 422, nunca 500.
5. Montos con decimales (`16.50`) deben salir con su escala, sin convertirse a `float`.

---

### Task 1 (Tarea 1): Spring firma con RS256 y publica la JWKS

**Files:** Modify `api/.../comun/SeguridadConfig.java`, `api/.../auth/TokenService.java`,
`api/src/main/resources/application.properties`, `api/.env.example`; Create `api/.../auth/LlaveDeFirma.java`,
`api/.../auth/JwksController.java`; Test `api/src/test/java/.../auth/FirmaRs256Test.java`.

**Interfaces:** Produces `GET /api/v1/auth/jwks` (público) → `{"keys":[{"kty":"RSA","kid":…,"use":"sig","alg":"RS256","n":…,"e":…}]}`;
tokens con cabecera `{"alg":"RS256","kid":…}`.

- [ ] Prueba que falla: el login devuelve un token con `alg` RS256 y un `kid` que está en la JWKS;
  la JWKS no trae parte privada (`d`, `p`, `q` ausentes); un token HS256 firmado con el secreto viejo
  responde 401 en `/api/v1/auth/yo`; con `grifo.jwt.clave-privada` en PEM se usa esa llave (mismo `n`).
- [ ] `LlaveDeFirma`: lee `grifo.jwt.clave-privada` (PEM PKCS#8; acepta `\n` escritos); vacía → RSA 2048
  generada al arrancar con un aviso en el registro. `kid` = huella SHA-256 de la llave pública.
- [ ] Encoder y decoder Nimbus con esa llave (RS256); se quita `grifo.jwt.secreto` y su validación.
- [ ] Suite completa de `api/` en verde. Commit.

### Task 2 (Tarea 2): V24 — esquema `analitica` y rol de solo lectura

**Files:** Create `datos/migraciones/V24__esquema_de_analitica.sql`; Test
`api/src/test/java/.../reporte/EsquemaDeAnaliticaTest.java`.

**Interfaces:** Produces el rol `grifo_analitica` y estas vistas (columnas exactas):
`estacion(id, codigo, nombre, activo)` · `usuario(id, username, rol, activo)` ·
`operador(id, username, nombre)` · `terminal(id, codigo)` · `turno(id, nombre)` ·
`turno_caja(id, estacion_id, operador_id, turno_id, fecha, estado, abierto_en, cerrado_en, efectivo_esperado, efectivo_contado, diferencia)` ·
`venta(id, turno_caja_id, terminal_id, fecha_hora, estado, subtotal, igv, total)` ·
`venta_detalle(venta_id, producto_id, despacho_id, cantidad, importe)` · `pago_venta(venta_id, medio_pago, monto)` ·
`producto(id, codigo, nombre, unidad)` · `despacho(id, manguera_id)` · `manguera(id, surtidor_id, numero)` ·
`surtidor(id, isla_id, codigo)` · `isla(id, estacion_id, codigo)` · `serie_comprobante(id, estacion_id)` ·
`comprobante(id, venta_id, serie_id, tipo, serie, numero, total, estado, fecha_emision, mensaje_respuesta)`.

- [ ] Prueba que falla: existen las 16 vistas; `operador` y `usuario` no tienen `password_hash` ni `pin_hash`;
  con `SET ROLE grifo_analitica`: lee `analitica.venta`, no lee `public.usuario` (42501), no inserta en
  `analitica.venta` (falla), no crea tablas en `analitica`.
- [ ] Migración: crea el rol si no existe (`DO $$ … $$`, es de todo el servidor), el esquema, las vistas,
  `REVOKE ALL` en `public` para el rol, `GRANT USAGE` y `SELECT` en `analitica`.
- [ ] Suite de `api/` en verde (la cuenta de tablas de `public` no cambia). Commit.

### Task 3 (Tarea 3): Proyecto `analitica/` con su base de prueba y la seguridad

**Files:** Create `analitica/` (`manage.py`, `analitica/settings.py`, `urls.py`, `wsgi.py`, `requirements.txt`,
`.env.example`, `README.md`, `AGENTS.md`), `nucleo/autenticacion.py`, `nucleo/permisos.py`,
`nucleo/errores.py`, `nucleo/renderizador.py`, `nucleo/vistas.py` (salud), `nucleo/pruebas/base_temporal.py`
(el runner), `nucleo/tests.py`.

**Interfaces:** Produces `TokenDeSpring` (autenticación DRF: valida firma RS256 con la JWKS de
`GRIFO_JWKS_URL`, emisor `grifo-api`, vencimiento, sin `pendiente`, usuario activo en `analitica.usuario`);
permiso `PuedeLeerReportes` (ADMIN, DUENO, REPORTES); errores RFC 9457; runner de pruebas
`nucleo.pruebas.base_temporal.RunnerConBaseTemporal` que crea `grifo_analitica_prueba_<pid>`, aplica las
migraciones con el usuario dueño (`GRIFO_ANALITICA_PRUEBAS_ADMIN_URL`), crea un usuario con contraseña
aleatoria miembro de `grifo_analitica`, conecta Django con él y borra todo al terminar. Las pruebas firman sus
tokens con una llave RSA propia servida por una JWKS falsa.

- [ ] Pruebas que fallan: `/analitica/salud` 200 sin token; un reporte sin token → 401; con token de otra
  llave → 401; con token vencido → 401; con OPERADOR → 403; usuario desactivado → 401; ingreso pendiente → 403;
  `PUT`/`DELETE` → 405; un `INSERT` por la conexión de Django falla (solo lectura); `DEBUG` falso sin
  variable; sin `GRIFO_ANALITICA_DB_PASSWORD` el arranque falla con un mensaje claro.
- [ ] Implementar hasta verde. Commit.

### Task 4 (Tarea 4): Los reportes, con los números de Spring

**Files:** Create `reportes/periodo.py`, `reportes/consultas.py`, `reportes/views.py`, `reportes/urls.py`,
`reportes/tests.py`, `nucleo/pruebas/escenario.py`.

**Interfaces:** Consumes Tarea 2 (vistas) y Tarea 3 (autenticación). Produces las tres rutas de la spec; JSON con
las claves de `Reporte` de Spring (`periodo`, `ventas`, `comparacion`, `combustible`, `operadores`, `cajas`,
`comprobantes`), sin `inventario`.

- [ ] Prueba que falla, con el mismo escenario de `ReporteControllerTest` (tres ventas: 165.00 efectivo, 33.00
  tarjeta, 66.00 factura; una de 16.50 anulada con nota; caja con esperado 331.00, contado 330.00):
  `ventas.cantidad` 3, `anuladas` 1, `total` 264.00, `porMedioDePago` EFECTIVO 231.00 y TARJETA 33.00, CREDITO y
  BILLETERA 0.00; `porComprobante` BOLETA 198.00 y FACTURA 66.00; `combustible.galones` 16.000; operador con 3
  ventas, nombre «Rosa Quispe» y terminal `V-T1`; cierre con diferencia -1.00; comprobantes ACEPTADO 3, ANULADO 1,
  notas 1, total anulado 16.50; `comparacion.variacionTotal` null; semana y mes contienen el día; ayer da 0;
  GNV separa `volumenes` GAL 16.000 y M3 5.000.
- [ ] Prueba que falla: `semana=43`, `mes=2026-13`, `fecha=x` → 422 con los mensajes de Spring; estación inactiva
  → 422; inexistente → 404; `16.50` sale como `16.50` en el texto del JSON.
- [ ] `periodo.py` porta `Periodo` (claves ISO, periodo anterior); `consultas.py` porta cada consulta de
  `ReporteService` sobre `analitica.*`. Verde. Commit.

### Task 5 (Tarea 5): Retirar `web/` y ordenar el repositorio

**Files:** Delete `web/`, `.github/workflows/web.yml`; Create `.github/workflows/analitica.yml`; Modify
`.github/CODEOWNERS`, `AGENTS.md`, `README.md`, `.gitignore`, `docs/v2/backend.md` (sección de analítica y JWKS).

- [ ] Etiqueta `v2-panel-django` en `origin/develop` (antes del borrado), subida.
- [ ] CI de `analitica/`: Postgres 17 de servicio, `python manage.py check` y `python manage.py test`.
- [ ] `AGENTS.md`: regla 2 pasa a «La lógica del negocio va solo en `api/`; `analitica/` solo lee, por el esquema
  `analitica`». Tabla de carpetas actualizada.
- [ ] Suites de `api/` y `analitica/` en verde. Commit, PR, CI en verde.

### Task 6 (Tarea 6): La demo con la arquitectura nueva

**Files (fuera del repo):** `/proyectos/despliegue/compose.yml`, `nginx/`, `scripts/generar-env.sh`, `.env`,
`analitica/Dockerfile`, `scripts/autodesplegar.sh` si construye `web`.

- [ ] Llave RSA de la demo en `.env` (`GRIFO_JWT_CLAVE_PRIVADA`), contraseña del usuario de base de analítica,
  servicio `analitica` en lugar de `web`, nginx: `/api/` → Spring, `/analitica/` → Django, `/` → página simple
  «Sistema en migración».
- [ ] Tras fusionar: el autodespliegue construye sin `web/`; V24 aplicada; usuario de base de analítica creado;
  `GET /analitica/v1/reportes/diario` con un token real coincide con Spring en todo menos `inventario`.
