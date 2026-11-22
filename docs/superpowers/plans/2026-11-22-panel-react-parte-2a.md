# Panel en React, parte 2a — Implementation Plan

**Fecha:** 22/11/26

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Objetivo:** el panel del administrador en React con su base compartida: ingreso, menú, Resumen en
vivo y Comprobantes; la API aplica el canal de cada enlace y la configuración de nginx entra al repo.

**Arquitectura:** `front/` es un monorepo pnpm con `compartido/` (cliente de la API tipado desde
OpenAPI, sesión en memoria con renovación por cookie, avisos SSE, piezas de interfaz) y `panel/`
(Vite + React, secciones cargadas por partes). La API lee `X-Grifo-Canal` solo para navegadores;
nginx lo pone por puerto (443 administrador, 8443 terminales).

**Stack (las últimas versiones al 22/11/26):** Node 26.13.1 (LTS), pnpm 12.21.0, React 19.3.1,
Vite 8.3.8, @vitejs/plugin-react 6.3.0, TypeScript 7.0.2, TanStack Query 5.108.2, React Router 8.5.2,
openapi-fetch 0.17.0, Vitest 5.1.1, jsdom 31.0.1, Testing Library (react 16.3.3, user-event 14.6.13,
jest-dom 8.0.0), MSW 3.0.7, size-limit 14.3.0; nginx 1.31.9. Generador de tipos: openapi-typescript
7.13.0, que necesita la API de TypeScript 5 y por eso corre aislado con `pnpm dlx` (no es dependencia
del proyecto; probado: lo que genera compila con TypeScript 7). En `api/`: Spring Boot 4.2.0,
springdoc 3.2.1, Java 25 (última LTS; Tarea 0).

**Spec:** `docs/superpowers/specs/2026-11-20-frontend-react-design.md` (en especial la **Adenda del
22/11/26**) y las convenciones `docs/v2/frontend.md`, que son obligatorias para todo `front/`.

## Global Constraints (Restricciones globales)

- Rama `front/v2-panel-react` desde `develop`; commits `V2: …` en minúsculas sin tildes; PR a `develop`.
- **Siempre la última versión estable.** Al empezar la Tarea 2, `npm view <paquete> version` de cada
  uno del Stack; si salió otra, se usa esa (si rompe algo, ledger con el porqué). Versiones exactas
  (`--save-exact`); `pnpm-lock.yaml` al repo; `"packageManager": "pnpm@12.21.0"`. La configuración de
  pnpm va en `pnpm-workspace.yaml` (pnpm 12 ya no lee el campo `pnpm` de `package.json`).
- `docs/v2/frontend.md` manda: nombres (dominio en español sin tildes), las 11 reglas de props, estado
  (TanStack Query, filtros en la URL, sesión solo en memoria), dinero como texto decimal con
  `Intl.NumberFormat('es-PE')`, accesibilidad (§8) y "Contrato del cliente" (§6).
- **Modern Web Guidance antes de escribir HTML/CSS/JS de interfaz:** `/modern-web-guidance <tema>`; el
  panel es Baseline "ampliamente disponible" o el respaldo de la guía.
- Presupuesto del panel: JavaScript inicial ≤ 250 KB gzip; cada sección en su propio fragmento.
- Ningún token en `localStorage`/`sessionStorage`/IndexedDB; nada de `dangerouslySetInnerHTML`; sin `any`.
- Toda petición lleva `X-Grifo-Cliente: navegador`. Textos de la interfaz en español.
- `api/`: sin cabecera `X-Grifo-Cliente`, todo responde como hoy (app móvil e IA). Pruebas con
  `cd api && ./mvnw -Dtest=<Clase> test` y `./mvnw verify` en verde al cerrar la tarea.
- `front/`: al cerrar cada tarea, `pnpm -r typecheck && pnpm -r test` en verde (desde `front/`).

## Review Focus (Foco de revisión)

