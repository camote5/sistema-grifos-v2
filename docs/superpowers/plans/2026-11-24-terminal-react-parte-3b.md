# Terminal de playa en React, parte 3b — Nueva venta — Implementation Plan

**Fecha:** 24/11/26

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Objetivo:** que el operador aprobado venda desde la terminal: combustible y manguera, monto en soles o
volumen con teclado, medio de pago, boleta o factura (con crédito, placa y kilometraje), sin duplicar ni
perder ventas cuando la red falla, y que vea las últimas ventas de su turno.

**Arquitectura:** pantalla `front/terminal/src/pantallas/venta/` sobre `GET /api/v1/terminales/actual`
(terminal, operador, caja, combustibles con precio y mangueras). La API suma `POST /api/v1/ventas/cotizacion`
para que el front no calcule montos. El envío conserva el `uuid` hasta tener respuesta y reintenta con espera
creciente.

**Stack y Spec:** los de la parte 3a. Spec: `docs/superpowers/specs/2026-11-20-frontend-react-design.md`
(metas 1 y anti-metas, secciones 6 «Ventas sin duplicar» y 11 «Terminal · Nueva venta»). Aspecto:
`docs/v2/prototipo/Main.dc.html` (columna de venta y «Últimas ventas del turno»; el resumen de caja, la actividad
de la isla, la jornada y «Entregar caja» son de la 3c). Backend: `docs/v2/backend.md` 4.3–4.6 (caja, venta,
comprobante, crédito).

## Global Constraints (Restricciones globales)

- Todas las de la parte 3a (`docs/superpowers/plans/2026-11-24-terminal-react-parte-3a.md`). Rama
  `front/v2-terminal-3b` desde `develop` (`530e518`).
- **React no calcula nada que se guarde ni ningún monto:** lo que el operador escribe se valida y se envía como
  texto; el total, el volumen equivalente y el monto del pago de una venta por volumen salen de
  `POST /ventas/cotizacion`; lo vendido se muestra con la respuesta de `POST /ventas`.
- **Una venta, un `uuid`:** se genera al tocar «Generar venta» y se conserva hasta una respuesta definitiva
  (2xx o 4xx). Ante red caída, 5xx o tiempo agotado se reintenta con el **mismo** uuid (1, 2, 4, 8 y 16 s; 5
  intentos); mientras tanto la venta se ve «por confirmar» y el botón queda bloqueado. Nunca se genera otro uuid
  mientras una venta está por confirmar.
- Teclas y opciones de 44 × 44 px como mínimo; resultado de la venta con `aria-live`; errores `role="alert"`.
- JavaScript inicial de la terminal ≤ 150 KB gzip.

## Review Focus (Foco de revisión)

1. La API registró la venta pero la respuesta se perdió → el reintento con el mismo uuid recibe la misma venta
   (200) y la terminal la muestra **una sola vez**; nunca queda cobrada dos veces. Tareas 3 y 5.
2. Doble toque en «Generar venta» o Enter repetido → una sola petición con un solo uuid. Tarea 3.
3. Venta por volumen cuando el precio cambia entre la cotización y la venta → la API rechaza los pagos (422) →
   el mensaje, se vuelve a cotizar y el operador confirma de nuevo; nunca se envía un total viejo en silencio.
   Tareas 2 y 3.
4. Factura a crédito con la línea suspendida, sin disponible o sin unidades activas → aviso antes de enviar
   (con los datos de `/clientes/documento/{numero}`); lo demás, el mensaje de la API. Tarea 2.
5. Teclado: «0.», ceros a la izquierda, más de 2 decimales en soles o 3 en volumen, más de 7 dígitos, cambio de
   modo con un valor escrito, campo vacío → «Generar venta» deshabilitado. Tarea 2.

---

### Task 0 (Tarea 0): API — cotización de una venta

**Files:** Modify `api/.../venta/VentaService.java` (extraer el cálculo de `despachar` a un método compartido),
`venta/VentaController.java`, `venta/dto/VentaDtos.java`, `comun/SeguridadConfig.java`, `docs/v2/backend.md`
(sección de ventas y tabla de endpoints); Test `venta/CotizacionTest.java`, `comun/PermisosPorRolTest.java`;
regenerar `front/compartido/api/esquema.d.ts` (API propia en 8091, como en la 3a).

