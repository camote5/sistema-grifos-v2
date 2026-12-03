# Frontend v2 — React

**Estado:** diseñado el 20/11/26; `front/` existe, el panel (parte 2a: resumen y comprobantes; parte 2b: turnos y cajas, reportes, asistente y cambio de contraseña; parte 2c: islas, tanques y combustibles; parte 2d: personal, programación y anomalías; parte 2e: terminales, solicitudes de ingreso, estaciones con bloqueo, empresa e historial de cambios; parte 2f: clientes y líneas de crédito con pagos, documentos, devoluciones, descarga en zip y unidades autorizadas) está hecho: el panel está completo (2a–2f) y la terminal va en el trabajo 3: la parte 3a está hecha (`front/terminal` servida por el gateway en el 8089; activación del equipo, ingreso con PIN o usuario y contraseña y espera de la aprobación; la cookie de renovación va por canal, `grifo_renovacion_terminal`); pruebas de punta a punta con Playwright en local: `pnpm --filter @grifo/terminal e2e`, ver `front/terminal/e2e/README.md`; la parte 3b está hecha (nueva venta: cabecera, apertura de caja, combustible y manguera, monto en soles o volumen con teclado, medio de pago, boleta o factura con crédito, envío sin duplicar con el mismo uuid y últimas ventas del turno; el total sale de `POST /ventas/cotizacion`); la parte 3c está hecha y con ella la terminal está completa (3a–3c; el 27/11/26 el asistente del panel reenvía los últimos 4 turnos en `historial`, solo en memoria, ver `backend.md` 4.12; el 27/11/26 el asistente pinta la respuesta con estructura —`bloques` con título, grupos y un renglón por elemento, y el `resumen` de la IA encima— en vez de un párrafo, y sin `bloques` pinta el texto; el 27/11/26 la conversación ya no se pierde al actualizar: el panel carga el historial que guarda el asistente (`GET /api/v1/asistente/historial`), trae páginas anteriores con «Ver mensajes anteriores», «Nueva conversación» corta el hilo sin borrar nada y «Borrar historial» lo borra tras confirmar; nada va al almacenamiento del navegador; el 27/11/26 se sumaron al panel los contratos del personal: ficha con contrato vigente, antigüedad e historial laboral, y la columna «Contrato» en Personal, ver `backend.md` 4.24; el 28/11/26 la venta de la terminal avisa, sin bloquear, cuando el tanque de la manguera elegida está sin stock según el sistema, ver `backend.md` 4.26; el 28/11/26 el asistente del panel avisa por iniciativa propia: el menú le pide revisar al entrar y cada 10 minutos (`useAvisosDelAsistente`), «Asistente» lleva un contador de avisos sin leer, y en el chat un aviso se pinta sin pregunta, marcado «Aviso del asistente», con su propuesta y un botón para pedir el detalle; abrir el chat los marca como leídos, ver `backend.md` 4.28; el 28/11/26 empezó la limpieza de pantallas (fuera lo que no sirve o no se puede usar): el Resumen ya no tiene «Cambiar precio» (los precios los publican `ms-precios` y el dueño; la sede rechaza el cambio) ni «se actualiza con cada venta», y la pastilla de conexión de todas las páginas solo se ve cuando los datos **no** llegan en vivo («Respaldo: cada 30 s», «Conectando…»); «En vivo» queda para lectores de pantalla; y los encabezados de sección ya no explican cómo funciona el sistema: Terminales, Solicitudes, Historial, Tanques, Personal, Estaciones, Clientes y Comprobantes quedan sin subtítulo, Cajas y Programación conservan solo el dato («Las entregadas esperan tu conteo y cierre», la semana), y el Asistente pasa a una frase y pierde la pastilla «Solo consulta»; en la terminal la pastilla «En vivo» de la cabecera solo se ve como «Reconectando» o «Sin conexión», el nombre del operador ya no lleva el rótulo «Operador» y la nota del ingreso queda en «Tu ingreso lo aprueba el administrador.»): jornada con contador y «Cerrar turno», «Salir» que sin conexión deja al operador dentro para reintentar, resumen y entrega de caja, actividad de la isla, avisos en vivo de precio, caja y bloqueo (con respaldo cada 30 s) y la aplicación guardada por un service worker (`public/sw.js`: solo el `index.html` y `/assets/`, nunca `/api/`; el catálogo no se guarda). Decisiones y su porqué:
[`docs/superpowers/specs/2026-11-20-frontend-react-design.md`](../superpowers/specs/2026-11-20-frontend-react-design.md).
Este documento son las **convenciones** que sigue todo el código de `front/`, escrito por personas o
por agentes.

