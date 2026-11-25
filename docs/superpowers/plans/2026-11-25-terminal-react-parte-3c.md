# Terminal de playa en React, parte 3c — Caja, turno y avisos en vivo — Implementation Plan

**Fecha:** 25/11/26

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Objetivo:** completar la terminal de playa: jornada con contador y «Cerrar turno», resumen y entrega de caja,
actividad de la isla, avisos en vivo de precio, caja y bloqueo, y la aplicación guardada para abrir al instante.

**Arquitectura:** todo en `front/terminal` sobre lo que ya da la API (`GET /terminales/actual`, `GET
/jornadas/actual`, `POST /jornadas/actual/cierre`, `POST /cajas/actual/entrega`, eventos `precio`/`caja`/`bloqueo`
del operador). Sin cambios en `api/`. Un service worker escrito a mano guarda solo la aplicación.

**Stack y Spec:** los de las partes 3a y 3b. Spec: `docs/superpowers/specs/2026-11-20-frontend-react-design.md`
(Fuera de alcance: «La terminal guarda solo la aplicación y el catálogo para abrir al instante»; sección 5 «Avisos
en vivo»; sección 11). Aspecto: `docs/v2/prototipo/Main.dc.html` (cabecera con «Jornada» y «Entregar caja»,
«Actividad de la isla», «Resumen de caja»). Backend: `docs/v2/backend.md` 4.6 (entrega), 4.14 (jornada: barra,
contador, «Cerrar turno»; «Si al Salir no hay conexión… se le pide reintentar») y 4.2 punto 5 (eventos).

## Global Constraints (Restricciones globales)

- Todas las de las partes 3a y 3b. Rama `front/v2-terminal-3c` desde `develop` (`02ff2e4`).
- Ninguna aritmética de dinero en React: efectivo esperado, totales por medio y montos de la caja vienen de la API;
  lo que el operador escribe (efectivo declarado) se envía como texto. El contador de la jornada sí calcula tiempo.
- Mientras una venta está sin resolver (3b), «Entregar caja», «Cerrar turno» y «Salir» quedan bloqueados con el
  motivo a la vista.
- El service worker no guarda respuestas de `/api/` ni nada con datos de sesión.

## Review Focus (Foco de revisión)

1. Cambio de precio en vivo con una cotización a la vista → la terminal muestra el precio nuevo y vuelve a cotizar
   antes de dejar vender; nunca envía el total viejo. Tarea 4.
2. Bloqueo de la estación en vivo con el formulario a medias → se deshabilita al instante; al desbloquear, vuelve sin
   recargar y sin perder lo escrito. Tarea 4.
3. Entregar caja y en seguida intentar vender → la terminal pide abrir otra caja (la API ya no deja vender en una caja
   entregada); el resumen no queda con los datos de la caja anterior. Tarea 2.
4. «Cerrar turno» o «Salir» sin conexión → el operador sigue dentro con «No se pudo …; revisa la conexión y
   reintenta» (backend 4.14), nunca queda afuera con la cuenta ocupada. Tarea 1.
5. Nueva versión desplegada con el service worker activo → la terminal no queda con la versión vieja: la
   navegación pide `index.html` a la red primero. Tarea 5.

---

### Task 1 (Tarea 1): jornada, «Cerrar turno» y salir sin conexión

**Files:** Create `front/terminal/src/consultas/useJornada.ts`, `front/terminal/src/componentes/BarraDeJornada.tsx`
(+ test); Modify `CabeceraDeTerminal.tsx`, `pantallas/venta/Venta.tsx`, `terminal.css`.

**Interfaces:** `useJornada()` → `GET /api/v1/jornadas/actual` (`JornadaResponse`: `turno, programadoInicio,
programadoFin, entrada, minutosTardanza, segundosTrabajados, ahora`); 404 → sin jornada (no se muestra la barra).

- [ ] Cabecera (prototipo): «Jornada» con un contador HH:MM:SS que parte de `segundosTrabajados` y avanza con el
  reloj monotónico (`performance.now()`), sin desfase por el reloj del equipo; debajo, «turno hasta las HH:mm» o,
  pasado el fin, «extra desde las HH:mm», y la tardanza si la hay. Se vuelve a pedir cada 5 minutos.
