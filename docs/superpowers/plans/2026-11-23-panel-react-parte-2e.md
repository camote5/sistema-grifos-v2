# Panel en React, parte 2e — Terminales, Solicitudes, Estaciones, Empresa e Historial — Implementation Plan

**Fecha:** 23/11/26

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Objetivo:** los equipos y la configuración del grifo en el panel React, equivalentes a
`v2-panel-django:web/configuracion/` (terminales, terminal, solicitudes, estaciones, estacion, bloqueo,
empresa, historial).

**Arquitectura:** secciones en `front/panel/src/secciones/{terminales,solicitudes,estaciones,empresa,historial}/`,
grupo «Equipos» de `GRUPOS_DEL_MENU`. Sin cambios en `api/` (el evento SSE `pendientes` ya existe).

**Stack y Spec:** los de la parte 2b (sus Restricciones globales rigen aquí), la hoja de ruta
`2026-11-23-panel-react-partes-2c-2f.md` y `docs/v2/backend.md` 4.1–4.3 (terminales, activación, ingresos).

## Global Constraints (Restricciones globales)

- Todas las de la parte 2b. Rama `front/v2-panel-react-2e` desde `develop` con la 2d fusionada.
- Roles: ver terminales, estaciones e historial: ADMIN y DUEÑO; escribir en terminales, solicitudes,
  estaciones y empresa: ADMIN; bloquear/desbloquear una estación: ADMIN y DUEÑO.
- Aprobar un ingreso o una activación es una acción con efecto inmediato en la playa: confirmación clara y
  el resultado anunciado con `role="status"`.

## Review Focus (Foco de revisión)

1. Dos administradores aprueban la misma solicitud → el segundo ve el mensaje de la API y la lista se
   actualiza (no queda una fila fantasma). Tarea 2.
2. El contador del menú «Solicitudes de ingreso» con la conexión caída → se actualiza con el respaldo de
   30 s, nunca queda negativo ni fijo. Tarea 2.
3. Bloqueo de emergencia sin motivo → mensaje; con motivo, la pastilla «Estación bloqueada» del Resumen
   aparece por el aviso `bloqueo`. Tarea 3.
4. Desvincular el equipo de una terminal con un operador dentro → confirmación con el texto de la
   consecuencia (el operador sale); el resultado se ve sin recargar. Tarea 1.
5. Historial con muchos registros → por partes («Cargar anteriores») y filtros en la URL. Tarea 4.

---

### Task 1 (Tarea 1): Terminales y detalle

**Files:** Create `secciones/terminales/{Terminales.tsx,Terminal.tsx}`, `consultas/useTerminales.ts`; Modify
`claves.ts` (`claves.terminales.*`), `rutas.tsx` (`/terminales`, `/terminales/:id?desde=&hasta=`), `MenuPrincipal.tsx`
(grupo «Equipos»: «Terminales»); Test `Terminales.test.tsx`, `Terminal.test.tsx`.

**Interfaces:** Consumes `GET /api/v1/terminales`, `GET/PUT /terminales/{id}`, `GET /terminales/{id}/equipos`,
`GET /terminales/{id}/sesiones?desde=&hasta=` (máx. 31 días; sin fechas, últimos 7), `POST
/terminales/{id}/desvincular`, `POST /terminales/sesiones/{sid}/cerrar`. Referencia:
`configuracion/terminales.html`, `terminal.html`, `views.terminales|terminal`.

- [ ] Lista agrupada por isla (código, nombre, activa/activada, ocupante con «Por aprobar» si `pendiente`).
- [ ] Detalle: «Activar/Desactivar», «Sacar al operador», «Desvincular equipo» (ADMIN, con `Dialogo`);
  «Equipos que tuvo» (Equipo, Estado, Aprobado, Activado, Desvinculado); «Inicios de sesión» (Operador,
  Inicio, Fin, Estado) con Desde/Hasta.
- [ ] Prueba que falla: DUENO ve el detalle sin botones; un rango de 40 días → el 422 de la API; desvincular
  pide confirmación y vuelve a pedir el detalle; el aviso `pendientes` invalida la lista.
- [ ] Commit `V2: terminales en el panel`.

### Task 2 (Tarea 2): Solicitudes de ingreso y contador del menú

**Files:** Create `secciones/solicitudes/Solicitudes.tsx`, `consultas/useSolicitudes.ts`; Modify `rutas.tsx`
(`/solicitudes`), `MenuPrincipal.tsx` («Solicitudes de ingreso» con contador ámbar, como el prototipo, solo
ADMIN), `compartido/en-vivo` (si hace falta escuchar `pendientes` con `useAlRecibir`); Test `Solicitudes.test.tsx`,
`MenuPrincipal.test.tsx`.