1. Dos pestañas del panel que renuevan a la vez → nunca dos `POST /auth/renovar-sesion` simultáneos con
   la misma cookie (si no, la API lo toma como robo y cierra la sesión). Prueba en la Tarea 4.
2. Un 401 a mitad de uso (laptop suspendida, token vencido) → una renovación y un reintento; si la
   renovación también da 401, pantalla de ingreso, sin bucle. Pruebas en las Tareas 3 y 4.
3. El SSE cae (reinicio de la VM) → reconexión con espera creciente, una sola conexión abierta, consulta
   de respaldo cada 30 s y aviso visible. Prueba en la Tarea 5.
4. Llegan ventas mientras alguien lee Comprobantes → la tabla no salta; "Cargar 50 anteriores" nunca
   repite filas. Prueba en la Tarea 9.
5. Un DUEÑO en Comprobantes no ve acciones que la API le niega (reintentar, anular); un OPERADOR no queda
   con media sesión en el panel. Pruebas en las Tareas 7 y 9.

---

### Task 0 (Tarea 0): backend al día — Spring Boot 4.2.0, springdoc 3.2.1 y Java 25

**Files:** Modify `api/pom.xml` (parent `4.2.0`, `java.version` `25`, springdoc `3.2.1`),
`.github/workflows/api.yml` (`java-version: '25'`), `api/README.md` y `README.md` (Java 25);
local y fuera de git: `mise.local.toml` (`node = "26.13.1"`, `java = "temurin-25"`).

- [ ] Confirmar que siguen siendo las últimas (`repo1.maven.org/.../maven-metadata.xml`); si no, usar la nueva.
- [ ] Subir versiones y `./mvnw verify` con JDK 25: las 825 pruebas en verde. Lo que cambie por la
  migración (APIs deprecadas, avisos del compilador) se corrige aquí, sin cambiar comportamiento.
- [ ] `movil/` (Gradle, `movil.yml`) no se toca: es otra cadena de compilación.
- [ ] README: «La VM necesita JDK 25 antes de fusionar» (el servicio de despliegue compila con `mvnw`).
- [ ] Commit `V2: backend en spring boot 4.2 y java 25`.

### Task 1 (Tarea 1): el canal de cada enlace lo aplica la API

**Files:** Create `api/.../comun/CanalDeAcceso.java`, `api/.../comun/CanalDeAccesoFilter.java`;
Modify `auth/AuthController.java` (los métodos de `/login`, `/login-pin` y `/renovar-sesion`), `auth/AuthService.java`
(`iniciarSesion`, `iniciarSesionConPin`, `renovarSesion`, `responder`), `auth/TokenService.java`,
`comun/Sesion.java`, `comun/SeguridadConfig.java`, `docs/v2/backend.md` (4.1);
Test `api/src/test/java/.../comun/CanalDeAccesoTest.java`.

**Interfaces:** Produces `CanalDeAcceso.CABECERA = "X-Grifo-Canal"`, `ADMIN = "admin"`,
`TERMINAL = "terminal"`, `static String de(HttpServletRequest)` (el valor si es uno de los dos, si no
`null`), `static void exigirRol(String canal, String rol)` → `AccesoDenegadoException` (403) con los
mensajes de `v2-panel-django:web/acceso/views.py`: por `admin` solo ADMIN y DUENO («Los operadores
entran por el enlace de terminales.»); por `terminal` solo OPERADOR («El administrador y el dueño
entran por su propio enlace, no por el de terminales.»). Claim `Sesion.CLAIM_CANAL = "can"`.

- [ ] Prueba que falla (`CanalDeAccesoTest`, sin `@Transactional`), todas con `X-Grifo-Cliente:
  navegador` salvo donde se dice:
  - `login` de un OPERADOR con terminal y canal `admin` → 403 con el mensaje; no se abre sesión de terminal.
  - `login` de ADMIN con canal `terminal` → 403. Con canal `admin` → 200 y el token lleva `can=admin`.
  - `login-pin` con canal `admin` → 403.
  - Un token `can=admin` en `GET /api/v1/auth/yo` con canal `terminal` → 401; sin cabecera de canal → 200.
  - Sin `X-Grifo-Cliente` (app móvil): OPERADOR con terminal y canal `admin` → 200, token sin `can`.
  - `renovar-sesion` con la cookie de un ADMIN y canal `terminal` → 403 sin revocar: la misma cookie
    con canal `admin` → 200 y el token nuevo lleva `can=admin`.
  - Sin cabecera de canal (desarrollo) nada se restringe ni se agrega `can`.
