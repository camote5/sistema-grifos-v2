# Terminal de playa en React, parte 3a — Activación, ingreso con PIN y espera — Implementation Plan

**Fecha:** 24/11/26

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Objetivo:** que un equipo de playa abra `front/terminal`, se active con el código del administrador, el
operador entre con su PIN (o usuario y contraseña) y espere la aprobación, y que el gateway sirva la terminal
en su enlace sin que su cookie de renovación choque con la del panel.

**Arquitectura:** aplicación nueva `front/terminal` (`@grifo/terminal`, Vite + React + TS) que reutiliza
`front/compartido` (api, sesión, en-vivo, ui). La sesión compartida aprende el ingreso con PIN y el estado
pendiente. En la API: la cookie de renovación toma su nombre del canal y un endpoint público nuevo describe
el equipo a partir de su credencial. nginx sirve la terminal en el enlace de terminales (8089).

**Stack y Spec:** los de la parte 2a/2b (Node 26, React 19, Vite 8, TS 7, TanStack Query, React Router,
Vitest + MSW, size-limit; Spring Boot 4.2 + Java 25). Spec: `docs/superpowers/specs/2026-11-20-frontend-react-design.md`
(secciones 1, 4, 5, 11 y la adenda del 22/11: gateway por puertos, canal en la API, «Cookies por canal»).
Aspecto: `docs/v2/prototipo/TerminalPin.dc.html`. Backend: `docs/v2/backend.md` 4.1–4.2 (activación,
ingreso con PIN, aprobación, sesión del navegador).

## Global Constraints (Restricciones globales)

- Rama `front/v2-terminal-3a` desde `develop` (`318b12c`). Commits `V2: …` en minúsculas sin tildes, con
  `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`. Sin push.
- Todo lo de `docs/v2/frontend.md` y `front/AGENTS.md`: sin `any`, sin estilos en línea, textos en español,
  una pantalla no importa nada de otra (lo común va a `compartido/` o a `terminal/src/componentes/`),
  MSW con `onUnhandledFrame: 'error'`, Modern Web Guidance antes de escribir interfaz (ids y citas en el informe).
- **Terminal:** áreas táctiles de 44 × 44 px; puede usar Baseline «recién disponible» sin respaldo (Chrome o
  Edge al día); JavaScript inicial ≤ **150 KB** gzip (size-limit propio, el CI falla si se pasa); contraste
  4.5:1 en texto y 3:1 en bordes de controles; foco visible.
- **Tokens:** el de acceso solo en memoria; nada en `localStorage`/`sessionStorage` salvo comodidades sin
  datos. El token pendiente tampoco se guarda. Toda petición lleva `X-Grifo-Cliente: navegador`.
- **API:** la app móvil y la IA no cambian (sin la cabecera del navegador todo sigue igual). Un recurso nuevo
  va a la matriz de `SeguridadConfig` y a `PermisosPorRolTest`; nombres de esquema OpenAPI únicos
  (`EsquemasUnicosTest`); tipos regenerados con `pnpm dlx --package=openapi-typescript@7.13.0
  --package=typescript@5.9.3 openapi-typescript http://localhost:8091/v3/api-docs -o compartido/api/esquema.d.ts`
  contra una API propia en 8091 (`GRIFO_API_PORT=8091 GRIFO_OPENAPI_PUBLICO=true`), nunca la del usuario.
- No detener ni reiniciar procesos que no inició el implementador (el usuario tiene servidores en 4173 y 8081).
- Al cerrar cada tarea, desde `front/`: typecheck, pruebas de `compartido`, `panel` y `terminal`, build de
  ambos y size-limit de ambos en verde; en `api/`, `./mvnw verify` con JDK 25 cuando la tarea toca la API.

## Review Focus (Foco de revisión)

1. Panel y terminal abiertos en el mismo navegador (dos puertos del mismo dominio): salir o renovar en uno no
   cierra ni revoca la sesión del otro. Tarea 0.
2. Recargar la pantalla de espera (el token pendiente se pierde): la terminal vuelve al PIN con un mensaje
   claro; un nuevo ingreso del mismo operador muestra el mensaje de la API, nunca un error genérico. Tarea 4.