## 1. Estructura

```
front/
├── terminal/src/
│   ├── pantallas/            una carpeta por pantalla: venta/, ingreso/, espera/, entrega/
│   ├── componentes/          piezas propias de la terminal (TecladoNumerico, SelectorDeManguera)
│   ├── consultas/            hooks de TanStack Query de la terminal (useVentasDeCaja)
│   └── main.tsx
├── panel/src/
│   ├── secciones/            una carpeta por sección del menú: resumen/, comprobantes/, tanques/…
│   ├── componentes/
│   ├── consultas/
│   └── rutas.tsx             cada sección se carga por partes (lazy)
└── compartido/
    ├── api/                  tipos generados (no se editan a mano), cliente, claves de consulta
    ├── sesion/               acceso en memoria, renovación, roles
    ├── en-vivo/              conexión SSE y respaldo
    └── ui/                   Boton, Campo, Monto, Pastilla, Tabla…
```

Una pantalla o sección no importa nada de otra; lo que dos usan va a `compartido/`.

## 2. Nombres

Mismo criterio que el [estándar](../estandar-codigo.md): dominio en español sin tildes, lo técnico
del framework en inglés.

| Qué | Cómo | Ejemplo |
|---|---|---|
| Componentes y su archivo | `PascalCase` | `TecladoNumerico.tsx` |
| Hooks | `use` + español | `useVentasDeCaja`, `useSesion` |
| Props y variables | `camelCase` | `montoInicial`, `mangueraId` |
| Props de eventos | `on` + verbo | `onElegir`, `onConfirmar` |
| Tipos | `PascalCase` | `VentaResumen`, `NivelDeTanque` |
| Pruebas | junto al archivo | `TecladoNumerico.test.tsx` |

## 3. Props

1. **Tipadas** con `type <Componente>Props`, sin `any`. Los opcionales llevan su valor por defecto en
   la desestructuración: `function Pastilla({ tono = 'gris', children }: PastillaProps)`.
2. **Las mínimas, con forma del dominio.** Se pasa lo que el componente usa: `venta: VentaResumen` o
   `ventaId`, no doce campos sueltos ni un objeto enorme del que se leen dos.
3. **Composición antes que interruptores.** `children` o props que reciben elementos, en vez de
   varias props booleanas que cambian el diseño. Para variantes, una sola prop con valores cerrados:
   `variante: 'primario' | 'secundario' | 'peligro'`.
4. **Los datos del servidor no viajan por props más de un nivel.** El componente que los necesita
   llama a su hook de consulta; TanStack Query evita pedirlos dos veces.
5. **Contexto solo para cuatro cosas:** la sesión, la terminal actual, el estado de la conexión en
   vivo y la conversación con el asistente (`ChatProvider`, montado en el `Marco`: la comparten la página
   y la burbuja de PetroIA). Nada de un contexto "global" con todo.
6. **Las props no se modifican.** Lo que se deriva de ellas se calcula al pintar, no con `useEffect`
   + `useState`.
7. **Los eventos entregan el dato, no el evento del DOM:** `onElegir(mangueraId)`.
8. **`key` estable** con el id del dominio; nunca el índice de la lista.
9. **`{...props}` solo en envoltorios de un elemento nativo:** `Boton` acepta
   `ComponentProps<'button'>` y los pasa al `<button>`; ningún otro componente reparte props a ciegas.
10. **Formularios de dinero y PIN controlados**, con el valor como texto.
11. **`memo`, `useMemo` y `useCallback` solo con una medición** que muestre que hacen falta.

## 4. Estado