**Interfaces:**
- `POST /api/v1/ventas/cotizacion` (ADMIN y OPERADOR, con sesión de terminal como para vender), cuerpo
  `CotizacionRequest(List<ItemRequest> items)` (el mismo `ItemRequest` de la venta) → `Cotizacion(List<ItemCotizado>
  items, BigDecimal total)` con `ItemCotizado(Integer mangueraId, Integer productoId, String producto, String
  unidad, BigDecimal precio, BigDecimal galones, BigDecimal importe)`. Mismas reglas y mensajes que la venta
  para la manguera (operativa, de la isla de la terminal), el precio vigente, «galones o importe, no ambos» y el
  redondeo a cero; **no guarda nada** (ni despacho, ni stock, ni caja).
- El cálculo (galones 3 decimales, importe 2, `HALF_UP`) vive en un solo método que usan la venta y la
  cotización.

- [ ] Prueba que falla: por importe `100.00` a S/ 20.90 → `galones 4.785`, `importe 100.00`; por galones
  `5.000` → `importe 104.50`; ambos o ninguno → 422 con el mensaje de la venta; manguera de otra isla → el mismo
  error que al vender; no cambia el conteo de despachos ni el stock; `PermisosPorRolTest`: OPERADOR y ADMIN sí,
  DUENO no.
- [ ] Commit `V2: cotizacion de una venta en la api`.

### Task 1 (Tarea 1): pantalla de venta — cabecera, caja y reintento al abrir

**Files:** Create `front/terminal/src/consultas/{usePanelDeTerminal.ts,useAbrirCaja.ts}`,
`front/terminal/src/componentes/CabeceraDeTerminal.tsx`, `front/terminal/src/pantallas/venta/{AbrirCaja.tsx,Venta.test.tsx}`;
Modify `pantallas/venta/Venta.tsx`, `consultas/useEquipo.ts`, `terminal.css`.

**Interfaces (Produces):** `usePanelDeTerminal()` → `GET /api/v1/terminales/actual` (`PanelTerminal`: terminal,
operador, turno, `estacionBloqueada`, `bloqueoMotivo`, `caja`, `combustibles[{productoId, codigo, nombre, unidad,
precio, mangueras[{mangueraId, numero, surtidor, codigo}]}]`), clave `['terminal','panel']`.

- [ ] Cabecera (prototipo): «Terminal {codigo} · Isla {isla}», «Estación {estación}», estado de conexión
  («En vivo», «Reconectando», «Sin conexión» con `useEstadoDeConexion`), iniciales y nombre del operador con
  «Operador», y «Salir» (el «Entregar caja» y la jornada son de la 3c).
- [ ] Sin caja abierta (`caja == null`): tarjeta «Abre tu caja» con «Monto inicial (S/)» (texto, hasta 2
  decimales, `,` aceptada) y «Abrir caja» → `POST /api/v1/cajas {montoInicial}`; un 409 («ya tienes una caja
  abierta») vuelve a pedir el panel. Con caja: «Caja #{id} · abierta a las HH:mm».
- [ ] Estación bloqueada: aviso «Estación bloqueada: {motivo}» y el formulario deshabilitado.
- [ ] `useEquipo`: ante un error de red o 5xx al abrir, reintenta solo (3 veces, espera creciente) y ofrece
  «Reintentar»; un 400/403 sigue llevando a `/activar` (pendiente de la 3a).
- [ ] Pruebas que fallan: sin caja → abrir con «150,5» envía `"150.50"` y muestra la venta; 409 → vuelve a pedir;
  estación bloqueada deshabilita; error de red al abrir la terminal → reintenta y luego «Reintentar».
- [ ] Commit `V2: cabecera y apertura de caja en la venta de la terminal`.

### Task 2 (Tarea 2): formulario de venta

**Files:** Create `front/terminal/src/pantallas/venta/{FormularioDeVenta.tsx,TecladoDeMonto.tsx,Comprobante.tsx,
FormularioDeVenta.test.tsx}`, `front/terminal/src/consultas/{useCotizacion.ts,useDocumento.ts}`,
`front/terminal/src/pantallas/venta/entrada.ts` (+ `entrada.test.ts`).

**Interfaces:**
- `entrada.ts`: `pulsar(entrada: string, tecla: Tecla, modo: 'S' | 'V'): string` con las reglas del prototipo
  (`.` una vez; 2 decimales en soles, 3 en volumen; 7 dígitos como máximo; «0» inicial reemplazado) y
  `esValida(entrada, modo): boolean` (> 0). Sin `parseFloat`.
