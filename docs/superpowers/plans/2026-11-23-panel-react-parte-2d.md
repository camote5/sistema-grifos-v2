# Panel en React, parte 2d — Personal, Programación y Anomalías — Implementation Plan

**Fecha:** 23/11/26

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Objetivo:** la gestión del personal en el panel React, equivalente a `v2-panel-django:web/personal/`
(vistas y plantillas `personal/*`).

**Arquitectura:** secciones en `front/panel/src/secciones/personal/` (lista, trabajador, cuenta, ficha),
`programacion/` y `anomalias/`, grupo «Personas» de `GRUPOS_DEL_MENU`. Sin cambios en `api/`.

**Stack y Spec:** los de la parte 2b (sus Restricciones globales rigen aquí), la hoja de ruta
`2026-11-23-panel-react-partes-2c-2f.md` y `docs/v2/backend.md` 4.14 (turnos, jornadas, horas, anomalías).

## Global Constraints (Restricciones globales)

- Todas las de la parte 2b. Rama `front/v2-panel-react-2d` desde `develop` con la 2c fusionada.
- Roles (Django `@requiere_rol` + `SeguridadConfig`): la lista de Personal la ven ADMIN y DUEÑO; todo lo
  demás (cuentas, clave, PIN, ficha, corrección de jornadas, programación, anomalías, CSV) es solo ADMIN.
  Para el DUEÑO, «Programación» y «Anomalías» no aparecen en el menú.
- Contraseñas y PIN nunca se muestran ni se guardan en el navegador; los campos se vacían al enviar.
- Fechas y horas en `America/Lima`; períodos rápidos como Django (`_quincena`, `_periodos_rapidos`).

## Review Focus (Foco de revisión)

1. PIN con letras, menos de 4 o más de 6 dígitos → mensaje antes de enviar. Tarea 2.
2. Corregir una jornada sin motivo, o con salida antes de la entrada → mensaje; la API decide el resto. Tarea 3.
3. Programación: cambiar un día pasado sin motivo → el mensaje de la API («Motivo … solo para días
   pasados»); copiar la semana anterior sobre una semana con datos pide confirmación. Tarea 4.
4. Período «Desde» posterior a «Hasta» → mensaje y no se consulta. Tareas 1 y 3.
5. DUEÑO: ve la lista de Personal sin «Nuevo trabajador», «Nueva cuenta», «Editar» ni la ficha. Tarea 1.

---

### Task 1 (Tarea 1): lista de Personal y período

**Files:** Create `secciones/personal/{Personal.tsx,SelectorDePeriodo.tsx}`, `consultas/usePersonal.ts`;
Modify `claves.ts` (`claves.personal.*`), `rutas.tsx` (`/personal?desde=&hasta=`), `MenuPrincipal.tsx` (grupo
«Personas»: «Personal»); Test `secciones/personal/Personal.test.tsx`.

**Interfaces:** Consumes `GET /api/v1/trabajadores`, `GET /api/v1/usuarios` (solo ADMIN), `GET
/api/v1/personal/resumen?desde=&hasta=` (estado de hoy y calificación del período). Referencia:
`personal/lista.html`, `_periodo.html`, `views.lista`.

- [ ] Tabla de trabajadores (Trabajador, DNI, Teléfono, Ingreso, Cuenta, Estado, Hoy, «Quincena ·
  calificación», Editar) y, para ADMIN, «Cuentas de acceso» (Usuario, Rol, Estado, «Ahora en»).
- [ ] Período: atajos de Django + «Desde/Hasta» en la URL; botones «Programación», «Anomalías», «CSV de la
  quincena» (descarga con fetch autenticado), «Nueva cuenta», «Nuevo trabajador» (ADMIN).
- [ ] Prueba que falla: DUENO no pide `/usuarios` ni ve botones de escritura; cambiar el período pone
  `?desde=&hasta=` y vuelve a pedir; «Desde» > «Hasta» → mensaje.
- [ ] Commit `V2: lista del personal en el panel`.

### Task 2 (Tarea 2): trabajador y cuenta de acceso

**Files:** Create `secciones/personal/{FormularioTrabajador.tsx,FormularioCuenta.tsx}`; Modify `rutas.tsx`
(`/personal/trabajadores/nuevo|:id`, `/personal/cuentas/nueva|:id`); Test `FormularioTrabajador.test.tsx`,
`FormularioCuenta.test.tsx`.