3. Aviso `aprobada` perdido (conexión caída o llegó antes de suscribirse): la espera igual avanza por el
   respaldo (consulta a `/auth/renovar` cada 30 s) y nunca queda colgada. Tarea 4.
4. Código de activación incorrecto, vencido o de una solicitud rechazada → el mensaje de la API y se puede
   pedir otra activación sin recargar. Tarea 3.
5. Equipo desvinculado desde el panel mientras muestra el PIN → al tocar «Ingresar» o al refrescar la lista,
   el mensaje «Este equipo no es una terminal activa…» y la pantalla de activación. Tareas 3 y 4.

---

### Task 0 (Tarea 0): API — cookie de renovación por canal y datos del equipo

**Files:** Modify `api/.../auth/CookiesDeSesion.java`, `auth/AuthController.java`, `comun/SeguridadConfig.java`,
`docs/v2/backend.md` (4.2, punto 6, y la tabla de endpoints); Create `auth/dto/EquipoDeTerminal.java`; Test
`auth/SesionDeNavegadorTest.java`, `auth/IngresoConPinTest.java` (o la clase de prueba de terminal que ya
cubra `/auth/terminal/operadores`), `comun/PermisosPorRolTest.java`; regenerar `front/compartido/api/esquema.d.ts`.

**Interfaces:**
- Cookie: canal `terminal` (cabecera `X-Grifo-Canal: terminal`) → `grifo_renovacion_terminal`; canal `admin`
  o sin canal → `grifo_renovacion` (como hoy). Mismo `Path=/api/v1/auth`, mismos atributos. La emiten
  `/auth/login`, `/auth/login-pin` (no la de un pendiente), `/auth/renovar` y `/auth/renovar-sesion`; la leen
  `/auth/renovar-sesion` y `/auth/salir`; `/salir` borra la de su canal.
- `POST /api/v1/auth/terminal/equipo` — público como `/auth/terminal/operadores`, misma credencial (cuerpo
  `{terminal}` o cookie `grifo_terminal` con la cabecera del navegador) y mismos errores (400 sin credencial;
  403 «Este equipo no es una terminal activa; pide al administrador que lo active»). Responde
  `EquipoDeTerminal(Integer terminalId, String codigo, String nombre, String islaCodigo, String estacionCodigo,
  String estacionNombre, List<Short> mangueras, TurnoDelMomento turno)` con
  `TurnoDelMomento(String nombre, LocalTime horaInicio, LocalTime horaFin)` = el turno cuyo horario contiene
  la hora actual de Lima (Noche cruza la medianoche), o `null`. `mangueras`: números de las mangueras
  activas de la isla de la terminal, ordenados.

- [ ] Prueba que falla (`SesionDeNavegadorTest`): login del navegador con `X-Grifo-Canal: terminal` deja
  `grifo_renovacion_terminal` y no `grifo_renovacion`; `renovar-sesion` por el canal terminal con solo la
  cookie del panel responde 401 y no revoca la familia del panel; `salir` por el canal admin no toca la cookie
  de la terminal; sin canal se comporta como hoy.
- [ ] Prueba que falla: `/auth/terminal/equipo` con la credencial de una terminal activa devuelve código,
  isla, estación, mangueras ordenadas y el turno del momento (con un reloj fijo a las 23:30 → «Noche»); sin
  credencial 400; terminal desactivada o equipo desvinculado 403 con el mensaje de arriba; la cookie
  `grifo_terminal` sirve con la cabecera del navegador. `PermisosPorRolTest`: la ruta es pública.
- [ ] Implementar; documentar en `docs/v2/backend.md`; `./mvnw verify` (JDK 25) en verde; regenerar los tipos.
- [ ] Commit `V2: cookie de renovacion por canal y datos del equipo de terminal`.

### Task 1 (Tarea 1): `front/terminal`, CI y gateway