- `useCotizacion(item | null)`: `POST /ventas/cotizacion` con un solo ítem `{mangueraId, importe}` o
  `{mangueraId, galones}`, 300 ms después del último cambio, cancelando la anterior; clave
  `['terminal','cotizacion', mangueraId, modo, entrada]`.
- `useDocumento(numero)`: `GET /api/v1/clientes/documento/{numero}` (`DocumentoConsultado`: `valido, nombre,
  direccion, clienteCreditoId, creditoDisponible, lineaEstado, lineaMotivo, unidades[{id, placa, descripcion}]`).

- [ ] **01 · Combustible:** una tarjeta por combustible de `combustibles` (insignia con la inicial y el color
  del prototipo por nombre —GLP `#0f766e`, Regular `#1d4ed8`, Premium `#c2410c`, GNV `#7e22ce`, otro `#334155`—,
  nombre, «S/ {precio} / {gal|m³}»); «Manguera» con un chip por manguera («Manguera {numero} · {surtidor}»);
  elegir combustible elige su primera manguera.
- [ ] **02 · Monto:** selector «S/» | «Volumen», importe grande con su prefijo/unidad, «Equivale a» con el
  volumen o el importe de la cotización (mientras llega, «Calculando…»; si falla, su mensaje), atajos «S/ 50»,
  «S/ 100» y «Tanque lleno» (pasa a «Volumen», vacía la entrada y muestra «Escribe lo que marcó el surtidor»),
  `TecladoDeMonto` (1–9, «.», 0, «⌫») y el teclado físico.
- [ ] **03 · Medio de pago:** Efectivo, Tarjeta, Billetera digital y Crédito; Crédito solo con Factura y un RUC
  con línea («Solo factura con línea»); elegir Boleta con Crédito elegido vuelve a Efectivo.
- [ ] **04 · Comprobante:** Boleta (DNI opcional; si se escribe, 8 dígitos) o Factura (RUC de 11 dígitos
  obligatorio). Al completar el número, `useDocumento` muestra el nombre y, con Crédito: «Disponible S/ …»,
  la línea (si no está activa, su estado y motivo, y Crédito queda deshabilitado), «Placa» (las unidades
  activas; sin unidades, aviso y no se puede vender a crédito) y «Kilometraje» (entero > 0).
- [ ] **Generar venta** muestra el total de la cotización («Generar venta · S/ 100.00»); deshabilitado sin
  manguera, con entrada no válida, sin cotización vigente, con un documento obligatorio incompleto o con la
  estación bloqueada. Al cambiar de combustible, modo o entrada se vuelve a cotizar.
- [ ] Pruebas que fallan: `entrada.test.ts` con los casos del Foco 5; la cotización se pide una vez tras
  escribir «100» y el botón muestra su total; Crédito deshabilitado con Boleta y con línea suspendida; factura sin
  RUC no habilita; con crédito exige placa y kilometraje.
- [ ] Commit `V2: formulario de venta de la terminal`.

### Task 3 (Tarea 3): envío sin duplicar

**Files:** Create `front/terminal/src/consultas/useEnvioDeVenta.ts` (+ `useEnvioDeVenta.test.ts`),
`front/terminal/src/pantallas/venta/AvisoDeEnvio.tsx`; Modify `FormularioDeVenta.tsx`.

**Interfaces (Produces):** `useEnvioDeVenta()` → `{ enviar(venta: VentaRequest): void; estado: EstadoDeEnvio }`
con `EstadoDeEnvio = { tipo: 'libre' } | { tipo: 'enviando'; intento: number; de: 5; uuid: string; resumen: string }
| { tipo: 'por-confirmar'; intento; de: 5; proximoEnSegundos: number; uuid; resumen } | { tipo: 'sin-confirmar';
uuid; resumen } | { tipo: 'registrada'; venta: VentaResponse } | { tipo: 'rechazada'; mensaje: string }`.
`resumen` = «S/ {total} de {producto}» (de la cotización).

- [ ] Cuerpo: `{uuid, items:[{mangueraId, importe|galones}], comprobante, cliente?, clienteCreditoId?, unidadId?,
  kilometraje?, pagos:[{medio, monto: total de la cotización}]}`; montos como texto.
- [ ] Red caída/5xx/tiempo agotado (10 s) → `por-confirmar` con el texto del prototipo («Venta por confirmar. Se
  cortó la red al registrar {resumen}. Se reintenta con la misma clave (intento N de 5), así que no se cobra dos
  veces. No entregues el comprobante todavía.»); tras el 5.º, `sin-confirmar` con «Reintentar» (mismo uuid) y el
  formulario bloqueado hasta resolverla. 4xx → `rechazada` con el mensaje de la API y un uuid nuevo para el
  siguiente intento; un 422 de pagos («Los pagos suman…») vuelve a cotizar.