- [ ] `exigirRol` se llama después de verificar la contraseña o el PIN y **antes** de abrir la sesión
  de terminal; solo si el cliente es navegador y el canal no es `null`.
- [ ] `TokenService.emitir(…, boolean navegador, String canal)`: pone `can` si `canal != null`.
  `renovarSesion` toma el canal de la petición (nginx lo pone por puerto), no lo guarda en la base.
- [ ] `CanalDeAccesoFilter` (después de `BearerTokenAuthenticationFilter`): token con `can` distinto
  del canal de la petición → 401 por el `authenticationEntryPoint` existente con «Esta sesión es del
  otro enlace; vuelve a iniciar sesión». Sin `can` o sin cabecera, pasa.
- [ ] `backend.md` 4.1 («Dos enlaces»): lo aplica la API para clientes navegador; la app móvil no cambia.
- [ ] `./mvnw verify` en verde. Commit `V2: la api aplica el canal de cada enlace al navegador`.

### Task 2 (Tarea 2): monorepo `front/` y tipos de la API

**Files:** Create `front/package.json`, `front/pnpm-workspace.yaml`, `front/tsconfig.base.json`,
`front/AGENTS.md`, `front/.gitignore`, `front/compartido/{package.json,tsconfig.json,vitest.config.ts}`,
`front/compartido/api/esquema.d.ts` (generado), `front/panel/{package.json,tsconfig.json,vite.config.ts,index.html}`,
`front/panel/src/{main.tsx,App.tsx}`, `front/panel/src/App.test.tsx`, `front/panel/src/pruebas/preparar.ts`;
Modify `README.md` (fila `front/` y cómo levantarlo).

**Interfaces:** Produces paquetes `@grifo/compartido` (importable por ruta: `@grifo/compartido/api`,
`/sesion`, `/en-vivo`, `/ui`) y `@grifo/panel`. Scripts de `front/package.json`: `typecheck`
(`pnpm -r typecheck` → `tsc --noEmit`), `test` (`pnpm -r test` → `vitest run`), `build`, `tipos`
(`pnpm dlx --package=openapi-typescript@7.13.0 --package=typescript@5.9.3 openapi-typescript http://localhost:8081/v3/api-docs -o compartido/api/esquema.d.ts`), `tamano`.

- [ ] `tsconfig.base.json`: `strict`, `noUncheckedIndexedAccess`, `exactOptionalPropertyTypes`,
  `verbatimModuleSyntax`, `jsx: react-jsx`, `target/lib: ES2022 + DOM`.
- [ ] `panel/vite.config.ts`: `base: '/'`; servidor de desarrollo en 5173 que reenvía `/api` a
  `http://localhost:8081` agregando `X-Grifo-Canal: admin` (Adenda: desarrollo local); `build.target`
  `es2022`. Vitest con jsdom y `pruebas/preparar.ts` (jest-dom, MSW `setupServer` con `onUnhandledRequest: 'error'`).
- [ ] `pnpm tipos` contra la API local con `GRIFO_OPENAPI_PUBLICO=true`; el archivo generado se sube y
  no se edita a mano (cabecera de comentario lo dice).
- [ ] Prueba `App.test.tsx`: `App` se pinta y muestra «GRIFO» en el encabezado de la pantalla inicial.
- [ ] `front/AGENTS.md`: resumen de `docs/v2/frontend.md` (estructura, props, estado, MWG, comandos).
- [ ] `pnpm install`, `pnpm typecheck`, `pnpm test` y `pnpm --filter @grifo/panel build` en verde.
  Commit `V2: monorepo del front con tipos generados desde openapi`.