**Files:** Create `front/terminal/{package.json,index.html,tsconfig.json,vite.config.ts}`,
`front/terminal/src/{main.tsx,raiz.ts,rutas.tsx,terminal.css,pruebas/preparar.ts}`, `front/terminal/src/App.test.tsx`;
Modify `front/pnpm-workspace.yaml`, `front/package.json` (scripts `typecheck`, `test`, `tamano` incluyen la
terminal), `.github/workflows/front.yml` (compila la terminal y corre su presupuesto),
`front/despliegue/nginx/{grifo.conf,probar.sh,README.md}`, `front/AGENTS.md`, `docs/v2/frontend.md` («Estado»).

**Interfaces:**
- Paquete `@grifo/terminal`; `vite.config.ts`: `base: '/'`, servidor de desarrollo en **5174**, proxy `/api`
  → `http://localhost:8081` con `X-Grifo-Canal: terminal` (y `/api/v1/asistente` no hace falta); `size-limit`
  ≤ **150 KB** gzip.
- `crearRaiz()` como la del panel (QueryClient, gestor de sesión con `rolesPermitidos: ['OPERADOR']`,
  `EnVivoProvider`); `rutas.tsx` con `/activar`, `/` (ingreso), `/espera`, `/venta` (cada pantalla en su
  carpeta de `pantallas/`; en esta tarea, marcadores).
- `terminal.css`: los tokens de `compartido/ui/estilos.css` más los del prototipo (`#1d4ed8` elegido, `#eff6ff`
  fondo elegido, `#cbd5e1` borde de tarjeta, `#0f172a` texto, `#1e293b` panel oscuro), áreas de 44 px.
- nginx 8089: `root /srv/grifo/front/terminal/dist`; `/assets/` immutable sin `always`; `index.html`
  `no-cache`; `try_files $uri /index.html`; CSP de `seguridad.conf`; `/version.json` igual que el 8088.

- [ ] Prueba que falla (`App.test.tsx`): la app monta y, sin credencial de equipo (MSW responde 400 a
  `/auth/terminal/equipo`), muestra la pantalla de activación (marcador con su `h1`).
- [ ] `probar.sh`: `8089 /` responde 200 con el `index.html` de la terminal; una ruta de la app (`/espera`)
  también; `/assets/<hash>.js` con `immutable`; las comprobaciones de canal siguen igual.
- [ ] CI: compila panel y terminal; `pnpm tamano` corre ambos presupuestos.
- [ ] Commit `V2: front de la terminal en el monorepo y en el gateway`.

### Task 2 (Tarea 2): sesión compartida con PIN y espera de aprobación

**Files:** Modify `front/compartido/sesion/{gestor.ts,SesionProvider.tsx,useSesion.ts,index.ts}`,
`front/compartido/en-vivo/conexion.ts`; Test `gestor.test.ts`, `SesionProvider.test.tsx`.

**Interfaces (Produces):**
- `EstadoDeSesion` suma `{ tipo: 'pendiente'; usuario: Usuario; terminal: TerminalDeSesion }`; `activa` suma
  `terminal: TerminalDeSesion | null` (`TerminalDeSesion` = `components['schemas']['TerminalDeSesion']`).
- `GestorDeSesion` suma `iniciarConPin(usuarioId: number, pin: string): Promise<void>` (`POST /auth/login-pin`)
  y `iniciar(usuario, clave, opciones?: { desdeTerminal?: boolean })`; un token con estado de terminal
  `PENDIENTE` deja el estado `pendiente`.
- `confirmarAprobacion(): Promise<'aprobada' | 'esperando' | 'rechazada'>` → `POST /auth/renovar` con el
  token pendiente: 200 → `activa` (la cookie llega ahí); 422 → `esperando`; 403 → `rechazada`, sale y deja
  `anonima` con `aviso` = el motivo de la API; 409 → sale con `POST /auth/salir` y deja `anonima` con aviso
  «Tu ingreso ya se confirmó en otra pantalla; vuelve a ingresar con tu PIN».
- `salir()` con un token pendiente llama a `/auth/salir` con ese token (cierra la sesión pendiente).
- `EventoEnVivo` suma `'aprobada' | 'rechazada'`.
- `OpcionesGestor` suma `avisoRolNoPermitido?: string` (hoy fijo «Los operadores entran desde una terminal de
  playa», que sigue siendo el del panel); la terminal pasa «Esta terminal es solo para operadores; el
  administrador entra desde el panel».

