# Panel en React, parte 2b — Implementation Plan

**Fecha:** 23/11/26

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Objetivo:** las secciones «Turnos y cajas» (lista, detalle y cierre), «Reportes» (diario, semanal y
mensual, con CSV) y «Asistente» (chat con la IA) del panel React, equivalentes a las de la etiqueta
`v2-panel-django`.

**Arquitectura:** sobre la parte 2a (rama `front/v2-panel-react`, PR #28): cada sección es una carpeta en
`front/panel/src/secciones/` cargada por partes, con sus hooks en `consultas/`, el cliente de
`compartido/api`, `useEnVivo` y las piezas de `compartido/ui`. No hay cambios en `api/`.

**Stack:** el de la parte 2a, sin dependencias nuevas (si hiciera falta una, la última versión estable y
un `Ruling` en el ledger).

**Spec:** `docs/superpowers/specs/2026-11-20-frontend-react-design.md` (Adenda del 22/11/26: parte 2b) y
`docs/v2/frontend.md`. Referencia de contenido: `git show v2-panel-django:web/tablero/views.py` y
`web/plantillas/tablero/{cajas,caja,reportes,asistente}.html`.

## Global Constraints (Restricciones globales)

- Rama `front/v2-panel-react-2b` (sale de `front/v2-panel-react`); commits `V2: …` en minúsculas sin
  tildes; PR a `develop` cuando la 2a esté fusionada.
- Todo lo de la parte 2a sigue vigente: `docs/v2/frontend.md` (props, estado, dinero, contrato, MWG,
  accesibilidad, presupuesto de 250 KB inicial con cada sección en su fragmento, seguridad), sin `any`,
  nada en el almacenamiento del navegador salvo comodidades sin datos, textos en español.
- **Dinero:** la API manda números JSON (se muestran con `componentes/texto.ts` y `Dinero.tsx`, sin
  aritmética); lo que el usuario escribe se valida y se **envía como texto** (`"125.50"`), nunca con
  `parseFloat`.
- **Aspecto del prototipo** (`docs/v2/prototipo/`): cada sección usa las piezas ya alineadas —
  `CabeceraDePagina` (título, subtítulo, pastilla de conexión), tarjetas `g-tarjeta`, `Pastilla`, `Tabla`,
  formulario en tarjeta con botón «Filtrar», controles con borde de contraste ≥ 3:1— y se agrega al grupo
  del menú que le toca en `GRUPOS_DEL_MENU` («Turnos y cajas» en Operación; «Reportes» y «Asistente» en
  Análisis). Nada de estilos en línea.
- **Estación:** las secciones que filtran por estación (Cajas, Reportes, Comprobantes) usan
  `useEstacionElegida` de la Tarea 0; ninguna arma su propio selector.
- **Modern Web Guidance antes de escribir interfaz** (ids y citas en cada informe).
- **IA solo con simulación en local** (decisión del usuario): las pruebas del asistente usan MSW; la
  prueba con el modelo real se hace en la VM después de fusionar.
- Al cerrar cada tarea, desde `front/`: `pnpm typecheck && pnpm test && pnpm --filter @grifo/panel build
  && pnpm tamano` en verde.

## Review Focus (Foco de revisión)

1. Efectivo contado escrito como `12,50`, `12.505`, `-3`, vacío o `1e3` → mensaje claro antes de enviar;
   nunca se envía un número de JavaScript. Prueba en la Tarea 2.
2. La caja ya la cerró otro administrador (o cambió de estado) mientras se contaba → se muestra el
   mensaje de la API y el detalle se vuelve a pedir; no queda un formulario que ya no aplica. Tarea 2.
3. El asistente tarda (modelo local en la VM) o no está disponible → «Pensando…» anunciado, sin
   doble envío, se puede cancelar, y un 503 muestra «El asistente no está disponible en este momento.
   Intenta en unos minutos.» con «Reintentar». Tarea 4.
4. Un reporte de un período sin datos o con una clave inválida (422) → mensaje de la API y los
   controles siguen usables; sin datos se muestran ceros/«Sin dato», no una pantalla rota. Tarea 3.
5. Un DUEÑO no ve «Cerrar caja»; en el asistente solo ve sugerencias que su rol puede consultar.
   Tareas 2 y 4.

---

### Task 0 (Tarea 0): estación elegida, compartida por las secciones

**Files:** Create `front/panel/src/consultas/useEstacionElegida.ts`, `front/panel/src/componentes/SelectorDeEstacion.tsx`;
Modify `front/panel/src/componentes/CabeceraDePagina.tsx` (hueco para el selector), `secciones/resumen/Resumen.tsx`
(usa el hook en vez de su lógica propia), `secciones/comprobantes/*` (envía `estacionId`); Test
`consultas/useEstacionElegida.test.tsx`, ajustes en `Resumen.test.tsx` y `Comprobantes.test.tsx`.

**Interfaces:** Produces `useEstacionElegida(): { estaciones: Estacion[]; elegida: Estacion | undefined;
estacionId: number | undefined; elegir(id: number): void }` (lista de `GET /api/v1/estaciones`, elegida en
`?estacion=` de la URL; con una sola estación no hay selector y `estacionId` es esa) y `<SelectorDeEstacion />`
(«Estación», solo si hay más de una). Reemplaza al `elegir_estacion` de Django, que la guardaba en la sesión.

- [ ] Prueba que falla: con dos estaciones el selector aparece, cambiarlo pone `?estacion=2` y Comprobantes
  pide `estacionId=2`; al navegar de Resumen a Comprobantes se conserva `?estacion=`; con una sola estación
  no hay selector; un id que no existe cae a la primera.
- [ ] Los enlaces del menú conservan `?estacion=` (las demás búsquedas no).
- [ ] Commit `V2: estacion elegida compartida por el panel`.

### Task 1 (Tarea 1): Turnos y cajas — lista

**Files:** Create `front/panel/src/secciones/cajas/{Cajas.tsx,TablaDeCajas.tsx}`,
`front/panel/src/consultas/useCajas.ts`; Modify `front/compartido/api/claves.ts` (claves de cajas),
`front/panel/src/rutas.tsx` (`/cajas`), `front/panel/src/componentes/MenuPrincipal.tsx` («Turnos y cajas»);
Test `secciones/cajas/Cajas.test.tsx`.

**Interfaces:** Produces `claves.cajas.lista(filtros: { estado: 'ENTREGADO' | 'ABIERTO' | 'CERRADO'; fecha?: string })`,
`claves.cajas.una(id: number)`, `claves.cajas.todo()`; ruta `/cajas?estado=&fecha=`.
Consumes `GET /api/v1/cajas?estado=&fecha=` (`CajaResponse[]`).

- [ ] Pestañas como enlaces con `aria-current`: «Por cerrar» (`ENTREGADO`, por defecto), «Abiertas»
  (`ABIERTO`), «Cerradas» (`CERRADO`, con `fecha` por defecto hoy en Lima y un `<input type="date">`).
  Todo en la URL.
- [ ] Tabla (`Tabla` compartida, `key` = id): Operador, Turno, Abierta (fecha y hora), Ventas, Total,
  Efectivo esperado, Declarado, Contado, Diferencia (con texto «Cuadra», «Sobran S/ x», «Faltan S/ x» según
  el signo que manda la API, sin calcular), y un enlace «Ver» a `/cajas/<id>`. Columna Estación solo si
  la lista trae más de una estación.
- [ ] En vivo: `useEnVivo({ caja: [claves.cajas.todo()], venta: [claves.cajas.todo()] }, { cadaMs: 5000 })`
  y `refetchInterval: useIntervaloDeRespaldo()`.
- [ ] Prueba que falla (MSW): por defecto pide `estado=ENTREGADO`; cambiar a «Cerradas» pone
  `?estado=CERRADO&fecha=<hoy>` y vuelve a pedir; diferencia −2 → «Faltan S/ 2.00»; lista vacía → «No hay
  cajas por cerrar»; un evento `caja` vuelve a pedir la lista; el menú tiene «Turnos y cajas».
- [ ] Commit `V2: turnos y cajas del panel`.

### Task 2 (Tarea 2): detalle y cierre de caja

**Files:** Create `front/panel/src/secciones/cajas/{Caja.tsx,CerrarCaja.tsx}`,
`front/panel/src/consultas/useCerrarCaja.ts`; Modify `rutas.tsx` (`/cajas/:id`); Test `secciones/cajas/Caja.test.tsx`.

**Interfaces:** Consumes `claves.cajas.*` (Tarea 1), `GET /api/v1/cajas/{id}`, `POST /api/v1/cajas/{id}/cierre`
con `{ efectivoContado: string, observacion?: string }` (la API: obligatorio, ≥ 0, hasta 10 enteros y 2
decimales; observación hasta 200 caracteres). Produces `validarEfectivo(texto: string): string | null`
(mensaje de error o `null`) en `componentes/texto.ts`.

- [ ] Detalle «Caja de <operadorNombre>»: fecha, turno, estado (Pastilla con texto), abierta, entregada,
  cerrada y por quién, monto inicial, efectivo esperado, declarado, contado, diferencia, observación,
  resumen por medio de pago, terminales donde trabajó (desde, hasta) y movimientos.
- [ ] «Contar y cerrar la caja» solo para ADMIN y estado `ENTREGADO`: `Campo` «Efectivo contado (S/)»
  (`inputMode="decimal"`, texto controlado) y «Observación» (opcional, 200). `validarEfectivo`: `^\d{1,10}(\.\d{1,2})?$`;
  acepta coma decimal convirtiéndola a punto; mensajes «Escribe el efectivo contado con números, por
  ejemplo 125.50» y «Hasta 10 enteros y 2 decimales».
- [ ] Al cerrar: mensaje con `role="status"` usando la `diferencia` de la respuesta: «Caja de <nombre>
  cerrada: cuadra exacto.» / «… sobran S/ x.» / «… faltan S/ x.»; invalida `claves.cajas.todo()` y
  `claves.monitoreo.estaciones()`. Ante 409/422 muestra el `detalle` en `role="alert"` y vuelve a pedir el
  detalle.
- [ ] Prueba que falla: `validarEfectivo` con `''`, `'12,50'`(válido → `'12.50'`), `'12.505'`, `'-3'`,
  `'1e3'`, `'12345678901'`; el cuerpo enviado lleva `efectivoContado: "125.50"` (texto); DUENO no ve el
  formulario; ADMIN cierra y ve «faltan S/ 2.00»; un 422 «La caja no está entregada» se muestra y el
  detalle se vuelve a pedir; id inexistente (404) → «No encontramos esa caja» con enlace a la lista.
- [ ] Commit `V2: detalle y cierre de caja en el panel`.

### Task 3 (Tarea 3): Reportes

**Files:** Create `front/panel/src/secciones/reportes/{Reportes.tsx,SelectorDePeriodo.tsx,SeccionesDelReporte.tsx,csv.ts}`,
`front/panel/src/consultas/useReporte.ts`; Modify `claves.ts` (`claves.reportes.uno(tipo, clave?, estacionId?)`),
`rutas.tsx` (`/reportes`), `MenuPrincipal.tsx` («Reportes»); Test `secciones/reportes/Reportes.test.tsx`, `csv.test.ts`.

**Interfaces:** Consumes `GET /api/v1/reportes/diario?fecha=`, `/semanal?semana=YYYY-Www`,
`/mensual?mes=YYYY-MM` (opcional `estacionId`; sin clave, el período actual) → `Reporte`. Produces
`reporteACsv(reporte: Reporte): string` y la ruta `/reportes?tipo=&clave=&estacion=`.

- [ ] Pestañas Diario / Semanal / Mensual; clave según el tipo (fecha, semana, mes) — consultar MWG para
  `input type="week"/"month"` y su respaldo en el panel (Baseline ampliamente disponible); alcance «Esta
  estación» (la de `useEstacionElegida`, Tarea 0) o «Todas las estaciones». Todo en la URL.
- [ ] Secciones como en Django: Ventas (cantidad, anuladas, total, gravada, IGV, por medio de pago),
  Comparación con el período anterior, Combustible (por producto y volúmenes por unidad), Inventario
  (tanque, stock, medido, merma y %), Operadores (ventas, total, volúmenes, terminales), Cajas (abiertas,
  cerradas, cierres con esperado/contado/diferencia, diferencia total) y Comprobantes (por estado, notas de
  crédito, rechazados, total anulado). Ninguna suma en el front.
- [ ] «Descargar CSV»: `reporteACsv` con las mismas filas y columnas que `_csv` de Django (BOM inicial,
  una columna por unidad gal/L/m³, campos con coma o comillas entre comillas), descargado como
  `reporte-<tipo>-<clave>.csv` con un Blob.
- [ ] Prueba que falla: cambiar a «Mensual» pide `/mensual` y pone `?tipo=mensual`; un 422 de clave
  inválida muestra el mensaje y deja los controles; un reporte sin ventas muestra «S/ 0.00» y «Sin datos»
  en tablas vacías; `reporteACsv` empieza con `﻿`, escapa `Grifo "Norte", S.A.` y pone los galones en
  la columna `gal` y los m³ en `m³`.
- [ ] Commit `V2: reportes del panel con descarga csv`.

### Task 4 (Tarea 4): Asistente

**Files:** Create `front/compartido/api/asistente.ts` (tipos a mano: el servicio `ia/` no está en el
OpenAPI de Spring), `front/panel/src/secciones/asistente/{Asistente.tsx,Conversacion.tsx,Sugerencias.tsx}`,
`front/panel/src/consultas/usePreguntar.ts`; Modify `front/compartido/api/index.ts`, `rutas.tsx`
(`/asistente`), `MenuPrincipal.tsx` («Asistente»); Test `secciones/asistente/Asistente.test.tsx`.

**Interfaces:** Produces `type RespuestaAsistente = { respuesta: string; origen: 'modelo' | 'plantilla';
herramienta: string; verificada: boolean; generadoEn: string }` (de `ia/asistente/app.py`) y
`preguntar(pregunta: string, señal?: AbortSignal): Promise<RespuestaAsistente>` que usa el mismo `fetch`
con sesión del cliente de `compartido/api/cliente.ts` (cabecera de navegador, token y renovación ante un
401); si ese `fetch` no está exportado, se extrae como `crearFetchConSesion(sesion, opciones)` sin cambiar
su comportamiento (sus pruebas siguen verdes). `POST /api/v1/asistente/preguntar`
`{ pregunta }` (hasta 500 caracteres; nginx lo envía a `ia/`).

- [ ] Chat: lista de mensajes (pregunta / respuesta con hora y pie «Redactado por la IA con cifras
  verificadas · consulta <nombre>» o «Respuesta armada con los datos del sistema», nombres de
  `CONSULTAS_DEL_ASISTENTE` de Django), formulario con `textarea` (500, contador) y «Enviar»; mientras
  espera, «Pensando…» con `aria-live="polite"`, botón deshabilitado y «Cancelar» (AbortController).
- [ ] Conversación **solo en memoria** de la sección (se pierde al recargar o salir; no va al
  almacenamiento: puede contener datos del personal).
- [ ] Rol: ADMIN y DUEÑO (la IA filtra las consultas por rol). Sugerencias: ADMIN «Ventas de ayer»,
  «Stock de tanques», «Merma del mes», «Turnos de mañana», «Tardanzas de hoy», «Anomalías de la semana»;
  DUEÑO solo las tres primeras.
- [ ] Errores: 503 o red → «El asistente no está disponible en este momento. Intenta en unos minutos.»
  con «Reintentar» (repite la misma pregunta); 4xx → el `detail` de la respuesta.
- [ ] Prueba que falla (MSW, sin modelo real): enviar muestra la pregunta, «Pensando…» y luego la
  respuesta con su pie; doble clic envía una sola vez; «Cancelar» aborta y deja la pregunta para
  reenviarla; 503 → mensaje y «Reintentar» que vuelve a pedir; DUENO ve 3 sugerencias; tocar una
  sugerencia la envía.
- [ ] `docs/v2/frontend.md` «Estado»: parte 2b hecha. Commit `V2: asistente del panel`.

### Task 5 (Tarea 5): Cambiar contraseña

**Files:** Create `front/panel/src/secciones/cuenta/CambiarClave.tsx`; Modify `rutas.tsx` (`/cuenta/clave`),
`componentes/MenuPrincipal.tsx` (enlace «Cambiar contraseña» al pie, junto a «Salir»); Test
`secciones/cuenta/CambiarClave.test.tsx`.

**Interfaces:** Consumes `POST /api/v1/auth/clave` `{ actual, nueva }` (la API: ambas obligatorias, la
nueva de 8 a 72 caracteres; 204). Contrato del cliente (frontend.md §6): cambiar la contraseña termina la
sesión de este navegador en la siguiente renovación → tras el éxito, `salir()` y al ingreso con el aviso
«Tu contraseña cambió. Ingresa con la nueva.».

- [ ] Formulario en tarjeta: «Contraseña actual» (`autocomplete="current-password"`), «Contraseña nueva» y
  «Repite la contraseña nueva» (`autocomplete="new-password"`, `minlength=8`, `maxlength=72`); las nuevas
  deben coincidir (se valida antes de enviar).
- [ ] Prueba que falla: no coinciden → mensaje sin enviar; 7 caracteres → mensaje; un 401/422 de la API
  muestra su `detalle` con foco en «Contraseña actual»; éxito → `POST /auth/salir`, ruta `/ingreso` y el
  aviso.
- [ ] Commit `V2: cambiar contrasena desde el panel`.

## Cobertura de la spec

| Spec / Django | Tarea |
|---|---|
| Turnos y cajas (lista por estado, detalle, cierre del ADMIN) | 1, 2 |
| Reportes diario/semanal/mensual, alcance y CSV | 3 |
| Asistente (chat, sugerencias, errores) | 4 |
| Estación elegida (Django `elegir_estacion`) | 0 |
| Cambiar contraseña (Django `acceso/clave`) | 5 |
| Precio de combustible desde el Resumen (Django `cambiar_precio`) | Parte 2c (Combustibles) |