### Task 3 (Tarea 3): cliente de la API

**Files:** Create `front/compartido/api/{cliente.ts,errores.ts,claves.ts,index.ts}`; Test `front/compartido/api/cliente.test.ts`.

**Interfaces:** Consumes `paths` de `esquema.d.ts`. Produces:
- `type FuenteDeToken = { token(): Promise<string | null>; renovarTrasRechazo(): Promise<string | null> }`
- `crearClienteApi(sesion: FuenteDeToken, opciones?: { base?: string; fetch?: typeof fetch })` → cliente de
  openapi-fetch (`createClient<paths>`) cuyo `fetch` propio agrega `X-Grifo-Cliente: navegador` y
  `Authorization` (si hay token), y ante un 401 fuera de `/api/v1/auth/` llama una vez a
  `renovarTrasRechazo()` y repite la petición (clonada antes de enviar) con el token nuevo.
- `leerSiguiente(respuesta: Response): string | null` (cabecera `X-Siguiente`).
- `class ErrorDeApi extends Error { estado: number; titulo: string; detalle: string }` desde el
  ProblemDetail de Spring; `exigir<T>(resultado)` devuelve `data` o lanza `ErrorDeApi`.
- `claves`: `claves.monitoreo.estaciones()`, `claves.comprobantes.lista(filtros)`,
  `claves.comprobantes.envios(estacionId?)`, `claves.comprobantes.todo()` (prefijo para invalidar).

- [ ] Prueba que falla (MSW): cada petición lleva `X-Grifo-Cliente: navegador` y el `Authorization`
  del token; un 401 en `GET /api/v1/ventas` renueva una vez y repite con el token nuevo (el servidor
  ve 2 peticiones); si el reintento vuelve a dar 401, devuelve ese 401 sin otra renovación; un 401
  de `/api/v1/auth/salir` no renueva; un POST con cuerpo se repite con el mismo cuerpo; `leerSiguiente`
  lee la cabecera; un 422 con ProblemDetail produce `ErrorDeApi` con `detalle`.
- [ ] Implementar y dejar en verde. Commit `V2: cliente de la api con renovacion ante un 401`.

### Task 4 (Tarea 4): sesión en memoria con renovación compartida entre pestañas

**Files:** Create `front/compartido/sesion/{gestor.ts,SesionProvider.tsx,useSesion.ts,index.ts}`;
Test `front/compartido/sesion/gestor.test.ts`, `SesionProvider.test.tsx`.

**Interfaces:** Consumes `FuenteDeToken` (Tarea 3). Produces:
- `type Usuario = components['schemas']['UsuarioResponse']`
- `type EstadoDeSesion = { tipo: 'cargando' } | { tipo: 'anonima'; aviso?: string } | { tipo: 'activa'; usuario: Usuario }`
- `crearGestorDeSesion(opciones?: { fetch?: typeof fetch; ahora?: () => number; bloquear?: <T>(fn: () => Promise<T>) => Promise<T>; rolesPermitidos?: string[] })`
  → `GestorDeSesion` (implementa `FuenteDeToken`) con `estado()`, `suscribir(fn): () => void`,
  `iniciar(usuario, clave): Promise<void>`, `restaurar(): Promise<void>`, `salir(): Promise<void>`.
  `bloquear` por defecto: `navigator.locks.request('grifo-renovacion', fn)`.
- `<SesionProvider gestor={…}>` y `useSesion(): { estado, iniciar, salir }` (contexto de sesión, §3.5).