- [ ] Pruebas que fallan: PIN aprobado de entrada → `activa` con `terminal`; PIN pendiente → `pendiente` sin
  pedir `renovar-sesion`; `confirmarAprobacion` en sus cuatro respuestas; `salir` desde pendiente envía el token
  pendiente; el panel sigue igual (sus pruebas pasan sin cambios).
- [ ] Commit `V2: la sesion compartida ingresa con pin y espera la aprobacion`.

### Task 3 (Tarea 3): activación del equipo

**Files:** Create `front/terminal/src/pantallas/activacion/{Activacion.tsx,Activacion.test.tsx}`,
`front/terminal/src/consultas/useEquipo.ts`; Modify `rutas.tsx`.

**Interfaces:** Consumes `POST /api/v1/auth/terminal/equipo` (Tarea 0), `POST /api/v1/activacion/solicitudes`
`{referencia}` (con la cabecera, el secreto queda en la cookie `grifo_activacion` y el cuerpo trae
`{solicitudId, secreto: null, venceEn}`), `POST /api/v1/activacion/canje` `{solicitudId, codigo}` (la credencial
queda en la cookie `grifo_terminal`). Produces `useEquipo()` (consulta de `/auth/terminal/equipo`, clave
`['terminal', 'equipo']`) que las demás pantallas usan.

- [ ] Al abrir: `useEquipo` 200 → ingreso (`/`); 400 o 403 → `/activar`.
- [ ] `/activar`: «Activar este equipo», campo «Referencia del equipo» (obligatoria, hasta 50, por ejemplo
  «Tablet isla 3»), «Pedir activación»; luego «Solicitud N.º {id}» con «vence a las {HH:mm}», texto «Pide al
  administrador que la apruebe en Solicitudes de ingreso y te dé el código», campo «Código de activación» y
  «Activar»; «Pedir otra activación» vuelve al primer paso. El número de solicitud va en la URL
  (`/activar?solicitud=<id>`) para sobrevivir a una recarga (el secreto sigue en su cookie).
- [ ] Prueba que falla: referencia vacía → mensaje sin enviar; código incorrecto o vencido → el mensaje de la
  API (`role="alert"`) y se puede reintentar; canje correcto → vuelve a pedir el equipo y lleva al ingreso;
  recargar con `?solicitud=` muestra el paso del código.
- [ ] Commit `V2: activacion del equipo en la terminal`.

### Task 4 (Tarea 4): ingreso con PIN, usuario y contraseña, y espera

**Files:** Create `front/terminal/src/pantallas/ingreso/{Ingreso.tsx,Ingreso.test.tsx}`,
`front/terminal/src/pantallas/espera/{Espera.tsx,Espera.test.tsx}`,
`front/terminal/src/pantallas/venta/Venta.tsx` (marcador para la 3b),
`front/terminal/src/componentes/{TecladoNumerico.tsx,DatosDelEquipo.tsx}`, `front/terminal/src/consultas/useOperadores.ts`.

**Interfaces:** Consumes `useEquipo()` (Tarea 3), `POST /auth/terminal/operadores`, el gestor de la Tarea 2,
`useAlRecibir(['aprobada','rechazada'], …)` y `useEstadoDeConexion()` de `compartido/en-vivo`.

- [ ] Ingreso (prototipo `TerminalPin`): columna oscura con `DatosDelEquipo` («Equipo activado», «Terminal
  {codigo}», «Isla {isla} · Estación {estación}», «Turno» `{nombre} · HH:mm–HH:mm` o «Sin turno», «Mangueras»
  `1, 2, 3 y 4`, «Conexión» con su estado) y el texto del prototipo sobre la cookie del equipo;
  «¿Quién atiende?» con una tarjeta por operador (iniciales y nombre, 64 px de alto, la elegida con borde
  `#1d4ed8`); «PIN de {nombre}» con seis puntos, «De 4 a 6 dígitos.», `TecladoNumerico` (1–9, «C» = «Borrar
  todo», 0, «⌫» = «Borrar un dígito», teclas de 44 px como mínimo, también el teclado físico) e «Ingresar»
  deshabilitado con menos de 4 dígitos; «Entrar con usuario y contraseña» abre un formulario (Usuario,
  Contraseña) que ingresa con `desdeTerminal: true`. El PIN se borra al cambiar de operador y tras cada intento.
