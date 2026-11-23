# Panel en React: aspecto según el prototipo — Implementation Plan

**Fecha:** 23/11/26

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Objetivo:** que el panel de la parte 2a se vea como el prototipo aprobado, sin cambiar su lógica.

**Arquitectura:** el prototipo está en `docs/v2/prototipo/` (copiado del lienzo «GRIFO v2 — Diseño UI
React»): `PanelResumen.dc.html`, `PanelComprobantes.dc.html` (y, para la terminal del trabajo 3,
`TerminalPin.dc.html` y `Main.dc.html`). Sus estilos en línea se pasan a variables y clases de
`compartido/ui/estilos.css` y del panel; los componentes conservan sus props, hooks y pruebas de
comportamiento.

**Stack:** el de la parte 2a, más `@fontsource-variable/inter` (última estable, hoy 5.3.0) para servir
Inter desde el propio panel.

**Spec:** `docs/superpowers/specs/2026-11-20-frontend-react-design.md` §11 (pantallas: «Diseño de
referencia: lienzo …») y `docs/v2/frontend.md`. Pedido del usuario (23/11/26): «la lógica debe coincidir
pero el aspecto visual se hizo y se debe seguir de acuerdo al prototipo».

## Global Constraints (Restricciones globales)

- Rama `front/v2-panel-react` (PR #28 abierto, sin fusionar); commits `V2: …` en minúsculas sin tildes.
- **No cambia la lógica:** hooks, consultas, claves, reglas por rol y estado, contrato del cliente y
  pruebas de comportamiento existentes siguen verdes. Solo se cambian marcado, clases y CSS, y se
  agregan los datos de presentación que el prototipo muestra (Tareas 2 y 3).
- **Valores visuales exactos del prototipo:** fondo `#eef1f5`, texto `#0f172a`, texto suave `#475569`,
  borde de tarjeta `#e2e8f0`, tarjeta blanca con radio `14px`, primario `#1d4ed8` (hover `#1e3a8a`), foco
  `outline: 3px solid #1d4ed8; outline-offset: 2px`, controles con borde `#94a3b8` y radio `10px`, menú
  `#0f172a` con títulos de grupo `#94a3b8` en mayúsculas 11px, ítem actual `#1e3a8a` con
  `box-shadow: inset 4px 0 0 #93c5fd` y peso 800, pastillas 12px/700 radio 999 con tonos verde
  `#dcfce7/#14532d`, ámbar `#fef3c7/#78350f`, rojo `#fee2e2/#7f1d1d`, azul `#dbeafe/#1e3a8a`, gris
  `#e2e8f0/#334155`; `font-family: Inter, system-ui, sans-serif`; `font-variant-numeric: tabular-nums`;
  h1 28px/800, h2 de tarjeta 17px/700. El prototipo no define modo oscuro: se mantiene uno derivado
  con el mismo contraste (4.5:1), decisión del autor del plan.
- **CSP `default-src 'self'`:** nada de Google Fonts ni estilos en línea; Inter va empaquetada.
- MWG y accesibilidad de la 2a se conservan (región de tabla, foco visible, 44 px con `pointer: coarse`,
  estados con texto, un solo `<nav>`, `aria-current`).
- Presupuesto: JS inicial ≤ 250 KB gzip (la fuente es CSS + woff2, fuera del JS).
- Al cerrar cada tarea, desde `front/`: `pnpm typecheck && pnpm test && pnpm --filter @grifo/panel build
  && pnpm tamano` en verde.

## Review Focus (Foco de revisión)

1. Pantalla angosta (≤ 640 px): el menú lateral no tapa el contenido ni deja scroll horizontal; la tabla
   pasa a tarjetas. Prueba en la Tarea 1 (estructura) y revisión visual del controlador.
2. Datos ausentes: un tanque sin capacidad, un medio de pago con 0 o un día sin ventas → la barra no
   se rompe (ancho 0 %, «Sin dato») y no aparece `NaN`. Prueba en la Tarea 2.
3. Los porcentajes y el ticket promedio son solo de presentación (no se guardan): se calculan en
   céntimos enteros y se redondean; nunca cambian un monto mostrado. Prueba en la Tarea 2.
4. «Descargar CSV del día» y los conteos por estado con muchos comprobantes (400+) → una sola consulta
   del día sin `limite`, compartida por los conteos y el CSV, que no recarga la tabla. Tarea 3.
5. Modo oscuro y alto contraste (`forced-colors`) siguen legibles con la nueva paleta. Tarea 1.

---

### Task 1 (Tarea 1): base visual, menú lateral e ingreso

**Files:** Modify `front/compartido/ui/estilos.css` (variables y piezas: Boton, Campo, Pastilla con tono
`azul` nuevo, Tabla, Dialogo), `front/compartido/ui/Pastilla.tsx` (tono `azul`), `front/panel/src/main.tsx`
(importa `@fontsource-variable/inter`), `front/panel/src/panel.css`, `front/panel/src/componentes/{Marco.tsx,MenuPrincipal.tsx,EstadoDeConexion.tsx}`,
`front/panel/src/secciones/ingreso/Ingreso.tsx`; Test: ajustar `MenuPrincipal.test.tsx`, `Marco.test.tsx`
solo en lo que dependa de la estructura (las aserciones de comportamiento no se borran).

**Interfaces:** Produces la clase de tarjeta `g-tarjeta`, los tonos de `Pastilla` (`gris | verde | ambar |
rojo | azul`), el menú con grupos `type GrupoDelMenu = { titulo: string; items: { a: string; nombre: string; roles?: Rol[] }[] }`
en `MenuPrincipal.tsx` (exporta `GRUPOS_DEL_MENU`, que las partes 2b–2e amplían).

- [ ] Menú lateral como en `PanelResumen.dc.html`: marca (ícono del surtidor del prototipo en SVG
  inline sin estilos en línea, «GRIFO» y «Panel»), grupos «Operación» (Resumen, Comprobantes), y al pie
  el usuario con iniciales, nombre, rol en texto («Administrador» / «Dueño») y «Salir». Solo se listan las
  secciones que existen; un grupo sin secciones no se muestra. En ≥ 64rem el menú es una columna fija de
  240 px; por debajo, la cabecera muestra el botón «Menú» que abre el mismo `<nav>` como `popover`
  (decisión MWG de la 2a).
- [ ] Contenido con `padding: 32px` (16px en angosto), cabecera de página con h1 + subtítulo y, a la
  derecha, la pastilla de conexión: «En vivo» (verde con punto) o «Respaldo: cada 30 s» (ámbar) o
  «Conectando…» (gris).
- [ ] Ingreso: mismo esquema de `TerminalPin.dc.html` (franja oscura con la marca y «Panel del
  administrador», formulario a la derecha en tarjeta blanca), botón primario de 56 px.
- [ ] Prueba que falla: el `<nav>` tiene el grupo «Operación» con «Resumen» actual (`aria-current="page"`);
  el pie del menú muestra «Rosa Díaz · Administrador» con un usuario de prueba así; `Pastilla tono="azul"`
  existe; ninguna regla de `estilos.css` usa `font-family` distinto de la variable de Inter.
- [ ] `docs/v2/frontend.md` §7: una línea «El aspecto de cada pantalla sigue `docs/v2/prototipo/`; las
  secciones sin pantalla en el prototipo usan sus mismas piezas (menú, tarjetas, pastillas, tablas)».
- [ ] Commit `V2: base visual y menu lateral del prototipo`.

### Task 2 (Tarea 2): Resumen como el prototipo

**Files:** Modify `front/panel/src/secciones/resumen/*` (+ su CSS), `front/panel/src/componentes/texto.ts`
(funciones de presentación); Test `Resumen.test.tsx`, `texto.test.ts`.

**Interfaces:** Produces `porcentajes(montos: number[]): number[]` (enteros que suman 100, por céntimos;
todos 0 si el total es 0) y `promedio(total: number, cantidad: number): number | null` (en céntimos
enteros, `null` si cantidad 0), solo para mostrar.

- [ ] Como `PanelResumen.dc.html`: cabecera «Resumen» con «<día de la semana> <d> de <mes> · se actualiza
  con cada venta», pastilla de conexión y selector «Estación».
- [ ] Cuatro indicadores: «Ventas de hoy» (total y «+6.2 % frente a ayer a esta hora» en verde o rojo
  según el signo, «Sin datos de ayer» si falta), «Transacciones» (cantidad y «Ticket promedio S/ x»),
  «Volumen despachado» (galones y «y X m³ de GNV» si hay), «Alertas» (cantidad y las alertas unidas con
  « · », en ámbar).
- [ ] «Niveles de combustible»: por tanque, «<tanque> · <producto>», pastilla del nivel (NORMAL verde,
  BAJO ámbar, CRÍTICO rojo, con texto), barra de 12px con el color del nivel (`#15803d`, `#d97706`,
  `#b91c1c`) y `role="img"` con `aria-label` «<producto>: x %, nivel <nivel>», y «stock de capacidad · x %».
- [ ] «Ventas por medio de pago»: barra apilada de 20px (`role="img"` con la lista en texto) con colores
  `#1d4ed8`, `#0f766e`, `#c2410c`, `#7e22ce` y lista con muestra, nombre, % y monto.
- [ ] «Islas y cajas»: una tarjeta por isla con nombre, pastilla «Atendiendo» (verde, caja abierta),
  «Por aprobar» (ámbar, ingreso pendiente) o «Sin operador» (gris), «<operador> · Terminal <código>»,
  «Caja #<id> abierta desde las HH:MM · N ventas» y el total.
- [ ] «Últimas transacciones» con columnas Hora (encabezado de fila), Isla, Operador, Combustible,
  Volumen, Monto, Pago, Comprobante, SUNAT (pastilla) y enlace «Ver todas en Comprobantes».
- [ ] Prueba que falla: `porcentajes([86.2, 57.1, 29.4, 11.5])` suma 100; `porcentajes([0,0])` → `[0,0]`;
  `promedio(18420.5, 412)` → `44.71`; tanque sin capacidad → «Sin dato» y barra 0 %; la tarjeta de isla
  muestra «Atendiendo» y «Caja #128 abierta desde las 06:00 · 37 ventas» con datos así; las pruebas de
  comportamiento de la 2a siguen verdes.
- [ ] Commit `V2: resumen con el aspecto del prototipo`.

### Task 3 (Tarea 3): Comprobantes como el prototipo

**Files:** Modify `front/panel/src/secciones/comprobantes/*` (+ su CSS), `front/panel/src/consultas/useComprobantes.ts`
(consulta del día completo); Create `front/panel/src/secciones/comprobantes/csvDelDia.ts`; Test
`Comprobantes.test.tsx`, `csvDelDia.test.ts`.

**Interfaces:** Consumes `GET /api/v1/comprobantes?fecha=` **sin** `limite` (devuelve todo el día) en una
consulta propia `claves.comprobantes.delDia(fecha)` que alimenta conteos y CSV; se invalida con los
avisos como `/envios` (no toca la lista paginada). Produces `comprobantesACsv(lista): string`.

- [ ] Como `PanelComprobantes.dc.html`: cabecera con subtítulo «Boletas, facturas y notas de crédito, con
  su estado en SUNAT» y botón «Descargar CSV del día»; tarjeta de filtros con Fecha, «Estado en SUNAT»,
  Tipo, «Buscar por número» y botón **«Filtrar»** (los filtros se aplican al enviar, como el prototipo y la
  guía MWG de formularios; la URL se actualiza al filtrar).
- [ ] Cuatro conteos del día con pastilla: Aceptados (ACEPTADO + OBSERVADO), Pendientes (PENDIENTE +
  ENVIADO), Rechazados, Anulados — contados de la consulta del día (contar filas, no montos).
- [ ] Título de la tabla «N comprobantes del dd/mm» y pie «Mostrando los X más recientes de N» con
  «Cargar 50 anteriores»; «N nuevos · mostrar» como pastilla azul con flecha.
- [ ] Columnas: Número (encabezado de fila), Hora, Cliente, Total, SUNAT (pastilla y nota debajo:
  «En cola · próximo intento HH:MM» si `proximoIntento`, «Código <codigoRespuesta>: <mensajeRespuesta>» si
  rechazado), Acciones: «Reintentar» primario azul, «XML» y «CDR» contorno gris, «Anular» contorno rojo
  (mismas reglas de visibilidad de la 2a). La columna «Pago» del prototipo no se muestra: el comprobante
  no trae el medio de pago.
- [ ] CSV del día: BOM, columnas Número, Fecha, Tipo, Cliente, Documento, Total, Estado, archivo
  `comprobantes-<fecha>.csv`.
- [ ] Prueba que falla: cambiar el estado no pide nada hasta «Filtrar»; los conteos salen de la consulta
  del día (p. ej. 405/3/1/3); un rechazado muestra «Código 2800: …»; el CSV empieza con BOM y trae todas
  las filas del día; 3 eventos `venta` no recargan la tabla pero sí los conteos (con el límite de 5 s).
- [ ] Commit `V2: comprobantes con el aspecto del prototipo`.

### Task 4 (Tarea 4): «Por aprobar» en las islas y contraste mínimo de los controles

Pedido del usuario (23/11/26): «agrégalo y cumple con el contraste mínimo».

**Files:** Modify `api/.../terminal/dto/TerminalDtos.java` (`OcupanteResponse` suma `boolean pendiente`, de
`SesionTerminal.estaPendiente()`), `api/.../monitoreo/dto/EstacionEnVivo.java` (`TerminalActiva` suma
`boolean ocupantePendiente`), `api/.../monitoreo/MonitoreoService.java`, `docs/v2/backend.md` (monitoreo);
`front/compartido/api/esquema.d.ts` (regenerado con `pnpm tipos`), `front/panel/src/secciones/resumen/IslasYCajas.tsx`,
`front/compartido/ui/estilos.css` (borde de controles), `front/panel/src/secciones/resumen/Resumen.test.tsx`
(prueba de la ventana determinista); Test `api/src/test/java/.../monitoreo/` (la prueba existente del
monitoreo en vivo u otra nueva).

- [ ] API (aditivo, la app móvil y la IA no cambian): un operador cuyo ingreso espera aprobación aparece
  en `terminales[]` del monitoreo con `ocupantePendiente: true`; uno aprobado con `false`. Prueba: con
  `grifo.terminales.aprobar-ingresos=true`, un ingreso con PIN sin aprobar → `ocupantePendiente` true;
  tras aprobar → false. `./mvnw verify` en verde.
- [ ] Front: la tarjeta de isla muestra «Por aprobar» (ámbar) con «Ingreso de <nombre> por aprobar»
  cuando la terminal de la isla tiene `ocupantePendiente` y no hay caja abierta; «Atendiendo» y «Sin
  operador» siguen igual. Prueba en `Resumen.test.tsx`.
- [ ] Contraste: el borde de los controles (campos, selects, botones secundarios) pasa de `#94a3b8` a
  `#64748b` (≥ 3:1 sobre blanco, WCAG 1.4.11); revisar el resto de bordes de controles y el modo oscuro
  con el mismo mínimo. Prueba: el valor del token en `estilos.css`.
- [ ] La prueba «ventana de 5 s» del Resumen deja de depender del reloj real (temporizadores falsos de
  Vitest sobre `setTimeout`/`Date`, o la ventana inyectable con un valor corto en la prueba); también
  las esperas de 5000 ms de `findByRole('alert')`.
- [ ] Commit `V2: islas por aprobar y contraste minimo de los controles`.

## Cobertura

| Prototipo | Tarea |
|---|---|
| Menú lateral agrupado, usuario al pie, paleta, Inter, pastillas, tarjetas, foco | 1 |
| Resumen: indicadores, niveles, medios, islas, últimas transacciones | 2 |
| Comprobantes: filtros con «Filtrar», conteos, CSV del día, notas de estado, acciones | 3 |
| «Por aprobar» de las islas; contraste mínimo de controles | 4 |
| TerminalPin / Main (terminal de playa) | Trabajo 3 |