- [ ] Prueba que falla (`gestor.test.ts`, MSW y reloj falso):
  - `iniciar` hace `POST /api/v1/auth/login` con `{username, password}` y deja `activa`; el token
    vive solo en memoria (nada en `localStorage`/`sessionStorage`).
  - `token()` con más de 60 s de vida no renueva; con menos de 60 s renueva antes de devolver.
  - Dos `token()` a la vez en la misma pestaña → un solo `POST /auth/renovar-sesion`.
  - Dos gestores (dos pestañas) con un `bloquear` compartido → las renovaciones nunca se solapan
    (el servidor de MSW falla la prueba si recibe dos a la vez).
  - `restaurar()` sin cookie (401) → `anonima` sin aviso; con cookie → `activa`.
  - `renovarTrasRechazo()` cuando la renovación da 401 → `anonima` con aviso «Tu sesión venció; vuelve a
    iniciar sesión» y devuelve `null` (sin reintentos).
  - `salir()` renueva si el acceso venció, llama `POST /auth/salir` sin cuerpo; ante 401 renueva y
    repite una vez; termina en `anonima` aunque la red falle.
  - Usuario con rol fuera de `rolesPermitidos` (OPERADOR en el panel) → `salir()` y `anonima` con aviso
    «Los operadores entran desde una terminal de playa».
- [ ] `/auth/renovar-sesion` nunca lleva `Authorization` (Contrato del cliente).
- [ ] `SesionProvider.test.tsx`: un componente con `useSesion` ve `cargando` → `activa` tras `restaurar`.
- [ ] Commit `V2: sesion en memoria con renovacion unica entre pestanas`.

### Task 5 (Tarea 5): avisos en vivo con respaldo

**Files:** Create `front/compartido/en-vivo/{conexion.ts,EnVivoProvider.tsx,useEnVivo.ts,index.ts}`;
Test `front/compartido/en-vivo/conexion.test.ts`, `useEnVivo.test.tsx`.

**Interfaces:** Consumes el cliente (Tarea 3). Produces:
- `type EventoEnVivo = 'venta' | 'comprobante' | 'caja' | 'precio' | 'bloqueo'`
- `type EstadoDeConexion = 'conectando' | 'en-vivo' | 'respaldo'`
- `crearConexion(opciones: { pedirTicket(): Promise<string>; abrir?: (url: string) => EventSource; esperas?: number[] })`
  con `iniciar()`, `cerrar()`, `alRecibir(evento, fn)`, `alCambiarEstado(fn)`. Ticket con
  `POST /api/v1/auth/eventos/ticket`; conexión `GET /api/v1/eventos?ticket=…`. Esperas por defecto
  `[1, 2, 4, 8, 15, 30]` s (luego 30).
- `<EnVivoProvider>` (contexto de conexión, §3.5) y `useEnVivo(mapa: Partial<Record<EventoEnVivo, QueryKey[]>>, opciones?: { cadaMs?: number })`:
  con cada evento **invalida** esas claves (como máximo una vez cada `cadaMs`, por defecto 0); nunca usa
  los datos del evento. `useIntervaloDeRespaldo(): number | false` → `30_000` en `respaldo`, si no `false`.

- [ ] Prueba que falla (`EventSource` simulado): al caer la conexión pasa a `respaldo` y reintenta con
  1, 2 y 4 s pidiendo un ticket nuevo cada vez; nunca hay dos `EventSource` abiertos; al reconectar
  vuelve a `en-vivo` y reinicia las esperas; `cerrar()` no reintenta. `useEnVivo` con `cadaMs: 5000`
  invalida una vez ante 3 eventos `venta` seguidos y otra vez pasados 5 s.
- [ ] Commit `V2: avisos en vivo con reconexion y consulta de respaldo`.

### Task 6 (Tarea 6): piezas de interfaz y formato

**Files:** Create `front/compartido/ui/{formato.ts,Boton.tsx,Campo.tsx,Monto.tsx,Pastilla.tsx,Tabla.tsx,Dialogo.tsx,estilos.css,index.ts}`;
Test `formato.test.ts`, `Tabla.test.tsx`, `Dialogo.test.tsx`.

