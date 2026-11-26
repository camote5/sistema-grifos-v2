# Celdas, fase 3: ms-central (sedes, dueño y órdenes)

**Fecha:** 26/11/26

**Objetivo:** el dueño ingresa una vez en el centro y con ese token ve el estado de todas las sedes, las bloquea y
entra a consultar cualquiera de ellas.
**Arquitectura:** servicio nuevo `central/` (Spring Boot, base `grifo_central`); la celda (la API) inicia toda la
comunicación con un latido cada 30 s; el centro responde con las órdenes pendientes.
**Stack:** Spring Boot 4.2, Java 25, PostgreSQL 17, Flyway.
**Spec:** `docs/superpowers/specs/2026-11-26-reestructuracion-en-celdas-design.md` (secciones «La celda», «El centro»,
«Seguridad» y fila 3 del plan).

## Global Constraints (Restricciones globales)

- Migraciones nuevas; nunca editar una existente. Cada servicio escribe solo en su base.
- Sin credenciales en el código. La clave de una celda se muestra una vez y se guarda su hash.
- Vender nunca depende del centro: toda llamada al centro tiene tiempos cortos y sus fallas no se propagan.
- El contrato del latido lleva versión y solo crece; los dos lados ignoran campos desconocidos.
- Sin `GRIFO_CENTRAL_URL` la API se comporta exactamente como antes.

## Review Focus (Foco de revisión)

- Confusión de llaves: un token que dice ser del centro no debe poder validarse con la llave de la sede, ni al revés.
- Claims heredados: del token del centro no debe sobrevivir nada de terminal, sesión, canal ni `uid` ajeno.
- Una celda no debe poder confirmar, leer ni alterar nada de otra sede con su clave.
- Órdenes: entrega repetida, confirmación perdida, tipo desconocido, sede dada de baja.
- Comparación de claves en tiempo constante y sin distinguir «sede inexistente» de «clave mala».

### Task 1 (Tarea 1): ms-central — cuenta del dueño, ingreso y JWKS

- [x] Pruebas `IngresoDelDuenoTest`, `DuenoInicialTest` (fallan: no existe el servicio).
- [x] `central/`: `V1__sedes_dueno_y_ordenes.sql`, `LlaveDeFirma`, `Tokens`, `Ingreso`, `DuenoInicial`, `AuthController`,
  `SeguridadConfig`.

### Task 2 (Tarea 2): ms-central — sedes, claves de celda, latido y órdenes

- [x] Pruebas `SedesTest`, `LatidoYOrdenesTest`.
- [x] `Sede`, `Orden`, `ClavesDeCelda`, `FiltroDeCelda`, `ServicioDeSedes`, `SedesController`, `CeldasController`.

### Task 3 (Tarea 3): la celda acepta los tokens del centro

- [x] Pruebas `TokensDelCentroTest`, `SinCentroTest` (api).
- [x] `central/TokensDelCentro`, `DuenoDelCentro`; `SeguridadConfig.jwtDecoder` elige la llave por el emisor.

### Task 4 (Tarea 4): latido de la celda y ejecución de órdenes

- [x] Prueba `LatidoDeCeldaTest` (api).
- [x] `ClienteCentral`, `LatidoDeCelda`; variables `GRIFO_CENTRAL_URL`, `GRIFO_CELDA_CLAVE`, `GRIFO_VERSION`.

### Task 5 (Tarea 5): ms-precios acepta al centro como emisor

- [x] Prueba en `DecodificadorDeTokensTest`; `GRIFO_JWT_EMISOR`.

### Task 6 (Tarea 6): documentación y CI

- [x] `docs/v2/backend.md` 4.20, `central/README.md`, `.env.example` de los tres servicios, `AGENTS.md`, `README.md`,
  `.github/workflows/central.yml`.

### Task 7 (Tarea 7): demo (fuera del repositorio)

- [ ] `ms-central` en `compose.centro.yml` con gateway propio (Funnel :10000); registrar E01 y E02 con sus series
  1 y 2; entregar su clave a cada celda; `ms-precios` con la JWKS y el emisor del centro; verificación en vivo.
