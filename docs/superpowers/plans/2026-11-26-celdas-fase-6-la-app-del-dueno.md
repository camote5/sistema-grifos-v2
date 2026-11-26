# Celdas, fase 6: la app del dueño contra el centro

**Fecha:** 26/11/26

**Objetivo:** el dueño ve y bloquea todas sus sedes desde la app, ingresando una sola vez en el centro.
**Arquitectura:** en vez de reescribir la app, el centro ofrece las mismas rutas que la app ya usa contra una sede
(«puerta del dueño» en `ms-central`), reuniendo las sedes; lo que es en vivo se pide a cada sede con el token del
dueño y, si una no responde, se muestra lo último que sincronizó.
**Stack:** Spring Boot 4.2, Java 25; FastAPI (asistente); Kotlin (sin cambios de código).
**Spec:** `docs/superpowers/specs/2026-11-26-reestructuracion-en-celdas-design.md` («La app del dueño», fila 6).

## Global Constraints (Restricciones globales)

- La forma de las respuestas es la de la API de una sede: la app no cambia su código.
- Solo el rol DUENO. El token del dueño se reenvía tal cual a la sede; el centro no usa credenciales propias.
- Una sede que no responde nunca hace fallar la respuesta para las demás.
- El funcionamiento de una sede no depende de estas llamadas.

## Review Focus (Foco de revisión)

- Reenvío del token: que solo vaya a direcciones del registro de sedes o de la configuración (sin SSRF).
- Sumas con decimales exactos; galones y m³ sin mezclar.
- Ids: `estacionId` = id de la sede en todas las respuestas.
- Tiempos de espera y fallas parciales.

### Task 1 (Tarea 1): puerta del dueño en ms-central

- [x] `PuertaDelDuenoTest`; `puerta/ClienteDeCeldas`, `PuertaDelDueno`, `PuertaController`; ingreso compatible.

### Task 2 (Tarea 2): el asistente toma la sede de la pregunta

- [x] `EnElCentroTests` (ia).

### Task 3 (Tarea 3): documentación

- [x] `docs/v2/backend.md` 4.23, `central/README.md`, `movil/README.md`, `.env.example`.

### Task 4 (Tarea 4): demo (fuera del repositorio)

- [ ] Rutas `/api/v1/…` en la entrada del centro; verificación con las dos sedes y con una detenida.