**Interfaces:** Produces `formatoSoles(texto: string): string`, `formatoVolumen(texto: string, unidad: string): string`
(m³ con 2 decimales, galones con 3; la unidad tal como la manda la API, ver V9), `formatoFechaHora(iso: string): string`
(zona `America/Lima`); `Boton` (`ComponentProps<'button'>` + `variante: 'primario' | 'secundario' | 'peligro'`),
`Campo` (`etiqueta`, `ayuda?`, `error?`, hijo control), `Monto` (`valor: string`), `Pastilla`
(`tono: 'gris' | 'verde' | 'ambar' | 'rojo'`, `children`), `Tabla<T>` (`nombre`, `columnas`, `filas`, `clave(fila)`),
`Dialogo` (`abierto`, `titulo`, `onCerrar`, `children`) sobre `<dialog>` con `showModal()`.

- [ ] Antes de escribir: `/modern-web-guidance` para `responsive data table`, `modal dialog`,
  `touch target size`; aplicar sus reglas (tabla: contenedor `tabindex="0"`, `role="region"` con nombre,
  encabezado fijo, `border-collapse: separate`, tarjetas bajo 600 px con `@container`).
- [ ] Prueba que falla: `formatoSoles("1024.8") === "S/ 1,024.80"`, `formatoVolumen("4.785", <galón>) === "4.785 gal"`,
  `formatoVolumen("35.2", <m3>) === "35.20 m³"`; `"0.1"` + `"0.2"` nunca se suman como `number`.
  `Tabla` se encuentra con `getByRole('region', { name })` y usa la `clave` como `key`. `Dialogo`
  abierto atrapa el foco y `Escape` llama `onCerrar`.
- [ ] Colores como variables en `:root`, con modo oscuro; contraste 4.5:1; `:focus-visible` siempre.
- [ ] Commit `V2: piezas de interfaz y formato de soles y volumenes`.

### Task 7 (Tarea 7): ingreso, marco y menú del panel

**Files:** Create `front/panel/src/{rutas.tsx,consultas/cliente.ts}`, `front/panel/src/componentes/{Marco.tsx,MenuPrincipal.tsx,EstadoDeConexion.tsx}`,
`front/panel/src/secciones/ingreso/Ingreso.tsx`; Modify `front/panel/src/App.tsx`;
Test `secciones/ingreso/Ingreso.test.tsx`, `componentes/MenuPrincipal.test.tsx`.

**Interfaces:** Consumes Tareas 3 a 6. Produces rutas `/ingreso`, `/` (Resumen), `/comprobantes`;
cada sección con `lazy`. `App` crea un `QueryClient`, un gestor con `rolesPermitidos: ['ADMIN','DUENO']`
y el cliente; los entrega por `SesionProvider` y `EnVivoProvider`.

- [ ] Antes de escribir: `/modern-web-guidance navbar` y `login form`. Un solo `<nav>`; en pantallas
  angostas el menú se abre como `popover`; la sección actual con `aria-current="page"` y una marca que
  no es solo color. Formulario con `<label>`, `autocomplete="username"` / `"current-password"`.
- [ ] Prueba que falla: credenciales correctas → Resumen; 401 → mensaje de la API en `role="alert"` y el
  foco en el campo; 429 → el mensaje de bloqueo; 403 del canal → su mensaje; un OPERADOR → queda en el
  ingreso con «Los operadores entran desde una terminal de playa» y sin sesión. Sin sesión, `/comprobantes`
  lleva a `/ingreso` y tras entrar vuelve a `/comprobantes`. «Salir» llama a `salir()` y vuelve al ingreso.
- [ ] `EstadoDeConexion` muestra «En vivo» o «Respaldo: cada 30 s» (texto, no solo color).
- [ ] Commit `V2: ingreso, marco y menu del panel`.

### Task 8 (Tarea 8): Resumen en vivo

**Files:** Create `front/panel/src/secciones/resumen/{Resumen.tsx,Indicadores.tsx,NivelesDeTanques.tsx,VentasPorMedio.tsx,IslasYCajas.tsx,UltimasVentas.tsx}`,
`front/panel/src/consultas/useEstacionesEnVivo.ts`; Test `secciones/resumen/Resumen.test.tsx`.