- [ ] «Cerrar turno» con `Dialogo` («Se cierra tu jornada y sales de la terminal») → `POST
  /jornadas/actual/cierre` → `salir()` → ingreso con «Turno cerrado: trabajaste {H} h {M} min». Con una caja sin
  entregar, el diálogo lo advierte («Tu caja #N sigue abierta: entrégala antes de cerrar el turno») y ofrece
  «Entregar caja» primero.
- [ ] «Salir» o «Cerrar turno» con error de red/5xx → el operador sigue dentro con «No se pudo salir; revisa la
  conexión y reintenta» (`role="alert"`) y «Reintentar» (hoy «Salir» navega igual: se corrige).
- [ ] Pruebas que fallan: contador con temporizadores falsos (de 3 h 42 min 10 s a 3 h 42 min 15 s);
  «extra desde»; 404 sin barra; cerrar turno feliz; caja abierta lo advierte; red caída al salir → sigue dentro.
- [ ] Commit `V2: jornada y cerrar turno en la terminal`.

### Task 2 (Tarea 2): resumen y entrega de caja

**Files:** Create `front/terminal/src/pantallas/venta/{ResumenDeCaja.tsx,EntregarCaja.tsx}` (+ tests),
`front/terminal/src/consultas/useEntregarCaja.ts`; Modify `CabeceraDeTerminal.tsx`, `Venta.tsx`.

**Interfaces:** Consumes `panel.caja` (`CajaResponse`: `id, abiertoEn, montoInicial, efectivoEsperado, resumen{ventas,
anuladas, total, porMedioDePago}`) y `POST /api/v1/cajas/actual/entrega {efectivoDeclarado, observacion}`.

- [ ] «Resumen de caja» en la columna lateral (prototipo): «{n} ventas», total, y una fila por medio de pago con su
  monto (Efectivo, Tarjeta, Billetera, Crédito; los que vengan), todo de `resumen`. Se refresca tras cada venta.
- [ ] «Entregar caja» en la cabecera → `Dialogo`: «Efectivo esperado S/ {efectivoEsperado}», «Efectivo que entregas
  (S/)» (texto, hasta 2 decimales, `,` aceptada, obligatorio), «Observación» (opcional, hasta 200) y «Entregar»;
  éxito → `role="status"` «Caja #{id} entregada · declaraste S/ {efectivoDeclarado}», se vuelve a pedir el panel y
  aparece «Abre tu caja» (o «Cerrar turno»). La diferencia no se muestra (la calcula el administrador al cerrar).
- [ ] Pruebas que fallan: el resumen muestra los montos de la API sin sumar; «12,5» se envía `"12.50"`; vacío no
  envía; tras entregar se pide abrir caja; bloqueado con venta sin resolver.
- [ ] Commit `V2: resumen y entrega de caja en la terminal`.

### Task 3 (Tarea 3): actividad de la isla

**Files:** Create `front/terminal/src/pantallas/venta/{ActividadDeLaIsla.tsx,ActividadDeLaIsla.test.tsx}`;
Modify `Venta.tsx`, `terminal.css`.

**Interfaces:** Consumes `panel.surtidores[{surtidorId, codigo, isla, estado, mangueras[{numero, producto, precio,
activa}], ultimoDespacho{fechaHora, producto, galones, monto, unidad}}]` y `useEstadoDeConexion()`.

- [ ] «Actividad de la isla» (prototipo) con «En tiempo real» o «Respaldo: cada 30 s» según la conexión; una fila
  por surtidor: código, estado con `Pastilla` y texto («Disponible», «Fuera de servicio»), mangueras activas
  («M{numero} · {producto}») y el último despacho («HH:mm · {producto} · {volumen} {unidad} · S/ {monto}» o «Sin
  despachos hoy»).
- [ ] Orden de la columna lateral: Actividad de la isla, Últimas ventas del turno, Resumen de caja (prototipo).
- [ ] Pruebas que fallan: fuera de servicio con texto, sin despachos, rótulo de respaldo sin conexión.
- [ ] Commit `V2: actividad de la isla en la terminal`.

### Task 4 (Tarea 4): avisos en vivo y pendientes de la 3b

**Files:** Modify `pantallas/venta/{Venta.tsx,FormularioDeVenta.tsx}`, `consultas/{usePanelDeTerminal.ts,
useCotizacion.ts,ventaPendiente.ts}`, `terminal.css` (+ tests).

- [ ] `useAlRecibir(['precio'])` → invalida el panel y la cotización y anuncia (`aria-live`) «Nuevo precio de
  {producto}: S/ {precio}»; mientras no llega la cotización nueva, «Generar venta» queda deshabilitado (cierra el
  pendiente N3 de la 3b: ningún render con el total viejo habilitado).
- [ ] `['bloqueo']` → invalida el panel (bloquea o desbloquea al instante, conservando lo escrito); `['caja']` →
  invalida el panel y las ventas del turno (por ejemplo, el administrador cerró la caja).
- [ ] Respaldo: con la conexión en respaldo, el panel se vuelve a pedir cada 30 s (`useIntervaloDeRespaldo`).
- [ ] Pendientes de la 3b: N2 (la marca de la recarga se conserva hasta que el operador cierre ese aviso aunque otra
  venta termine; usar una marca aparte de la de la venta en curso) y el botón fijo que tapa la fila de placa y
  kilometraje con el aviso visible.
- [ ] Pruebas que fallan: precio en vivo deshabilita y vuelve a cotizar con el precio nuevo; bloqueo y desbloqueo
  conservan la entrada; caja cerrada por el administrador pide abrir caja; N2.
- [ ] Commit `V2: avisos en vivo de precio caja y bloqueo en la terminal`.

### Task 5 (Tarea 5): la aplicación guardada para abrir al instante

**Files:** Create `front/terminal/public/sw.js`, `front/terminal/src/registrarServiceWorker.ts` (+ test de la
lógica); Modify `front/terminal/src/main.tsx`, `front/despliegue/nginx/grifo.conf` (`/sw.js` con `no-cache`) y
`probar.sh`.

- [ ] `sw.js`: navegación → red primero y, sin red, el `index.html` guardado; `/assets/*` (con hash) → caché
  primero; **nada de `/api/`** ni de otro origen; versión por nombre de caché y limpieza de las viejas en
  `activate`. Se registra solo en producción (`import.meta.env.PROD`) y en contexto seguro.
- [ ] Sin red, la terminal abre igual y muestra su estado («Sin conexión…») en vez de la página de error del
  navegador. **Ruling:** el catálogo (combustibles y precios) no se guarda — la API no tiene un endpoint solo de
  catálogo y la respuesta del panel trae datos de la sesión; vender exige al servidor de todos modos.
- [ ] Pruebas: la lógica de decisión del service worker (qué ruta va a red, a caché o se ignora) como función pura
  con prueba unitaria; `probar.sh` comprueba `Cache-Control: no-cache` en `/sw.js`.
- [ ] Commit `V2: la terminal abre al instante con su aplicacion guardada`.

### Task 6 (Tarea 6): Playwright y documentación

**Files:** Modify `front/terminal/e2e/{terminal.spec.ts,apoyo.ts,README.md}`, `docs/v2/frontend.md` («Estado»:
terminal completa 3a–3c), `front/AGENTS.md` si cambia algo.

- [ ] Pruebas nuevas: (a) entregar caja con efectivo declarado → pide abrir otra; (b) cerrar turno → ingreso con el
  mensaje; (c) el administrador cambia el precio por la API → la terminal lo muestra sin recargar y la venta usa el
  precio nuevo; (d) el administrador bloquea y desbloquea la estación → el formulario se deshabilita y vuelve; (e)
  con el service worker (build de producción servido por `vite preview`), recargar sin red (`context.setOffline`)
  abre la aplicación; (f) capturas 1280×800 y 800×1280 de la venta con la columna lateral completa, del diálogo de
  entrega y del de cerrar turno.
- [ ] Todo en verde dos veces seguidas. Commit `V2: pruebas de punta a punta de caja turno y avisos en la terminal`.

## Cobertura

| Spec / prototipo / backend | Tarea |
|---|---|
| Prototipo: «Jornada»; backend 4.14 (barra, contador, «Cerrar turno», salir sin conexión) | 1 |
| Prototipo: «Entregar caja», «Resumen de caja»; backend 4.6 | 2 |
| Prototipo: «Actividad de la isla» | 3 |
| Sección 5: avisos `precio`/`caja`/`bloqueo` y respaldo de 30 s; pendientes de la 3b | 4 |
| Fuera de alcance de la spec: «guarda la aplicación… para abrir al instante» | 5 |
| Pruebas de punta a punta | 6 |

## No entra (ruling)

Pagos mixtos (varios medios en una venta): no están en el prototipo y repartir el total exigiría aritmética de
dinero en React o un endpoint nuevo; se deja para cuando se pida.
