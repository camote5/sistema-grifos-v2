# Celdas, fase 5: analítica e IA en el centro

**Fecha:** 26/11/26

**Objetivo:** el dueño ve los reportes de todas sus sedes, juntas o por separado, y usa el asistente eligiendo la sede.
**Arquitectura:** el esquema `analitica` del centro expone el consolidado con las mismas vistas que una sede e ids
únicos por empresa; la analítica (Django) y la IA son las mismas aplicaciones, configuradas para el centro.
**Stack:** PostgreSQL 17, Django 6.1 + DRF, FastAPI.
**Spec:** `docs/superpowers/specs/2026-11-26-reestructuracion-en-celdas-design.md` (fila 5 del plan de fases).

## Global Constraints (Restricciones globales)

- La analítica solo lee, y solo vistas. Las consultas de los reportes no se duplican para el centro.
- En el centro entra solo el dueño, con el token de ms-central.
- En una sede, analítica e IA se comportan como antes.

## Review Focus (Foco de revisión)

- Ids iguales en sedes distintas: ningún JOIN debe mezclar filas de dos sedes.
- Que un token de sede no entre a la analítica del centro, ni al revés.
- Que el rol de la analítica en el centro no lea tablas (ni `dueno.password_hash` ni `sede.clave_hash`).

### Task 1 (Tarea 1): vistas del centro

- [x] `AnaliticaDelCentroTest`; `central/…/V3__analitica_del_centro.sql`; `id` de la sede en `GET /sedes`.

### Task 2 (Tarea 2): analítica en modo centro

- [x] `EnElCentroTests`; `GRIFO_JWT_EMISOR`, `analitica.dueno`, solo `DUENO`; `GET /analitica/v1/estaciones`.

### Task 3 (Tarea 3): asistente por sede

- [x] `EnElCentroTests` (ia); `IA_SEDES` y `sede` en la petición.

### Task 4 (Tarea 4): documentación

- [x] `docs/v2/backend.md` 4.22, `central/README.md`, `.env.example`.

### Task 5 (Tarea 5): demo (fuera del repositorio)

- [ ] Analítica e IA en `compose.centro.yml`, rutas en la entrada del centro, verificación con datos reales.