**Interfaces:** Consumes `GET /api/v1/monitoreo/estaciones` (`EstacionEnVivo[]`), `claves.monitoreo.estaciones()`,
`useEnVivo`. Si hay más de una estación, selector con `?estacion=<id>` en la URL (por defecto la primera).

- [ ] Diseño: lienzo «GRIFO v2 — Diseño UI React», pantalla PanelResumen (spec §11): indicadores del día
  (ventas, total, galones y variación contra ayer a la misma hora), tanques con nivel en texto y barra,
  ventas por medio de pago, islas y cajas abiertas, últimas ventas, alertas y la pastilla «Estación bloqueada».
- [ ] `useEnVivo({ venta, caja, precio, bloqueo, comprobante: [claves.monitoreo.estaciones()] }, { cadaMs: 5000 })`
  (spec §5: como máximo una vez cada 5 s) y `refetchInterval: useIntervaloDeRespaldo()`.
- [ ] Prueba que falla (MSW con un `EstacionEnVivo` de ejemplo): muestra `S/ 1,024.80`, cada tanque con su
  nivel en texto, la tabla de últimas ventas por su nombre; con dos estaciones cambia al elegir otra y la
  URL lleva `?estacion=`; un evento `venta` vuelve a pedir el monitoreo; con la API caída muestra el error
  en `role="alert"` con «Reintentar».
- [ ] Commit `V2: resumen en vivo del panel`.

### Task 9 (Tarea 9): Comprobantes

**Files:** Create `front/panel/src/secciones/comprobantes/{Comprobantes.tsx,Filtros.tsx,Conteos.tsx,TablaDeComprobantes.tsx,DialogoAnular.tsx}`,
`front/panel/src/consultas/{useComprobantes.ts,useAccionesDeComprobante.ts}`; Test `secciones/comprobantes/Comprobantes.test.tsx`.

**Interfaces:** Consumes `GET /api/v1/comprobantes?fecha&estado&tipo&numero&limite=50&antesDe`
(`useInfiniteQuery`, `getNextPageParam` = `leerSiguiente`), `GET /api/v1/comprobantes/envios`,
`POST /{id}/reintentar`, `POST /{id}/nota-credito` (`{ motivo: '01' | '02', descripcion }`),
`GET /{id}/xml`, `GET /{id}/cdr`.

- [ ] Diseño: pantalla PanelComprobantes (spec §11). Filtros en la URL (`?fecha=…&estado=…&tipo=…&numero=…`;
  fecha por defecto, hoy en Lima). Conteos desde `/envios`. Botón «Cargar 50 anteriores» mientras haya
  `X-Siguiente`. Con `numero`, búsqueda directa sin páginas.
- [ ] Avisos: `venta` y `comprobante` **no** recargan la tabla; suman «N nuevos · mostrar», que al
  tocarse reinicia la lista desde la primera página. `/envios` sí se invalida con cada evento.
- [ ] Acciones (Contrato: el rol manda, ver `SeguridadConfig`): XML y CDR para ADMIN y DUENO, descargados
  con `fetch` autenticado → `Blob` → enlace con `download`; «Reintentar» y «Anular» solo para ADMIN y solo
  en los estados que aceptan `ComprobanteService.reintentar` y `anularConNotaDeCredito` (leer sus reglas).
  Anular abre `Dialogo` con motivo («01 Anulación», «02 Error en el RUC») y descripción obligatoria.
- [ ] Prueba que falla (MSW): 120 comprobantes → 50, «Cargar 50 anteriores» → 100 sin ids repetidos → 120
  y el botón desaparece; cambiar el estado actualiza la URL y vuelve a pedir; 3 eventos `venta` → «3 nuevos
  · mostrar» y las filas no cambian hasta tocarlo; DUENO no ve «Reintentar» ni «Anular»; anular envía
  `{motivo, descripcion}` y muestra el 422 de la API en el diálogo; reintentar actualiza la fila.
- [ ] Commit `V2: comprobantes del panel por partes y con acciones`.