| Tipo | Dónde |
|---|---|
| Datos de la API | TanStack Query; las claves están en `compartido/api/claves.ts` |
| Interfaz local (qué combustible está elegido) | `useState` en el componente más bajo que lo necesita |
| Filtros del panel | En la URL (`?fecha=…&estado=…`), para poder compartir y volver |
| Sesión | En memoria (`compartido/sesion`); nunca en `localStorage` ni `sessionStorage` |

## 5. Dinero y cantidades

- La API manda montos y volúmenes como número JSON (el `BigDecimal` de Jackson); el front solo los convierte
  a texto para mostrarlos, sin aritmética (exacto hasta 15 cifras). Si algún día calcula montos, se pide
  texto a la API.
- Se muestran con `Intl.NumberFormat('es-PE')`: `S/ 1,024.80`, `4.785 gal`, `35.20 m³`.
- El frontend **no calcula** montos que se guardan. La vista previa (galones que equivalen a un monto)
  se calcula con enteros (céntimos y milésimas), nunca con `number` decimal.

## 6. Ventas, sesión y tiempo real

- **Venta:** un `crypto.randomUUID()` por intento de venta, que se conserva en todos los reintentos.
  Mientras no hay respuesta, la venta se muestra "por confirmar" y el botón queda bloqueado.
- **Sesión:** todas las peticiones llevan `X-Grifo-Cliente: navegador`. El acceso se renueva cuando
  le queda menos de un minuto, o una vez ante un 401.
- **En vivo:** `useEnVivo` abre la conexión SSE con ticket y, con cada evento, invalida la consulta
  afectada para que se vuelva a pedir; nunca usa los datos del evento como estado (los eventos de una
  conexión no llegan en orden: se envían en hilos paralelos). Si la conexión cae, consulta cada
  30–60 s y lo dice en pantalla.

### Contrato del cliente

Lo que la API espera del React (docs/v2/backend.md 4.2 y 4.3):

- **Una sola renovación a la vez**, compartida entre pestañas (Web Locks API o `BroadcastChannel`):
  dos `POST /auth/renovar-sesion` con la misma cookie se toman como robo, revocan la familia y
  cierran la sesión de terminal.
- **Solo HTTPS o localhost (contexto seguro):** la renovación entre pestañas usa Web Locks; el gateway lo
  garantiza escuchando solo en 127.0.0.1 detrás de Funnel.
- **`/auth/renovar-sesion` sin `Authorization`.** La API lo ignora, pero no se depende de eso.
- **Ante un evento, invalidar y volver a pedir**, nunca aplicar sus datos.
- **Listas por partes:** enviar `fecha` junto con `antesDe` (y `limite`). `antesDe` sin `limite`
  devuelve todo el resto, sin `X-Siguiente`.
- **`/auth/salir` necesita un acceso vigente:** renovar antes y, ante un 401, renovar y repetir. Si
  no, en una terminal compartida la cookie del operador anterior sigue viva hasta que se revoque o
  venza.
- **409 en `/auth/renovar`** (se perdió la respuesta del cambio): `POST /auth/salir` con el token
  pendiente que aún se tiene, que cierra esa sesión, y mostrar la pantalla del PIN.
- **Cambiar la contraseña** termina también la sesión de este navegador en la siguiente renovación:
  tras un cambio exitoso, llevar al usuario a la pantalla de ingreso.
- **Tras una revocación por cookie copiada** la sesión de terminal queda cerrada (`REVOCADA`):
  mostrar la pantalla del PIN.

## 7. Modern Web Guidance

El plugin de Google Chrome está instalado en el proyecto (`.claude/settings.json`). **Antes de
escribir HTML, CSS o JavaScript de interfaz** se consulta la guía del patrón (`/modern-web-guidance
<tema>`) y se aplica, con sus respaldos. Los patrones ya acordados en el diseño:

- **Tablas** (`responsive-table`): contenedor con `tabindex="0"`, `role="region"` y nombre;
  encabezado fijo; `border-collapse: separate`; en menos de 600 px, filas como tarjetas con
  `@container`.
- **Áreas táctiles** (`form-factor-adaptation`): 44 × 44 px en la terminal y con `pointer: coarse`
  en el panel; 24 × 24 como mínimo con ratón.
- **Menú del panel** (`navbar`): un solo `<nav>`; en pantallas angostas se abre como `popover`; la
  sección actual con `aria-current="page"` y una marca que no sea solo de color.