- [ ] Errores con `role="alert"` y el texto de la API (PIN incorrecto, PIN bloqueado, cuenta ya en otra
  terminal); 403 de equipo no activo → invalida `useEquipo` y lleva a `/activar`.
- [ ] Espera: «Tu ingreso está en proceso de aprobación», el texto del prototipo, «Esperando aviso en vivo ·
  mm:ss» (cuenta desde que entró; con la conexión en respaldo dice «Comprobando cada 30 s · mm:ss») y
  «Cancelar e ingresar con otra cuenta» (sale y vuelve al PIN). Al recibir `aprobada` o `rechazada`, y cada
  30 s mientras tanto, llama a `confirmarAprobacion()`; `aprobada` → `/venta`; `rechazada` → ingreso con el
  motivo. Sin sesión pendiente (por ejemplo tras recargar) → ingreso con «Tu ingreso pendiente se perdió al
  recargar; vuelve a ingresar con tu PIN».
- [ ] Venta (marcador): «Hola, {nombre}», terminal y «Salir»; al recargar con la cookie de la terminal, la
  sesión se restaura y abre aquí.
- [ ] Pruebas que fallan: menos de 4 dígitos no envía; 7.º dígito se ignora; PIN correcto aprobado → `/venta`;
  pendiente → `/espera`; `aprobada` por SSE → `/venta`; sin SSE, el respaldo de 30 s (temporizadores falsos)
  confirma; `rechazada` → ingreso con el motivo; 403 de equipo → `/activar`; recargar en `/espera` → ingreso
  con el mensaje; teclado físico.
- [ ] `docs/v2/frontend.md` «Estado»: terminal 3a hecha. Commit `V2: ingreso con pin y espera de aprobacion en la terminal`.

### Tarea 5: Playwright — punta a punta en un Chrome real y capturas

Pedido del usuario (24/11/26): «agrega playwright en esta parte». Objetivo: cubrir lo que jsdom + MSW no
prueban (cookies reales entre dos puertos, Web Locks, SSE real, flujo con el administrador aprobando) y
sacar capturas para comparar con `docs/v2/prototipo/TerminalPin.dc.html`.

**Files:** Create `front/terminal/playwright.config.ts`, `front/terminal/e2e/{terminal.spec.ts,apoyo.ts}`,
`front/terminal/e2e/README.md`; Modify `front/terminal/package.json` (devDependency `@playwright/test`
— última versión estable, exacta — y script `e2e`), `front/terminal/vite.config.ts` y `front/panel/vite.config.ts`
(destino del proxy configurable con `GRIFO_API_URL`, por defecto `http://localhost:8081`: sin la variable todo
sigue igual), `front/.gitignore` (`terminal/e2e/capturas/`, `terminal/test-results/`, `terminal/playwright-report/`),
`front/AGENTS.md` y `docs/v2/frontend.md` (cómo correrlo), el plan
`docs/superpowers/plans/2026-11-24-terminal-react-parte-3a.md` (agregar esta Tarea 5 tal cual y una línea en «Cobertura»).

## Cómo corre (local, no en el CI todavía)
- Una API propia en **8092** con una base nueva `grifo_v2_e2e` (créala con
  `docker exec grifo2_db createdb -U grifo grifo_v2_e2e`; si existe, bórrala antes con `dropdb --force`),
  `GRIFO_COOKIES_SEGURAS=false`, JDK 25. Nunca la API del usuario (8081) ni su base.
- `webServer` de Playwright levanta dos servidores de Vite con `GRIFO_API_URL=http://localhost:8092`:
  la terminal en **5175** (canal `terminal`) y el panel en **5176** (canal `admin`). No usar 4173, 5173, 5174, 8081.