**Interfaces:** Consumes `POST/PUT /api/v1/trabajadores[/{id}]`, `GET/POST/PUT /api/v1/usuarios[/{id}]`,
`POST /usuarios/{id}/clave` `{password}`, `POST /usuarios/{id}/pin` `{pin}`. Campos y validaciones: los
formularios de `web/personal/forms.py` y `personal/formulario.html` (leerlos).

- [ ] Trabajador: los campos de Django; errores de la API por campo cuando vengan (ProblemDetail con
  errores de validación) o en `role="alert"`.
- [ ] Cuenta: usuario, rol, trabajador asociado (de la lista), estado; y en edición «Restablecer
  contraseña» y «PIN de la terminal» (4 a 6 dígitos, solo operadores) en tarjetas aparte.
- [ ] Prueba que falla: PIN `'12a4'`, `'123'`, `'1234567'` → mensaje; restablecer envía `password` y vacía
  el campo; un 409 «usuario duplicado» se muestra en el campo Usuario.
- [ ] Commit `V2: trabajadores y cuentas en el panel`.

### Task 3 (Tarea 3): ficha del trabajador y corrección de jornadas

**Files:** Create `secciones/personal/{Ficha.tsx,CorregirJornada.tsx}`; Modify `rutas.tsx`
(`/personal/trabajadores/:id/ficha`); Test `Ficha.test.tsx`.

**Interfaces:** Consumes `GET /api/v1/personal/{id}/jornadas?desde=&hasta=`, `GET /api/v1/programacion`
(horario de los próximos 7 días), `PUT /api/v1/jornadas/{id}` `{entrada, salida, motivo}`. Referencia:
`personal/ficha.html`, `views.ficha`, `views.corregir_jornada`.

- [ ] «Horario de los próximos 7 días»; «Jornadas» del período (Fecha, Turno, Entrada, Salida, Trabajado,
  Extra, En falta, Tardanza, Cierre); por fila, «Corregir» abre el formulario (Entrada, Salida, Motivo).
- [ ] Prueba que falla: corregir sin motivo → mensaje; salida antes de la entrada → mensaje; éxito vuelve a
  pedir las jornadas; horas mostradas como las manda la API (sin calcular).
- [ ] Commit `V2: ficha del trabajador y correccion de jornadas`.

### Task 4 (Tarea 4): Programación y Anomalías

**Files:** Create `secciones/programacion/Programacion.tsx`, `secciones/anomalias/Anomalias.tsx`,
`consultas/useProgramacion.ts`; Modify `rutas.tsx` (`/programacion?semana=`, `/anomalias?desde=&hasta=`),
`MenuPrincipal.tsx` («Programación» solo ADMIN); Test `Programacion.test.tsx`, `Anomalias.test.tsx`.

**Interfaces:** Consumes `GET /api/v1/programacion?desde=`, `GET /programacion/turnos`, `PUT /programacion`,
`POST /programacion/copiar-semana`, `GET /personal/anomalias?desde=&hasta=`. Referencia:
`personal/programacion.html`, `anomalias.html`, `views.programacion|copiar_semana|anomalias`.

- [ ] Programación: semana (lunes a domingo) con «‹ Semana anterior» / «Semana siguiente ›», tabla
  Trabajador × día con un `select` de turno por celda, «Motivo» (para días pasados), «Guardar programación»
  y «Copiar semana anterior» (confirmación con `Dialogo`).
- [ ] Anomalías: Fecha, Trabajador, Anomalía, Detalle, con período.
- [ ] Prueba que falla: cambiar dos celdas y guardar envía solo los cambios en un `PUT`; copiar pide
  confirmación y vuelve a pedir la semana; un 422 por día pasado sin motivo se muestra.
- [ ] `docs/v2/frontend.md` «Estado»: parte 2d hecha. Commit `V2: programacion y anomalias en el panel`.

## Cobertura

| Django `web/personal` | Tarea |
|---|---|
| `lista`, `resumen_csv`, período | 1 |
| `trabajador`, `usuario`, `restablecer_clave`, `asignar_pin` | 2 |
| `ficha`, `corregir_jornada` | 3 |
| `programacion`, `copiar_semana`, `anomalias` | 4 |