- **Aspecto:** el de cada pantalla sigue `docs/v2/prototipo/`; las secciones sin pantalla en el prototipo
  usan sus mismas piezas (menú, tarjetas, pastillas, tablas).

**Navegadores:**

- **Terminal:** es un equipo controlado (Chrome o Edge actualizados), así que puede usar funciones
  Baseline "recién disponibles" sin respaldo.
- **Panel:** Baseline "ampliamente disponible". Lo más nuevo, con el respaldo que indique la guía.

## 8. Accesibilidad

- Elementos nativos: `<button>`, `<a href>`, `<label>` para cada campo, `<dialog>` para confirmar.
- Contraste de 4.5:1 en texto. Los estados (nivel de tanque, estado SUNAT) llevan texto, no solo color.
- El resultado de una venta se anuncia con `aria-live`; los errores, con `role="alert"`.
- Foco visible siempre (`:focus-visible`).

## 9. Rendimiento

| Medida | Terminal | Panel |
|---|---|---|
| JavaScript inicial (gzip) | ≤ 150 KB | ≤ 250 KB; cada sección se carga aparte |
| INP | < 200 ms | < 200 ms |
| Librerías de gráficos y tablas grandes | No | Solo en la sección que las usa |

El CI falla si se pasa el presupuesto.

## 10. Seguridad

- Ningún token en el almacenamiento del navegador; la renovación vive en una cookie HttpOnly.
- Nada de `dangerouslySetInnerHTML`.
- nginx envía `Content-Security-Policy` con `script-src 'self'`.

## 11. Pruebas

- **Componentes:** Vitest + Testing Library. Se busca por rol y por etiqueta, como un usuario
  (`getByRole('button', { name: 'Generar venta' })`).
- **API simulada:** MSW, con las respuestas tipadas desde OpenAPI.
- **De punta a punta:** Playwright. Como mínimo, una venta completa en la terminal y una venta con la
  red cortada a mitad, que no debe duplicarse al volver.

## 12. El panel en el móvil

El administrador debe poder atender una urgencia desde su teléfono: aprobar un ingreso, bloquear una estación, sacar a
un operador de una terminal, cerrar una caja y leer las alertas. El panel es el mismo; estas reglas lo hacen usable
entre 320 y 640 px de ancho (`@media (max-width: 39.99rem)`).

- **Campos a 16 px en pantallas táctiles** (`panel.css`, `@media (pointer: coarse)`). Safari en iPhone amplía la
  página al tocar un campo con letra menor y la deja ampliada: todo queda cortado a los lados. Es la única regla con
  `!important` del panel, porque debe ganar a los filtros de cada sección; ningún campo del panel usa letra mayor.
- **Ninguna pantalla se desplaza de lado.** Una columna de rejilla o un campo nunca ensanchan la página
  (`min-inline-size: 0`). Las tablas ya pasan a fichas con `@container tabla`.
- **PetroIA va en la barra de arriba**, junto a «Menú» (44 px), para no tapar cifras ni botones; por eso el contenido
  ya no deja el hueco de la burbuja al final. El globito asoma bajo la barra.
- **El chat de la burbuja se abre a pantalla completa** y sigue al teclado: `Burbuja.tsx` le pone el alto y el
  desplazamiento de `window.visualViewport` (`--petroia-alto`, `--petroia-arriba`); sin esa API usa `100dvh`. Con el
  chat abierto la burbuja se oculta y se cierra con su «✕».
- **En la página de PetroIA** las acciones van en un renglón bajo el título y las sugerencias en una fila que se
  desplaza.
- **Las alertas del Resumen son una lista de enlaces**: cada una lleva a la pantalla donde se atiende
  (`destinoDeAlerta` en `Indicadores.tsx`, por el texto que arma `MonitoreoService`). Una alerta que no se reconoce se
  pinta sin enlace.

Cómo se comprobó: las 26 pantallas del panel, con datos, en un Chromium a 320, 360, 390, 430 y 768 px, midiendo que
`scrollWidth` no pase del ancho y que ningún campo baje de 16 px. El comportamiento del teclado en Safari solo se ve
en un iPhone real.