**Interfaces:** Consumes `GET /api/v1/terminales/solicitudes` (ingresos pendientes), `GET
/terminales/activaciones` (equipos que piden activarse), `POST /terminales/sesiones/{id}/aprobar|rechazar`
(`{motivo}` al rechazar), `POST /terminales/activaciones/{id}/aprobar` (`{terminalId}`) `|rechazar`.
Referencia: `configuracion/solicitudes.html`, `views.solicitudes`.

- [ ] «Ingresos por aprobar»: Operador, Terminal, Isla, «Espera desde», «Aprobar» / «Rechazar» (motivo).
- [ ] «Equipos que piden activarse»: N.º, Equipo, «Pidió a las», «Código de activación», «Asignar terminal»
  (select) + aprobar, o rechazar.
- [ ] Contador del menú = ingresos + activaciones pendientes; se actualiza con los avisos `pendientes` y
  `solicitud`, y con el respaldo de 30 s.
- [ ] Prueba que falla: aprobar un ingreso lo quita y baja el contador; un 409 «ya fue atendida» se muestra
  y vuelve a pedir; aprobar una activación exige elegir terminal; el contador no aparece para DUENO.
- [ ] Commit `V2: solicitudes de ingreso en el panel`.

### Task 3 (Tarea 3): Estaciones, bloqueo y Empresa

**Files:** Create `secciones/estaciones/{Estaciones.tsx,FormularioEstacion.tsx,Bloqueo.tsx}`,
`secciones/empresa/Empresa.tsx`; Modify `rutas.tsx` (`/estaciones`, `/estaciones/nueva|:id`, `/empresa`),
`MenuPrincipal.tsx` («Estaciones»); Test `Estaciones.test.tsx`, `Empresa.test.tsx`.

**Interfaces:** Consumes `GET/POST /api/v1/estaciones`, `GET/PUT /estaciones/{id}`, `POST
/estaciones/{id}/bloqueo` (`{bloquear, motivo}` — leer el DTO), `GET/PUT /api/v1/empresa`. Referencia:
`configuracion/estaciones.html`, `formulario.html`, `views.estaciones|estacion|bloqueo|empresa`.

- [ ] Estaciones: lista con «Empresa emisora», «Nueva estación», «Editar» (ADMIN) y, por estación,
  «Bloqueo de emergencia» con motivo / «Desbloquear» (ADMIN y DUEÑO, `Dialogo` de confirmación).
- [ ] Empresa: datos de la empresa emisora (campos de Django), solo ADMIN.
- [ ] Prueba que falla: bloquear sin motivo → mensaje; bloquear invalida `claves.monitoreo.estaciones()`;
  DUENO bloquea pero no ve «Nueva estación» ni «Editar»; RUC de la empresa con 10 dígitos → el 422.
- [ ] Commit `V2: estaciones y empresa en el panel`.

### Task 4 (Tarea 4): Historial de cambios

**Files:** Create `secciones/historial/Historial.tsx`, `consultas/useHistorial.ts`; Modify `rutas.tsx`
(`/historial?…`), `MenuPrincipal.tsx` («Historial de cambios»); Test `Historial.test.tsx`.

**Interfaces:** Consumes `GET /api/v1/historial-configuracion` (filtros y `limite`/`antesDe` si los acepta
— leer el controlador; si no pagina, mostrar el límite que aplique). Referencia: `configuracion/historial.html`,
`views.historial`.

- [ ] Filtros (los de Django, con «Filtrar»), tabla Fecha, Usuario, Acción, Detalle, y «Datos» desplegable
  (`<details>`) con el antes/después.
- [ ] Prueba que falla: filtrar actualiza la URL y vuelve a pedir; «Cargar anteriores» no repite filas; un
  `limite` inválido muestra el mensaje de la API (no 500).
- [ ] `docs/v2/frontend.md` «Estado»: parte 2e hecha. Commit `V2: historial de cambios en el panel`.

## Cobertura

| Django `web/configuracion` | Tarea |
|---|---|
| `terminales`, `terminal` (equipos, sesiones, desvincular, activar, sacar operador) | 1 |
| `solicitudes` (ingresos y activaciones), contador del menú | 2 |
| `estaciones`, `estacion`, `bloqueo`, `empresa` | 3 |
| `historial` | 4 |