- [ ] Éxito → `aria-live`: «Venta registrada · {serie-número} · S/ {total}», el formulario vuelve a su estado
  inicial (mismo combustible y manguera), invalida `['terminal','ventas', cajaId]` y el panel.
- [ ] Sin conexión (`navigator.onLine === false`): aviso del prototipo «Sin conexión con el servidor. No se
  pueden registrar ventas hasta que vuelva la conexión.» y «Generar venta» deshabilitado (una venta ya por
  confirmar sigue reintentando).
- [ ] Pruebas que fallan (temporizadores falsos): doble toque → 1 petición; red caída dos veces y luego 200 → 3
  peticiones con el **mismo** uuid y una venta registrada; 422 → mensaje y uuid nuevo; 5 fallos → «Reintentar»
  con el mismo uuid; 200 tras un reintento cuya primera respuesta se perdió → una sola fila.
- [ ] Commit `V2: envio de ventas sin duplicar en la terminal`.

### Task 4 (Tarea 4): últimas ventas del turno

**Files:** Create `front/terminal/src/consultas/useVentasDeCaja.ts`, `front/terminal/src/pantallas/venta/{UltimasVentas.tsx,UltimasVentas.test.tsx}`.

**Interfaces:** Consumes `GET /api/v1/ventas?cajaId={caja.id}&limite=10` y el `estado` de `useEnvioDeVenta`.

- [ ] «Últimas ventas del turno»: Hora, Combustible, Pago, Monto (las del prototipo); una venta por confirmar
  arriba con la pastilla «Por confirmar» (ámbar) y su resumen; anuladas con «Anulada». Sin ventas: «Aún no hay
  ventas en este turno».
- [ ] La columna lateral sigue el prototipo (ancho, orden); deja el lugar de «Resumen de caja» y «Actividad de la
  isla» para la 3c sin mostrarlos vacíos.
- [ ] Pruebas que fallan: lista con dos ventas; la fila por confirmar aparece y desaparece al registrarse sin
  duplicarse; una venta anulada se rotula.
- [ ] Commit `V2: ultimas ventas del turno en la terminal`.

### Task 5 (Tarea 5): Playwright y documentación

**Files:** Modify `front/terminal/e2e/{terminal.spec.ts,apoyo.ts,README.md}`, `docs/v2/frontend.md` («Estado»:
terminal 3b).

- [ ] Preparación por la API (8092, base `grifo_v2_e2e`): un combustible con precio y una manguera en la isla de la
  terminal, un cliente con RUC, línea activa y una unidad.
- [ ] Pruebas: (a) abre caja y vende S/ 50 en efectivo con boleta → aparece en «Últimas ventas»; (b) vende
  `5.000` galones con tarjeta → el botón mostró el total de la cotización y la venta lo cobra; (c) factura a
  crédito con placa y kilometraje; (d) **red cortada**: `page.route` deja pasar la primera `POST /ventas` al
  servidor pero corta su respuesta → «Venta por confirmar» → el reintento con el mismo uuid termina en una sola
  venta (se cuenta por la API: `GET /ventas?cajaId`); (e) capturas 1280×800 y 800×1280 de la venta con el
  formulario lleno, por confirmar y registrada; teclas ≥ 44 px.
- [ ] Todo en verde dos veces seguidas. Commit `V2: pruebas de punta a punta de la venta en la terminal`.

## Cobertura

| Spec / prototipo | Tarea |
|---|---|
| Restricción «React no calcula nada que se guarde» | 0, 2 |
| Prototipo `Main`: cabecera, caja (apertura) | 1 |
| Sección 11 «Terminal · Nueva venta» (combustible, manguera, monto, medio, comprobante) | 2 |
| Sección 6 «Ventas sin duplicar», anti-meta «cobrada dos veces» | 3, 5 |
| Prototipo `Main`: «Últimas ventas del turno» | 4 |
| Pendiente de la 3a: reintento al abrir | 1 |

## Fuera de esta parte (3c)

Resumen de caja, entrega de caja y cierre de turno, cronómetro de jornada, actividad de la isla, avisos
`precio`/`caja`/`bloqueo` en vivo (en la 3b el precio y el bloqueo se toman del panel al volver a pedirlo),
catálogo guardado (service worker), pagos mixtos.