- La clave del administrador se lee de `GRIFO_E2E_ADMIN_CLAVE` (sin valor por defecto en el código); en la base
  nueva es la de desarrollo, que pasas por la variable al correr.
- Navegador: solo Chromium (`npx playwright install chromium`). Script `e2e`: `playwright test`.
- `apoyo.ts`: funciones que hablan con la API como administrador (`fetch` a 8092 sin la cabecera del
  navegador): crear trabajador + cuenta OPERADOR + PIN, aprobar la activación (devuelve el código), aprobar o
  rechazar el ingreso pendiente. Datos con sufijo aleatorio para poder repetir la corrida.

## Pruebas (`terminal.spec.ts`)
1. **Activación:** equipo nuevo → `/activar`, escribe la referencia, «Pedir activación»; el administrador
   aprueba por la API → la prueba escribe el código → llega al ingreso con «Terminal {codigo}». La cookie
   `grifo_terminal` existe y es HttpOnly (`context.cookies()`).
2. **PIN y aprobación en vivo:** elige al operador, PIN con el teclado en pantalla → `/espera`; el administrador
   aprueba por la API → la terminal pasa sola a `/venta` (sin recargar). Recargar `/venta` restaura la sesión.
3. **Rechazo:** otro ingreso; el administrador rechaza con motivo → vuelve al PIN mostrando el motivo.
4. **Cookies por canal:** en el **mismo contexto** del navegador, ingresar al panel (5176) como administrador
   y a la terminal (5175) como operador aprobado: existen `grifo_renovacion` y `grifo_renovacion_terminal`;
   «Salir» en el panel no cierra la terminal (recargar `/venta` sigue adentro) y recargar el panel tras renovar
   la terminal sigue adentro.
5. **Capturas** (1280×800 y 800×1280) de `/activar` (paso 1 y paso del código), ingreso con un operador
   elegido y 4 dígitos, `/espera` y `/venta` → `front/terminal/e2e/capturas/` (fuera de git). Además un chequeo
   de áreas táctiles: cada tecla del teclado y cada tarjeta de operador mide ≥ 44 × 44 px (`boundingBox()`).

## Verificación
Las 5 pruebas en verde dos veces seguidas. Deja la API de 8092 detenida al terminar (solo la que levantaste) y
la base `grifo_v2_e2e` puede quedar. En el informe: versión de Playwright, comando exacto, salida y la lista de
capturas con su ruta absoluta.

## Commit
`V2: pruebas de punta a punta de la terminal con playwright` (+ Co-Authored-By).

## Cobertura

| Spec / prototipo | Tarea |
|---|---|
| Adenda «Cookies por canal» | 0 |
| Prototipo: datos del equipo antes del ingreso | 0, 4 |
| Sección 1 (estructura `terminal/`), adenda «Gateway» (8443 → `front/terminal`) | 1 |
| Sección 4 (sesión del navegador, ingreso pendiente) | 2, 4 |
| `backend.md` 4.2 (activación del equipo) | 3 |
| Sección 11 «Terminal · Ingreso con PIN» y espera | 4 |
| Pedido del 24/11: Playwright en un Chrome real y capturas | 5 |

## Después (hoja de ruta, cada una con su plan)

- **3b — Nueva venta** (prototipo `Main`): combustible y manguera, monto con teclado en soles o volumen,
  medio de pago, comprobante con DNI/RUC, crédito con placa y kilometraje, `uuid` conservado y reintento con
  espera creciente («por confirmar»), últimas ventas del turno.
- **3c — Caja y turno:** resumen y entrega de caja, cierre de turno, avisos `precio`/`caja`/`bloqueo`,
  catálogo guardado para abrir al instante (service worker) y la prueba de punta a punta con Playwright.

## En el servidor (fuera del repositorio)

Compilar también `front/terminal` en el despliegue y dejarlo en `/srv/grifo/front/terminal/dist`; aplicar el
`grifo.conf` nuevo y confirmar el puerto del enlace de terminales (8089 local, 8443 en Funnel).
