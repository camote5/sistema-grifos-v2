# Panel en React, partes 2c a 2f (resto del panel Django) — Hoja de ruta de planes

**Fecha:** 23/11/26 · **Estado:** borrador. Cada parte se detalla en su propio plan, en el formato de
`2026-11-23-panel-react-parte-2b.md`, antes de ejecutarla.

**Objetivo:** llevar al panel React todo lo que tenía el panel Django (`git show v2-panel-django:web/…`),
con la misma lógica y el aspecto de `docs/v2/prototipo/`.

**Reglas comunes:**
- Las restricciones globales de la 2b siguen vigentes: aspecto del prototipo, contraste mínimo, dinero
  enviado como texto, MWG, CSP y pruebas con MSW.
- Los permisos se toman de `SeguridadConfig` y de los `@requiere_rol` de Django; el panel oculta lo que la
  API niega.
- Las correcciones de configuración tienen un plazo de 1 h y requieren que no haya movimientos
  (`grifo.correccion.plazo`); si la API lo rechaza, se muestra su mensaje.

## Parte 2b — Turnos y cajas, Reportes, Asistente
Plan listo: `docs/superpowers/plans/2026-11-23-panel-react-parte-2b.md`.

**Agregar al plan antes de ejecutarlo:**
- «Cambiar contraseña» (`acceso/clave`, `POST /auth/clave`): después de un cambio exitoso, volver al
  ingreso (Contrato del cliente).
- Selector de estación compartido en la cabecera (`configuracion:elegir_estacion` de Django), guardado en
  la URL (`?estacion=`) y usado por Cajas, Comprobantes y Reportes.

## Parte 2c — Islas, Tanques, Combustibles (grupo «Operación»)
Referencia en Django: `web/inventario/` y las plantillas `inventario/*`.

- **Islas y surtidores:**
  - lista;
  - agregar isla (numeración correlativa; cada isla nace con sus dos terminales);
  - activar o desactivar la isla y corregir su código y nombre;
  - eliminar la isla.
- **Surtidores** (por isla): agregar (cada uno reserva 6 mangueras), activar o desactivar y eliminar.
- **Mangueras** (por surtidor): agregar, reasignar ramal, activar o desactivar y eliminar.
- **Endpoints de islas:**
  - `GET/POST /islas`
  - `PUT/DELETE /islas/{id}`
  - `POST/PUT/DELETE …/surtidores[/{id}]`
  - `POST/PUT/DELETE …/mangueras[/{id}]`
  - `GET /ramales`
  - Escritura: solo ADMIN.
- **Tanques:**
  - lista con código, combustible, capacidad, mínimo, crítico y estado;
  - crear y editar (crítico < mínimo < capacidad);
  - eliminar;
  - ramales del tanque, con «Retirar» si el ramal está libre.
  - Endpoints: `GET/POST /tanques`, `GET/PUT/DELETE /tanques/{id}`, `DELETE /tanques/{id}/ramales/{id}`.
- **Combustibles y precios:**
  - lista con filtro por tipo;
  - nuevo producto (código, tipo y unidad no se pueden cambiar después);
  - detalle con el precio vigente, «Cambiar precio» (ADMIN y DUEÑO, `PUT /productos/{id}/precio`) e
    historial (`GET /productos/{id}/precios`);
  - editar y eliminar.
  - Desde el Resumen: acceso directo a «Cambiar precio» (lo tenía Django) y enlace «Ver tanques».

## Parte 2d — Personal, Programación, Anomalías (grupo «Personas»)
Referencia en Django: `web/personal/` y las plantillas `personal/*`.

- **Personal** (ADMIN y DUEÑO ven; solo ADMIN escribe):
  - trabajadores con su estado de hoy y período (quincena o rango);
  - crear y editar trabajador (`/trabajadores`);
  - cuentas de acceso (`/usuarios`, solo ADMIN): crear y editar;
  - restablecer contraseña (`/usuarios/{id}/clave`) y asignar PIN (`/usuarios/{id}/pin`).
- **Ficha del trabajador** (ADMIN): jornadas del período (`/personal/{id}/jornadas`) y corrección de
  jornada con motivo (`PUT /jornadas/{id}`).
- **Programación** (ADMIN):
  - semana por operador y turno (`GET/PUT /programacion`, `GET /programacion/turnos`);
  - «Copiar semana» (`POST /programacion/copiar-semana`).
- **Anomalías** (ADMIN): `GET /personal/anomalias`.
- **Resumen de horas en CSV** (ADMIN): `GET /personal/resumen`.

## Parte 2e — Terminales, Solicitudes, Estaciones, Empresa, Historial (grupo «Equipos»)
Referencia en Django: `web/configuracion/` (vistas de terminales, solicitudes, estaciones, empresa e
historial).

- **Terminales** (ADMIN y DUEÑO ven; solo ADMIN escribe):
  - lista;
  - detalle con equipos (`/terminales/{id}/equipos`) e inicios de sesión por día
    (`/terminales/{id}/sesiones`);
  - editar, activar o desactivar, desvincular el equipo y cerrar la sesión de un operador.
- **Solicitudes de ingreso** (ADMIN):
  - activaciones de equipos: aprobar asignando terminal o rechazar (`/terminales/activaciones/…`);
  - ingresos de operadores: aprobar o rechazar con motivo (`/terminales/sesiones/{id}/…`).
  - Contador en el menú con el evento SSE `pendientes`, que ya existe para ADMIN y DUEÑO.
- **Estaciones:**
  - lista;
  - crear y editar (ADMIN);
  - bloquear o desbloquear con motivo (ADMIN y DUEÑO, `POST /estaciones/{id}/bloqueo`).
- **Empresa** (ADMIN): datos de la empresa (`GET/PUT /empresa`).
- **Historial de cambios** (ADMIN y DUEÑO): `GET /historial-configuracion`, con sus filtros y por partes.

## Parte 2f — Clientes y crédito (grupo «Personas»)
Referencia en Django: `web/configuracion/` (clientes y `credito_*`) y las plantillas `configuracion/clientes`
y `linea_credito`.

- **Clientes:**
  - lista con búsqueda, por partes (`GET /clientes?q=&limite=&antesDe=`);
  - crear y editar (ADMIN).
- **Línea de crédito** (ADMIN y DUEÑO ven; solo ADMIN escribe):
  - línea (`GET/POST /clientes/{id}/linea`);
  - estado de cuenta por mes (`/cuenta`, `/periodos`);
  - unidades o vehículos (`/unidades`).
  - Pagos: registrar y anular (`/pagos`, `/pagos/{id}/anular`).
  - Documentos: adjuntar (PDF, JPG o PNG de hasta 5 MB) y descargar (`/documentos/{id}`).
  - Devoluciones: registrar (`/devoluciones/{id}/registrar`).
  - Descarga en zip de los comprobantes del período (`/comprobantes/descarga`).

## Orden propuesto
2b → 2c → 2d → 2e → 2f. Cada parte va con su PR y su despliegue. Después sigue el trabajo 3 (terminal de
playa, con las pantallas `TerminalPin` y `Main` del prototipo).
