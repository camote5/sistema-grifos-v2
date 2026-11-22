# Frontend en React: terminal de playa y panel del administrador

**Fecha:** 20/11/26

## Intención

El panel web Django se retiró el 20/11 (PR #25, etiqueta `v2-panel-django`) y la demo quedó sin
pantallas. El frontend se rehace en React para el **panel del administrador** y la **terminal de
playa**, pensando en producción real: un grifo con alto flujo de ventas, varias terminales vendiendo
a la vez en hora punta y administradores mirando el panel en vivo.

La carga la soportan Spring y PostgreSQL, no React: el frontend se sirve como archivos estáticos. Lo
que este diseño cuida es que ninguna venta se pierda ni se duplique, que las pantallas no inunden la
API de consultas, que los reportes no compitan con las ventas y que la terminal sea liviana.

Decidido por el usuario el 20/11/26: la estructura de dos aplicaciones, la sesión con renovación en
cookie (opción A), las buenas prácticas de **props** de React y seguir las guías de Modern Web
Guidance (plugin de Google Chrome, instalado en el proyecto).

## Metas

1. `front/terminal`: vender rápido en una pantalla táctil, sin duplicar ventas cuando la red falla.
2. `front/panel`: las secciones del panel Django anterior, con datos en vivo sin recargar.
3. Ninguna pantalla consulta la API cada pocos segundos: los cambios llegan por avisos en vivo (SSE).
4. Ningún token de larga duración en el navegador, y ninguno al alcance de JavaScript salvo el de
   acceso, que vive solo en memoria y dura poco.
5. Las listas largas se piden por partes (cursor), sin descargar el día completo.

## Fuera de alcance

- Ventas sin conexión: el comprobante SUNAT, el límite de crédito y el stock necesitan al servidor.
  La terminal guarda solo la aplicación y el catálogo para abrir al instante.
- Pantallas de la app móvil, del dueño y de la IA (siguen en `movil/` e `ia/`).
- Estadísticas nuevas: el panel muestra lo que ya calculan Spring y la analítica.
- Cambiar reglas del negocio: React no calcula nada que se guarde.

## Anti-metas (sería un fracaso aunque funcione)

- Una venta cobrada dos veces por un reintento, o una venta que el operador cree registrada y no lo está.
- Un token de renovación legible desde JavaScript (`localStorage`, `sessionStorage` o cookie sin HttpOnly).
- Una terminal que tarda en abrir porque carga librerías del panel (gráficos, tablas grandes).
- Romper la app móvil o la IA, que hoy leen `/auth/login` y las listas de `/ventas` y `/comprobantes`.

## Restricciones

- Reglas de `AGENTS.md`: la lógica del negocio solo en `api/`; migraciones nuevas, nunca editar una
  aplicada; nada de credenciales en el código; dinero con decimales exactos (en el navegador, como texto).
- La app móvil lee el token del cuerpo de `POST /api/v1/auth/login` y la IA lee `GET /api/v1/ventas`
  y `GET /api/v1/comprobantes` como listas: esos contratos no cambian.
- Las ventas ya son idempotentes: `venta.uuid` es `NOT NULL UNIQUE` desde V3 y el mismo uuid devuelve
  la venta existente (200). Los pagos de crédito aceptan `uuid` opcional desde V21.
- Spring firma los tokens con RS256 (V24, `LlaveDeFirma`); la analítica los verifica con la JWKS.

## Enfoques considerados

| Enfoque | A favor | En contra | Decisión |
|---|---|---|---|
| **Dos aplicaciones** (`terminal`, `panel`) y un paquete compartido | La terminal queda mínima; un cambio del panel no rompe la caja en hora punta; cada una con su autenticación | Dos compilaciones y dos despliegues | **Elegido** |
| Una aplicación con rutas y carga por partes | Un solo despliegue | El código de la terminal y del panel se acoplan; un error del panel puede tumbar la caja | Descartado |
| Mantener Django como intermediario (BFF) con React adentro | El token queda en el servidor | Un salto más por petición, la lógica de sesión duplicada y Django sin base propia | Descartado |

Sesión del navegador:

| Opción | Cómo | Decisión |
|---|---|---|
| **A** | Acceso en memoria (15 min) + renovación opaca en cookie HttpOnly, guardada con hash y rotada | **Elegida**: revocable al instante (salir, desvincular equipo) y detecta el robo por reutilización |
| B | Renovación como JWT en cookie, sin tabla | Descartada: no se puede revocar hasta que vence |
| C | Todo el JWT en cookie + token CSRF | Descartada: Spring aceptaría dos formas de autenticarse y cada POST necesitaría CSRF |

## Diseño

### 1. Estructura

```
front/                         pnpm workspaces
├── terminal/                  Vite + React + TS: venta, ingreso con PIN, espera, entrega de caja
├── panel/                     Vite + React + TS: secciones del administrador
├── compartido/
│   ├── api/                   tipos generados desde OpenAPI + cliente fetch + claves de consulta
│   ├── sesion/                acceso en memoria, renovación, roles, cierre de sesión
│   ├── en-vivo/               conexión SSE con reconexión y respaldo
│   └── ui/                    botones, campos, formato de soles, galones y m³
├── AGENTS.md                  reglas para agentes (resumen de docs/v2/frontend.md)
└── package.json
```

Las convenciones de código (props, estado, accesibilidad, presupuesto de tamaño, pruebas) están en
[`docs/v2/frontend.md`](../../v2/frontend.md).

### 2. Stack

Vite, React, TypeScript estricto, TanStack Query (datos del servidor), React Router, TanStack Table +
Virtual (solo en el panel), Vitest + Testing Library + MSW, Playwright. Tipos de la API generados con
`openapi-typescript` desde la especificación OpenAPI de Spring. Sin Redux ni librería de componentes
pesada: HTML nativo (`<dialog>`, `popover`, formularios) según Modern Web Guidance.

### 3. Un solo dominio con nginx

```
/            → panel (estáticos; assets con hash: Cache-Control immutable)
/terminal/   → terminal
/api/        → Spring          (SSE: proxy_buffering off, read_timeout largo)
/analitica/  → Django
```

Sin CORS: no hay peticiones previas (preflight) y las cookies funcionan con `SameSite=Strict`.

### 4. Sesión (opción A)

- **Clientes de navegador** envían `X-Grifo-Cliente: navegador` en `POST /auth/login` y
  `POST /auth/login-pin`. Con esa cabecera, la API responde el token de acceso en el cuerpo con
  **15 minutos** de vida y deja la cookie `grifo_renovacion`. Sin la cabecera todo sigue igual
  (8 horas, sin cookie): la app móvil y la IA no cambian.
- **Cookie `grifo_renovacion`:** valor aleatorio de 32 bytes; `HttpOnly; Secure; SameSite=Strict;
  Path=/api/v1/auth`. En la base se guarda solo su SHA-256.
- **Tabla nueva (V26) `sesion_renovacion`:** `id`, `usuario_id`, `sesion_terminal_id` (nulo en el
  panel), `familia` (uuid de la cadena), `token_hash` único, `creado_en`, `vence_en`, `usado_en`,
  `revocado_en`. Vence a las 12 horas del ingreso y no se alarga (configurable).
- **`POST /api/v1/auth/renovar-sesion`:** exige la cookie y la cabecera `X-Grifo-Cliente`. Marca la
  fila como usada, crea otra en la misma familia, responde un acceso nuevo y la cookie nueva. Si
  llega una cookie **ya usada**, se revoca toda la familia y responde 401 (alguien la copió).
- **Revocan la familia:** `POST /auth/salir`, cerrar o rechazar la sesión de terminal, desvincular el
  equipo, desactivar el usuario y cambiar la contraseña. `/salir` también borra la cookie.
- **Credencial del equipo-terminal:** al canjear el código de activación, la API deja la cookie
  `grifo_terminal` (`HttpOnly; Secure; SameSite=Strict; Path=/api/v1/auth`).
  `/auth/terminal/operadores` y `/auth/login-pin` la leen si el cuerpo no trae `terminal`. La
  solicitud de activación pendiente usa igual una cookie `grifo_activacion` con su secreto.
- **Ingreso pendiente de aprobación (4.2):** el token pendiente no lleva cookie. La cookie se entrega
  cuando `POST /auth/renovar` lo cambia por uno de trabajo, si llega con la cabecera.
- El React guarda el acceso solo en memoria y lo renueva cuando le queda menos de un minuto (y ante
  un 401, una sola vez). Al recargar la página pide `renovar-sesion`; si responde 401, muestra el ingreso.

### 5. Avisos en vivo en vez de consultas periódicas

- Se amplía el canal existente (`GET /api/v1/eventos` con ticket, `AvisosEnVivo`). Eventos nuevos
  para administradores, por estación: `venta`, `comprobante`, `caja`, `precio`, `bloqueo`. Para la
  terminal (suscripción de operador), los de su estación: `precio`, `caja` (solo la suya), `bloqueo`.
  Las alertas (tanque bajo, línea suspendida) no son un evento aparte: el panel vuelve a pedir el
  monitoreo al recibir `venta`, como máximo una vez cada 5 s.
- Cada evento lleva identificadores y lo mínimo para pintar (por ejemplo `{ventaId, estacionId,
  islaId, total, medio}`). El React actualiza o invalida la consulta de TanStack Query que cambió.
- Se publican **después del commit** (`@TransactionalEventListener(AFTER_COMMIT)`): nunca un aviso
  de algo que se deshizo.
- Si la conexión se cae: reconexión con espera creciente, y mientras tanto una consulta cada 30 a
  60 s. La pantalla dice "Respaldo: cada 30 s".

### 6. Ventas sin duplicar

- La terminal genera el `uuid` al tocar "Generar venta" y lo conserva hasta tener respuesta. Ante un
  fallo de red reintenta con el **mismo** uuid y espera creciente; mientras tanto la venta se ve
  "por confirmar" y el botón queda bloqueado.
- En la API falta cerrar una carrera: dos envíos simultáneos del mismo uuid hacen que el segundo
  choque con la restricción única y responda error. Debe responder la venta ya registrada (200).

### 7. Listas por partes

- `GET /ventas`, `/comprobantes` y `/clientes` aceptan `limite` (1–200) y `antesDe` (cursor opaco:
  fecha y id codificados). Si hay más, la respuesta trae la cabecera `X-Siguiente` con el cursor.
- **El cuerpo sigue siendo una lista**, y sin `limite` la respuesta es la de hoy: la IA no cambia.
- El panel usa "Cargar 50 anteriores" y un aviso "N nuevos · mostrar" para que la tabla no salte
  mientras alguien la lee.

### 8. Rendimiento del backend

- `GET /ventas`: hoy hace unas 3 consultas por venta (comprobante, detalle y pagos). Pasa a cargar
  los comprobantes de todas las ventas en una consulta y el detalle y los pagos por lotes
  (`hibernate.default_batch_fetch_size`).
- `MonitoreoService.hoy()`: la subconsulta agrupa todo `venta_detalle` antes de filtrar el día. Debe
  agrupar solo las ventas del día.
- Hilos virtuales de Java 21 (`spring.threads.virtual.enabled=true`) y tamaño del pool de Hikari por
  variable de entorno.
- El stock de tanques (suma de toda la historia, con índice) queda como está; se revisa si crece.

### 9. OpenAPI

springdoc-openapi (versión compatible con Spring Boot 4.1) publica `/v3/api-docs`: solo ADMIN, o
público si `GRIFO_OPENAPI_PUBLICO=true` (desarrollo). `front/compartido/api` genera los tipos desde
ese documento.

### 10. Analítica en una réplica de lectura

En producción, `analitica/` se conecta a una réplica de lectura de PostgreSQL, para que un reporte
mensual no frene las ventas. No cambia código: es la URL de la base de la analítica. Se documenta en
el despliegue.

### 11. Pantallas

Diseño de referencia: lienzo "GRIFO v2 — Diseño UI React" (privado del autor; se comparte desde
claude.ai). Cuatro pantallas revisadas con Modern Web Guidance:

- **Terminal · Nueva venta:** combustible y manguera, monto con teclado (soles o volumen), medio de
  pago, comprobante con DNI/RUC, botón "Generar venta". Columna lateral: mangueras, últimas ventas
  del turno y resumen de caja. Estados de conexión: en vivo, por confirmar, sin conexión.
- **Terminal · Ingreso con PIN:** elegir operador, PIN de 4 a 6 dígitos, y la pantalla de espera de
  aprobación.
- **Panel · Resumen en vivo:** indicadores del día, niveles de tanques (con texto, no solo color),
  ventas por medio de pago, islas y cajas, últimas transacciones.
- **Panel · Comprobantes:** filtros, conteo por estado SUNAT, tabla con acciones (reintentar, XML,
  CDR, anular), carga por cursor.

Las demás secciones del panel (islas, tanques, combustibles, turnos y cajas, reportes, asistente,
personal, programación, clientes y crédito, terminales, solicitudes, estaciones, historial) siguen
las pantallas de `v2-panel-django` con el mismo estilo.

## Fases

| Trabajo | Qué | Depende de |
|---|---|---|
| **1. API para React** | Secciones 4 a 9 en `api/` y las migraciones V25 (índice) y V26 (sesión) | — |
| **2. Compartido + terminal** | `front/compartido`, `front/terminal`, nginx y CI del front | 1 |
| **3. Panel** | `front/panel` por secciones, empezando por Resumen y Comprobantes | 1 y 2 |

El plan del trabajo 1 está en `docs/superpowers/plans/2026-11-20-api-para-react.md`. Los planes de los
trabajos 2 y 3 se escriben cuando el 1 esté fusionado, porque usan su OpenAPI.

## Lo que queda al constructor

- Nombres internos, forma exacta de los DTO de eventos y del cursor, mientras respeten este documento.
- Dónde se guarda el catálogo de la terminal para abrir al instante (Cache Storage del service worker).
- La librería de gráficos del panel, si hace falta (que no entre en la terminal).

## Decisiones tomadas por el autor del diseño (revisables)

- La cabecera `X-Grifo-Cliente: navegador` separa navegador de app móvil, y sirve además de defensa
  CSRF en `renovar-sesion` (una cabecera propia no se envía desde otro sitio sin CORS).
- Acceso de 15 minutos y renovación de 12 horas sin alargarse.
- Eventos con prefijo `on` + verbo en español en las props de componentes (`onElegir`), como los
  sufijos técnicos del estándar.
- Política de navegadores: la terminal es un equipo controlado (Chrome o Edge al día), así que puede
  usar funciones Baseline "recién disponibles"; el panel exige Baseline "ampliamente disponible" o el
  respaldo que indique la guía.

## Adenda del 22/11/26: el panel primero y el gateway por puertos

Decidido por el usuario tras fusionar el trabajo 1 (PR #26). Reemplaza las **Fases** y la sección 3.

**Orden.** El trabajo 2 pasa a ser `front/compartido` + `front/panel`; la terminal pasa al trabajo 3.
El panel se entrega por partes, cada una con su plan, su PR y su despliegue:

| Parte | Qué |
|---|---|
| **2a** | `front/compartido`, ingreso del administrador, menú, **Resumen en vivo** y **Comprobantes**; canal en la API; nginx en el repositorio |
| 2b | Turnos y cajas, reportes, asistente |
| 2c | Islas, tanques, combustibles |
| 2d | Personal y programación |
| 2e | Clientes y crédito, terminales, solicitudes, estaciones, historial |

**Gateway: se mantienen los dos enlaces** (sección 3 queda así):

```
443  (administrador)  /           → front/panel compilado
                      /api/…      → Spring   (/api/v1/asistente/… → ia/)
                      /analitica/ → Django
8443 (terminales)     /           → front/terminal (trabajo 3)
                      /api/…      → Spring
```

- nginx pone `X-Grifo-Canal: admin|terminal` según el puerto y **reemplaza** la que envíe el cliente.
  Conserva lo que ya hace en la demo: límite de peticiones (429), SSE sin búfer, `/version.json`.
  Suma `Content-Security-Policy` y caché `immutable` para los archivos con hash.
- **La configuración entra al repositorio** (`front/despliegue/nginx/`). Antes de aplicarla en el
  servidor se compara con la que hoy corre allí, que no está versionada.

**El canal lo aplica la API.** En la versión Django lo hacía el panel (`web/acceso/canal.py`, etiqueta
`v2-panel-django`); al retirarlo nadie lo aplica, aunque `docs/v2/backend.md` 4.1 lo describe. Con
un front estático debe hacerlo la API, **solo para clientes navegador** (`X-Grifo-Cliente:
navegador`), así la app móvil y la IA no cambian:

- Ingreso por `admin`: solo ADMIN y DUEÑO; por `terminal`: solo OPERADOR (403 con el mensaje de hoy).
- El token del navegador lleva el canal por el que entró y no sirve en el otro (401).
- Sin cabecera de canal (desarrollo local) no se restringe, como hacía el Django.

**Cookies por canal.** Los navegadores comparten cookies entre puertos del mismo dominio: la cookie
de renovación del panel y la de la terminal chocarían en un mismo navegador. Se resuelve en el
trabajo 3 (nombre de cookie por canal); en la 2a solo existe el panel.

**Desarrollo local.** El servidor de Vite reenvía `/api` a `localhost:8081` y agrega
`X-Grifo-Canal: admin`. Los tipos se generan contra la API local con `GRIFO_OPENAPI_PUBLICO=true`;
`/v3/api-docs` no pasa por el gateway.