### Task 10 (Tarea 10): nginx en el repo, CI y presupuesto

**Files:** Create `front/despliegue/nginx/{grifo.conf,prueba-upstream.conf,probar.sh,README.md}`,
`.github/workflows/front.yml`, `front/panel/.size-limit.json`; Modify `docs/v2/frontend.md` (Estado),
`docs/arquitectura.md` (fila «Despliegue final»: gateway nginx, enlace a la configuración).

**Interfaces:** Consumes el `dist/` del panel. Upstreams: API `127.0.0.1:8081`, IA `127.0.0.1:8099`,
analítica `127.0.0.1:8090`.

- [ ] `grifo.conf` (Adenda): servidor del administrador en `127.0.0.1:8088` (el de la demo) y de
  terminales en `127.0.0.1:8089` (por confirmar con el servidor; README lo dice). Ambos:
  `proxy_set_header X-Grifo-Canal admin|terminal` (reemplaza la del cliente), `limit_req` con 429,
  `/api/v1/eventos` con `proxy_buffering off` y `proxy_read_timeout 1h`, `/api/v1/asistente/` → IA,
  `/api/` → API. Administrador además `/analitica/` → analítica y `/` → `dist` del panel con
  `try_files $uri /index.html`, `index.html` con `Cache-Control: no-cache`, `/assets/` con
  `public, max-age=31536000, immutable`, `/version.json`. Cabeceras: `Content-Security-Policy:
  default-src 'self'; script-src 'self'; style-src 'self'; img-src 'self' data:; connect-src 'self';
  frame-ancestors 'none'; base-uri 'self'; form-action 'self'`, `X-Content-Type-Options: nosniff`,
  `Referrer-Policy: same-origin`. Terminales: `/` responde 404 hasta el trabajo 3.
- [ ] `probar.sh`: levanta `nginx:1.31.9-alpine` con `grifo.conf` + `prueba-upstream.conf` (servidores en
  8081/8099/8090 que responden la cabecera `X-Grifo-Canal` recibida y su nombre) y comprueba con `curl`:
  canal `admin` aunque el cliente envíe `terminal`; `/api/v1/asistente/x` llega a la IA; CSP en `/`;
  `immutable` en `/assets/`; una ruta del panel (`/comprobantes`) devuelve `index.html`. `nginx -t` pasa.
- [ ] `README.md` de despliegue: comparar con la configuración que corre hoy en el servidor antes de
  reemplazarla, y que el servicio que publica `develop` ahora también corre `pnpm install --frozen-lockfile
  && pnpm --filter @grifo/panel build`.
- [ ] `front.yml` (paths `front/**`): Node 26.13.1, pnpm 12.21.0, `install --frozen-lockfile`,
  `typecheck`, `test`, `build`, `tamano` (size-limit: JS inicial del panel ≤ 250 KB gzip, falla si se pasa).
- [ ] Commit `V2: gateway nginx en el repo, ci del front y presupuesto`.

## Cobertura de la spec

| Spec | Tarea |
|---|---|
| Últimas versiones (pedido del usuario, 22/11/26): backend Spring Boot 4.2.0 y Java 25 | 0 |
| Adenda: canal en la API, solo navegador | 1 |
| §1 Estructura, §2 Stack, tipos desde OpenAPI | 2, 3 |
| §4 Sesión (acceso en memoria, renovación, Contrato del cliente) | 3, 4 |
| §5 Avisos en vivo y respaldo | 5, 8, 9 |
| §7 Listas por partes («Cargar 50 anteriores», «N nuevos · mostrar») | 9 |
| §11 Resumen y Comprobantes; MWG (tablas, menú, áreas táctiles) | 6, 7, 8, 9 |
| Adenda: gateway por puertos en el repo; desarrollo local | 2, 10 |
| frontend.md §9 presupuesto y §10 seguridad (CSP) | 10 |
| Cookies por canal; terminal; Playwright de punta a punta | Trabajo 3 (fuera de esta parte) |
