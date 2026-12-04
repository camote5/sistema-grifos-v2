# Backend v2 — lógica y diseño

Rediseño del sistema acordado el 20/10/2026 a partir de `sistema-grifos-2.pdf`. Este documento
define **la lógica**; las pantallas vendrán del prototipo de interfaces. La v1 sigue intacta en su
propio repositorio y base de datos para comparar cuál backend es más sólido.

## 1. Decisiones de negocio

| Tema | Decisión |
|---|---|
| Empresa | **Una sola empresa (un RUC)** con varias estaciones. Cada estación es un establecimiento ante SUNAT |
| Servidor | **En la nube**, central. Todas las estaciones y la app del dueño se conectan a él |
| Playa | 1–2 **terminales web** por isla, operadas por 1–2 personas. Ahí se despacha y se cobra |
| Inicio de sesión | Usuario y contraseña. El operador solo entra desde una terminal registrada, donde toca su nombre y escribe su PIN |
| Caja | **Se cuadra por operador**. Lo cierra el administrador |
| Trazabilidad | El sistema muestra en qué terminal trabajó cada operador (dónde inició sesión) |
| Productos | Solo combustible por ahora (sin tienda) |
| Unidades | Cada combustible se vende por **galón (`GAL`), litro (`L`) o metro cúbico (`M3`, el GNV)** (V9, V11); la tienda, por unidad (`UND`). En pantalla se muestran sus símbolos: gal, L, m³. Las columnas de volumen guardan la cantidad en la unidad del producto; ante SUNAT, `GLL`, `LTR` o `MTQ` |
| Unidad del tanque | **La de su combustible**: capacidad, niveles, recepciones y stock se miden en ella. El panel pide la unidad y solo ofrece los combustibles que se venden en ella, así no se mezclan |
| Totales de volumen | **Por unidad**: galones y m³ no se suman. Monitoreo (`hoy`, resumen), reportes (combustible y operadores) y caja traen `volumenes: [{unidad, cantidad}]`; `galones` se mantiene por compatibilidad con la app móvil. El panel muestra "1,024.80 gal · 35.20 m³" |
| Pedido en la terminal | Se respeta lo que pide el cliente: si pide soles, se cobra ese monto y se ajusta el volumen; si pide galones o m³, se ajusta el monto. Cambiar de modo solo muestra la equivalencia |
| SUNAT | Obligatorio. Flujo estándar: se guarda la venta, luego se emite; nunca se duplica |
| Sin conexión | No hay modo offline. Si cae internet se aplica la contingencia estándar de SUNAT |
| App móvil | Solo para el **dueño**: estado en vivo de todas las estaciones, reportes y alertas |
| IA | Solo lee reportes calculados desde PostgreSQL (vía Spring). No inventa cifras |

## 2. Roles

| Rol | Dónde trabaja | Qué puede hacer |
|---|---|---|
| `ADMIN` | Panel web | Configuración, usuarios, cierre de cajas, anulaciones, reportes. **No** bloquea estaciones ni cambia precios (03/12/26) |
| `OPERADOR` | Terminal web de playa | Abrir su caja, vender, registrar lecturas. Reemplaza a CAJERO y PLAYERO |
| `DUENO` | App Kotlin | Monitoreo en vivo, reportes y análisis; además bloquea estaciones y cambia precios |
| `REPORTES` | Servicio de IA (`ia/`) | Solo leer `/reportes/**` y registrar `POST /analisis-ia` |

## 3. Modelo de datos nuevo

Las migraciones siguen la secuencia de la v1: `V2__estaciones_y_terminales.sql`,
`V3__ventas_y_facturacion.sql`, `V4__analisis_ia.sql` … `V8__documento_verificado.sql`. Ninguna
edita la V1.

```
empresa (1 fila) ─── RUC, razón social, dirección fiscal
estacion ─┬─ isla ── surtidor ── manguera ── tanque ─┐
          ├─ tanque ◄──────────────────────────────────┘ (misma estación)
          ├─ terminal ── sesion_terminal ── usuario (operador)
          ├─ serie_comprobante (F001, B001, FC01, BC01 …)
          └─ turno_caja (de un operador) ── venta ─┬─ venta_detalle ── despacho
                                                    ├─ pago_venta
                                                    └─ comprobante ── (nota de crédito)
analisis_ia ─── resultado de la IA por periodo
documento_verificado ─── DNI y RUC ya verificados con RENIEC y SUNAT (caché)
```

- **estacion**: código, nombre, dirección, `codigo_sunat` (anexo del establecimiento, `0000` el
  principal). Islas, tanques, terminales, series y cajas pertenecen a una estación.
- **terminal**: equipo registrado de una estación (y de una isla, si es de playa). Guarda solo el
  hash de su credencial.
- **sesion_terminal**: cada inicio de sesión de un operador en una terminal, con inicio y fin.
  Responde "¿en qué terminal trabajó?". Lleva el `estado` del ingreso (PENDIENTE, APROBADA o
  RECHAZADA), quién y cuándo lo resolvió y el motivo del rechazo (V13, 4.2).
- **turno_caja**: la caja de un operador en una estación y turno. Un operador solo tiene una abierta.
- **venta**: lleva `uuid` (idempotencia), terminal y caja. Al vender se crea también el despacho.
- **serie_comprobante**: una serie activa por estación y tipo; el correlativo se toma con
  `UPDATE … RETURNING` dentro de la transacción de la venta.
- **comprobante**: tipos SUNAT `01` factura, `03` boleta, `07` nota de crédito; estado del envío,
  intentos, hash, QR y enlaces. Nunca se borra ni se edita su contenido. `cliente_verificacion`
  dice cómo se verificó el documento del cliente (4.10).
- **documento_verificado**: lo que respondió el proveedor de consultas por cada DNI o RUC: nombre,
  dirección, estado y condición del RUC, fecha y fuente. Solo lo necesario para el comprobante.

## 4. Flujos

### 4.1 Islas y terminales numeradas; activar un equipo (V14)
**Numeración fija.** Cada estación tiene *N* islas (`I-01`, …) y la isla *n* tiene las terminales
*2n−1* y *2n* (`01`, `02`, …). Los números no se mueven: el historial (sesiones, ventas) queda en la
terminal y el equipo físico que la ocupa puede cambiar. Una estación nace con las islas que indique
(1 a 20, por defecto 6) y «Agregar isla» (`POST /islas {estacionId}`) crea la siguiente con sus dos
terminales. Solo se borra la última isla agregada, dentro del plazo de 4.11, sin surtidores ni
terminales usadas. Las terminales no se crean sueltas ni cambian de isla; se renombran, activan o
desactivan. La función SQL `asegurar_islas(estacion, hasta)` hace la numeración (migración, alta de
estación y «Agregar isla»); adopta una terminal existente con el mismo código, con su historial.

**Activar un equipo sin la cuenta del administrador** (seguridad «capa 8»: su cuenta nunca se escribe
en la playa):
1. En el enlace de terminales, un equipo sin activar ve **Registrar terminal**; envía una referencia
   (por ejemplo «PC caja isla 2») con `POST /activacion/solicitudes` (público). Recibe un **secreto**
   que el panel guarda en una cookie firmada y HttpOnly. La solicitud vence a los 30 minutos.
2. El administrador recibe el aviso en vivo (`activacion`, ver 4.2) y en «Solicitudes de ingreso»
   **asigna la terminal** y aprueba (`POST /terminales/activaciones/{id}/aprobar {terminalId}`). Su
   panel muestra el **código** `XXXX-XXXX` una sola vez (vence en 15 minutos) y avisa si la terminal ya
   tenía un equipo. Aprobar otra solicitud para la misma terminal anula el código anterior. Puede
   rechazar con un motivo.
3. El personal escribe el código en el equipo (`POST /activacion/canje {solicitudId, secreto,
   codigo}`, público). Solo sirve con el secreto del navegador que pidió, una vez; 5 códigos
   incorrectos anulan la solicitud. La terminal recibe una **credencial** nueva (cookie HttpOnly de 400
   días), la del equipo anterior deja de servir y sus sesiones abiertas se cierran.
4. La activación antigua (el administrador iniciaba sesión en el equipo) ya no existe.

**En el navegador** (cabecera `X-Grifo-Cliente: navegador`) el secreto y la credencial no pasan por
JavaScript: `POST /activacion/solicitudes` deja la cookie `grifo_activacion` (`HttpOnly`,
`SameSite=Strict`, `Path=/api/v1/activacion`, `Max-Age` de 45 minutos: los 30 de la solicitud más los 15 del código, que se reinician al aprobar) y `secreto` va
en `null` en el cuerpo; `POST /activacion/canje` toma el secreto de esa cookie si el cuerpo no lo trae,
deja `grifo_terminal` (`Path=/api/v1/auth`, `Max-Age` de 400 días, el tope de Chrome) y borra la de
activación, y `credencial` va en `null`. `POST /auth/terminal/operadores` y `/auth/login-pin` toman la
credencial de `grifo_terminal` si el cuerpo no trae `terminal`, y `/auth/login` lo hace solo con
`desdeTerminal: true` (sin eso es un ingreso del panel y la cookie se ignora); cada uso la reemite con
su plazo completo. Sin cuerpo ni cookie, 400 con el mensaje de siempre. Al desvincular el equipo la
cookie queda en el navegador y falla como cualquier credencial inválida. Sin la cabecera nada cambia.

`POST /auth/terminal/equipo` (público, misma credencial y mismos errores que `/auth/terminal/operadores`:
400 sin credencial, 403 si el equipo no es una terminal activa) describe el equipo para la pantalla de
ingreso y sirve a la terminal para saber si ya está activada: `{terminalId, codigo, nombre, islaCodigo,
estacionCodigo, estacionNombre, mangueras, turno}`. `mangueras` son los números de las mangueras activas de su
isla, ordenados; `turno` es `{nombre, horaInicio, horaFin}` del turno que contiene la hora actual de Lima (el
de noche cruza la medianoche) o `null`.

**Control de terminales (V22).** En el panel, «Terminales» muestra un cuadro por terminal (código,
estado, quién trabaja y desde cuándo) y cada cuadro abre su detalle:
- **Equipo vinculado y equipos que tuvo** (`GET /terminales/{id}/equipos`, ADMIN y DUEÑO): cada
  solicitud canjeada, del más reciente al más antiguo, con quién la aprobó y cuándo se activó. Su estado
  es `VINCULADO` (el que entra hoy), `REEMPLAZADO` (otro equipo se activó después) o `DESVINCULADO`.
- **Desvincular el equipo** (`POST /terminales/{id}/desvincular`, solo ADMIN): la credencial se borra,
  así que la cookie de ese navegador deja de servir; las sesiones abiertas se cierran
  (`CERRADA_ADMIN`) y la terminal queda **sin activar** hasta que otro equipo pida activarse y el
  administrador lo apruebe. Se guarda quién desvinculó y cuándo. Sin equipo vinculado responde 422.
- **Inicios de sesión** (`GET /terminales/{id}/sesiones?desde=&hasta=`, ADMIN y DUEÑO): operador,
  inicio, fin y estado, del más reciente al más antiguo. Sin fechas, los últimos 7 días; como máximo
  31 días a la vez (422 si no).
- Sacar al operador y activar o desactivar la terminal se hacen desde ese detalle.

**El equipo que pierde su sesión** (otro equipo se activó como su terminal, lo sacaron, se desactivó
la terminal o se desvinculó el equipo): la API responde 403 «Tu sesión en esta terminal …» y el panel
borra su sesión y vuelve al ingreso con ese aviso. Si además su credencial ya no sirve, el ingreso con
PIN borra la cookie del equipo y pide que el administrador lo active de nuevo.

**Dos enlaces.** El del administrador (443) y el de terminales (8443 en la demo) llevan la cabecera
`X-Grifo-Canal: admin|terminal`, que pone nginx. Por el del administrador entran ADMIN y DUEÑO; por
el de terminales, solo OPERADOR. Cada uno abre solo sus páginas (lo demás, 404) y una sesión iniciada
en uno no sirve en el otro. Una terminal solo vende con las mangueras de su isla.
Lo aplica la API a los clientes navegador (`X-Grifo-Cliente: navegador`): `login`, `login-pin` y
`renovar-sesion` responden 403 si el rol no corresponde al enlace (en `renovar-sesion` antes de gastar
la cookie), el token lleva el claim `can` y por el otro enlace responde 401. La app móvil no cambia.

### 4.2 Inicio de sesión del operador
1. El panel envía usuario, contraseña y la credencial de la terminal. **O con PIN**: en una terminal
   activada, la pantalla de ingreso lista a los operadores activos con PIN
   (`POST /auth/terminal/operadores`, con la credencial en el cuerpo); el operador toca su nombre
   y escribe su PIN de 4 a 6 dígitos (`POST /auth/login-pin`). Usuario y contraseña siguen
   disponibles en la misma pantalla.
   **Límite de intentos con contraseña (V23).** Cinco contraseñas incorrectas seguidas en
   `POST /auth/login` bloquean ese nombre de usuario 15 minutos: cada fallo responde 401 con los
   intentos que quedan («Usuario o contraseña incorrectos. Te quedan 3 intentos») y, bloqueado,
   responde **429** («Demasiados intentos fallidos. Vuelve a intentar en 15 minutos») aunque la
   contraseña sea la correcta. Un ingreso correcto reinicia la cuenta. Se cuenta por el nombre escrito
   (sin mayúsculas ni espacios), **exista o no la cuenta**, para no revelar qué usuarios hay; la cuenta
   vive en la tabla `intento_login`, así vale igual con varias instancias de la API, y los registros
   sin movimiento en 24 horas se borran. El PIN tiene su propio límite (5 intentos, 15 minutos).
2. La API valida todo, abre una `sesion_terminal` y emite el token con `tid` (terminal) y
   `sid` (sesión). **Una cuenta no tiene dos sesiones vigentes** (4.14): si ya tiene una, aquí o en
   otra terminal, el ingreso se rechaza con 403 («Tu cuenta ya tiene una sesión abierta en la
   terminal 05. Ciérrala o pide al administrador que la libere.») y queda en `ingreso_rechazado`.
   Una sesión cuyo token venció ya no cuenta: se cierra como `VENCIDA` (fin = su vencimiento,
   `sesion_terminal.vence_en`: inicio + duración del token, o la hora de `/auth/renovar` + duración
   cuando se aprobó el ingreso) y el ingreso sigue. El administrador libera la cuenta con «Sacar al operador».
3. Sin terminal registrada, un OPERADOR no puede entrar. ADMIN y DUENO sí.
   - El PIN solo sirve en una terminal activa y solo para un OPERADOR. El administrador lo asigna
     (`POST /usuarios/{id}/pin`); se guarda su hash BCrypt y no se aceptan PIN obvios (todos los
     dígitos iguales o seguidos, como 1111 o 1234).
   - Tras 5 intentos fallidos seguidos, el PIN se bloquea 15 minutos (la API dice cuántos intentos
     quedan). La contraseña sigue sirviendo, y un PIN nuevo quita el bloqueo.
4. Al cerrar sesión se registra el fin. El token de una sesión cerrada ya no sirve para vender.
5. **Aprobación del ingreso.** El ingreso de un OPERADOR queda `PENDIENTE` (el de ADMIN y DUENO
   entra aprobado). Se desactiva con `GRIFO_APROBAR_INGRESOS=false`, por ejemplo si no hay
   administrador en el turno.
   1. *Token limitado*: el token lleva `pen: true` y la API le da solo el rol `PENDIENTE`, que
      únicamente usa `/api/v1/auth/**` (quién soy, salir, renovar, ticket de avisos). Vender,
      abrir caja o cualquier otra ruta responde 403, y `sesionVigente` exige además `APROBADA`.
   2. *Pantalla de espera*: el panel lleva al operador a «Tu ingreso está en proceso de
      aprobación…» y no le muestra ninguna herramienta.
   3. *Aviso al administrador*: al abrirse la sesión, la API publica el evento y, tras el commit,
      lo envía en vivo por **Server-Sent Events** a los administradores conectados. El panel
      muestra un globo con el total en «Solicitudes de ingreso» y un aviso por cada solicitud.
   4. *Resolución*: el administrador aprueba (`POST /terminales/sesiones/{id}/aprobar`) o rechaza
      con un motivo opcional (`…/rechazar`). Rechazar cierra la sesión (`motivo_fin = RECHAZADA`).
   5. *Aviso al operador*: la terminal que espera recibe `aprobada` o `rechazada` y llama a
      `POST /auth/renovar`. Aprobado, recibe un token de trabajo (sin `pen`) y entra a vender sin
      volver a escribir su PIN; rechazado, la API responde 403 con el motivo, el panel cierra la
      sesión y lo muestra en la pantalla de ingreso.
   La lista de terminales (`GET /terminales`) trae `ocupante.pendiente`: `true` si el ocupante de esa terminal
   aún espera la aprobación (paso 4); el panel lo usa para rotular la isla «Por aprobar».
   - *Avisos en vivo* (`GET /api/v1/eventos`, SSE): el navegador no tiene el token, así que abre
     la conexión con un ticket de un solo uso que vence en 60 segundos (`POST
     /auth/eventos/ticket`, lo pide el panel). Un latido cada 25 segundos la mantiene abierta; si
     se corta, el navegador pide otro ticket. Nada consulta a la API cada pocos segundos. Las
     conexiones viven en la memoria de la API: con varias instancias haría falta un intermediario.
     Si la terminal se conecta después de la respuesta, la recibe al conectarse.
     Eventos de la operación (se envían después del commit: si la transacción se deshace, no llega
     nada). Reciben todos los administradores y los dueños (misma suscripción); la terminal del operador, solo `precio`, `bloqueo` de su
     estación y `caja` de su propia caja:
     `venta` `{ventaId, estacionId, islaId, cajaId, total, medio}` (solo venta nueva; `medio` es el
     pago único o `MIXTO`), `comprobante` `{comprobanteId, ventaId, estacionId, estado}` (cuando
     cambia el estado ante SUNAT; un reintento que lo deja igual no avisa), `caja` `{cajaId, estacionId, operadorId, estado}` (abrir,
     entregar, cerrar), `precio` `{productoId, precio}` (llega a todos) y `bloqueo`
     `{estacionId, bloqueada, motivo}`. El panel filtra por `estacionId`. Además, `novedad` `{numero}` solo a
     administradores y dueños, al confirmarse una novedad (4.29).
6. **Sesión del navegador (V26).** El React envía `X-Grifo-Cliente: navegador` en `POST /auth/login`,
   `/auth/login-pin` y `/auth/renovar`. Con esa cabecera el token de acceso dura **15 minutos**
   (`GRIFO_ACCESO_NAVEGADOR`) y la respuesta deja la cookie `grifo_renovacion` (`HttpOnly; Secure;
   SameSite=Strict; Path=/api/v1/auth`; `Secure` se quita solo en desarrollo con
   `GRIFO_COOKIES_SEGURAS=false`). Sin la cabecera todo sigue igual: 8 horas y sin cookie (app móvil e IA).
   - *La cookie*: 32 bytes aleatorios; en `sesion_renovacion` se guarda solo su SHA-256. Vence a las
     12 horas del ingreso (`GRIFO_RENOVACION_DURACION`), en una terminal nunca después que su sesión
     (`sesion_terminal.vence_en`), y renovar no la alarga: su `Max-Age` es lo que le queda.
   - *Una cookie por canal*: panel y terminal viven en el mismo dominio (dos puertos) y el navegador no
     separa las cookies por puerto, así que cada enlace tiene la suya. Con `X-Grifo-Canal: terminal` la
     cookie es `grifo_renovacion_terminal`; con `admin` o sin canal, `grifo_renovacion` (como hasta
     ahora). Mismo `Path` y mismos atributos. La emiten `/auth/login`, `/auth/login-pin` (no la de un
     pendiente), `/auth/renovar` y `/auth/renovar-sesion`; la leen `/auth/renovar-sesion` y `/auth/salir`,
     cada uno solo la de su canal, y `/auth/salir` borra únicamente esa. Salir o renovar en un enlace no
     revoca ni toca la sesión del otro.
   - *Tokens del navegador*: llevan `nav: true` y solo se renuevan con la cookie. `POST /auth/renovar`
     con un token `nav` de trabajo, o con la cabecera y un token que no es pendiente, responde 403.
   - *`POST /auth/renovar-sesion`* (sin token): exige la cabecera (403 sin ella: otro sitio no puede
     ponerla) y una cookie vigente (401). Marca la cookie como usada y responde un acceso nuevo y otra
     cookie de la misma familia (la cadena de un ingreso). Aquí se ignora `Authorization`: un token
     vencido que el navegador todavía envíe no impide renovar.
   - *Cookie copiada*: si llega una ya usada o revocada, se revoca **toda la familia**, también la
     última emitida, y responde 401. La revocación va en su propia transacción y queda aunque la
     respuesta sea un error. En esa misma transacción se cierra su sesión de terminal, si sigue abierta,
     con `motivo_fin = REVOCADA` (V28): el operador vuelve a ingresar con su PIN sin que el administrador
     la libere, y el token de acceso que tenga quien copió la cookie ya no vende. También responde 401 y revoca si la cuenta está desactivada o la sesión
     de terminal ya se cerró; si esa sesión ya venció o la terminal está desactivada, responde 401 sin
     revocar.
   - *Terminal*: la fila guarda su `sesion_terminal_id` y el acceso renovado lleva la misma sesión. Un
     ingreso pendiente (5) no recibe cookie y su token dura como hoy (8 horas, con `nav`): la cookie
     llega al cambiarlo en `/auth/renovar`, ya aprobado y con la cabecera (sin ella, 403). Una sesión
     de terminal tiene una sola familia en toda su vida: repetir el cambio responde 409 (el cliente sale
     con `POST /auth/salir` y el token pendiente, que cierra esa sesión, y vuelve al PIN); si la familia
     se revocó por una cookie copiada, la sesión ya está cerrada y responde 403 (hay que ingresar de
     nuevo); `/auth/renovar` rechaza además a un usuario desactivado.
   - *Qué revoca las cookies*, en la misma transacción del hecho: `POST /auth/salir` (la familia de su
     cookie, y siempre la borra con `Max-Age=0`); cerrar la sesión de terminal (al salir, el administrador
     o al desactivar al usuario o la terminal), rechazar el ingreso y desvincular o reactivar el equipo
     (las de cada sesión cerrada); desactivar al usuario, cambiar su contraseña y que el administrador se
     la restablezca (todas las suyas, también las del panel). Dos hechos no revocan todas de forma
     explícita: desactivar al trabajador (`TrabajadorService.actualizar`) revoca solo las de su sesión de
     terminal abierta, y «Cerrar turno» (`JornadaService.cerrarActual`) no revoca ninguna. Las que quedan
     se rechazan, y su familia se revoca, en la siguiente renovación, que exige la cuenta activa y la
     sesión de terminal abierta.

### 4.3 Venta (guardar primero, emitir después)
En **una sola transacción**:
1. Si el `uuid` ya existe, se devuelve la venta registrada (un doble clic no duplica). Si llegan dos envíos del mismo `uuid` a la vez, un bloqueo
   de transacción sobre el `uuid` (`pg_advisory_xact_lock`) hace que el segundo espere al primero y
   reciba la misma venta (200), no un 409.
2. Se valida: sesión de terminal vigente, caja abierta del operador en esa estación, mangueras
   activas de la estación, precio vigente, datos del cliente según el comprobante y pagos que suman
   el total.
3. **Venta parecida.** Solo si la solicitud trae `confirmaParecida` (`false` o `true`): se calculan las líneas
   (manguera e importe, a 2 decimales) y, después de validar los pagos y
   antes de guardar nada, se busca en la **misma caja** (`turno_caja`) una venta **no anulada** hecha hace
   `grifo.venta.parecida-segundos` (120; `0` lo apaga) o menos, con el mismo conjunto de líneas (sin importar el orden)
   y de pagos (medio y monto). Si la hay y la solicitud trae `confirmaParecida: false`, la API no guarda nada (ni
   despacho, ni correlativo, ni stock, ni caja) y responde **409** con `codigo: VENTA_PARECIDA` y
   `parecida: {ventaId, comprobante, fechaHora, total, haceSegundos}` de la más reciente (`comprobante` es el número
   completo, o nulo si no tiene). Con `confirmaParecida: true` guarda y marca `venta.confirmo_parecida` (V35); si no había
   venta parecida, la marca queda en falso. Un reenvío con el `uuid` de una venta ya guardada se resuelve en el paso 1,
   sin 409. La terminal manda `confirmaParecida: false` en el primer intento, pregunta «¿Es otra venta?» y, si el
   operador confirma, reenvía con el mismo `uuid` y `true`; nunca se impide la venta, solo se pide confirmar.
   `confirmaParecida` es opcional: **sin el campo** (un cliente que no conoce la confirmación, como una terminal abierta
   con el código anterior, las semillas o los bancos de carga) no se busca la parecida: la venta se guarda sin 409 y
   sin marcar (`confirmo_parecida = false`). Un cliente viejo trataría el 409 como rechazo y reintentaría con otro
   `uuid`, y la venta quedaría bloqueada hasta 120 s; la analítica (4.27) reporta esas ventas igual.
4. Se crean los despachos, la venta, su detalle y sus pagos. Si es a crédito, se descuenta el
   disponible del cliente (con bloqueo de fila).
5. Se toma el correlativo de la serie (`UPDATE … RETURNING`, bloquea la fila) y se crea el
   comprobante en `PENDIENTE`.

Después del commit, el emisor intenta enviarlo de inmediato; si el PSE no responde, queda en cola.
La venta nunca espera a SUNAT ni se pierde por una falla del PSE.

**Montos.** El precio incluye IGV. Se vende por galones (total = galones × precio) o por importe
(galones = importe ÷ precio, a 3 decimales). Gravada = total ÷ 1.18 e IGV = total − gravada, ambos
a 2 decimales (tasa configurable).

**Reglas del comprobante** (a confirmar con el contador o el PSE):
- Factura: RUC válido (11 dígitos, dígito verificador) y razón social.
- Boleta: documento opcional; desde S/ 700 (configurable) exige identificar al cliente.
- Crédito: solo clientes registrados, con RUC y disponible suficiente.

**Medios de pago:** efectivo, tarjeta, billetera digital (Yape, Plin) y crédito. Pueden
combinarse; deben sumar exactamente el total y no repetir medio. Si no suman, el 422 lleva además
`codigo: PAGOS_NO_SUMAN` (el precio pudo cambiar entre la cotización y la venta): la terminal reconoce el caso por el
código, no por el texto del mensaje.

**Cotizar.** `POST /ventas/cotizacion` (ADMIN y OPERADOR, con sesión de terminal) recibe los mismos `items` de la venta
y responde `{items: [{mangueraId, productoId, producto, unidad, precio, galones, importe}], total}` con el precio
vigente ahora, las mismas reglas y mensajes (manguera operativa y de la isla de la terminal, «galones o importe, no
ambos», redondeo a cero) y el mismo cálculo (galones a 3 decimales, importe a 2, `HALF_UP`). No guarda nada: ni
despacho, ni stock, ni caja. La terminal lo usa para mostrar el total y para el monto del pago, sin calcular dinero.

**Listar por partes.** `GET /ventas?limite=1..200&antesDe=<cursor>`: con `limite` responde esa cantidad (las más
nuevas primero) y, si quedan más, la cabecera `X-Siguiente` trae el cursor para enviar como `antesDe`; la última
parte no la trae. El cuerpo sigue siendo una lista y, sin `limite`, devuelve todas las del día como siempre.
`antesDe` sin `limite` devuelve todo el resto del día, sin `X-Siguiente`. Sin `fecha`, el día es el del cursor
(hoy o ayer, si la lista quedó abierta pasada la medianoche; otro día es un cursor inválido, 422).

### 4.4 Emisión electrónica (outbox)
| Estado | Significado |
|---|---|
| `PENDIENTE` | Creado con la venta, en cola |
| `ENVIADO` | Tomado por el emisor; si quedó así por una caída, se consulta antes de reenviar |
| `ACEPTADO` / `OBSERVADO` | Válido ante SUNAT. Se guardan hash, QR y enlaces |
| `RECHAZADO` | Inválido; lo revisa el administrador |
| `ANULADO` | Anulado por una nota de crédito aceptada |

- Un job revisa la cola cada pocos segundos. Cada comprobante se toma con
  `FOR UPDATE SKIP LOCKED`, así dos procesos nunca envían el mismo.
- Reintentos con espera creciente (30 s, 1 min, 2 min … hasta 1 h).
- El PSE está detrás de una interfaz `ProveedorElectronico`. Por ahora hay un **simulador** para
  desarrollo y pruebas; el adaptador del PSE real (por ejemplo Nubefact) se agrega cuando se elija
  y se tenga su documentación y cuenta de pruebas.

**Envío directo a SUNAT (SEE-Del Contribuyente, `GRIFO_PSE=sunat`).** Para una empresa no obligada
al OSE (RS 044-2019 solo obliga a principales contribuyentes con ingresos ≥ 300 UIT). Diseño en
`docs/superpowers/specs/2026-11-03-emisor-see-sunat-design.md`; código en `facturacion/sunat/`.
- **Al vender** se arma el XML UBL 2.1 (factura y boleta: `Invoice`; nota: `CreditNote`) y se
  **firma** con el certificado de la empresa (XMLDSig, RSA-SHA256). El hash (`DigestValue`) y el QR
  salen de esa firma, así que el ticket se imprime completo sin esperar a SUNAT. El envío va **en
  segundo plano**: la venta nunca espera a SUNAT ni falla por la firma. Con el simulador nada de esto
  cambia (envío al instante).
- El XML firmado se guarda una vez (`comprobante_archivo`, V18) y **cada reintento envía ese mismo
  archivo**. También se guarda el CDR. Descargas: `GET /comprobantes/{id}/xml` y `/cdr` (ADMIN y DUENO).
- Respuestas: CDR 0 sin notas → ACEPTADO; con notas (4000+) → OBSERVADO; CDR o Fault 1000–3999 →
  RECHAZADO; Fault 0100–0999, HTTP sin SOAP o sin respuesta → sigue en cola. Fault **1033**
  (registrado previamente) → **en duda** (`en_duda_desde`): sigue ENVIADO y vigente para su venta y
  se resuelve consultando el CDR (`getStatusCdr`, `GRIFO_SUNAT_URL_CONSULTA`, solo en producción);
  sin consulta, espera sin reenviarse y aparece en las alertas.
- **Causa de la espera** (`comprobante.causa_espera`, V35): cada intento que no termina en respuesta
  definitiva deja un código fijo de por qué sigue en cola; `ACEPTADO`, `OBSERVADO` y `RECHAZADO` lo limpian.
  `SIN_RESPUESTA` (sin conexión, tiempo agotado o error de red), `SUNAT_NO_ATIENDE` (Fault 0100–0999 o sin
  código, HTTP sin SOAP como el 401 del beta a envíos seguidos, CDR sin código), `SIN_FIRMAR`,
  `FALTAN_DATOS_EMPRESA`, `EN_DUDA` (Fault 1033 o sin servicio de consulta) y `OTRA` (fallo inesperado).
  Nula mientras no se intentó. Medido en el beta el 29/11/26 desde la sede de pruebas E03: de 9 comprobantes, 7
  aceptados («La Factura numero F003-1, ha sido aceptada») y 2 con «Sin respuesta de SUNAT: SUNAT respondió HTTP 401
  sin SOAP» por envíos seguidos, que se clasifican `SUNAT_NO_ATIENDE`.
- Las boletas y sus notas no se consultan (`getStatusCdr` solo atiende facturas y sus notas, por
  confirmar en producción): tras una falla se reenvían con el mismo XML, que el beta acepta.
- Sin certificado válido la API arranca igual, los comprobantes esperan sin firmar y hay alerta. La
  vigencia se revisa en cada firma: si vence con la API encendida, deja de firmar en vez de recibir
  rechazos de SUNAT.
- La firma al vender bloquea la fila del comprobante, así la cola no lo toma a la vez. La espera entre
  reintentos nunca es menor que lo que puede durar un intento (consulta, envío y consulta), y
  "Reintentar" no se acepta mientras el comprobante se está enviando.
- El XML lleva el ubigeo de la empresa y la tasa del IGV configurada (`grifo.facturacion.tasa-igv`).
- Variables: `GRIFO_SUNAT_URL` (beta por defecto), `GRIFO_SUNAT_URL_CONSULTA`, `GRIFO_SUNAT_USUARIO`
  y `GRIFO_SUNAT_CLAVE` (beta: `MODDATOS`), `GRIFO_SUNAT_CERTIFICADO` (ruta del `.p12`, fuera del
  repositorio) y `GRIFO_SUNAT_CERTIFICADO_CLAVE`. Certificado de prueba para el beta:
  `keytool -genkeypair -alias grifo -keyalg RSA -keysize 2048 -storetype PKCS12 -dname "CN=GRIFO PRUEBA"
  -validity 365 -keystore ~/grifo-prueba.p12`.
- Plazos de envío para las alertas: factura y su nota 3 días, boleta y su nota 7 días, contados desde
  el día siguiente a la emisión (`grifo.sunat.plazo-*`).
- **Probado contra el beta real** (03/11/2026, `SunatBetaManualTest`, con `GRIFO_SUNAT_BETA=1`): factura,
  boleta y nota de crédito ACEPTADAS; un **reenvío idéntico** también responde ACEPTADO. El número va
  sin ceros a la izquierda (`B001-4`, archivo `RUC-03-B001-4.zip`). El beta responde **HTTP 401** a
  envíos seguidos (menos de ~3 s entre uno y otro): esos quedan en cola y se reintentan.
- Por ahora toda factura declara forma de pago **Contado**: faltan las cuotas y fechas de pago de
  las facturas a crédito.

### 4.5 Anulación
Solo con **nota de crédito** (tipo 07), hecha por el administrador sobre un comprobante aceptado.
En una transacción: se crea la nota en `PENDIENTE` con su serie (`BC..` para boletas, `FC..` para
facturas), la venta pasa a `ANULADA` y, si fue a crédito, se devuelve el disponible al cliente.
El despacho se conserva: el combustible salió del tanque.

### 4.6 Entrega y cierre de caja (por operador)
- Efectivo esperado = fondo inicial + pagos en efectivo de ventas no anuladas + ingresos − egresos.
- Al terminar el turno el operador **entrega** su caja declarando el efectivo: pasa a `ENTREGADO` y
  ya no vende. Puede abrir otra caja en su siguiente turno.
- El administrador cuenta y la **cierra** (`CERRADO`) con el efectivo contado; la API calcula la
  diferencia contra lo esperado y muestra también lo que declaró el operador. Una caja también
  puede cerrarse sin entrega previa.
- El reporte muestra por operador: ventas, galones, terminales donde trabajó y diferencia.

### 4.7 Reportes (Spring calcula, nadie recibe filas crudas)
`GET /api/v1/reportes/{diario|semanal|mensual}` con `fecha`, `semana` (2026-W43) o `mes` (2026-10),
y `estacionId` opcional. Incluyen: ventas por medio de pago y tipo de comprobante, galones por
producto y manguera, resultados por operador, cierres de caja con diferencias, stock y merma por
tanque, comprobantes pendientes, rechazados y anulados. `ventas.ticketPromedio` es el total entre la
cantidad de ventas, a 2 decimales (`null` si no hubo ventas).

`GET /api/v1/reportes/serie?desde=2026-10-01&hasta=2026-10-31` (y `estacionId` opcional) da, para los
gráficos de la app del dueño, una fila por día y estación **con ventas**: `fecha`, `estacionId`,
`estacionCodigo`, `ventas`, `total` y `volumenes` por unidad. Cuenta solo ventas vigentes, con el día en
hora de Lima, ordenada por fecha y estación, en una sola consulta agrupada; los días sin ventas no vienen.
`desde` y `hasta` son obligatorios, `desde` no puede ser posterior a `hasta` y el rango llega a 92 días como
máximo y los años van de 2000 a 2100: si no, responde 422 con el motivo. Un `estacionId` que no existe responde 404 y
uno inactivo, 422, igual que los reportes diario, semanal y mensual. Los mismos roles que el resto de `/reportes/**`.

`GET /api/v1/reportes/serie/dias` (mismos parámetros y validación) da una fila por día **con ventas** entre todas las
estaciones (o la elegida): `fecha`, `ventas`, `total` y `volumenes` por unidad. Así la app no suma dinero.

`comparacion` suma `volumenesAnterior` (volumen del periodo anterior por unidad, con la forma de `combustible.volumenes`)
y `variacionPorUnidad` (`unidad`, `variacion`: solo para las unidades que también vendió el periodo anterior); gal y m³
nunca se comparan entre sí. `galonesAnterior` y `variacionGalones` siguen igual.

### 4.8 Monitoreo en vivo y control remoto (app del dueño y panel del administrador)
`GET /api/v1/monitoreo/estaciones`: por estación, ventas y galones de hoy por medio de pago y
contra ayer a la misma hora, islas con quién trabaja en cada una y su total, cajas abiertas con la
terminal donde está el operador, cajas por cerrar, tanques, últimas 10 ventas, cola de SUNAT y
alertas. `GET /api/v1/monitoreo/resumen` da el consolidado de todas las estaciones con su detalle.
Se consulta cada 10–15 s. Cada terminal de `terminales[]` trae `ocupantePendiente`: `true` si el ingreso
de su ocupante aún espera la aprobación del administrador (4.2).
Cada venta de `ultimasVentas[]` trae `unidad`: la unidad común de sus productos (`GAL`, `M3`…), o `null` si
la venta mezcla unidades; `galones` es la cantidad total y se rotula con esa unidad.
La consulta de "hoy" suma el detalle solo de las ventas del día (`LEFT JOIN LATERAL` sobre
`ix_venta_detalle_venta`), sin recorrer la historia. Ese índice (V25) es un `CREATE INDEX` simple, que bloquea
las escrituras en `venta_detalle` mientras se construye: en una base con historia, la migración se aplica fuera
del horario de venta.

**Bloqueo remoto:** **solo el dueño** bloquea una estación con un motivo
(`POST /estaciones/{id}/bloqueo`; desde el 03/12/26 al administrador la API le responde 403 y el panel no le
muestra el botón). Mientras dure no se vende ni se abren cajas; las terminales lo
ven en su panel. El dueño también puede cambiar precios desde la app.

**Alertas de los envíos a SUNAT** (`GET /comprobantes/envios`): comprobantes sin enviar desde hace
más de 1 hora, que vencen su plazo en menos de 24 horas, que ya lo vencieron, en duda, sin firmar,
faltan los datos de la empresa, y certificado digital por vencer (30 días) o ausente. El resumen
cuenta además todos los rechazados sin resolver.

`causas` explica por qué están en cola: una fila por causa (`SIN_INTENTAR` para los que aún no tienen
`causa_espera`), de la que más comprobantes tiene a la que menos, con `cantidad`, `desde` (emisión del más antiguo),
`mensaje` (lo que respondió el proveedor en el más reciente, puede ser nulo) y `ejemplo` (su número completo).

**Lo que no hace el sistema:** no lee los surtidores en vivo. El estado de un surtidor es
`DISPONIBLE` o `FUERA_DE_SERVICIO` y su actividad es la del último despacho registrado.

### 4.9 Análisis de IA
1. El cron de `web/ia/` inicia sesión con el usuario de rol `REPORTES` y pide el reporte.
2. Lo envía al modelo pidiendo JSON: resumen, anomalías y alertas. Cada hallazgo cita sus
   **evidencias** (`campo` del reporte y `valor`).
3. Hace `POST /api/v1/analisis-ia`. Spring **recalcula el reporte** y rechaza el análisis si alguna
   evidencia no coincide con el dato real: así una cifra inventada nunca llega al dueño.

### 4.10 Verificación de DNI y RUC
El número bien escrito no basta: SUNAT rechaza la factura a un RUC inexistente o de baja.
1. El operador escribe el documento; `GET /clientes/documento/{numero}` valida el formato y lo
   **verifica**: DNI con RENIEC, RUC con SUNAT, a través de un proveedor de consultas (interfaz
   `ConsultaDocumento`; adaptadores `ConsultaDecolecta` y `ConsultaSimulada`).
2. **Caché**: lo verificado se guarda en `documento_verificado` y no se vuelve a consultar hasta
   que vence (DNI 365 días, RUC 30 días: estado, condición y dirección del RUC cambian). Solo
   cuenta lo verificado por el proveedor activo. Si el proveedor no responde, se usa lo guardado
   aunque haya vencido.
3. Al vender, el comprobante lleva el **nombre y la dirección oficiales**, no lo que escribió el
   operador. No se emite a un documento inexistente ni a un RUC que no esté `ACTIVO`; un RUC
   `NO HABIDO` solo se avisa.
4. **Proveedor caído y documento nunca verificado**: la factura espera (el operador reintenta o
   emite boleta); la boleta sale con el nombre escrito y `cliente_verificacion = PENDIENTE`. Una
   tarea (`grifo.documentos.reintento`, cada 5 min) la verifica después; si el documento no
   existe queda `NO_EXISTE` y el monitoreo lo alerta.
5. Un cliente de crédito solo se registra con un RUC verificado y `ACTIVO`; su razón social y
   dirección fiscal salen de SUNAT.

Configuración: `GRIFO_DOCUMENTOS` (`simulado` o `decolecta`) y `GRIFO_DOCUMENTOS_TOKEN` (solo como
variable de entorno). Datos personales (Ley 29733): del DNI solo se guarda el nombre, y no hay forma
de listar la tabla: solo se consulta un número exacto.

### 4.11 Corregir errores de configuración e historial de cambios
Una isla, surtidor, manguera, tanque o combustible mal registrado se corrige o elimina **solo dentro
de la primera hora** (`creado_en`, plazo `grifo.correccion.plazo`) y **mientras no tenga movimientos**.
Pasado eso, solo se activa o desactiva: así no cambian los reportes, el stock ni los comprobantes.

| Registro | Datos que se corrigen | Movimientos que lo bloquean | Para eliminar, además, sin |
|---|---|---|---|
| Isla | nombre (el código de una isla numerada no cambia) | despachos o lecturas de sus mangueras, asignaciones de personal | mangueras, terminales usadas; solo la última isla agregada (4.1); se lleva sus surtidores vacíos |
| Surtidor | — (código fijo, 4.13) | despachos o lecturas de sus mangueras | mangueras; solo el último de la isla y nunca el S1 |
| Manguera | — (número fijo; el ramal se reasigna siempre, 4.13) | despachos, lecturas de contómetro | — |
| Tanque | código, combustible (si no tiene ramales), capacidad | mediciones, recepciones, alertas, despachos | mangueras conectadas; se lleva sus ramales libres |
| Combustible | código, nombre, unidad | ventas, órdenes de compra, ofertas, movimientos de sus tanques | tanques |

- Se elimina de abajo hacia arriba: manguera → surtidor → isla, y tanque → combustible. El precio
  inicial de un combustible se borra con él.
- Activar o desactivar, el precio y los niveles mínimo y crítico del tanque no tienen límite de tiempo.
- **Historial** (`historial_configuracion`, V10): cada alta, corrección y eliminación guarda quién,
  cuándo y los datos antes y después, en la misma transacción que el cambio. No tiene FK a la
  entidad: el rastro de lo eliminado se conserva. Un cambio sin diferencias no se registra.
- El panel muestra "Corregir o eliminar" solo en lo registrado hace menos de una hora; si la API
  lo rechaza por movimientos, se muestra su motivo.

### 4.12 Asistente de IA (app del dueño) y merma en tres niveles
El dueño pregunta en el chat de la app; responde el servicio `ia/` con un modelo local en Ollama
(`qwen3.5:9b`, en la GPU del servidor). **El modelo nunca calcula cifras**:
1. Elige la consulta (`ventas`, `tanques`, `merma` o fuera de alcance) en JSON con esquema fijo.
2. Los scripts piden los números a la API **con el token del dueño**: ve solo lo que puede ver.
3. La merma se clasifica con reglas fijas (`ia/asistente/merma.py`), con las lecturas del ATG,
   las recepciones y los despachos de cada intervalo entre lecturas:
   - **Pérdida tolerable (verde):** hasta el **0.5 %** del volumen despachado.
   - **Anomalía operativa (amarilla):** una manguera u operario pierde **0.2 puntos** más que el
     resto del tanque en al menos 3 intervalos; o la merma pasa el 0.5 % sin un responsable claro.
   - **Posible fuga o hurto (roja):** el tanque pierde volumen en intervalos **sin ventas ni
     recepciones** (por ejemplo, de madrugada).
4. El modelo redacta con esos datos y **cada número de la respuesta se verifica** contra ellos; si
   uno no coincide, o si el modelo no está disponible, se responde una plantilla armada en código.

**Cómo se nombra el periodo y la comparación (03/12/26).** Un día cualquiera se escribe «del 03/11/2026» (no «de el»),
en todas las consultas. En ventas, la comparación con el periodo anterior dice contra qué día, cuánto vendió ese día y
si subió o bajó: «Frente al 02/11/2026 (S/ 16,480.55): subió 6.50 %». Las tres cifras vienen de `comparacion` del
reporte (`periodoAnterior`, `totalAnterior`, `variacionTotal`); el asistente no calcula ninguna, solo pone el signo en
palabras. Una semana o un mes se nombran «el periodo anterior». Comparar dos fechas elegidas por la persona todavía no
existe: el asistente compara cada periodo solo con el inmediato anterior.

Consulta `envios_sunat` (dueño y administrador): comprobantes en cola, en duda, por vencer su plazo
y rechazados con su motivo, el certificado, o el estado de uno por su número ("¿por qué rechazaron la
F001-312?"), desde `GET /comprobantes/envios` y `GET /comprobantes?numero=`.

Consulta `precios` (dueño y administrador): si la próxima lista de Petroperú va a subir o bajar y por qué, las alertas
de precios (por qué se retuvo un precio, saltos, fuentes sin datos) y los precios vigentes. Lee
`GET /api/v1/precios/panorama` (4.17) —con el token de quien pregunta, de la misma URL que las demás consultas o, si
se define `IA_CENTRO_URL`, de la puerta del dueño del centro, porque la API de una sede no lo tiene— y
`GET /api/v1/productos`. Todas las cifras (variaciones, acierto, rango) las calcula ms-precios y **la respuesta es
siempre la plantilla** (`solo_plantilla`): la verificación compara números sueltos y dejaría pasar «subió 6 %» con un
+6.1 % real, así que el modelo no redacta cifras de precios. En el centro (`IA_SEDES`) esta consulta no exige nombrar
una sede, siempre que `IA_CENTRO_URL` esté definida (el panorama es de la empresa y se omiten los precios vigentes);
con sede se agregan los precios vigentes de esa sede. Sin historial suficiente la respuesta no trae
porcentaje («Aún sin historial suficiente»). Si el panorama no está disponible (`disponible=false`, 404, 501–504 o sin
conexión) responde solo con la plantilla «El servicio de precios no está disponible ahora.»; un 401 o 403 se
propaga como en las demás consultas.

Consulta `quiebre_de_stock` (dueño y administrador, 27/11/26): cuándo llegará cada tanque a su nivel mínimo. El stock
y el mínimo salen de la API (`GET /tanques/stock` y `GET /tanques`); el consumo esperado de los próximos 30 días, de la
analítica de la sede (`GET /analitica/v1/pronostico/consumo?dias=30`, 4.16, en `IA_ANALITICA_URL` con el token de
quien pregunta). **La fecha se calcula en código, con Decimal:** al stock se le resta el consumo pronosticado día a día
y el primer día en que lo que queda toca el mínimo es la fecha («hoy», «mañana» o «en N días, el DD/MM»). Cada tanque
queda en uno de cuatro estados, en este orden de urgencia: ya bajo el mínimo, llega al mínimo (por días), más de 30
días, sin datos suficientes (menos de 14 días de historia). La respuesta dice que es una estimación, el consumo
diario esperado, el método (árboles de decisión o promedio) y el error medido en los 28 días que el modelo no vio. Con
más de un tanque responde la plantilla sin redactar (la verificación no sabe de qué tanque es cada número). Sin
`IA_ANALITICA_URL`, con la analítica caída (404, 5xx, sin conexión) responde «El pronóstico no está disponible
ahora.»; un 401 o 403 se propaga. Sin modelo, «cuándo se acaba», «cuántos días me dura», «cuándo pedir», «quedarme
sin», «quiebre» o «pronóstico de consumo» eligen esta consulta antes que cualquier otra.

**En el centro (`IA_SEDES`, 27/11/26): el quiebre de stock de toda la empresa.** Ahí la consulta no pide el stock a
ninguna sede: todo sale de la copia del centro (4.21). Con `IA_ANALITICA_URL` apuntando a la analítica del centro y el
token del dueño, lee `GET /analitica/v1/pronostico/tanques` (stock y mínimo que envió cada sede, 4.16) y
`GET /analitica/v1/pronostico/consumo?dias=30`, y de `ms-central` `GET /api/v1/sedes` (nombre y último latido de cada
sede). **Sin nombrar una sede responde todos los tanques de la empresa**, agrupados por sede; primero la sede con el
tanque más urgente y, dentro de cada una, el mismo orden de urgencia. **Con una sede** («…en la sede norte») responde
solo esa, pidiendo solo sus datos (`estacionId` = id de la sede). El cálculo de la fecha es el mismo de una sede y la
respuesta es siempre la plantilla. Casos propios del centro:

- **Sede callada.** Si el último latido de una sede tiene más de una hora, sus datos pueden estar atrasados y la
  respuesta lo dice: «Sede Norte (E02; datos hasta el 27/11 a las 14:30)». Se mide por el latido y no por la hora del
  stock (`stock_en`), porque el stock solo se vuelve a enviar cuando cambia: de madrugada, sin ventas, una sede al
  día tendría un `stock_en` viejo. Sin latido registrado, con una hora que no se entiende o más de 5 minutos en el
  futuro, lo dice sin dar una hora. Una sede en línea con la bandeja de salida atrasada no lleva aviso.
- **Tanque sin stock o sin nivel mínimo en el centro** (aún no llegó, o no es un número): «su stock o su nivel mínimo
  aún no llegó al centro», sin pronóstico. Una fila mal formada de la copia no tumba la respuesta de las demás.
- **Sede sin tanques en la copia:** se nombra al final («el centro aún no tiene sus tanques»). Las sedes dadas de baja
  y las que no están en `IA_SEDES` no aparecen. Si la pregunta habla de una sede que no se reconoce, responde de toda
  la empresa. Tras una respuesta de toda la empresa, una pregunta corta con sede se vuelve a elegir con la memoria
  (no se toma como «la sede que faltaba», que es solo para el aviso «dime de cuál»).
- **Historia.** El consumo sale de `analitica.despacho_de_tanque` del centro (4.21): una sede cuyas ventas anteriores
  a V34 no se reenviaron tiene menos historia en el centro que en su propia analítica, y con menos de 14 días sale
  «sin historia suficiente».
- **Espera.** La primera consulta del día entrena el pronóstico de cada tanque en la analítica (medido en la demo: 7 s
  para 16 tanques con un año de historia; después sale del caché de ese proceso). Por eso la llamada al pronóstico
  espera `IA_TIEMPO_PRONOSTICO` (25 s) y no los 10 s de las demás; la analítica corta a los 30 s.
- Sin `IA_ANALITICA_URL` o `IA_CENTRO_URL`, o con la analítica o `ms-central` caídos, «El pronóstico no está
  disponible ahora.». Nombrando una sede, antes se comprueba el token contra esa sede, como en las demás consultas:
  si esa sede no responde, la pregunta falla aunque la copia esté en el centro.

Consulta `equipamiento` (dueño y administrador, 27/11/26): cómo está armada la playa. El asistente arma un **árbol de
conocimiento** de la sede (`ia/asistente/conocimiento.py`) con el token de quien pregunta, desde `GET /islas`,
`GET /tanques` y `GET /tanques/stock`: estación → isla → surtidor → manguera, y estación → tanque → ramal, con la
manguera unida a su ramal. La elección trae además `elemento`: el código de una pieza (`M-8-6`, `S2-I6`, `I-03`,
`P-R-2`, el código de un tanque) o su descripción («manguera 7 de la isla 1», «isla 2»); `null` es el resumen de la
sede. La respuesta lleva **solo esa pieza**: sus datos, su camino (para una manguera, isla → surtidor → manguera →
ramal → tanque → combustible), lo que contiene directamente y las reglas de su tipo (4.1 y 4.13, por ejemplo «Sus
mangueras toman los números 7 a 12 de la isla»). El árbol nunca se envía entero al modelo. Una pieza que no existe
responde «No encuentro «…» en esta sede» sin redactar: buscar nunca devuelve otra parecida (`M-1-11` no es `M-11-1`).
Sin modelo, un código de la playa o una pieza descrita con su isla eligen esta consulta antes que cualquier otra;
«isla 2» a secas o «cuántas mangueras hay», solo si la pregunta no es de ventas ni de merma. En el centro exige nombrar
la sede, como las demás.

- **Su verificación es más estricta** (`verificacion.piezas_no_respaldadas`): aquí casi todo son códigos y conteos
  pequeños, y la regla general dejaría pasar «tiene 7 mangueras» por el 7 de `M-7-1`. Cada código citado debe estar
  tal cual en los datos; los números se comparan después de quitar los códigos; y una regla solo respalda sus números
  si se cita entera. Los números de la pregunta no respaldan nada.
- **Sin modelo, las palabras clave eligen `equipamiento` al final:** después del personal, SUNAT y precios, y solo si
  la pregunta no trae palabras de ventas, merma, niveles o personal. «Cuánto vendió la M-1-1» es de ventas; «robo en la
  isla 2», de merma; «cuántos tanques están en nivel crítico», de tanques.
- **Un tanque también se encuentra por su combustible** («el tanque de Premium») si hay uno solo con ese combustible;
  «la sede», «la playa» o «el grifo» son el resumen.
- **Una API con varias estaciones** (sin modo celda) tiene un árbol por estación: una pieza que existe en una sola se
  responde nombrando la estación; si existe en varias (cada estación tiene su `M-1-1`) lo dice y no elige una; el
  resumen es por estación.

Consulta `terminales` (solo administrador, 03/12/26): cómo están las terminales de la sede **ahora** («¿hay alguna
terminal abierta?», «¿qué terminales están activas?», «¿quién está trabajando ahora?»). El periodo no aplica.
- **El estado sale de `GET /terminales`** (4.1, 4.2): cada terminal con `activo`, `activada` y su `ocupante` (nombre,
  `desde`, `pendiente`). Cada terminal cae en un solo grupo: **desactivada** (`activo` falso), **con un ingreso por
  aprobar** (ocupante `pendiente`: todavía no trabaja), **con un operador trabajando** (ocupante aprobado; se dice
  quién, en qué terminal e isla y desde cuándo), **sin equipo activado** (`activada` falso) o **libre**. «Activas» son
  todas menos las desactivadas.
- **Lo que vendió hoy cada operador que trabaja ahora** sale de `operadores[]` del reporte diario de hoy
  (`GET /reportes/diario?fecha=`, 4.7), cruzado por su usuario: número de ventas y total, ya calculados por la API. El
  asistente no suma nada. El reporte solo trae a quien vendió: de quien no está se dice «sin ventas hoy». Quien vendió
  hoy y ya no está en una terminal no aparece.
- **Sin nadie trabajando lo dice** («Ahora no hay ninguna terminal con un operador trabajando.») y da igual los conteos.
- **Siempre responde la plantilla**, sin redacción del modelo: los códigos de terminal y las horas respaldarían
  cualquier conteo pequeño inventado.
- **Sin modelo, las palabras clave** la eligen con «terminal» más una palabra de estado («abierta», «activas»,
  «ocupadas», «libres»), «¿qué/cuántas terminales…?» o «¿quién está trabajando ahora?», después de las consultas con un
  operador nombrado y solo si la pregunta es de hoy. «¿Cuánto vendió la terminal 11?» sigue siendo `ventas`.
- **El dueño no la recibe todavía.** Las dos rutas también las lee el DUEÑO, pero la consulta dice quién trabaja, como
  las demás del personal (4.14), y no se ha probado con su token del centro contra una sede.

**Qué modelo responde (27/11/26).** El asistente habla con el modelo a través de `ia/asistente/proveedores.py`. Sin más
configuración es el modelo local de Ollama (`OLLAMA_URL`, `IA_MODELO`). Con `IA_NUBE_URL`, `IA_NUBE_CLAVE` e
`IA_NUBE_MODELO` definidos —un proveedor compatible con la API de OpenAI, por ejemplo Groq con
`https://api.groq.com/openai/v1` y `openai/gpt-oss-120b`— **la nube es el modelo principal y el local queda de
respaldo**: si la nube no contesta en `IA_NUBE_TIEMPO` segundos (20 por defecto), devuelve un error (429 por cuota, 401
o 403 por clave, 5xx), o responde vacío o con otro formato, la misma pregunta va al local; si tampoco responde, sale la
plantilla. Para elegir la consulta se pide a la nube JSON con el esquema; si el modelo no admite esquemas (400) se
reintenta pidiendo JSON simple. La elección se valida siempre (un objeto, consulta y periodo conocidos, textos donde
van textos): si la de la nube no vale se le pregunta al modelo local y, si tampoco, se decide por palabras clave. Tras
un fallo, la nube no se vuelve a llamar durante `IA_NUBE_PAUSA` segundos (60): cada pregunta habla dos veces con el
modelo y, sin esa pausa, una nube colgada sumaría su espera dos veces y la entrada (90 s) cortaría la respuesta. Nada de la verificación cambia: toda redacción,
venga de donde venga, pasa por `verificacion.py`.

- `POST /asistente/preguntar` devuelve además `modelo`: el nombre del modelo que redactó la respuesta, o `null` si es
  una plantilla. `GET /asistente/salud` devuelve `modelo` (el principal) y `respaldo` (`null` sin nube).
- **Privacidad:** con la nube, cada pregunta y los datos con que se redacta (ventas, stock, merma, personal) salen a
  ese proveedor. La clave vive solo en el `.env` de cada máquina; ni la clave ni el texto de la pregunta se registran.
- **Medir un modelo:** `ia/evaluacion/` tiene un banco de preguntas con la consulta correcta de cada una.
  `python -m evaluacion.evaluar --redactar --salida evaluacion/resultados/<fecha>-<modelo>.md` (desde `ia/`) mide
  cuántas veces el modelo configurado elige bien la consulta y el periodo, cuántas redacciones se descartan por cifras
  sin respaldo y cuánto tarda. No corre en el CI: habla con el modelo de verdad.

Mientras no haya ATG real, las lecturas las genera un simulador del despliegue (fuera del repo).
Esta sección reemplaza el proceso programado de `web/ia/` previsto en 4.9.

**Conversación, memoria y sedes por nombre (27/11/26).** El asistente dejó de responder como un formulario, con la
misma regla de siempre por encima de todo: **ninguna cifra llega a la persona sin salir de una consulta hecha en ese
mismo turno.**

- **Consulta `conversacion`** (`ia/asistente/conversacion.py`): un saludo, un «gracias», una despedida, un «ok» o
  «¿qué puedes hacer?». En ese turno no se consultó nada, así que el modelo tiene muy poco margen: **solo redacta el
  saludo, el agradecimiento o la despedida**, con el nombre de pila de quien pregunta (`nombre` de `/auth/yo`; si la
  API solo devuelve el usuario, saluda sin nombre) y el momento del día. Su texto se entrega solo si **no trae ninguna
  cifra** (ni dígitos ni números en palabras, tampoco «un par», «varios» o «la mitad»), **no nombra nada del grifo**
  (ventas, tanques, precios, personal, sedes…), **no dice cómo va nada ni promete nada** («todo en orden», «yo me
  encargo») y no pasa de 400 caracteres. Lo que el asistente puede contar lo agrega el código detrás del saludo. Todo
  lo demás («¿qué puedes hacer?», «ok», una charla que no es ninguna de esas), una redacción que no pasa o la falta de
  modelo: la plantilla. «Hola, ¿cuánto se vendió hoy?» no es conversación: es `ventas`.
- **Fuera de alcance** sigue existiendo para lo que no es del grifo, dicho por el nombre y con los temas que sí responde.
- **Tono:** al redactar una consulta el modelo recibe `NOMBRE` y puede dirigirse a la persona una vez. La verificación
  cifra por cifra no cambió.
- **Estructura siempre (27/11/26).** Toda respuesta trae `bloques`: una lista de
  `{titulo, grupos: [{titulo | null, renglones: [texto]}], nota | null}` que arma **el código** con los mismos datos
  de la plantilla, un renglón por tanque, persona, comprobante o día, agrupados cuando hay un eje natural (el horario
  de un día por turno, el quiebre de stock por tanque y, en el centro, un bloque por sede). El panel y la app pintan
  esos bloques; `respuesta` sigue siendo el texto de siempre para un cliente sin actualizar. Si redactó el modelo, su
  frase —una sola oración, verificada como siempre— va además en `resumen` y se pinta sobre los bloques; si no pasa la verificación no
  hay resumen y los bloques salen igual. Un saludo, un aviso o «fuera de alcance» también llevan un bloque (el texto
  como título y, si enumera lo que el asistente puede contar, un renglón por tema). En el centro el título del primer
  bloque dice la sede («Sede Norte (E02) · Ventas de hoy»).
- **«Mañana» es un día y lo calcula el código.** Si la pregunta dice «mañana» como día («¿quién trabaja mañana?»,
  «horario de mañana»; no «en la mañana», «esta mañana», «turno de mañana», «¿quién está de mañana?» ni «cada
  mañana»), el periodo pasa a ser la fecha de mañana («pasado mañana», dos días). No pisa una semana, un mes, una
  quincena ni una fecha concreta ya elegida, ni una pregunta que también dice «hoy» o «ayer». De un día que aún no
  llega solo responden las consultas que miran adelante (horario, quiebre de stock) o no dependen del día; ventas,
  merma, anomalías y las de un operador contestan «Todavía no hay datos de mañana» (como aviso, sin la marca de datos
  del sistema). «¿Quién trabaja mañana?» responde el **horario** aunque se haya elegido la asistencia o no se haya
  reconocido la pregunta (por ejemplo, sin modelo): quién trabaja un día que viene lo dice la programación.
- **Horario de un día.** Preguntar por un día sin nombrar a nadie responde **solo ese día**, agrupado por turno y con
  quienes descansan al final (mañana, tarde y noche en ese orden; si nadie tiene turno, dice que no hay turno
  programado en vez de «descansan todos»). Con una persona nombrada sigue siendo su semana desde ese día; «esta semana» es la semana.
- **Historial guardado en la máquina (27/11/26).** Cada pregunta respondida y su respuesta quedan en un archivo
  SQLite del asistente (`IA_HISTORIAL`, `/datos/historial.db` sobre el volumen `ia_datos` de la máquina de la sede o,
  en el centro, del borde): la conversación sigue ahí al actualizar la página, al reiniciar y tras un despliegue.
  - **De quién es.** La identidad sale de `/auth/yo` con el token de quien pregunta (en el centro, de `ms-central`),
    nunca de un parámetro: rol y usuario. Cada persona lee y borra solo lo suyo.
  - **Rutas.** `GET /api/v1/asistente/historial?antes=&limite=` devuelve `{turnos, hayMas}`, del turno más viejo al
    más nuevo (50 por página, 100 como máximo; `antes` = `id` del más viejo ya cargado). Cada turno:
    `{id, cuando, pregunta, inicio, respuesta}`, con la respuesta tal como se entregó (texto, `bloques`, `resumen`,
    `contexto`…) menos `datos`. `DELETE /api/v1/asistente/historial` borra el de quien llama (`{borrados}`). Los mismos
    roles que el asistente. `POST /preguntar` devuelve además `turnoId` (o `null` si no se guardó) y acepta
    `nueva: true` en la primera pregunta tras «Nueva conversación», que queda marcada como `inicio`.
  - **Qué se guarda.** Solo lo respondido (un error no). Se conservan los últimos 500 turnos por persona, sin contar
    las novedades (4.28), que llevan su propio tope de 200: ni las novedades expulsan la conversación ni al revés. La
    respuesta guardada incluye `gesto` (toda respuesta de `/preguntar` lleva `gesto: "tranquilo"`; avisos y novedades,
    el suyo) y `novedad` y `propio` cuando los trae. Un mensaje guardado sin `gesto` (un aviso de antes del 29/11/26)
    se lee como `tranquilo`.
  - **Para qué no se usa.** El asistente no lee este archivo para elegir ni para redactar: la memoria de seguimiento
    sigue siendo el `historial` que reenvía el cliente, que al abrir la reconstruye con los turnos posteriores al
    último `inicio`.
  - **Si falla.** Sin `IA_HISTORIAL`, o si el archivo no se puede abrir o escribir, la pregunta se responde igual, el
    turno no se guarda y queda en el registro.
  - **Límites.** El de cada sede y el del centro son independientes. El del centro vive en una sola máquina (borde).
    `despliegue/scripts/respaldo.sh` guarda una copia cifrada de cada uno (`python -m asistente.historial`). nginx
    atiende esta ruta y `POST /asistente/novedades/revisar` con el límite general, no con el de las preguntas.
- **Memoria solo para elegir.** Cada respuesta trae `contexto` (consulta, periodo, fecha, trabajador, elemento,
  comprobante y sede: lo elegido, sin cifras ni el texto de la respuesta). El cliente guarda los últimos 4 turnos y
  los reenvía en `historial` junto a la pregunta de cada uno. El asistente los usa **solo en el paso de elegir**
  («¿y ayer?» tras las ventas de hoy → ventas de ayer); el paso de redactar recibe únicamente los datos recién
  consultados, así que no puede repetir una cifra vieja. El historial viene del cliente y no se confía en él: solo
  cuentan los turnos de una consulta con datos que el rol tiene (la charla no ocupa sitio), quedan los últimos 4, los
  textos largos se recortan en vez de rechazarse, y un periodo, una fecha o una sede que no estén en las listas se
  descartan. Sin modelo, solo un «¿y…?» o un periodo suelto («ayer») repiten la consulta anterior; un «ok» no. Sin historial, el modelo recibe la pregunta tal cual. El servidor no guarda
  nada. Si la memoria hace elegir mal, el resultado es un dato real de otra consulta, nunca uno inventado.
- **Sedes por nombre** (solo en el centro, `ia/asistente/sedes.py`): los nombres salen de `GET /api/v1/sedes` del
  centro (se recuerdan 5 minutos). «Sede Norte», «en norte» o «E02» nombran la misma sede, sin tildes ni mayúsculas y
  siempre por palabras completas («sur» no está en «surtidor»). Una pregunta de seguimiento sin sede usa la del turno
  anterior, pero **solo si la pregunta no habla de sedes**: «la otra», «en total», una sede que no existe o mal escrita
  piden elegir, antes que responder de la que no era. «Todas las sedes» o «toda la empresa» la sueltan; dos sedes
  nombradas piden elegir, diciendo los nombres. El aviso «dime de cuál» guarda la pregunta pendiente en su `contexto`:
  si la persona contesta solo «Sede Norte», se le responde esa pregunta. Con `IA_SEDES` hace falta `IA_CENTRO_URL`.
  La respuesta con datos empieza por la sede («Sede Norte (E02). …») y trae `sedeNombre`.
- **Medido** con el modelo local (`ia/evaluacion/resultados/2026-11-27-conversacion-qwen3.5-9b.md`): 94 de 96 en
  elegir la consulta. Los 70 casos anteriores siguen en 68 de 70 (los mismos dos fallos), los 13 saludos y charlas
  nuevos en 13 de 13 y las 13 preguntas de seguimiento en 13 de 13.

### 4.13 Ramales, surtidores y mangueras numerados (V15)
La playa se modela como está construida: **isla → surtidor → mangueras → ramal → tanque**. Surtidores
y mangueras son **posiciones**, no equipos: si se cambia o reemplaza un surtidor, el nuevo adopta su
código, los de sus mangueras y sus ramales; en el sistema no se hace nada. Ningún código cambia ni se
reutiliza.

- **Ramal:** salida física de un tanque; alimenta a lo sumo una manguera activa. Código
  `<letra>-R-<n>`: la letra es la del combustible (`producto.letra_ramal`: Premium `P`, Regular `R`,
  GLP `G`, GNV `N`; obligatoria y única al crear un combustible) y `n` es correlativo por combustible
  en la estación aunque haya varios tanques (tanque 1 → `P-R-1..3`, tanque 2 → `P-R-4..5`). El tanque
  declara sus ramales al crearse (1 a 12); la cantidad solo sube (`ramales` en `PUT /tanques/{id}`,
  toma los siguientes números). Para quitar uno se retira un ramal libre
  (`DELETE /tanques/{id}/ramales/{ramalId}`): queda inactivo y su número no se reutiliza. No se cambia
  el combustible de un tanque con ramales ni se desactiva uno que alimenta mangueras activas.
- **Surtidor:** `S<n>-I<isla>` (`S2-I6`), correlativo en la isla, de 1 a 9. Toda isla nace con `S1`
  (también las de «Agregar isla»); `POST /islas/{id}/surtidores` sin cuerpo agrega el siguiente.
- **Manguera:** `M-<número>-<isla>`. Cada surtidor reserva 6 números de la isla: `S1` → 1–6, `S2` →
  7–12…; una manguera nueva toma el primer número libre del bloque de su surtidor (los de mangueras
  desactivadas no se reutilizan) y no cambia de surtidor. Se crea con `{ramalId}` de un ramal libre,
  activo y de la estación.
- **Reasignar:** por mantenimiento o reconexión, `PUT .../mangueras/{id} {ramalId, activo}` se permite
  **siempre**, aunque la manguera tenga ventas (excepción a 4.11). Conserva su código; si cambia el
  combustible, vende al precio del nuevo. Queda en el historial («Manguera M-8-6 reasignada de R-R-1 a
  P-R-2»). No hay paso de contómetro: son cambios poco comunes y coordinados.
- **Tanque en cada despacho** (`despacho.tanque_id`): el del ramal de la manguera al venderse. Stock,
  merma, reportes y el panel de la terminal usan ese tanque, así que reasignar no cambia el pasado.
- V15 numeró lo existente sin fusionar nada: surtidores por isla en orden de registro, mangueras en el
  bloque de su surtidor y un ramal por manguera en orden de tanque; falla si un surtidor tuviera más
  de 6 mangueras. La merma por ciclo de tanque (del lleno al mínimo) queda para un proyecto posterior.

### 4.14 Turnos programados, jornadas y horas del personal (V16)
El pago de quincena o de mes sale de datos exactos: a qué hora empezó y terminó cada trabajador su
turno, contra el turno que le tocaba. Todo lo calcula la API; el panel y el asistente solo muestran.

- **Programación** (`programacion_turno`, única por trabajador y fecha): el administrador asigna a cada
  trabajador Mañana (06–14), Tarde (14–22), Noche (22–06) o descanso, día por día
  (`PUT /programacion {trabajadorId, fecha, turnoId|null}`), y copia una semana a la siguiente
  (`POST /programacion/copiar-semana {desde}`, un lunes). No se cambia un día con jornada. Un día
  pasado sin jornada (por ejemplo una falta justificada) se cambia solo con `motivo`, y queda en el
  historial de cambios como entidad `PROGRAMA` (V17; solo el administrador lo ve, con `entidad=PROGRAMA`).
  Los turnos de la cuadrícula los da `GET /programacion/turnos`. El personal con horario son las cuentas OPERADOR activas con trabajador activo. La fecha
  de un turno Noche es la del día en que empieza.
- **Jornada** (tabla `asistencia`): un turno trabajado. Se guarda por trabajador (la persona).
  1. *Abrir*: al iniciar sesión un OPERADOR con trabajador (PIN o contraseña, aunque el ingreso quede
     pendiente) se abre su jornada si no tiene una abierta. Toma el turno programado de ayer o de
     hoy cuya ventana contiene la hora (desde 2 h antes del inicio hasta el fin) y que aún no tiene
     jornada; si caben dos, el de inicio más cercano a la entrada. Si no hay, es **no programada** con
     el turno de la hora: todo lo trabajado es extra.
     Si ya tiene una abierta (volvió a entrar o cambió de terminal), la sesión se le suma
     (`sesion_terminal.asistencia_id`). Un ADMIN en una terminal no abre jornada.
  2. *Cerrar*: «Cerrar turno» en la terminal (`POST /jornadas/actual/cierre`) cierra la sesión
     (`SALIDA`) y la jornada (`cierre = TRABAJADOR`). «Salir» no cierra la jornada. Para volver a
     trabajar se abre una jornada nueva.
  3. *Minutos* (`CalculoDeJornada`, exactos y truncados): **trabajado** = suma de las sesiones (una
     abierta cuenta hasta ahora o hasta que vence su token; un ingreso que terminó sin que el
     administrador lo aprobara no cuenta); **extra** = lo trabajado fuera del turno
     programado; **tardanza** = si la primera entrada llega más de 15 min tarde, todos los minutos
     desde el inicio (20 tarde = 20 de tardanza); **falta** = minutos programados no trabajados, sin
     contar los que caen dentro de la tolerancia. Se guardan al cerrar y al corregir; las jornadas
     abiertas se calculan hasta ahora al consultarlas (la actual, el resumen, la ficha y el asistente),
     y en ellas la falta solo cuenta el turno hasta ahora: lo que aún no llega no se faltó.
  4. *Ingreso rechazado* por el administrador (4.2): esa sesión sale de la jornada; si no tenía otra,
     la jornada se descarta.
  5. *Turno olvidado*: cada minuto (`CierreAutomaticoDeJornadas`, `grifo.jornadas.cierre.activo`) se
     cierra sola (`SIN_CIERRE`) la jornada sin sesiones vigentes 2 h después del fin programado (si no
     era programada, del fin del turno de su hora o de su última sesión, lo que sea más tarde); la
     salida es el fin de la última sesión y las abiertas se cierran `VENCIDA`. Cada jornada va en su
     propia transacción, en el mismo orden de bloqueo que un ingreso (cuenta, sesión, jornada); si la
     cuenta está entrando en ese momento, se salta (`SKIP LOCKED`) y ese ingreso la revisa. Dos
     ingresos a la vez de la misma cuenta se atienden uno tras otro: entra uno y el otro recibe el 403.
  6. *Corrección* (`PUT /jornadas/{id} {entrada, salida, motivo}`, ADMIN): el motivo es obligatorio;
     quedan `cerrada_por`, `motivo_correccion` y `cierre = ADMINISTRADOR`. Las sesiones se recortan a
     ese rango y la primera y la última se estiran hasta él; los minutos se recalculan. No se corrige
     una jornada con una sesión vigente ni con una salida futura.
- **Terminal**: `GET /jornadas/actual` (OPERADOR; 404 si no tiene jornada) devuelve la jornada con
  `segundosTrabajados` y la hora del servidor; la barra muestra la entrada, el turno («turno hasta las
  14:00» y, pasado el fin, «extra desde las 14:00»), la tardanza y un contador que corre cada segundo,
  y el botón «Cerrar turno» con confirmación. Mientras la terminal está abierta, su refresco renueva el
  token cuando le quedan menos de 15 minutos (`/auth/renovar`): un turno largo no obliga a volver a
  entrar. Si al «Salir» no hay conexión con la API, el operador sigue dentro y se le pide reintentar
  (si no, su cuenta quedaría ocupada hasta que venza).
- **Resumen por período** (`GET /personal/resumen?desde&hasta`, por defecto la quincena actual: 1–15
  o 16–fin de mes; hasta 93 días): por trabajador, días programados, trabajados y faltados; minutos
  programados (de los turnos terminados y, del que está en curso, hasta ahora), trabajados, extra, en falta (un día faltado suma todos
  sus minutos), de tardanza; tardanzas; promedio por día trabajado, y **calificación**: `DESTACADO`
  (0 faltas, 0 tardanzas y trabajado ≥ programado), `CON_OBSERVACIONES` (hasta 1 falta y hasta 2
  tardanzas), `EN_RIESGO` (más). Un día programado sin jornada es falta solo cuando ya terminó su
  turno y si ninguna jornada le corresponde: la de ese turno, o una no programada que se cruza con su
  horario (otra jornada del mismo día fuera del turno no la oculta).
  `GET /personal/{trabajadorId}/jornadas?desde&hasta` lista sus jornadas.
- **Anomalías** (`GET /personal/anomalias?desde&hasta`): `SIN_CIERRE`, `JORNADA_LARGA` (más de 16 h),
  `DESCANSO_CORTO` (menos de 8 h desde la jornada anterior, aunque sea del día previo al período),
  `NO_PROGRAMADA` y `SESION_DOBLE`
  (de `ingreso_rechazado`, que se escribe en una transacción propia tras el rechazo).
- **Panel** (solo ADMIN): Personal con el estado de hoy y la calificación de la quincena (los
  administrativos aparecen sin control de horas), ficha de cada trabajador (datos, horario de 7 días,
  resumen y jornadas del período con «Corregir»), Programación semanal con «Copiar semana anterior»,
  Anomalías y CSV del resumen. El dueño no ve nada de esto (403).
- **Asistente del administrador** (servicio `ia/`, página «Asistente» del panel, que reenvía la
  pregunta a `IA_URL` con el token de la sesión): el mismo método de 4.12, con tres consultas más solo
  para ADMIN: `horario` (programación), `asistencia` (el resumen por período, también por persona) y
  `anomalias`. Período `quincena` además de hoy, ayer, semana y mes. El esquema de elección depende
  del rol: el dueño no puede elegir estas consultas y la API igual le responde 403. Las duraciones se
  verifican enteras, también escritas en palabras («1 hora y 35 minutos» debe ser una duración de los
  datos); si una cifra no cuadra, responde la plantilla. Nunca responde de otra persona: si el nombre no coincide con nadie lo dice, y con
  cifras de varias personas responde la plantilla sin redactar. Solo consulta: no programa, no
  corrige ni cierra nada.
  - **`ventas_operador`** (también solo ADMIN): las ventas de un operador nombrado, leídas de
    `GET /ventas?fecha=` día por día. Da su **última venta** con fecha y hora, terminal, combustible y
    cantidad, importe, medio de pago, comprobante y si está anulada, y sus ventas del período
    (cantidad, total, volumen y medios de pago; las anuladas no suman). Si no vendió en el período,
    busca la última hasta 31 días atrás. Si el nombre coincide con más de un operador pide precisar,
    sin nombre pregunta de quién, y sin ventas lo dice con el rango revisado.
  - **`sesiones_operador`** (también solo ADMIN): los inicios de sesión de un operador nombrado,
    leídos de `GET /terminales/sesiones?fecha=` día por día. Da su **último inicio de sesión** con
    fecha y hora, terminal e isla, si el ingreso está aprobado, pendiente o rechazado (con el motivo),
    y si sigue abierta o cuándo y cómo terminó; y cuántas sesiones inició en el período y en qué
    terminales. Si no inició sesión en el período, busca la última hasta 31 días atrás, con las
    mismas reglas de nombre que `ventas_operador`.

### 4.15 Líneas de crédito para empresas clientes (V19 a V21)
Diseño en `docs/superpowers/specs/2026-11-06-lineas-de-credito-design.md` y, para el contado y los
pendientes, `docs/superpowers/specs/2026-11-07-credito-contado-y-pendientes-design.md`; código en
`api/.../credito/`.

- **Línea:** el administrador asigna a una empresa (por su RUC) un límite. Toda la flota consume hasta
  agotarlo; el disponible baja en tiempo real. Estados: `ACTIVA`, `SUSPENDIDA` (temporal, manual o por
  falta de pago) y `DESHABILITADA`, con motivo e historial (`POST /clientes/{id}/linea`).
- **Mes calendario:** la deuda de cada mes (día 1 00:00 al último día, hora de Lima) sale del libro
  `movimiento_credito` (saldo inicial, consumo, anulación, pago, anulación de pago). Estado del mes:
  `PENDIENTE`, `PARCIAL` o `PAGADO`. Una línea nueva entra en el mes en curso.
- **Corte:** al terminar el día 1 (desde el día 2) una tarea suspende, por el sistema, toda línea activa
  que deba algo de meses anteriores. Corre una vez por mes (`corte_credito`), también tras un reinicio.
  Pagar todo reactiva la línea solo si la suspendió el sistema; el administrador puede reactivarla a
  mano (vale hasta el corte siguiente).
- **Venta a crédito (capas de seguridad 1 a 3):** un solo pago `CREDITO` por el total (no se mezcla con
  otro medio: «Una venta a crédito se paga entera a crédito»), siempre **factura**, línea activa, placa
  del **padrón** (`/clientes/{id}/unidades`), **kilometraje**, combustibles permitidos de la unidad,
  **tope por carga**, **tope por día** y disponible. El ticket imprime placa y km.
- **Al contado** una empresa con línea es un cliente más (regla del 07/11/2026): no se piden placa ni
  kilometraje, y la deuda, la línea suspendida o deshabilitada o la falta de placas no frenan la venta.
  Placa y km solo van con una venta a crédito; si llegan al contado, la venta se rechaza.
- **Factura a crédito ante SUNAT:** forma de pago `Credito` con el monto pendiente y una cuota
  (`Cuota001`) que vence el día 1 del mes siguiente. Aceptada por el beta el 06/11/2026.
- **Pagos** (`POST /clientes/{id}/pagos`): monto, medio, referencia y documentos firmados opcionales
  (PDF, JPG o PNG hasta 5 MB, verificados por su contenido). Se aplican al mes más antiguo primero. No
  hay saldo a favor: un pago mayor que la deuda se rechaza. Un pago no se edita: se anula con motivo.
  Con `uuid` (el panel manda uno por formulario, V21) el mismo pago enviado dos veces se registra una vez:
  la segunda respuesta es 200 con el pago ya registrado. Un adjunto de más de 5 MB responde 413 en español.
- **Anular una venta a crédito** (nota de crédito): baja lo pendiente de su mes; lo ya pagado queda como
  **devolución** que el administrador registra (medio, referencia, documentos). Si después se anula el
  pago que cubría esa venta, la devolución pendiente se **cancela** (V20) y su monto vuelve a bajar la
  deuda del mes, hasta lo que ese pago dejó sin pagar. Una venta de antes de V19 (su mes no tiene
  movimientos) baja el **saldo inicial** del mes del despliegue; su devolución, si queda, también es de
  ese mes (se ve en su estado de cuenta y se cancela si se anula el pago que la cubría).
- **Límite:** cambiarlo desde la línea o desde la ficha del cliente deja historial. Toda escritura de la
  fila del cliente (venta, pago, corte, ficha) la bloquea primero, para no pisar el saldo de otra.
- **Estado de cuenta** (`GET /clientes/{id}/cuenta?mes=AAAA-MM`) con los comprobantes del mes, sus
  pagos (`aplicadoAlMes`: lo que un pago repartido entre meses aplicó a ese mes) y devoluciones, y
  **descarga** en zip por día, semana o mes (`GET /clientes/{id}/comprobantes/descarga?desde=&hasta=`,
  hasta 31 días): XML, CDR y `resumen.csv` (con la cantidad y su unidad). La deuda por mes se suma en la
  base, y el tope del día por placa usa el índice `venta (unidad_id, fecha_hora)` (V21).
- **Panel:** Clientes → Línea (`/configuracion/clientes/{id}/credito/`). **Alerta** en el monitoreo:
  líneas suspendidas por falta de pago.
- Permisos: consultar, ADMIN y DUENO; gestionar, ADMIN. El operador solo ve la línea al consultar un RUC.

### 4.16 Analítica en Django y tokens RS256 (V24)
**Reparto (19/11/26).** Spring es la única API que escribe y tiene toda la lógica del negocio. La
analítica (`analitica/`, Django + DRF) **solo lee** lo que ya pasó: reportes, tendencias y
exportaciones. Lo que pasa ahora (monitoreo en vivo, avisos) y los documentos con reglas (estado de
cuenta de crédito y su CSV) siguen en Spring. El panel web Django se retiró (etiqueta
`v2-panel-django`); el frontend se rehará en React ([`frontend.md`](frontend.md); lo que la API
debe cambiar para él: `docs/superpowers/plans/2026-11-20-api-para-react.md`).

**Tokens RS256.** Spring firma con una llave privada RSA (`GRIFO_JWT_CLAVE_PRIVADA`, PEM PKCS#8) y
publica la pública en `GET /api/v1/auth/jwks` (público). Sin llave genera una temporal al arrancar
(solo desarrollo: los tokens no sobreviven a un reinicio). Quien verifica (la analítica, luego la IA)
no puede fabricar tokens.

**Solo lectura, en tres capas.**
1. La migración V24 crea el rol `grifo_analitica` (NOLOGIN), con `SELECT` solo sobre el esquema
   `analitica`. El usuario con contraseña que lo hereda lo crea el despliegue
   (`CREATE ROLE … LOGIN PASSWORD … IN ROLE grifo_analitica`).
2. La conexión de Django abre cada transacción en solo lectura y corta consultas de más de 15 s.
3. DRF solo expone GET; Django no tiene modelos ni migraciones propias.

**Sin datos sensibles.** El esquema `analitica` son 18 vistas (V24, V31, V32 y V34) con solo las columnas que leen los
reportes (`estacion`, `usuario` con id, username, rol y activo, `operador` con su nombre, `terminal`,
`turno`, `turno_caja`, `venta`, `venta_detalle`, `pago_venta`, `producto`, `despacho`, `manguera`,
`surtidor`, `isla`, `serie_comprobante`, `comprobante`). Quedan fuera hashes de contraseña y PIN,
credenciales y secretos de terminales, intentos de login, XML/CDR, documentos de clientes y DNI.

**Reportes.** `GET /analitica/v1/reportes/{diario|semanal|mensual}` con los mismos parámetros y la
misma respuesta que `/api/v1/reportes/*` de Spring, sin la sección `inventario` (stock teórico y
merma son cálculos del negocio). `ventas.ticketPromedio` se calcula igual que en Spring (total entre cantidad, a 2
decimales; nulo sin ventas; 04/12/26: faltaba y la app del dueño lo mostraba vacío). Roles: ADMIN, DUENO y REPORTES; el token debe ser de un usuario
activo y sin ingreso pendiente. Un periodo mal escrito responde 422. Los reportes de Spring siguen
hasta que la IA y React lean de la analítica.

**Pronóstico de consumo por tanque (27/11/26, V32).** `GET /analitica/v1/pronostico/consumo?estacionId=&dias=`
(mismos roles que los reportes; `dias` de 1 a 30, 14 por defecto) responde, por tanque activo:
`{tanqueId, estacionId, tanque, unidad, diasDeHistoria, metodo, promedioDiario, consumo: [{fecha, cantidad}],
error: {diasEvaluados, errorMedio, errorMedioDelArbol, errorMedioDelPromedio, errorPorcentual} | null}`.

- **Datos:** la vista nueva `analitica.despacho_de_tanque (id, tanque_id, fecha_hora, galones)` (V32, con un índice por
  tanque y fecha). Se suma por día en hora de Lima, hasta ayer: el día en curso va a medias y no entra. **Un día sin
  ventas vale cero**, no se salta. La historia mira un año hacia atrás.
- **Método** (`pronostico/modelo.py`): con menos de 14 días de historia no hay pronóstico (`metodo: null`, `consumo: []`).
  De 14 a 55 días, el promedio del mismo día de la semana en las 4 semanas previas, sin error medido. Desde 56 días se
  apartan los últimos 28, se entrena un **bosque de árboles de decisión** (scikit-learn, 200 árboles, semilla fija) con
  el día de la semana, el día del mes, si es quincena o fin de semana, el promedio del mismo día en las 4 semanas previas
  y el de los 7 días previos, y se pronostican esos 28 días paso a paso. Se hace lo mismo con el promedio simple y **se
  usa el que tuvo menor error absoluto medio**, reentrenado con toda la historia. La respuesta dice cuál fue
  (`"arbol"` o `"promedio"`) y trae los dos errores: un modelo que no le gana al promedio no se usa.
- **`errorPorcentual`** es el error medio del método elegido sobre el consumo medio real de esos 28 días (`null` si no
  hubo consumo). Un pronóstico nunca es negativo. El mismo historial da siempre el mismo pronóstico.
- **Lo que no hace:** no calcula stock ni cuándo se acaba un tanque. Eso lo arma el asistente (4.12) con el stock y los
  niveles que calcula Spring.
- **Solo en el centro** (`GRIFO_JWT_EMISOR=grifo-central`): `GET /analitica/v1/pronostico/tanques?estacionId=` responde,
  por tanque activo, `{tanqueId, estacionId, estacion, estacionNombre, tanque, combustible, unidad, stockGal,
  nivelMinimoGal, stockEn}`: el stock y el mínimo tal como los envió la sede (`stockGal` y `stockEn` son `null` si
  aún no llegaron). En una sede responde 404: allí el stock lo da su API. El pronóstico de consumo corre igual en el
  centro, sobre `analitica.despacho_de_tanque` de `ms-central` (V4); `estacionId` es el id de la sede.
- La imagen de la analítica debe copiar `pronostico/` (ver `despliegue/imagenes/analitica/Dockerfile`).

### 4.17 Precios: ms-precios
**Reparto (25/11/26).** Los precios de combustible dejan de escribirse a mano en la API. `ms-precios` (`precios/`,
Spring Boot 4.2, puerto 8082, base propia `grifo_precios`) los calcula, los revisa y los publica por sede. Es el
único escritor de precios y **la API nunca lo llama durante una venta ni una cotización**: vende con la copia que
tiene. Diseño: `docs/superpowers/specs/2026-11-25-ms-precios-design.md`; manual: `precios/README.md`.

**Cálculo.** La lista de precios de Petroperú (PDF; se lee por posición) da el costo por planta; `precio = redondear
(costo + flete + margen)`, con flete, margen y límites por sede y combustible que fija el DUENO. Un revisor de
reglas fijas (piso, cambio por publicación, cambio en el día, salto de la lista, dato presente) aprueba o **retiene**
el precio con su motivo; un retenido no se publica y el DUENO puede forzarlo con motivo. El GNV es manual.

**Publicar y avisar.** Cada precio publicado lleva una versión global correlativa y un evento en la bandeja de
salida, en la misma transacción. El notificador avisa a la API (`POST /api/v1/interno/precios/aviso`, 202, con
`X-Grifo-Servicio`) y reintenta con espera creciente si no responde.

**En la API (V29).** `precio_producto` gana `estacion_id` (NULL = toda la empresa) y `version_precios`; puede haber un
vigente por producto y estación y uno de la empresa. La venta, la cotización y el panel de la terminal usan el precio
de la estación de la terminal y, si no hay, el de la empresa. `SincronizadorDePrecios` (solo con ms-precios activo: `GRIFO_PRECIOS_URL` y `GRIFO_PRECIOS_CLAVE_SERVICIO`)
pide `GET /precios/vigentes?desdeVersion=<última aplicada>` cada 30 s y al recibir el aviso, cierra el vigente de esa
estación y producto, inserta el nuevo (`registrado_por` = la cuenta técnica inactiva `servicio.precios`), avisa en
vivo solo a las terminales de esa estación y guarda la versión en `sincronizacion_precios`. Una sede o producto que la
API no conoce se omite con un aviso en el registro. Si ms-precios no responde, el sincronizador registra y devuelve 0:
no lanza ni bloquea. Con ms-precios activo (`GRIFO_PRECIOS_URL` **y** `GRIFO_PRECIOS_CLAVE_SERVICIO`, el mismo criterio del
sincronizador, `ClientePrecios.activo()`), `PUT /productos/{id}/precio` responde 409 «Los precios los publica
ms-precios»; sin la clave de servicio el cambio manual de precio no se bloquea. `/api/v1/interno/**` no usa token: lo protege la clave de servicio y nginx lo bloquea hacia
internet.

**Precio por estación en el panel (solo lectura).** `GET /productos/{id}/precios-por-estacion` (ADMIN, DUENO) devuelve,
por estación activa, `{estacionId, estacionCodigo, estacionNombre, precio, vigenteDesde, origen}` con `origen` `ESTACION`
(precio propio, el de ms-precios) o `EMPRESA` (no tiene propio y cobra el de toda la empresa). `GET /productos/{id}/precios`
acepta `?estacionId=`: sin él es solo el historial de la empresa (salvo en modo celda, párrafo siguiente); con él, el
de esa estación (ya no se mezclan). El
panel lo muestra en «Precio por estación» y no lo edita; el cambio manual con ms-precios activo da 409 con su mensaje.

**El precio vigente en modo celda.** Cuando la API es la instalación de una sede (4.19), `precioVigente` y
`vigenteDesde` de `GET /productos` y `GET /productos/{id}` son los del **precio propio de la sede** —el que publica
ms-precios y cobra la venta— y, solo si la sede no tiene uno, los de toda la empresa. `GET /productos/{id}/precios` sin
`estacionId` devuelve el historial de la sede si tiene precios propios. Así el listado «Combustibles y precios» del
panel muestra lo mismo que la terminal y que la app del dueño. Sin modo celda nada cambia: sigue siendo el de la
empresa. Antes el listado mostraba el precio de la empresa, que en una celda nadie actualiza (un valor viejo, o «Sin
precio» en una sede nueva). Una sede con precio propio tampoco admite el cambio manual (`PUT /productos/{id}/precio` →
409 «Esta sede cobra el precio que publica el centro: no se cambia aquí»), aunque ms-precios no esté configurado: el
cambio tocaría el precio de la empresa, que esa sede no cobra. El panel ni lo ofrece: si todas las estaciones de
«Precio por estación» son de origen `ESTACION`, en vez del botón dice «Lo publica el centro: no se cambia desde aquí». Límite: en esa sede el historial de la empresa deja de
verse desde el panel.

**Aviso de precio en la terminal.** Al llegar el aviso en vivo `precio`, la pantalla de venta muestra «Nuevo precio de
{combustible}: S/ {precio}» y lo deja a la vista **hasta que el operador pulsa «Entendido»** (antes se borraba solo a
los 15 s y podía perderse mientras atendía). Si el mismo combustible cambia otra vez antes de cerrarlo, se ve el último.

**Sincronización robusta.** Las filas y la versión de `vigentes` salen de una sola foto de la base
(`REPEATABLE READ`), y la API solo avanza hasta la mayor versión que recibió. Además reconcilia al arrancar y cada
10 min (`desdeVersion=0`, el precio actual de cada par), y de inmediato cuando aparece una sede o un combustible que
había omitido; aplicar es idempotente (ignora versiones iguales o más viejas) y si ms-precios informa una versión menor
que el cursor (base restaurada) la API reconcilia y reajusta. La cuenta técnica `servicio.precios` no se ve ni se cambia
desde `/usuarios` y se recrea si faltara. Sin `GRIFO_PRECIOS_CLAVE_SERVICIO` (con la URL definida) se registra un error al
arrancar y no se sincroniza.

**Entre hosts.** El canal entre la API y ms-precios debe ir cifrado (Tailscale/WireGuard o HTTPS), `/api/v1/interno/` solo
debe alcanzarse desde el host de ms-precios y los dos hosts necesitan los relojes sincronizados (NTP). Las llamadas
salientes de ms-precios tienen tiempos de espera, incluida la descarga del JWKS.

**El dueño, última instancia.** El automático resuelve primero; si no puede, `GET /intervencion` (DUENO) lista lo que
requiere atención (cálculos retenidos con su motivo, lista ilegible persistente) y `POST /precios/emergencia` fija a mano
el precio de cualquier combustible (motivo 10–200, origen `MANUAL_EMERGENCIA`, auditado en `precio_emergencia`). Rige hasta
que una lista nueva pase el revisor (el modo automático vuelve solo, con evento y auditoría que lo dicen) o el dueño lo
libere (`POST /precios/emergencia/{sede}/{producto}/liberar`). La API lo trata como cualquier precio publicado.

**Topes al precio del dueño (28/11/26).** Para que un error de dedo (16.50 escrito como 1.65) no llegue a las
terminales, `POST /precios/emergencia` compara el precio con el **último publicado** de ese combustible en esa sede,
igual al subir que al bajar:

| Cambio | Qué pasa |
|---|---|
| Dentro del máximo configurado (`max_cambio` del parámetro; sin parámetro, hasta 5 %) | Se publica |
| Mayor que el máximo y menor que 25 % | 409 con `confirmacion: "CONFIRMAR"` hasta que la petición trae `confirmado: true` |
| 25 % o más | 409 con `confirmacion: "REPETIR"` hasta que trae `precioRepetido` igual al precio (escrito dos veces) |

El 409 lleva `precioAnterior`, `precioNuevo`, `variacionPct` (con signo) y un `detail` listo para mostrar («Vas a bajar
GASOHOL_REGULAR en E01 de S/ 17.33 a S/ 15.80 (-8.8 %). ¿Confirmas?»). **Nunca se rechaza por el tamaño del salto:** el
dueño es la última instancia; con la comprobación se publica y la `advertencia` de siempre lo deja dicho. Sin precio
previo no hay con qué comparar y se publica. Nada se guarda hasta que la comprobación llega.

La app del dueño usa este camino desde «Precios → Cambiar precio» (por la entrada del centro, `/precios/api/…`); para
saber de qué combustible se trata, `GET /api/v1/productos` del centro devuelve además su `clave` del catálogo. El
`PUT /productos/{id}/precio` del centro sigue respondiendo 409: ya nadie lo llama.

**Permisos en ms-precios.** Escritura solo DUENO; lectura DUENO y ADMIN (las sedes, solo DUENO); la API lee los
vigentes con la clave de servicio. Tokens RS256 de la API, verificados con su JWKS.

**Panorama de precios (alertas y pronóstico).** `GET /api/v1/interno/panorama` (clave de servicio) y
`GET /api/v1/panorama` (DUENO) devuelven `Panorama(generadoEn, senales, pronostico, alertas)`; solo lectura, no cambia
ningún precio.

- **Señales** BRENT (3 días), WTI (3 días) y TC_VENTA (7 días): `variacionPct` frente al dato más cercano a hace N días
  (tolerancia de 1 día; 1 decimal `HALF_UP`; `null` sin dato en la ventana), `vigente=false` si el último dato tiene
  más de 48 h.
- **Pronóstico:** un árbol de reglas fijas en código (no el modelo de IA). Brent 3 d sobre su umbral → subida/bajada
  `PROBABLE` si ya pasaron los días habituales entre listas (intervalo medio − margen), si no `POSIBLE`; si no, el dólar
  7 d → `POSIBLE`; si no `SIN_CAMBIO`. Sin Brent vigente o sin su variación, o sin dólar cuando el Brent no dispara →
  `NO_ESTIMABLE` y la condición queda `cumple=null` («sin dato»). Umbrales en `ajuste` (`arbol.*`, migración `V6__arbol_de_conocimiento.sql`). `Condicion.valorHoy` es texto ya escrito («+6.1 %», «8 días de 7») o `null` sin dato.
- **Probabilidad:** nunca inventada. El repaso evalúa el árbol con las señales de la víspera de cada lista pasada y lo
  compara con el cambio real (promedio del cambio % de los valores comunes de las dos listas). `aciertoPct` solo con 5
  listas repasadas o más; el rango (S/) solo con 3 casos pasados de la misma hoja del árbol (mismo `resultado`), sobre
  el cambio de la lista de `GASOHOL_REGULAR` (clave del catálogo, si es automático) en la planta de la primera sede;
  sin ese combustible no hay rango. `Alerta.producto` es la clave del catálogo.
- **Alertas** (ALTA antes que MEDIA, luego la más reciente): `CALCULO_RETENIDO` y `LISTA_ILEGIBLE` (ALTA, de
  `/intervencion`), `FUENTE_VENCIDA` (ALTA: señal vencida o ausente, o Petroperú sin revisar más de 24 h según
  `revision_fuente`; solo una lista nueva, sin cambios o ilegible pero guardada cuenta como revisión, y sin fila hay
  alerta: la migración `V7` la siembra con la hora de migrar), `EMERGENCIA_VIGENTE`, `SENAL_BRUSCA` y `SALTO_DE_PRECIO`
  (MEDIA, más de `arbol.salto_pct` en 7 días). Un WTI vencido avisa con gravedad MEDIA: el pronóstico no lo usa.
- **Condiciones del árbol:** «Brent: sube o baja más de 4 % en 3 días» y «Dólar: sube o baja más de 1 % en 7 días»
  (con los umbrales reales de `ajuste`); `valorHoy` trae el cambio con su signo. El repaso solo usa señales ya leídas
  en la víspera de cada lista (`leida_en`).
- **Quién lo ve hoy:** solo el dueño, por el centro. En una sede (API) la ruta no existe, y el administrador recibe
  «no disponible» en el asistente.

**Cómo llega al dueño.** El centro responde `GET /api/v1/precios/panorama` (solo DUENO; 401 sin token y 403 con otro
rol) leyendo `GET /api/v1/interno/panorama` de ms-precios con la clave de servicio (no reenvía el token del dueño).
Cuerpo: `disponible`, `consultadoEn`, `desactualizado` y los campos del panorama tal cual (`generadoEn`, `senales`,
`pronostico`, `alertas`; lo que ms-precios agregue pasa). Caché de 60 s; si ms-precios falla, responde el último bueno
de menos de 10 minutos con `desactualizado=true`; si no hay, `disponible=false` con listas vacías y `pronostico` nulo;
nunca un error 5xx. Sin `GRIFO_CENTRAL_PRECIOS_URL`, `disponible=false` sin llamar a nadie. Una sola petición a
ms-precios en curso, compartida y fuera de todo candado: mientras se refresca, los demás reciben al instante el último
bueno (con `desactualizado=true`); tras una falla no se reintenta durante 20 s. Espera máxima 5 s
(`GRIFO_CENTRAL_PRECIOS_ESPERA`, que se limita a 6 s).

**Candado de las tareas programadas (V8 de ms-precios).** ms-precios corre en dos máquinas (`app-a` y `app-b`) y las
dos programan. Antes de cada pasada, la tarea (revisar la lista, publicar, avisar, tipo de cambio, petróleo) toma su
fila en la tabla `shedlock` de `grifo_precios` (ShedLock, con la hora de la base) y la otra máquina se salta esa vuelta.
Cada candado dura al menos unas tres cuartas partes del intervalo de su tarea, para que la otra máquina no la repita en
la misma vuelta, y vence solo si la máquina que lo tenía se cae (`lockAtMostFor` en `Programacion`). Si `app-a` cae,
`app-b` sigue revisando y publicando sin que nadie cambie nada.

### 4.18 Catálogo de combustibles (V30)
**Qué es (26/11/26).** Cada combustible tiene una sola identidad en todo el sistema, elegida de un **catálogo fijo de
8** que vive en la base de la API (tabla `combustible`). Nadie escribe ya el nombre, el código, la unidad ni la letra
de ramal de un combustible: se **habilita** una clave del catálogo. Diseño:
`docs/superpowers/specs/2026-11-25-catalogo-de-combustibles-design.md`. El catálogo solo cambia con una migración
(un combustible nuevo es una fila nueva). Los productos de **tienda** siguen libres.

| Clave | Código | Nombre oficial | Nombre corto | Unidad | Letra |
|---|---|---|---|---|---|
| `GLP` | 001 | GLP vehicular | GLP | GAL | G |
| `GASOHOL_REGULAR` | 002 | Gasohol Regular | Regular | GAL | R |
| `GASOHOL_PREMIUM` | 003 | Gasohol Premium | Premium | GAL | P |
| `GNV` | 004 | GNV | GNV | M3 | N |
| `DIESEL_B5_S50` | 005 | Diésel B5 S-50 | Diésel | GAL | D |
| `GASOLINA_REGULAR` | 006 | Gasolina Regular | Gasolina Regular | GAL | E |
| `GASOLINA_PREMIUM` | 007 | Gasolina Premium | Gasolina Premium | GAL | X |
| `DIESEL_B5_S50_ADITIVADO` | 008 | Diésel B5 S-50 aditivado | Diésel Plus | GAL | M |

Las gasolinas conservan el nombre completo como nombre corto para no confundirse con el gasohol (Petroperú los
publica como productos distintos y con otro precio).

**Habilitar un combustible.** `GET /api/v1/combustibles/catalogo` (ADMIN, DUENO) devuelve las 8 entradas en orden, con
`clave`, `codigo`, `nombre`, `nombreCorto`, `unidad`, `letraRamal`, `habilitado` y `productoId`. `POST /api/v1/productos` con
`{"tipo": "COMBUSTIBLE", "combustible": "<clave>"}` crea el producto con los datos del catálogo; el código, el nombre, la
unidad y la letra que lleguen en el cuerpo se ignoran. En el panel es el desplegable «Nuevo combustible», que solo
lista las claves libres. Errores:

| Caso | Respuesta |
|---|---|
| Sin clave o clave que no existe | 400, mensaje «Elige el combustible del catálogo» en `errores.combustible` |
| Clave ya habilitada | 409 «Gasohol Regular ya está habilitado» |
| El código o la letra del catálogo ya los usa otro producto | 409 con el nombre de ese producto |
| `combustible` en un producto de tienda | 400 |

Un producto tiene como máximo una clave y una clave la tiene un solo producto (índice único parcial).
`ProductoResponse` gana `combustible` (la clave o `null`) y `nombreCorto` (para tienda o sin clave, el nombre); la
terminal muestra el nombre corto.

**Qué no se edita.** En un combustible con clave, `PUT /productos/{id}` solo cambia `activo`: cambiar el nombre, el
código o la unidad responde 409 «Los datos de un combustible salen del catálogo». La clave tampoco se cambia por otra.

**Precio al habilitar.** Con `ms-precios` activo (`GRIFO_PRECIOS_URL` y `GRIFO_PRECIOS_CLAVE_SERVICIO`) el `precio` del cuerpo se ignora y, ya
confirmada la alta, la API pide en segundo plano una reconciliación inmediata (no espera los 10 min; si `ms-precios`
está lento o caído no demora ni deshace el alta, y el sincronizador periódico lo recupera). Sin `ms-precios`
(desarrollo y pruebas) el `precio` inicial se guarda como antes. Enlazar un combustible antiguo con
`PUT /productos/{id}` pide la misma reconciliación, también tras el commit y en segundo plano.

**Combustibles sin clave (los que ya existían).** La migración enlaza a su clave los combustibles cuyo nombre, sin
tildes ni mayúsculas, es uno de los reconocidos y cuya unidad coincide con la del catálogo (`regular`, `premium`,
`diesel` y similares; ver el SQL de `V30`). El enlazado les pone el nombre oficial y **conserva su código y su letra de
ramal** (los ramales ya llevan esa letra, `P-R-1`). Si dos productos coinciden con la misma clave se enlaza el activo de
menor `id`. Uno que no se reconoce (p. ej. «Gasohol 90» de una base de pruebas) **queda como está, sin clave**: la
migración no falla ni borra nada. Sigue vendiéndose con su precio de empresa, pero **no recibe precios de
`ms-precios`**; el panel lo marca con «Sin estandarizar: no recibe precios automáticos». Para estandarizarlo,
`PUT /productos/{id}` con `combustible` (clave libre y de la misma unidad; otra unidad da 422): lo enlaza, toma el
nombre oficial y conserva código y letra. Se registra en el historial de configuración, como habilitar.

**Emparejar precios con `ms-precios`.** Si la referencia del precio es una clave del catálogo, `SincronizadorDePrecios`
busca el producto **solo por clave** (`combustible_clave = precio.producto`), nunca por código: `GLP` y `GNV` también son
códigos válidos de producto y un precio no debe caer en un producto de tienda ni en un combustible sin clave que se
llame igual. Si la referencia no es una clave del catálogo (un `ms-precios` anterior mandaba el código, p. ej. `002`),
se busca por código y solo vale un producto de tipo `COMBUSTIBLE`. Un combustible sin clave solo se encuentra por su
código, nunca por parecerse en el nombre. `ms-precios` publica los 8 siempre; el precio de una clave del catálogo que no
está habilitada no es un error (se anota en `debug`) y se aplica cuando se habilita. Una referencia que no es clave del
catálogo ni código de un combustible sí avisa con `warn`, una sola vez por par sede|producto; después baja a `debug`.

**Migraciones.** `V30__catalogo_de_combustibles.sql` (API): crea `combustible` con las 8 filas, añade
`producto.combustible_clave` con su índice único parcial, enlaza los existentes (función `enlazar_combustibles()`) y
agrega `combustible_clave` al final de la vista `analitica.producto`. No hay `CHECK` que obligue la clave: lo impide el
servicio, para no romper bases con combustibles antiguos. `V5__catalogo_de_combustibles.sql` (`ms-precios`): su
`producto.codigo` pasa a ser la clave (`001`→`GLP` … `005`→`DIESEL_B5_S50`) con el nombre oficial, sin tocar los precios
(apuntan al `id`), y agrega `GASOLINA_REGULAR`, `GASOLINA_PREMIUM` y `DIESEL_B5_S50_ADITIVADO` con su fuente y sus
parámetros por sede. Sus rutas con `{producto}` (`/parametros/{sede}/{producto}`, `/precios/manual`,
`/precios/emergencia`) usan la clave.

**Despliegue.** API y `ms-precios` se despliegan juntos; el orden es indiferente: una API nueva con un `ms-precios`
anterior empareja por código, y una API anterior con un `ms-precios` nuevo busca por código, no reconoce las claves, deja los
precios como estaban y lo registra con su aviso de siempre (una vez por par); no rompe ventas.

**Scripts, IA y analítica.** `datos/semillas/banco_de_pruebas.py` habilita los combustibles por clave y los busca por
clave. El asistente de IA sigue reconociendo «regular», «premium», «diésel», «glp» y «gnv» con los nombres oficiales
(sin modelo, ninguna es un nombre de operador; se agregó «gasohol» a esa lista). Las pruebas de analítica usan
«Gasohol Regular».

### 4.19 Celdas por sede: el modo celda (fase 1)
**Qué es (26/11/26).** Cada sede corre **su propia instalación** del sistema —gateway, API, base y fronts—, a la que
llamamos **celda**. Un administrador solo ve su sede porque su celda solo tiene los datos de su sede; una terminal
nueva pide activarse en el enlace de su sede y la solicitud solo existe en esa base. Diseño completo y fases
siguientes (centro para el dueño, sincronización): `docs/superpowers/specs/2026-11-26-reestructuracion-en-celdas-design.md`.
Cómo se opera (sumar una sede, respaldos, alertas, qué pasa cuando algo cae): [`operacion-de-celdas.md`](operacion-de-celdas.md).

**La celda es la API de siempre con `GRIFO_SEDE_CODIGO` definido.** Sin esa variable nada cambia (una API con varias
estaciones). Con ella:

| Variable | Efecto |
|---|---|
| `GRIFO_SEDE_CODIGO` | Activa el modo celda; es el código de la estación (se pasa a mayúsculas; letras, números y guion, hasta 10) |
| `GRIFO_SEDE_NOMBRE`, `GRIFO_SEDE_DIRECCION`, `GRIFO_SEDE_ANEXO` | Nombre, dirección y código de establecimiento SUNAT (4 dígitos). Solo se aplican a una base **sin operar** |
| `GRIFO_SEDE_SERIE` | **Obligatoria en modo celda.** Número `n` (1–99) de sus series: `F00n`, `B00n`, `FC0n`, `BC0n`. Lo asigna la empresa: dos sedes no pueden repetirlo. Sin ella la API no arranca (una celda nueva emitiría con las series de la sede 1) |
| `GRIFO_COOKIES_SUFIJO` | Sufijo de los nombres de las cookies (p. ej. `_e02`). Solo hace falta si dos celdas comparten nombre de host |

**Al arrancar (`InicializadorDeCelda`)**, en una transacción (o adopta todo o no cambia nada):

- La base debe tener **una sola estación**. Con más, la API **no arranca** y nombra las que hay: hay que retirarlas antes.
- Una base nueva trae la estación `E01`: si no tiene movimientos (cajas, ventas ni comprobantes), pasa a llamarse como
  la sede. Al cambiar de código se descartan los precios por estación ya copiados y el cursor de `ms-precios` vuelve a
  cero: eran de la otra sede. Con movimientos y otro código, la API no arranca: nunca se cambia el código de una estación que ya operó.
- Las series pasan a las del número configurado solo si ninguna emitió (`ultimo_numero = 0` y ningún comprobante); si
  una ya emitió, no arranca y no toca ninguna. Con la misma configuración, reiniciar no cambia nada.

**En modo celda:**

- `POST /api/v1/estaciones` responde 409 «Esta instalación es de una sola sede (<código>): no admite más estaciones».
- La API pide a `ms-precios` solo los precios de **su** sede (`…/precios/vigentes?desdeVersion=N&sede=<código>`). La sede
  debe existir en `ms-precios` con el mismo código; si no, el sincronizador avisa y la celda sigue con los precios que tiene.
- Las cuentas, los trabajadores, los clientes, los turnos y las solicitudes de activación son de la celda, sin filtros: su
  base no tiene nada de otra sede.

**Una llave de firma por celda.** Cada celda lleva su propia `GRIFO_JWT_CLAVE_PRIVADA`. Los tokens se validan por la
firma y por el id numérico del usuario, y los ids se repiten entre bases: con una llave compartida, el token de un
administrador de una sede valdría en otra como el usuario con ese mismo id. Atar el token a la sede (una claim con su
código) queda para la fase 3.

**Cookies con sufijo.** El navegador comparte cookies entre puertos del mismo nombre de host. Dos celdas publicadas en
`host:443` y `host:8443` se pisarían la sesión, así que cada una emite y lee `grifo_renovacion`, `grifo_renovacion_terminal`,
`grifo_activacion` y `grifo_terminal` con su sufijo, e ignora las de la otra. Sin sufijo, los nombres son los de siempre.

**`ms-precios` con varias celdas.** `GRIFO_API_URL` admite las URL de todas las celdas separadas por coma: avisa a todas,
y que una esté apagada no impide avisar a las demás (esa se pone al día sola: cada celda consulta cada 30 s). La clave de
servicio sigue siendo una para todas; las claves por celda llegan con `ms-central` (fase 3). Si una celda se retira,
hay que quitar su URL y reiniciar `ms-precios`: si no, la bandeja de salida nunca se vacía y reintenta cada 5 min.

**Lo que todavía no cambia.** `ms-precios` y la analítica siguen validando los tokens con el JWKS de **una** API; el dueño
aún no tiene una vista de todas las sedes (fases 4 a 6; el ingreso único del dueño y el estado de las sedes, en 4.20). El panel muestra el aviso 409 si alguien intenta crear una
estación; ocultar ese botón queda pendiente.

**Datos de prueba de una celda.** `datos/semillas/banco_de_pruebas.py --estacion <sede>` y luego
`datos/semillas/banco_de_celda.py` (isla de pruebas, personal, clientes con vehículos, ventas).

### 4.20 El centro: ms-central, el dueño y las órdenes a las sedes (fase 3)
**Qué es (26/11/26).** `ms-central` (carpeta `central/`, base `grifo_central`, puerto 8083) guarda lo que es de toda la
empresa: el **registro de sedes**, la **cuenta del dueño** y las **órdenes** que el dueño le da a una sede. Su detalle
y sus endpoints: [`central/README.md`](../../central/README.md).

**El dueño ingresa una sola vez, en el centro.** `ms-central` firma su token (RS256, emisor `grifo-central`, rol
`DUENO`) y publica la llave en su JWKS. Con ese mismo token:

| Dónde | Qué puede |
|---|---|
| `ms-central` | Ver las sedes y su estado, registrarlas, bloquearlas |
| Cada celda | Lo que ya puede un `DUENO`: consultar y el bloqueo de emergencia (sección 5) |
| `ms-precios` | Precios, parámetros y emergencia (`GRIFO_JWKS_URL` apunta al centro y `GRIFO_JWT_EMISOR=grifo-central`) |

**Cómo acepta una celda el token del centro.** Con `GRIFO_CENTRAL_URL` definido, un token cuyo emisor dice
`grifo-central` se verifica **solo** con la llave pública del centro (nunca con la de la sede) y se exige el rol
`DUENO`. De ese token la celda conserva únicamente quién es y hasta cuándo vale: nada de terminal, sesión ni canal.
Como en la sede todo queda a nombre de un usuario local, cada dueño del centro tiene una **cuenta espejo**
`<usuario>@centro` con rol `DUENO`, que se crea sola la primera vez. **Nadie de la sede puede usarla:** su contraseña
es un valor al azar, el ingreso de la sede no admite cuentas `@centro` aunque alguien les ponga una contraseña, y el
panel no las lista ni deja editarlas (como la cuenta técnica de `ms-precios`). Desactivarla en la base tampoco corta
al dueño: su acceso depende de su cuenta en el centro. Sin `GRIFO_CENTRAL_URL`, la celda rechaza esos tokens.

**La llave del centro, guardada en la celda (`LlavesDelCentro`).** Se descarga la primera vez y se renueva cada 10
minutos. **Con el centro caído siguen valiendo las llaves ya conocidas**: el dueño puede seguir entrando a la sede
con un token vigente. Entre dos descargas pasan al menos 30 s, salgan bien o mal: un token falso con una llave
desconocida no hace llamar al centro en cada petición. Si la celda se reinicia con el centro caído, no conoce
ninguna llave y los tokens del centro reciben 401 hasta que el centro vuelva (los de la sede no se ven afectados).

**Latido.** Con `GRIFO_CENTRAL_URL` y `GRIFO_CELDA_CLAVE`, la celda envía cada 30 s (`GRIFO_CENTRAL_LATIDO`) a
`POST /api/v1/celdas/latido` su versión (`GRIFO_VERSION`), la hora de su última venta, si está bloqueada y su número
de serie. La respuesta trae las órdenes pendientes. Si el centro no responde, la sede sigue trabajando y lo intenta
en el siguiente latido: **vender nunca depende del centro**.

**Órdenes.** `BLOQUEAR` y `DESBLOQUEAR`. La celda las ejecuta con el mismo servicio que el bloqueo manual (queda a
nombre de la cuenta espejo de quien la dio) y las **confirma en el acto** con un segundo latido. Una orden de un tipo
que la versión instalada no conoce se confirma como `NO_SOPORTADA: <tipo>` para que no se repita. Una orden que
**falla al ejecutarse** (por ejemplo, la base ocupada) no se confirma: se reintenta en cada latido y solo al quinto
fallo se confirma como `ERROR: <motivo>`, para que un bloqueo de emergencia no se pierda por un tropiezo. Si la confirmación
se pierde, el centro vuelve a entregar la orden y la celda solo la confirma: las órdenes ya ejecutadas se guardan en
la base de la sede (4.21) y no se repiten, tampoco tras un reinicio. El dueño tarda **hasta 30 s** en
ver aplicado un bloqueo dado desde el centro; con el token del centro también puede bloquear directo en la celda, al
instante, si la celda está a su alcance.

**El administrador puede levantar un bloqueo del dueño** desde su panel, como hasta ahora. El centro no lo vuelve a
aplicar: muestra la alerta `BLOQUEO_SIN_APLICAR` y el dueño decide.

**Series.** El centro reparte el número de serie al registrar la sede; la celda sigue leyendo el suyo de
`GRIFO_SEDE_SERIE`. Si no coinciden, la celda lo registra como error en su log y el centro muestra `SERIE_DISTINTA`.

**El ingreso del dueño se frena igual que el de una sede:** 5 fallos seguidos hacen esperar 15 minutos a la cuenta.
Quien conozca el usuario podría usar eso para impedirle entrar; por eso la entrada pública del centro limita los
intentos por IP (5 por minuto) y los tokens ya emitidos siguen sirviendo durante la espera.

**Lo que todavía no cambia.** Lo que vende cada sede llega al centro desde la fase 4 (sección 4.21). La clave de servicio ante `ms-precios` sigue siendo una para todas las celdas. La
app móvil aún ingresa contra una sede (fase 6).

### 4.21 Sincronización: lo que pasa en cada sede llega al centro (fase 4)
**Qué es (26/11/26).** Cada celda envía al centro una **copia** de sus ventas, cajas, comprobantes, catálogo de playa
y stock de tanques. La verdad sigue estando en la base de la sede; el centro guarda la copia en su esquema
`consolidado`, con la sede en cada fila, para que el dueño vea todas sus sedes juntas (analítica: fase 5).

**Bandeja de salida (V31).** Un disparador en cada tabla de origen anota en `evento_salida` **qué fila cambió**
(tabla e id), **en la misma transacción** que el cambio: si la venta se guarda, su anotación también; si se deshace,
también. No depende de que el código se acuerde de avisar. Vender no espera a ningún envío.

| Se envía | Cuándo se anota |
|---|---|
| `estacion`, `usuario`, `operador`, `terminal`, `turno`, `producto`, `isla`, `surtidor`, `manguera`, `serie_comprobante` | Al crear, borrar o cambiar una columna que se envía (un ingreso no anota al usuario) |
| `turno_caja`, `comprobante` | Al crear y en cada cambio |
| `venta` (entera: con `detalles`, `pagos` y `despachos`; cada despacho con su manguera, su tanque, sus galones y su hora) | Al crear o cambiar la venta, un detalle o un pago |
| `tanque` (con `stock_gal`, `porcentaje`, `nivel`, `stock_en`) | Al cambiar el tanque y, cada minuto, si su stock calculado cambió |
| `novedad` (4.29; nunca `ingreso_pendiente` ni `activacion_pendiente`, tampoco en la carga inicial) | Solo al crearla |

**Qué sale de la sede.** Al enviar, la API lee el **estado actual** de la fila de las vistas del esquema `analitica`
(V24): exactamente lo que la analítica ya podía leer. No salen contraseñas, PIN, credenciales de terminal, DNI, XML
ni CDR, ni datos de clientes.

**El despacho completo (27/11/26, V34 de la sede y V4 de `ms-central`).** El despacho viajaba solo con su manguera. Ahora
lleva también `tanque_id`, `galones` y `fecha_hora`, y el centro los guarda en `consolidado.despacho` y los muestra en
`analitica.despacho_de_tanque (id, tanque_id, fecha_hora, galones)`, con ids globales y la misma forma que la vista de
una sede (4.16): es lo que necesita el pronóstico de consumo para correr en el centro. El contrato solo crece: el
despacho de una sede sin actualizar entra sin tanque y esa vista no lo cuenta. No viaja quién despachó ni el precio.
Un despacho llega al centro dentro de su venta; las ventas anteriores a V34 se rellenan volviendo a anotarlas en la
bandeja de salida (`INSERT INTO evento_salida (tabla, fila_id) SELECT 'venta', id FROM venta ORDER BY id`), una sola vez y con las dos instancias de `ms-central` ya en V4. Mientras dura,
las ventas nuevas hacen cola detrás (minutos). Lo no reenviado queda sin tanque en el centro y no cuenta en esa vista:
`SELECT sede_id, count(*) FROM consolidado.despacho WHERE tanque_id IS NULL GROUP BY 1` dice cuánto falta. El centro
guarda el estado que recibe: si una sede restaurada a antes de V34 reenvía una venta, su despacho vuelve a quedar sin
tanque hasta el siguiente reenvío.

**Envío (`EnvioAlCentro`).** Con `GRIFO_CENTRAL_URL` y `GRIFO_CELDA_CLAVE`, cada 5 s manda lo pendiente a
`POST /api/v1/celdas/eventos`, los más viejos primero, en lotes de hasta 300 eventos; varios cambios de una misma
fila viajan como una sola. Si el centro lo recibe, se marcan enviados (se borran a los 3 días). Si no responde, lo
pendiente **se queda en la bandeja** y se reintenta con espera creciente (10 s, 20 s, 40 s… hasta 5 min): al volver
la conexión la sede se pone al día sola, sin intervención.

**Por qué repetir no rompe nada.** Se envía el estado de la fila, no «lo que cambió»: recibir dos veces lo mismo deja
lo mismo, y un lote reenviado tras un corte no duplica ventas. El centro pone o reemplaza la fila por `(sede, id)`; una
venta reemplaza también sus detalles y pagos; una fila borrada se borra. **La sede de cada fila es la de la clave**
con que la celda se identificó, diga lo que diga el contenido.

**Carga inicial.** La primera vez que una celda tiene centro, anota todo lo que ya existía y lo envía por lotes. Una
instalación **sin** centro tiene los disparadores apagados (`sincronizacion_central.activa`) y no acumula nada.

**Versiones distintas.** El contrato lleva versión y solo crece. El centro ignora las tablas y columnas que no conoce
(responde cuántas ignoró) y deja en nulo las que falten: una celda más nueva o más vieja que el centro sigue
sincronizando.

**Venta confirmada como otra.** La venta lleva `confirmo_parecida` (el operador confirmó que una venta igual a la
anterior era otra venta; V35 de la sede). El centro la guarda en `consolidado.venta` (V5 de `ms-central`, `boolean NOT NULL
DEFAULT false`) y la expone como última columna de `analitica.venta`. Una sede anterior que no envía la clave no falla:
`jsonb_populate_record` la deja en nulo y el centro la completa con `false` al guardar; un centro anterior ignora la clave.

**La novedad no es una copia (29/11/26, V6 de `ms-central`).** No va al esquema `consolidado`: `Consolidado.recibir` la
desvía a `NovedadesDelCentro.anotar`, que la guarda en la tabla `novedad` del centro con su propio `numero` creciente
(4.29). Se anota una sola vez por `(sede, id de origen)` y nunca se reemplaza ni se borra por la sede: recibirla otra vez
o marcada borrada no cambia nada. Una fila sin `tipo`, sin `cuando` legible o sin `datos` (una sede de otra versión) se
cuenta como ignorada y el lote sigue. **Orden de despliegue:** primero el centro con V6; un centro anterior ignora
las novedades y la sede las da por enviadas.

**Qué ve el dueño.** `GET /api/v1/sedes/{codigo}/sincronizacion` en `ms-central`: último lote, cuándo llegó y cuántas
filas de cada tabla tiene el centro. El latido informa `pendientesDeEnvio`; con pendientes y sin lotes en 10 minutos,
la sede muestra la alerta `SINCRONIZACION_ATRASADA`.

**Órdenes ejecutadas.** La celda guarda en `orden_del_centro` las órdenes que ya ejecutó: si la confirmación se pierde
y el centro la entrega otra vez, no se repite, tampoco tras reiniciar la API.

**Una fila que el centro no acepta no detiene a las demás.** Si el centro rechaza un lote (400), la celda lo reenvía
fila por fila y **aparta** la que no entra: queda en `evento_salida` con su motivo en `error` y un error en el log. Lo
demás sigue saliendo. Los errores del servidor o de red no apartan nada: se reintenta el lote completo.

**Carga inicial sin huecos.** Primero se encienden los disparadores y recién después se copian los ids, con las tablas
de origen bloqueadas contra escrituras durante esa copia (un instante, una sola vez): una venta que se estuviera
guardando en ese momento entra por la carga o por su disparador, nunca por ninguno. La tabla `novedad` también
se bloquea: una novedad que se estuviera anotando espera ese instante y no se pierde.

**Límites conocidos.** Si una instalación con centro arranca alguna vez sin él, la bandeja se vacía y al volver se
reenvía todo lo que exista; lo único que no llega son las filas borradas en ese intervalo. Guardar un usuario o un
comprobante anota un evento aunque no haya cambiado nada de lo que se envía (se reenvía igual; es solo tráfico de
más). Una sola instancia de la API por celda: dos enviarían lo mismo en paralelo. El centro va **unos segundos por detrás** de la sede (hasta 5 s más lo que dure un corte). No se
envían todavía recepciones, mediciones ni saldos de crédito: el stock llega ya calculado. Los datos anteriores a la
activación llegan con la carga inicial.

### 4.22 Analítica e IA en el centro: las estadísticas de todas las sedes (fase 5)
**Qué es (26/11/26).** El dueño ve los reportes de **todas sus sedes juntas o de una** desde el centro, con los datos
del modelo consolidado (4.21). Los administradores siguen usando la analítica y el asistente de su propia sede.

**La analítica es la misma aplicación** (`analitica/`, Django, solo lectura), desplegada también en el centro:

| | En una sede | En el centro |
|---|---|---|
| Base | La de la sede, esquema `analitica` (V24) | `grifo_central`, esquema `analitica` (V3 de `ms-central`) |
| Tokens | Los de la API de la sede (`grifo-api`) | Los de `ms-central`: `GRIFO_JWT_EMISOR=grifo-central` y su JWKS |
| Quién entra | `ADMIN`, `DUENO`, `REPORTES` | Solo `DUENO` (cuenta activa según `analitica.dueno`) |
| `estacionId` | La estación de la sede | **El id de la sede** (`id` en `GET /sedes` de `ms-central`); sin él, todas |

**Por qué las mismas consultas sirven.** El esquema `analitica` del centro tiene las vistas y columnas que leen los
reportes de una sede (`analitica.despacho` conserva allí solo `id` y `manguera_id`; el resto está en `despacho_de_tanque`), pero sobre el consolidado. Como dos sedes numeran igual (las dos tienen la venta 1), cada id del centro
es único en la empresa: `sede × 1 000 000 000 000 + id de la sede` (`analitica.id_global`), con índices sobre esa
expresión, más índices por fecha. La excepción es `estacion`: en el centro es la sede, con su id pequeño. Los
productos se agrupan por código, nombre y unidad: un combustible suma entre sedes si las dos lo tienen con el mismo
código (los del catálogo, 001–008; uno que conserve un código antiguo sale en su propia fila).

**Los ids del centro son opacos.** `mangueraId`, `operadorId` o `cajaId` de un reporte del centro no sirven para llamar
a la API de una sede (sede = id ÷ 10¹²). Con todas las sedes juntas, las listas de operadores y de cierres de caja no
dicen de qué sede es cada fila: para eso se pide el reporte con `estacionId`. Una sede dada de baja se puede seguir
consultando.

**El rol de lectura del centro.** El usuario de la analítica del centro hereda `grifo_analitica_centro` (distinto del
`grifo_analitica` de una sede, porque los roles son de todo el servidor de PostgreSQL). `ms-central` no puede crear
roles: lo crea el despliegue, **antes o después** de la migración, y le da sus permisos (hay que repetirlos si una
migración posterior agrega vistas):

```sql
CREATE ROLE grifo_analitica_centro NOLOGIN;
GRANT USAGE ON SCHEMA analitica TO grifo_analitica_centro;
GRANT SELECT ON ALL TABLES IN SCHEMA analitica TO grifo_analitica_centro;
CREATE ROLE <usuario> LOGIN PASSWORD '…' IN ROLE grifo_analitica_centro;
```

**`GET /analitica/v1/estaciones`** (nuevo, en los dos lados): `[{id, codigo, nombre, activo}]`, para elegir de cuál
pedir el reporte.

**El asistente en el centro.** `ia/` con `IA_SEDES=E01=<URL de su API>,E02=…`: la petición lleva `sede` y el
asistente consulta **la API de esa sede** con el token del dueño (que cada celda acepta, 4.20); solo entra el dueño.
La sede también se puede nombrar en la propia pregunta («¿cuánto se vendió hoy en E02?»); si no se nombra ninguna, o
se nombran dos, el asistente responde pidiendo una, sin consultar nada. Una `sede` que no existe responde 422. Si las sedes no están en la misma red privada, sus URL en
`IA_SEDES` deben ser `https://`: por ahí viaja el token del dueño. El asistente no lee ninguna base ni el consolidado: ve lo que el dueño
puede ver en esa sede, en vivo, así que necesita que la sede esté en línea. En una sede (`IA_SEDES` vacío) no cambia.

**Límites.** Los reportes del centro van unos segundos por detrás de cada sede y, tras un corte, hasta que la sede se
ponga al día. El stock y la merma siguen sin estar en la analítica (los da la API de cada sede; el stock de cada
tanque sí está en `analitica.tanque` del centro). El asistente del centro responde de una sede a la vez, salvo los precios, el quiebre de
stock (4.12), la comparación de las sedes (abajo) y «¿qué hago ahora?» (los pendientes, 4.28), que responden de toda
la empresa.

**Consulta `comparar_sedes`: las ventas de las sedes por mes (04/12/26).** Solo para el **DUEÑO** y solo en el
asistente del **centro** (`IA_SEDES` e `IA_CENTRO_URL` definidos): «compara las ventas de los últimos meses de todas las
sedes», «¿qué sede vendió más este año?», «compara E01 y E02 en los últimos 3 meses». En una sede no existe (no entra al
enum de la elección ni a las palabras clave): un administrador solo ve su sede.
- **Fuente:** `GET {IA_CENTRO_URL}/api/v1/reportes/meses?desde=AAAA-MM&hasta=AAAA-MM[&sede=CODIGO]` de `ms-central`, con
  el token del dueño, aunque la pregunta nombre una sede. Responde `sedes`, `meses` (una fila por mes × sede, con ceros
  si no hubo ventas) y `totalesPorSede` (ventas, total y ticket promedio del rango). Máximo 24 meses.
- **Rango, de las palabras de la pregunta** (`herramientas.rango_de_meses`; el periodo de la elección no aplica y va
  como `hoy`): sin otro, **los últimos 6 meses contando el actual**; «este año», de enero al mes actual; «el año
  pasado», enero a diciembre de ese año; «los últimos N meses» (en cifras o en palabras), N meses contando el
  actual, como el rango por defecto (nunca más de 24 en total); «el mes pasado», solo ese; «este mes», solo el actual.
- **Sedes:** las que nombra la pregunta (código o nombre, como en el resto del centro); una sola va en `sede=`, varias
  se filtran de la respuesta. Sin nombrar ninguna, todas: la `sede` de la petición o del turno anterior no la recorta.
  Solo si nombra una la respuesta se presenta como de esa sede.
- **Qué responde** (siempre la plantilla en código, sin redacción del modelo: la verificación de cifras no distingue de qué sede es cada una): bloque
  «Ranking del periodo» (cada sede por el total del rango, con sus ventas y su ticket promedio; la que más y la que
  menos vendió, con la diferencia en soles y en %), «Por sede» (el mejor y el peor mes, **sin contar el mes en curso**,
  que va a medias) y «Último mes frente al anterior» (el último mes completo del rango frente al anterior, por sede: subió
  o bajó cuánto y en %). Los totales, las ventas y el ticket los da la API: **el asistente no suma dinero**; solo resta y
  saca el porcentaje entre dos cifras de la API, con `Decimal`, y las deja en los hechos. Contra cero no hay porcentaje
  («la que menos vendió no tuvo ventas», «el mes anterior no tuvo ventas»). Con un solo mes no hay comparación mensual.
- **Si el centro no tiene la ruta** (404, o 403 por su `denyAll` mientras no se habilite; quien pregunta ya se comprobó
  que es el dueño), o está caído: «La comparación de las sedes por mes todavía no está disponible en el centro…», sin
  error. Un 401 se propaga.
- **Sin modelo, las palabras clave** (`modelo.COMPARAR_SEDES`): «compar…» con «sedes» (o grifos, estaciones) en plural,
  «¿qué/cuál sede … más/menos/mejor/peor?», «ranking de sedes», dos códigos de `IA_SEDES` con «compara/vende/más», o
  «todas las sedes / cada sede» con «meses/año». Va después del quiebre de stock y antes de todo lo demás. «Compara con el
  mes pasado», de una sede, no la elige. Al modelo se le ofrece con `prompts/elegir_centro.md`, solo en ese caso.
- **Después** se sugieren las ventas de hoy, los precios y cuándo se acaba cada combustible. En el banco de evaluación
  sus casos llevan `"centro": true` y se califican como en el centro.

### 4.23 La puerta del dueño: su app contra el centro (fase 6)
**Qué es (26/11/26).** La app del dueño hablaba con la API de **una** sede. Ahora apunta al **centro**, que le ofrece
**las mismas rutas con la misma forma**, pero para todas las sedes: en la app solo cambia la dirección
(`api.base.url`). En el centro «la estación» es la sede y su `estacionId` es el id de la sede.

| Ruta que usa la app | Quién responde en el centro | De dónde sale |
|---|---|---|
| `POST /api/v1/auth/login` | `ms-central` | La cuenta del dueño (responde también `tipo` y `expiraEnSegundos`, como una sede) |
| `GET /api/v1/monitoreo/resumen` | `ms-central` | Le pide su resumen **en vivo a cada sede**, con el token del dueño, y los reúne |
| `GET /api/v1/monitoreo/estaciones/{id}` | `ms-central` | La sede `id`, en vivo |
| `POST /api/v1/estaciones/{id}/bloqueo` | `ms-central` | Deja la orden (4.20) **y además** lo intenta en el acto en la sede |
| `GET /api/v1/reportes/diario`, `semanal`, `mensual` | La analítica del centro (4.22) | El modelo consolidado |
| `GET /api/v1/reportes/serie`, `serie/dias` | `ms-central` | El modelo consolidado (hasta 92 días; el día es el de Lima) |
| `GET /api/v1/reportes/meses?desde=AAAA-MM&hasta=AAAA-MM[&sede=E01]` | `ms-central` | El modelo consolidado (04/12/26): ventas vigentes por mes de Lima y sede, para comparar. Una fila por **cada** mes × sede del rango (con ceros si no hubo ventas; `ticketPromedio` nulo), ordenada por mes y código; `ventas`, `total` (2 decimales), `ticketPromedio` (total / ventas, HALF_UP) y `volumenes` por unidad. Trae además `sedes` (todas las registradas, o la pedida) y `totalesPorSede`. Hasta 24 meses, entre 2000 y 2100; falta un mes, 400; mes mal escrito o fuera de esos años, `desde` > `hasta` o más de 24 meses, 422; sede inexistente, 404 |
| `GET /api/v1/productos` | `ms-central` | Los combustibles del catálogo que alguna sede vende; su `id` es el número de su código (`002` → 2) |
| `GET /api/v1/productos/{id}/precios-por-estacion` | `ms-central` | El precio vigente en cada sede, pedido a cada una |
| `PUT /api/v1/productos/{id}/precio` | `ms-central` | 409: los precios los publica `ms-precios` |
| `GET /api/v1/novedades` | `ms-central` | Las novedades de todas las sedes, de la base del centro (4.29); `sede=<código>` filtra |
| `POST /api/v1/asistente/preguntar` | El asistente del centro (4.22) | La sede se nombra en la pregunta («…en E02») o va en `sede` |

**Si una sede no responde** (sin internet, apagada), el resumen no falla: esa sede aparece con **lo último que
sincronizó** —sus ventas de hoy y el stock de sus tanques, del consolidado— y la alerta «Sin conexión con la sede
desde las HH:MM: se muestra lo último que sincronizó». Sus islas, cajas abiertas y últimas ventas van vacías: eso solo
lo sabe la sede. Sus precios no aparecen hasta que vuelva. Mientras alguna sede esté así, el resumen **no da** la
comparación con ayer (`ayerMismaHora` y `variacion` van en nulo): el total de hoy la incluye y el de ayer no, y la
variación saldría falsa. Si la sede respondió pero **no aceptó** la consulta (401 o 403: no confía en la llave del
centro), la alerta lo dice —«La sede no aceptó la consulta (401)»— en vez de hablar de un corte.

**Esta es la única parte del centro que llama a una sede**, y solo cuando el dueño pide ver o hacer algo, con **su**
token: la sede decide qué le deja ver (4.20). El funcionamiento de una sede nunca depende de estas llamadas. Tiempos
cortos (1 s para conectar, 4 s para leer); las sedes se consultan **todas a la vez** y el centro espera como mucho
6 s en total, así que una sede colgada no retrasa a las demás. La dirección de cada sede sale de
`GRIFO_CENTRAL_CELDAS` (`E01=http://…,E02=…`, la interna) o, si no está, de su URL pública del registro.

**Lo que la sede envíe y el centro no conozca pasa tal cual** a la app (las respuestas se tratan como árboles JSON):
una sede más nueva que el centro no pierde campos. Los montos se leen y se suman como decimales exactos. Un
combustible es el mismo en dos sedes si el número de su código coincide (`002` y `2`).

**Límites.** El historial de precios (`GET /productos/{id}/precios`) responde vacío en el centro. La comparación «ayer
a esta hora» de una sede sin conexión no se calcula. El asistente responde de una sede a la vez (salvo precios y quiebre de stock, 4.12). El panel web sigue
siendo solo del administrador de cada sede.

### 4.24 Contratos del personal e historial laboral (V33)
Diseño: `docs/superpowers/specs/2026-11-27-contratos-del-personal-design.md`. Para llevar desde cuándo trabaja cada
persona, con qué contrato, y cuántos días trabajó y faltó desde el primer día hasta el fin de su contrato.

- **Contratos** (`contrato_trabajador`): un trabajador tiene contratos sucesivos que **no se cruzan** (el servicio lo
  comprueba con la fila del trabajador bloqueada; 409 «Se cruza con el contrato del …»). Cada uno: `tipo`, `cargo`,
  `fechaInicio`, `fechaFin` y `observacion`. No se editan: un contrato se **termina antes**
  (`POST /trabajadores/{id}/contratos/{contratoId}/termino {fecha, motivo}`, la fecha dentro del contrato; 422 si ya
  se terminó o está anulado) y se registra otro. Uno **mal registrado se anula**
  (`POST …/{contratoId}/anulacion {motivo}`): deja de contar para los cruces, el contrato vigente y el historial
  laboral, pero sigue en la lista con estado `ANULADO` y su motivo. Registrar, terminar y anular quedan en el historial
  de cambios (entidad `CONTRATO`), y las dos últimas bloquean la fila del contrato.

  | `tipo` | Fecha de fin | `planilla` (se deduce, no se elige) |
  |---|---|---|
  | `INDETERMINADO` | No lleva (422) | `PLANILLA` |
  | `PLAZO_FIJO` | Obligatoria, hasta 5 años (contando los plazos fijos seguidos) | `PLANILLA` |
  | `TIEMPO_PARCIAL` | Opcional | `PLANILLA` |
  | `LOCACION_SERVICIOS` | Obligatoria | `RECIBO_HONORARIOS` |
  | `PRACTICAS` | Obligatoria | `CONVENIO_FORMATIVO` |

  **Tope de 5 años:** el art. 74 del D. Leg. 728 lo pone a la suma de contratos sujetos a modalidad seguidos; pasado
  ese tope el contrato es indeterminado. Se suman los plazos fijos contiguos (uno empieza el día siguiente al fin del
  otro) antes y después del nuevo; 422 si la cadena llega a 5 años.
- **Respuesta** (`ContratoResponse`): además `finEfectivo` (el término si se terminó antes; si no, el fin),
  `duracionMeses` y `duracionDias` (del pactado; nulos sin fin), `estado` (`FUTURO`, `VIGENTE` —el último día todavía
  lo es—, `VENCIDO`, `TERMINADO` o `ANULADO`), `venceEnDias` (solo vigente con fin), `vencePronto` (vence en 30 días o
  menos), `registradoPor` y `motivoAnulacion`.
- **Rutas:** `GET /trabajadores/{id}/contratos` (ADMIN y DUENO; del más reciente al más antiguo) y
  `POST /trabajadores/{id}/contratos` (ADMIN, 201). `TrabajadorResponse` gana `contratoVigente` (el que rige hoy o nulo).
- **Fecha de ingreso:** **solo se adelanta**. Si un contrato empieza antes que la fecha de ingreso del trabajador, la
  fecha pasa a ese inicio y queda en el historial («Fecha de ingreso … adelantada»). Un contrato registrado hoy para
  alguien que ya trabajaba no borra sus años: su fecha de ingreso no cambia.
- **Historial laboral** (`GET /personal/{trabajadorId}/historial-laboral`, solo ADMIN, como el resto de las horas del
  personal): `{fechaIngreso, desde, hasta, diasComoEmpleado, contratoVigente, total, porContrato: [{contrato, resumen}]}`.
  **Solo cuentan los días con vínculo:** los de cada contrato (hasta hoy) y, si su fecha de ingreso es anterior a su
  primer contrato registrado, ese tramo (`antesDelPrimerContrato`: los que ya trabajaban cuando se empezó a registrar
  contratos). Los **huecos** entre contratos no cuentan para `diasComoEmpleado` ni para `total`, y se listan en
  `huecos` (`{desde, hasta, dias}`). `desde` y `hasta` son el primer y el último día con vínculo; sin contratos
  registrados, desde su ingreso hasta hoy. `total` es la suma de los resúmenes de esos tramos (no se cruzan), y cada
  `resumen` es un `ResumenDeTrabajador` con las mismas reglas del resumen por período (4.14), **sin su límite de 93
  días**. Un contrato que todavía no empieza trae `resumen` nulo.
- **Panel:** la ficha del trabajador muestra «Contrato y antigüedad» (ingreso, antigüedad en días, contrato vigente con
  su planilla y su vigencia, «Vence en N días» en ámbar si vence pronto, o «Sin contrato vigente»), «Desde su ingreso»
  (con los días antes del primer contrato y los huecos, si los hay) y la tabla de contratos con lo trabajado y faltado
  en cada uno; desde ahí se registra, se termina y se anula un contrato. Al elegir **locación de servicios** el
  formulario avisa que es un contrato civil sin horario ni control de asistencia (programarle turnos o faltas puede
  desnaturalizarlo). La **lista de Personal** muestra a todos (administrador y dueño) el tipo del contrato vigente,
  «Vence en N días» en ámbar si vence pronto y «Sin contrato vigente» para quien está activo sin contrato.
- No se guarda remuneración, régimen de pensión ni documentos (no se pidió).

### 4.25 Resiliencia: cortacircuitos y fallback

Dos llamadas a otros servicios pasan por un **cortacircuito** (*circuit breaker*, Resilience4j 2.4.0 con su arranque
para Spring Boot 4; sin Spring Cloud): las dos en que **una persona espera la respuesta**. Mientras el destino
responde, el cortacircuito está **cerrado** y la llamada pasa. Si el destino falla, se **abre**: la llamada ya no se
intenta y en su lugar corre el **fallback**, que es la misma salida de respaldo que el sistema ya tenía, solo que llega
en el acto y no tras esperar el tiempo completo. Pasado un rato se pone **medio abierto**, deja pasar unas llamadas de
prueba y, si salen bien, se cierra solo.

| Servicio | Llamada | Cortacircuito | Fallback con el circuito abierto |
|---|---|---|---|
| `ms-central` | Puerta del dueño → API de una sede (`ClienteDeCeldas`) | `sede-<código>`, uno por sede | La sede cuenta como sin respuesta: el resumen la muestra con «Sin conexión con la sede» y lo último que sincronizó; el bloqueo queda como orden para su latido |
| `api` (sede) | DNI y RUC → Decolecta (`ConsultaDecolecta`) | `decolecta` | Error temporal «El proveedor de consultas no respondió», el de siempre |

**Por qué solo esas dos.** Las demás llamadas entre servicios corren en segundo plano y ya tienen su propio respaldo,
así que un cortacircuito ahí no le ahorra espera a nadie: el envío de eventos y el latido de la sede (bandeja de
salida con espera creciente, 4.21), la sincronización de precios (la sede sigue con los que tiene, 4.17), los avisos de
`ms-precios` (reintento con espera), el panorama de precios (caché de 60 s y pausa de 20 s tras una falla, 4.17) y los
comprobantes a SUNAT (cola con reintento, 4.4). Se evaluó y se descartó el 28/11/26.

**Umbrales** (los mismos en los dos servicios, en `application.properties`; cada uno con su variable):

| Qué | Valor | Variable |
|---|---|---|
| Llamadas que se miran | las últimas 10 | `GRIFO_CORTACIRCUITO_VENTANA` |
| Desde cuántas se evalúa | 5 | `GRIFO_CORTACIRCUITO_MINIMO` |
| Porcentaje de fallas que lo abre | 50 | `GRIFO_CORTACIRCUITO_FALLAS` |
| Cuánto queda abierto | 30 s | `GRIFO_CORTACIRCUITO_ABIERTO` |
| Llamadas de prueba en medio abierto | 3 | `GRIFO_CORTACIRCUITO_PRUEBAS` |

**Qué cuenta como falla:** que el destino no responda (conexión rechazada, tiempo agotado) o responda 5xx. **No
cuenta** un 4xx de la sede (respondió y dijo que no), ni en Decolecta un documento inexistente, un token rechazado o el
cupo agotado. Que el centro no tenga la dirección de una sede es configuración y tampoco cuenta.

**Cómo está hecho.** El cortacircuito se pide al `CircuitBreakerRegistry` y la llamada se decora en código: en el
centro el nombre depende de la sede (uno por sede, para que la caída de una no corte a las demás) y en Decolecta la
llamada es interna de la clase. En el centro, el circuito abierto sale como `CircuitoAbiertoException` (una
`RestClientException`), que la puerta del dueño ya trataba como «la sede no respondió».

**Verlo.** `/actuator/health` de `ms-central` y de la API de cada sede lista sus cortacircuitos con su estado
(`components.circuitBreakers`); uno abierto **no** vuelve DOWN al servicio. `/actuator` no se publica: se consulta por
la red privada. Cada cambio de estado deja una línea en el log («Cortacircuito «sede-E03» ABIERTO…», «…cerrado…»).

**Límites.**
- Tras un corte breve, una sede puede verse «sin conexión» hasta 30 s más (el tiempo que el cortacircuito queda
  abierto).
- `app-a` y `app-b` llevan cada una sus cortacircuitos: cada una necesita sus propias 5 fallas.
- Las pruebas de `ms-central` no cargan el `application.properties` principal: los umbrales se repiten en el de
  pruebas.

### 4.26 Tanque sin stock: se avisa, no se bloquea

La venta **no mira el stock**: `POST /ventas` solo exige manguera, surtidor, isla y tanque activos. Con el tanque en 0
se vende igual y el stock queda negativo. Es a propósito (decisión del 28/11/26): el stock es **teórico** (recepciones
menos despachos, GRIFO-26), así que si falta registrar una cisterna el sistema dejaría de vender con el tanque lleno.

En su lugar se avisa, cuando el stock teórico del tanque es **≤ 0**:

| Dónde | Qué se ve |
|---|---|
| Terminal de venta | `GET /terminales/actual` marca cada manguera con `sinStock`. Al elegir una marcada: «Según el sistema este tanque está sin stock. Puedes vender; avisa al administrador.» «Generar venta» sigue habilitado |
| Monitoreo (`alertas`) | «Gasohol 90 (T1) sin stock según el sistema: revisa si falta registrar una recepción», en vez de «al −0.1 %: nivel crítico». Llega igual al panel, al resumen del dueño y a la app móvil |

- El `nivel` del tanque no cambia: sigue siendo `CRITICO` (no hay un cuarto valor).
- Un tanque **sin ninguna recepción registrada** tiene stock 0 y también sale «sin stock».
- En la terminal el dato llega con el panel: se refresca con los avisos en vivo o cada 30 s de respaldo, no en el
  instante de cada venta.
- La venta no lee el stock ni puede fallar por él: el cálculo vive en las lecturas (`PanelTerminalService`,
  `MonitoreoService`) y, después del commit y en otro hilo, en la novedad `tanque_sin_stock` (4.29).

### 4.27 Hallazgos: los patrones que el asistente convierte en avisos

Primera parte del **asistente con iniciativa** (28/11/26): que la IA avise sola, con datos cruzados, y proponga; quien
administra decide. El reparto: **la analítica calcula hallazgos; el asistente decide qué avisar, a quién, cruza y
conversa.** Esta sección cubre lo hecho; el asistente todavía no los consume.

**`GET /analitica/v1/hallazgos?estacionId=&hasta=`** (solo `ADMIN` y `DUENO`; en el centro, solo el dueño: nombran
personas). Mira los cierres de caja de los **últimos 30 días** (por la fecha de la caja, hasta `hasta`, por defecto hoy)
y los compara con los **30 anteriores**. Devuelve una lista, lo más grave primero:

| Tipo | Cuándo existe |
|---|---|
| `caja_descuadre_operador` | Un operador con al menos 5 cierres, 3 descuadres y 30 % de sus cierres descuadrados |
| `caja_descuadre_turno` | Lo mismo para un turno de una sede, si descuadran **dos o más** personas (si es una sola, es hallazgo de esa persona) |
| `caja_impecable_operador` | Un operador con 8 cierres o más y ninguno descuadrado: para reconocerlo |
| `venta_posible_duplicada` | Un operador con al menos un par de ventas iguales seguidas en una caja de un día de los últimos 7 (ver abajo) |

Cada hallazgo lleva `clave` (estable: `tipo:estación:sujeto`), `estacionId`, `estacionCodigo`, `sujeto`, `ventana`,
`cifras` y `anterior` (cierres, descuadres, faltante, sobrante, neto, porcentaje, operadores con descuadre),
`tendencia` y `gravedad`.

- **Descuadre:** diferencia mayor que la tolerancia (S/ 1.00). Los céntimos cuentan como caja cuadrada.
- **Tendencia:** `nuevo` (antes no era un patrón), `empeora` o `mejora` (10 puntos de porcentaje o más), `igual`. Un
  patrón que **dejó de cumplirse** sale una vez como `mejora` con gravedad 0, para que el asistente pueda decir que se
  corrigió; sin cierres recientes no se afirma nada.
- **Gravedad:** 1 a 3, por el porcentaje (45 % → 2, 60 % → 3) o el faltante acumulado (S/ 80 → 2, S/ 200 → 3). Los
  reconocimientos y las mejoras llevan 0.
- **Qué no hace:** no decide si se avisa, no propone nada y no escribe en la base. Contar, sumar y comparar períodos es
  estadística; la decisión es del asistente y de la persona.

**Posible venta duplicada** (`venta_posible_duplicada`, 29/11/26). Una venta cobrada y facturada dos veces deja dos ventas
iguales con segundos de diferencia. Se busca en los **últimos 7 días** (por la fecha de la caja, hasta `hasta`), aparte
de la ventana de 30 días de caja, y sale un hallazgo por **operador y día de caja** (`clave`:
`venta_posible_duplicada:estación:operador:AAAA-MM-DD`).

- **Par:** dos ventas **iguales y consecutivas** de la misma caja, registradas con **120 segundos o menos** de diferencia.
  «Iguales»: la misma lista de (manguera, importe) y la misma de (medio de pago, monto), sin importar el orden. Cada
  venta se compara con la anterior igual a ella de su caja (aunque haya otra distinta en medio): tres iguales seguidas
  son dos pares. Como en la API (4.3), una venta anulada o con el comprobante `ANULADO` **no se empareja**: con A, B
  (anulada) y C iguales, A y C forman el par si están a 120 s o menos.
- **Corregido:** `corregidos` cuenta las ventas anuladas (o con el comprobante `ANULADO`) que eran iguales a otra venta
  de su caja con 120 s o menos de diferencia (la analítica no sabe en qué orden se anuló: no reconstruye el par). `pares`
  son los pares entre ventas no anuladas (y `cuenta`, lo mismo). Si de un día solo hay corregidas sale un hallazgo con
  `gravedad` 0, `cuenta` 0 y `tendencia` `mejora`; si hay pares, la `tendencia` es `nuevo`.
- **Confirmado en la terminal:** un par cuya segunda venta tiene `confirmo_parecida` (el operador dijo que era otra
  venta) y cuya caja no tiene respaldo baja la sospecha: `sospechosos` cuenta los pares sin confirmar más todos los
  pares (confirmados o no) de una caja con respaldo. Dos ventas iguales legítimas son frecuentes.
- **Respaldo de caja:** `respaldoDeCaja` es verdadero si alguna caja del día con pares ya está cerrada, repitió efectivo
  (`efectivoRepetido` > 0, el efectivo de las segundas ventas) y su faltante (`-diferencia`) es al menos ese efectivo
  menos la tolerancia (S/ 1.00): el dinero repetido falta en caja. Se evalúa caja por caja. `faltanteDeCaja` suma los
  faltantes de las cajas con pares y `cajaEstado` es `ABIERTO` si alguna sigue abierta.
- **Gravedad** (con `sospechosos`, no con `pares`): 3 con 3 sospechosos o más, o con 2 pares con respaldo; 2 con 2
  sospechosos, o con 1 par con respaldo; 1 con cualquier otro par (también si todos están confirmados y sin respaldo);
  0 si no hay pares.
- **Cifras:** `fecha`, `pares`, `sospechosos`, `corregidos`, `confirmadas` (pares cuya segunda venta la caja confirmó
  como distinta, con `confirmo_parecida`), `montoRepetido` (total de las segundas ventas), `efectivoRepetido`, `cajaEstado`,
  `faltanteDeCaja`, `respaldoDeCaja` y `detalle`: hasta 5 pares, los más recientes primero, con `primera` y `segunda`
  (`SERIE-NÚMERO` del comprobante con el número en 8 dígitos, `B003-00000152`, como lo muestran la API y la terminal; o
  `null`), `hora` de la segunda (Lima), `segundos`, `manguera` (surtidor y número de
  la primera línea), `importe`, `medios`, `segundaEnCola` (su comprobante está `PENDIENTE` o `ENVIADO`) y `confirmada`.
- **Datos:** una sola consulta a las vistas de analitica (`venta`, `venta_detalle`, `pago_venta`, `comprobante`, ...), igual
  en la sede y en el centro. Con 47 mil ventas pedía 2,4 s por recorrer `pago_venta` y `comprobante` por cada venta; V35
  agrega los índices por `venta_id` (el centro ya los tiene) y baja a 9 ms.

Umbrales por variable de entorno en la analítica: `GRIFO_HALLAZGOS_TOLERANCIA_CAJA`, `_MINIMO_CIERRES`,
`_MINIMO_DESCUADRES`, `_PORCENTAJE`, `_MINIMO_IMPECABLE`, `_FALTANTE_MEDIO`, `_FALTANTE_GRAVE`; los de la posible venta
duplicada, `GRIFO_HALLAZGOS_DUPLICADAS_DIAS` (7), `_SEGUNDOS` (120), `_TOLERANCIA` (1.00) y `_MAXIMO_PARES` (5).

**Límites.** La historia simulada no tiene descuadres: hasta sembrarlos con `datos/semillas/patrones_de_caja.sql`
(patrones con respuesta conocida; ver `datos/semillas/README.md`), la lista solo trae reconocimientos.
Faltas, tardanzas, merma y precios no salen de aquí: sus reglas ya están en Spring y en el asistente, que los llevará
al mismo formato. Las cajas que siguen abiertas de días anteriores (`caja_abierta_de_dias_anteriores`) tampoco: el
asistente las lee de la API de cada sede (4.28).

### 4.28 Avisos por iniciativa: el asistente habla primero

Segunda parte del asistente con iniciativa (28/11/26). Sin que nadie pregunte, el asistente revisa los hallazgos (4.27),
decide cuáles merecen aviso, los redacta y los deja **en el chat de la persona**, que puede seguir conversando ahí.
Propone; **decidir es de quien administra** (el asistente sigue siendo de solo consulta).

**Sin proceso propio ni credenciales.** La revisión la piden el panel o la app con el token de quien mira:

| Ruta | Qué hace |
|---|---|
| `POST /api/v1/asistente/avisos/revisar` | Revisa y devuelve `{nuevos, sinLeer}`. La revisión real ocurre como mucho cada `IA_AVISOS_CADA_HORAS` (6) por persona; entre medias responde sin consultar nada |
| `GET /api/v1/asistente/avisos` | `{sinLeer}`: avisos y novedades posteriores al último marcado como leído, sin las propias |
| `POST /api/v1/asistente/avisos/leidos` | Marca todo como leído |
| `POST /api/v1/asistente/novedades/revisar` | Escribe en el chat las novedades (4.29) que aún no vio quien mira y devuelve `{nuevos, sinLeer}`, como la de avisos (ver «Novedades en el chat») |
| `GET /api/v1/asistente/pendientes` | `{pendientes, total}`: lo que sigue sin resolver, por prioridad. Se calcula cada vez y no guarda nada (ver «Pendientes: lo que sigue sin resolver») |

Mismos roles que el asistente (dueño y administrador; en el centro, el dueño). En una sede los hallazgos son los de esa
sede; en el centro, los de todas. Mientras nadie abre el panel ni la app no se genera ningún aviso.

**Qué se avisa lo deciden reglas fijas** (`avisos.decidir`), no el modelo:

| Situación | Se avisa |
|---|---|
| Hallazgo nunca avisado | Si es un problema (`nuevo`) o un reconocimiento. Una mejora de algo que nunca se avisó, no |
| Ya avisado como problema | Si se corrigió (`mejoro`), si subió de gravedad **o trae más casos (`cuenta`) que lo avisado** (`empeoro`) o como recordatorio pasados `IA_AVISOS_RECORDAR_DIAS` (14), o `IA_AVISOS_RECORDAR_DIAS_URGENTE` (1) en los avisos de SUNAT, en los de cajas que siguen abiertas de días anteriores y en los de ventas parecidas con pares sospechosos (`cifras.sospechosos` > 0, 4.27; sin la cifra, de una analítica anterior, cuentan los `pares`) (`sigue`) |
| Ya avisado como mejora o reconocimiento | Solo si ahora es un problema |

Lo más grave primero y como mucho `IA_AVISOS_TOPE` (3) por revisión; el resto espera a la siguiente. Los recordatorios
(`sigue`) ocupan **un solo cupo** mientras haya otros avisos esperando (con el recordatorio diario, varios de SUNAT
taparían cada día lo nuevo de menor gravedad); si sobran cupos se llenan con más recordatorios. Un hallazgo de un tipo
que esta versión del asistente no conoce (una analítica más nueva que el asistente del centro) se ignora con una
advertencia en el registro, sin tumbar la revisión. La memoria de lo
avisado es **por persona** (tablas `aviso` y `revision` en el mismo archivo del historial).

**Redacción.** El modelo recibe solo los hechos de ese aviso (`prompts/avisar.md`): qué pasa, por qué importa y qué
propone revisar; no acusa ni decide. Su texto pasa por `verificacion.no_respaldados`: una cifra que no esté en los
hechos lo descarta y sale la **plantilla** armada en código. Con gravedad 3 el aviso dice que cualquier medida le
corresponde aprobarla al dueño. Un seguimiento de SUNAT, de ventas parecidas o de cajas abiertas no propone nada: ni
«Conviene …» ni renglón «Propuesta», y sus hechos no traen `propuesta`.

**Cómo queda guardado.** Un turno del historial con `pregunta` vacía y, en la respuesta, `aviso: true`,
`herramienta: "aviso"`, `eleccion: "iniciativa"`, `bloques` (título, cifras y propuesta), `contexto` (tipo, sede,
trabajador o turno, motivo) y `gesto` para PetroIA: `alerta` si el aviso trae algún problema; `contento` si es una
mejora o un reconocimiento.

**Novedades en el chat (29/11/26).** `POST /api/v1/asistente/novedades/revisar` (`novedades.py`) pide a la API de quien
mira (la sede o, para el dueño, el centro) `GET /novedades?despuesDe=<último visto>&limite=100` y escribe cada novedad
como un mensaje con una **plantilla fija: ninguna pasa por el modelo ni gasta GPU**. Al dueño se le añade « en
<sede>» antes del punto o de los dos puntos; el administrador recibe solo lo de su sede porque su API solo le da eso.

| Tipo | Texto | Gesto |
|---|---|---|
| `comprobante_rechazado` | «Se rechazó el comprobante B003-00047075: SUNAT dice «<motivo>».» (sin motivo: «…B003-00047075.») | alerta |
| `caja_con_faltante` | «La caja de Jorge Paucar (turno Mañana) cerró con S/ 20.00 de menos.» / «…de más.» | alerta |
| `estacion_bloqueada` | «La estación quedó bloqueada: <motivo>.» | alerta |
| `estacion_desbloqueada` | «La estación volvió a operar.» | tranquilo |
| `precio_cambiado` | «Gasohol Regular pasó de S/ 17.33 a S/ 17.50.» (sin anterior: «Gasohol Regular ahora está a S/ 17.50.») | tranquilo |
| `tanque_sin_stock` | «El tanque T-01 (Diésel B5 S-50) se quedó sin stock según las ventas.» | alerta |
| `ingreso_pendiente` | «Walter Huamán pide ingresar en la terminal T2 y espera tu aprobación.» | tranquilo |
| `activacion_pendiente` | «El equipo «Tablet de la isla 2» pide activarse como terminal: asígnale su terminal y apruébalo.» | tranquilo |

- *Guardado:* un turno con `pregunta` vacía y `respuesta` (el texto), `aviso: true`, `herramienta: "novedad"`,
  `origen: "plantilla"`, `novedad: <tipo>`, `gesto`, `propio`, `generadoEn` (el `cuando` de la novedad), `sede` y
  `sedeNombre`. Los gestos posibles son `tranquilo`, `alerta`, `contento` y `pensando` (este último lo pone el cliente
  mientras espera una respuesta).
- *Último visto:* tabla `novedad_vista (quien, numero)` en el archivo del historial. La primera vez se pide
  `limite=1` sin `despuesDe` y se guarda `ultimo`: no se vuelca el pasado. Después se avanza hasta la mayor novedad
  recibida; nunca retrocede, salvo que la API no traiga ninguna y su `ultimo` sea menor (números que volvieron a
  empezar).
- *Tope:* 20 mensajes por revisión. Con más pendientes se escriben las 19 más recientes y antes un resumen
  («Y 16 novedades más mientras no mirabas.», `novedad: "resumen"`, alerta si alguna resumida lo era) y se avanza al
  final. Con más de 100 pendientes, `total` dice cuántas son y las 19 últimas se piden aparte (sin `despuesDe`). En el
  historial se conservan las 200 últimas novedades por persona, aparte de los 500 turnos de la conversación.
- *Propio:* quien hizo la acción (`autor` igual a su usuario) recibe el mensaje en el chat con `propio: true`, que no
  cuenta como no leído (`sinLeer` excluye los propios). El dueño no tiene cuenta propia en la sede: lo que ordena desde
  el centro (bloquear o desbloquear) lo firma su cuenta espejo, `<usuario del centro, cortado a 33>@centro`
  (`DuenoDelCentro.nombreLocal`), y es suyo solo cuando mira a través del centro: un administrador de la sede que se
  llame igual no coincide con el nombre espejo. En el centro (`IA_SEDES` puesto) se compara **solo** con ese nombre
  espejo, nunca con el usuario tal cual: lo que hizo en una sede un administrador con el mismo usuario que el dueño le
  llega al dueño como no leído; sin `IA_SEDES` se compara solo con el usuario. Un `precio_cambiado` con `origen`
  distinto de `AUTOMATICO` y no nulo (fijado a mano en ms-precios) también se toma como suyo (solo para el dueño).
- *Sin duplicados:* la API se consulta fuera de toda transacción; después, en una sola `BEGIN IMMEDIATE`, se relee el
  último visto, se descartan las ya escritas, se escriben los turnos y se avanza. Dos pestañas o los dos procesos del
  servicio no escriben la misma novedad dos veces.
- *Un solo cliente recibe `nuevos`:* cada novedad va en `nuevos` solo a la primera revisión que la pide. Otra pestaña u
  otro equipo de la misma cuenta recibe `nuevos: []` con un `sinLeer` mayor y la recupera del historial
  (`GET /api/v1/asistente/historial`; ver «En el panel»).
- *Nunca falla la pantalla:* ya identificada la persona, si la API o el centro no dan las novedades responde 200 con
  `nuevos: []` y su `sinLeer` real, y no avanza: la siguiente revisión lo reintenta. Si no se puede saber quién mira,
  responde como la revisión de avisos (401, 403 o el error de la API al comprobar la sesión): un `sinLeer: 0` falso
  borraría el contador en cada sondeo. Una novedad de un tipo desconocido o sin un dato se salta (queda en el log) y se da
  por vista, para que no trabe las siguientes.
- nginx la atiende con su `location =` exacta y el límite general en la sede y en el borde: se pide cada 20 s por
  pantalla abierta.

**De dónde salen los hallazgos.** Todos llegan al mismo formato y pasan por las mismas reglas:

| Hallazgo | Fuente | Quién lo recibe |
|---|---|---|
| Cajas que no cuadran (operador, turno) y cajas impecables | Analítica (4.27) | Administrador de la sede; dueño (todas las sedes) |
| `asistencia_faltas`, `asistencia_tardanzas`, `asistencia_puntual` | `GET /personal/resumen` de los últimos 30 días completos y de los 30 anteriores: las faltas y tardanzas las cuenta la API (4.14); aquí solo el umbral (`IA_AVISOS_FALTAS` 3, `IA_AVISOS_TARDANZAS` 4, puntual con 12 días programados o más) | Solo el administrador de la sede |
| `merma_tanque` | Las reglas de `merma.py` (4.12) sobre los últimos 7 días: operativa (2) o posible fuga (3); tolerable solo sirve de seguimiento | Administrador y dueño, sede por sede |
| `sunat_sin_entregar` | `GET /comprobantes/envios` (4.9) de cada sede, con su desglose por `causas`. Gravedad 1: hay cola desde hace más de `IA_AVISOS_SUNAT_HORAS_EN_COLA` (1); 2: algún comprobante en cola (`PENDIENTE` o `ENVIADO`) vence en menos de 24 horas; 3: alguno ya venció; 0 solo con la cola vacía (`enCola` 0): sirve de seguimiento. Con cola de menos de una hora y nada por vencer no se emite (no está entregado: no puede dar por resuelto lo avisado). Cita el vencimiento más cercano: el comprobante en cola más próximo a vencer (de `vencenPronto`) o, si no hay, el que venció primero (de `vencidos`). `cuenta` = en cola por vencer + vencidos | Administrador y dueño, sede por sede |
| `sunat_rechazados` | Los `rechazadosRecientes` de la misma consulta. Gravedad 2; 3 si un rechazado ya está en `vencidos`. `cuenta` = rechazados recientes. Sin seguimiento: con la lista vacía no se emite. Un rechazo sin número o sin mensaje se cita sin lo que falta («sin mensaje de SUNAT») | Administrador y dueño, sede por sede |
| `sunat_certificado` | `certificadoVence` y `faltaCertificado`: gravedad 1 a `IA_AVISOS_CERTIFICADO_DIAS` (30) días o menos, 2 a `IA_AVISOS_CERTIFICADO_DIAS_URGENTE` (7) o menos, 3 si venció o falta; más de 30 días no se emite | Administrador y dueño, sede por sede |
| `venta_posible_duplicada` | Analítica (4.27): pares de ventas iguales con menos de dos minutos entre una y otra, por operador y día de caja. `cuenta` = pares sin corregir; con todos corregidos sale como seguimiento. Si todos sus pares fueron confirmados en la terminal y no hay respaldo de caja (`sospechosos` 0) se avisa una vez y se recuerda a los 14 días, no cada día: dos ventas iguales legítimas son frecuentes | Administrador de la sede; dueño |
| `precio_irregular` | El historial de precios de cada combustible: 4 cambios o más en 30 días (`IA_AVISOS_CAMBIOS_DE_PRECIO`) que además cambian de sentido 2 veces o doblan los del período anterior | Administrador y dueño, sede por sede |
| `caja_abierta_de_dias_anteriores` | `GET /cajas?estado=ABIERTO` (4.6) de cada sede: las cajas en `ABIERTO` cuyo día (`fecha`; si no viene, el de `abiertoEn` en hora de Lima) es **anterior a hoy**. Las de hoy no cuentan, ni las `ENTREGADO`. Un hallazgo por sede con todas sus cajas. Gravedad 1: la más antigua es de ayer; 2: lleva dos días o más (nunca 3); 0 sin ninguna: sirve de seguimiento. `cuenta` = cajas | Administrador de la sede; dueño (en el centro, sede por sede), como los demás avisos de cajas |

Merma, precios y SUNAT son fuentes secundarias: si una sede no responde, se avisa lo demás (un 403 o 404 de
`/comprobantes/envios` es «sin hallazgos de SUNAT», no un error). Una sede de versión anterior no trae `causas`: el aviso
sale sin desglose. Lo de SUNAT y las ventas parecidas con pares sospechosos son urgentes: se recuerdan cada día mientras sigan (`sigue`; una
venta parecida confirmada en la terminal y sin respaldo de caja, a los 14 días), y vuelven
(`empeoro`) apenas hay más comprobantes por vencer o más pares sin corregir. La tabla `aviso` guarda esa `cuenta`
(columna añadida con `ALTER TABLE` si falta, sin perder lo ya avisado). La fuente y el armado de estos avisos están en
`avisos_sunat.py`.

**Cajas que siguen abiertas de días anteriores (3/12/26).** El sistema permite una sola caja abierta por operador
(4.6): si nadie la entrega ni la cierra, al día siguiente el operador ingresa, **no se le pide el monto inicial** y sus
ventas se suman a la caja vieja, sin que nadie se entere. El aviso (`avisos_caja_abierta.py`) dice cuántas cajas son, de
quién es cada una (el operador), desde cuándo está abierta («01/12/2026 07:58», hora de Lima) y cuántos días lleva, y
propone que el operador la entregue y que el administrador la cuente y la cierre. Lleva a la sección `cajas`.

- *Regla:* estado `ABIERTO` y día de la caja anterior a hoy en Lima. Los días se cuentan en código, de fecha a fecha
  (una caja del 01/12 lleva 2 días el 03/12), nunca por el modelo. Las `ENTREGADO` sin cerrar no entran: el operador ya
  cumplió y lo pendiente es del administrador, que es quien recibe el aviso (el monitoreo ya las cuenta, 4.8).
- *Un aviso por sede:* todas las cajas de la sede van en un solo aviso, la más antigua primero. Se detallan hasta 5; de
  las demás se dice cuántas son (`cajas_sin_detallar`). No se cruza por persona con los demás avisos de ese operador.
- *Cuándo vuelve:* la primera vez (`nuevo`); si hay más cajas que las avisadas o la más antigua pasa de un día a dos
  (`empeoro`); cada día mientras siga (`sigue`, urgente); y una vez como seguimiento cuando ya no queda ninguna
  (`mejoro`, sin propuesta). Si una caja se cierra y otra queda abierta el mismo día, la cuenta no sube: lo dice el
  recordatorio del día siguiente.
- *Fuente secundaria:* un 403 o un 404 de `/cajas` es «sin hallazgo»; si la sede no responde se avisa lo demás.
- *Redacción:* los hechos llevan `cajas_abiertas_de_dias_anteriores`, `cajas` (`operador`, `turno`, `abierta_desde`,
  `dias_abierta`) y la ventana (`desde`, `hasta`); la redacción del modelo se descarta si alguna cifra no está ahí o si
  no nombra al operador de cada caja detallada. Como las fechas traen números sueltos que respaldarían por casualidad
  «lleva 1 día» o «hay 12 cajas», aquí además todo «N días» debe ser el `dias_abierta` de alguna caja y todo «N cajas»,
  la cantidad o las sin detallar (en cifras o en letras, del dos al veinte). Su `contexto` no lleva consulta de seguimiento: la consulta `cajas`
  habla de cierres y descuadres.
- *Límite conocido:* el turno Noche (22:00 a 06:00) cruza la medianoche; su caja, abierta ayer, cuenta como «de un día
  anterior» si la revisión ocurre de madrugada, antes de que termine el turno. La respuesta de `/cajas` no trae las horas
  del turno y `GET /programacion/turnos` es solo del administrador (el dueño no la lee), así que no se distingue.

**Redacción de SUNAT y ventas parecidas.** El desglose usa una frase fija por causa (`SIN_RESPUESTA`: «SUNAT no
respondió»; `SUNAT_NO_ATIENDE`: «SUNAT respondió que no puede atender ahora»; `SIN_FIRMAR`; `FALTAN_DATOS_EMPRESA`;
`EN_DUDA`; `SIN_INTENTAR`; `OTRA`: el mensaje recibido) y cita entre comillas el mensaje literal de la causa principal
(«El mensaje recibido fue «…»»: con `SIN_FIRMAR` o `FALTAN_DATOS_EMPRESA` no es de SUNAT); la
propuesta depende de ella (revisar la conexión, esperar y revisar el usuario SOL, cargar el certificado, etc.). Las
duraciones fijas («menos de dos minutos», «vencen en menos de un día») van en letras en la plantilla y en los hechos:
en cifras sumarían números que el modelo podría citar sin respaldo. El aviso
de venta duplicada dice «posible», detalla cada par (comprobantes, hora, manguera, importe, medios), cita el faltante de
caja junto a lo repetido en efectivo cuando hay respaldo («faltante de S/ F; lo repetido en efectivo suma S/ E») o que la
caja sigue abierta, y propone revisarlo con el operador y, si se
confirma, anular la segunda venta con una nota de crédito (cuando SUNAT acepte su comprobante, si sigue en cola). Su
`contexto` no lleva consulta de seguimiento (`herramienta`); los de SUNAT siguen con `envios_sunat`. Los de SUNAT no se
agrupan por persona; el de ventas parecidas sí, con los demás de ese operador. Sin analítica no se da por hecha
la revisión y se reintenta en la siguiente.

**Cruce por persona.** Los avisos de una misma persona (por su nombre, sin tildes ni orden) salen como uno solo:
«Varios puntos sobre …» si hay algún problema, o «Reconocimiento: …, puntual y con sus cajas cuadradas» si todo es
bueno. El tope de 3 se cuenta después de agrupar. Cada hallazgo del grupo se recuerda por separado.

Si lo nuevo es de alguien que **ya tiene un problema avisado que sigue ahí**, el aviso lo recuerda («Ya te había
avisado y sigue: …», con sus cifras): las tardanzas de hoy y el descuadre avisado ayer salen en un solo «Varios puntos
sobre …». Solo lo nuevo se anota como avisado; lo anterior conserva su fecha para el recordatorio. El modelo recibe
solo las cifras del tema del aviso (en uno de faltas no ve las tardanzas), para que no meta datos que no vienen al caso.

**Quién aprueba.** Con gravedad 3 (descuadres frecuentes o altos, 6 faltas o más, posible fuga) y en **todo** aviso de
precios, el texto dice que cualquier medida le corresponde aprobarla al dueño («Por la frecuencia o el monto, …»; en los
de SUNAT, como un certificado ausente o un plazo vencido, «Por su gravedad, …»). En el centro, el dueño recibe sus propios
avisos de cajas, merma y precios; los de asistencia no, porque esos datos no salen de la sede.

**Reparos a la redacción.** Además de las cifras, el texto del modelo se descarta si no nombra a quien trata el aviso,
si acusa o decide (robo, hurto, culpa, fraude, investigar, sancionar, despedir, denunciar), si debía mencionar al dueño
y no lo hace o, en una posible venta duplicada, si ninguna oración dice «posible» junto a «duplicad…»/«repetid…» o
alguna dice «duplicad…» sin «posible» (afirmaría que lo es) o, en un aviso de cajas que siguen abiertas, si deja sin
nombrar al operador de alguna caja o cita días o cantidad de cajas que no son los de los hechos. El modelo no recibe el nombre de quien lee: un modelo pequeño lo confundía con el trabajador del aviso.

**Seguir la conversación.** El `contexto` del aviso lleva la consulta con la que sigue: `cajas` (mes), `asistencia`
(mes), `merma` (semana) o `precios`. La consulta **`cajas`** es nueva (dueño y administrador): los cierres del período
desde el reporte, cuántos descuadran, cuánto falta o sobra y de quién es cada descuadre («¿qué cajas no cuadraron este
mes?»). Las preguntas de cajas se eligen antes que las del personal: «faltantes al cerrar su caja» no es una falta.

**Protecciones.**
- *Una revisión a la vez:* la revisión de una persona se reclama en una sola transacción antes de consultar nada; una
  recarga, otra pestaña o el otro proceso del servicio no escriben el mismo aviso dos veces. Si no se pudo revisar, el
  reclamo se devuelve.
- *Faltas en masa:* si más de la mitad del personal programado sale con faltas repetidas (y son 3 o más), lo que falla
  es el registro de asistencia y no las personas: no se avisa de faltas ni de puntualidad, y queda en el log.
- *Consulta de fondo:* si otro servicio falla durante la revisión (aunque responda 401), la ruta devuelve
  `{nuevos: [], sinLeer}` con 200: un sondeo que la persona no pidió no le muestra un error ni le cierra la sesión.
- *Fuga:* el aviso dice «posible fuga (alerta roja)» y propone revisar el tanque; no dice «hurto» por su cuenta (la
  consulta `merma` sí lo nombra cuando se le pregunta).

**Límites.** Las alertas que ya calcula `ms-precios` (4.17) no se convierten en avisos: siguen saliendo en la consulta
`precios`. La verificación comprueba que cada cifra exista en los hechos, no que el modelo la rotule bien; por eso los
bloques con las cifras exactas acompañan siempre al texto.

**En el panel.** El menú pide la revisión de avisos al entrar y cada 10 minutos (su cadencia no cambia) y muestra en
«PetroIA» lo sin leer. La burbuja de PetroIA, en todas las pantallas salvo la del asistente, pide
`POST /novedades/revisar` al entrar, cada 20 s (no mientras la pestaña está oculta) y al llegar el evento en vivo
`novedad` (que la sede emite a los administradores); en la página del asistente la revisión sigue aunque no se dibuje.
Lo nuevo va al chat y el `sinLeer` de la respuesta es el número rojo de la burbuja y del menú (el mismo). Si la
revisión falla no se muestra nada ni se reintenta: la siguiente vuelta de 20 s lo pide otra vez. Un mensaje propio no
asoma en el globito ni sube el número (ni corta el globito de otro que siga a la vista). Una novedad lleva en el chat y
en el globito («PetroIA · 08:15») la hora en que pasó (`generadoEn`), no la de cuando se escribió el mensaje; de otro
día, con su fecha («28/11 22:40»).

*Varias pestañas o equipos de la misma cuenta.* Con la pestaña oculta el panel no revisa (ni cada 20 s ni con el evento
en vivo, que la deja marcada para revisar al volver) y el chat abierto no marca nada como leído hasta que se vuelve a
ver: así no le quita las novedades a la pestaña que sí se mira. Como `nuevos` llega a un solo cliente, cuando una
revisión (de novedades o de avisos) dice más `sinLeer` que los no leídos que tiene el panel, o al abrir el chat en ese
caso, pide la última página del historial y agrega los avisos más nuevos que no tiene, hasta cubrir la diferencia:
cuentan como no leídos, cambian el gesto y asoman en el globito. Nunca repite lo ya pintado ni las preguntas; un pedido
a la vez y solo cuando cambia el número; si se marcó todo leído mientras llegaba, lo traído se pinta ya leído. Si
`sinLeer` baja porque otro equipo lo leyó todo, la cuenta con que se calcula la diferencia baja con él (lo no leído de
esta pestaña se queda): el siguiente aviso que se lleve el otro equipo también se trae. Al cambiar
de pantalla el panel de la burbuja se cierra del todo: no se vuelve a abrir solo al regresar. En el chat un aviso va sin pregunta, marcado «Aviso del asistente», con su
propuesta y un botón que envía la pregunta de detalle (por ejemplo «¿Qué cajas no cuadraron este mes?»); abrir el chat
(la página o la burbuja) los marca como leídos. Un aviso cuenta como turno anterior de la conversación, con su título
como pregunta.

**En la app del dueño.** Lo mismo contra el centro: la barra inferior pide la revisión mientras la app se ve y pone
el contador en la pestaña «PetroIA»; el chat pinta el aviso con su botón de detalle y lo marca leído. La app suma
«Ver mensajes anteriores». Sin notificaciones push: con la app cerrada no llega nada. Las novedades las pide
`AvisosDelAsistente.revisarNovedades()` como mucho cada 15 s (margen sobre la vuelta de 20 s, como el pulso de avisos
de 595 s para 10 min) y nunca con otra en curso (el pulso de avisos no cambia);
lo nuevo va al chat una sola vez y lo no leído que no es propio da el gesto (alerta > contento > tranquilo), el globito
y el «+N» hasta que se lee. La conversación vive en el grafo de las secciones: sigue al cambiar de pestaña. Los `nuevos`
los recibe solo la primera revisión que pregunta: si llega un `sinLeer` mayor que lo conocido sin `nuevos` (el panel u
otro celular se los llevó), la app lee una vez la última página del historial y toma de ahí los últimos mensajes sin
leer que no son propios (si el chat se lee mientras tanto, llegan ya leídos). Si el servidor dice que hay menos sin leer
de los que la app cuenta (otro equipo los leyó), la app le cree: descarta los más viejos para calcular esa brecha y, con
0, vuelve a tranquilo y quita el globito y el «+N». Una novedad muestra la hora en
que pasó (`respuesta.generadoEn`), no la de `cuando`, con la fecha si no es de hoy en Lima («28/11 23:10»).
La app pide `POST /novedades/revisar` en el acto al pasar a primer plano y cada 20 s mientras sigue en él
(`repeatOnLifecycle(RESUMED)` de la actividad, en todas las secciones, también en la pestaña del asistente); en segundo
plano no pide nada. La burbuja de PetroIA (56 dp, a 16 dp de los bordes, sobre la barra inferior) flota en todas las
pantallas del dueño salvo el ingreso y la pestaña del asistente; las listas dejan 80 dp libres al final para que no tape
el último elemento. El número rojo es el `sinLeer` del servidor; el globito («PetroIA · <hora>», con el «+N») asoma con
lo último que no es propio y se guarda a los 6 s; al tocarla se abre la misma conversación en una hoja inferior, que
marca todo como leído (y lo que llegue con ella abierta). Mientras la conversación espera una respuesta, el gesto es
`pensando`. Sin animaciones si el sistema las tiene desactivadas.

**A un clic del problema (2/12/26).** Cada aviso y cada novedad llevan `destino`: el nombre de la sección del panel
donde se atiende (`cajas`, `comprobantes`, `tanques`, `combustibles`, `estaciones`, `solicitudes`, `personal`). Lo decide
el código por el tipo (`avisos.DESTINOS`, `novedades.DESTINOS`), nunca el modelo, y es un nombre, no una ruta: el panel
lo convierte en el enlace «Ir a <sección>» (tocar el aviso en cualquier parte hace lo mismo) y no pinta nada si no conoce la sección. El resumen «Y N novedades más» no
lo lleva. Llega a la sección, no al registro: las novedades no traen el identificador de la caja o del tanque.

**Pendientes: lo que sigue sin resolver (3/12/26).** Los avisos y las novedades son mensajes: pasan y se pierden en la
conversación. Lo importante debe seguir a la vista **hasta que se resuelva**: es la lista «Pendientes», fija sobre el
chat de PetroIA. `GET /api/v1/asistente/pendientes` (`ia/asistente/pendientes.py`) responde `{pendientes: [...], total}`,
ya ordenado:

| Prioridad | Tipo | Cuándo es un pendiente | Fuente en la sede (con el token de quien mira) | `destino` |
|---|---|---|---|---|
| 1 SUNAT | `sunat_certificado` | no hay certificado digital, ya venció o vence en `IA_AVISOS_CERTIFICADO_DIAS` (30) días o menos | `GET /comprobantes/envios` (`faltaCertificado`, `certificadoVence`) | `comprobantes` |
| 1 SUNAT | `sunat_rechazados` | hay comprobantes rechazados emitidos en los últimos 7 días (`rechazadosRecientes`) | `GET /comprobantes/envios` | `comprobantes` |
| 1 SUNAT | `sunat_sin_entregar` | la cola lleva más de `IA_AVISOS_SUNAT_HORAS_EN_COLA` (1 h) o tiene plazos vencidos o por vencer | `GET /comprobantes/envios` (`enCola`, `colaDesde`, `vencenPronto`, `vencidos`) | `comprobantes` |
| 2 | `estacion_bloqueada` | una estación activa tiene `bloqueada: true` | `GET /estaciones` (`bloqueoMotivo`, `bloqueadaEn`) | `estaciones` |
| 3 | `tanque_sin_stock` | un tanque activo tiene stock teórico ≤ 0 (4.26) | `GET /tanques/stock?soloActivos=true` (`stockGal`, ya calculado por la sede: el mismo dato de la alerta del monitoreo) | `tanques` |
| 4 | `ingreso_pendiente` | un operador espera que se apruebe su ingreso | `GET /terminales` (`ocupante.pendiente`) | `solicitudes` |
| 4 | `activacion_pendiente` | un equipo pide activarse como terminal (4.1) | `GET /terminales/activaciones` (`referencia`, `creadaEn`) | `solicitudes` |
| 5 | `caja_abierta_de_dias_anteriores` | hay cajas en `ABIERTO` de un día anterior a hoy (Lima) | `GET /cajas?estado=ABIERTO` | `cajas` |

- **Cada pendiente:** `{clave, prioridad, tipo, titulo, detalle, destino, desde, cuenta}`. `titulo` es corto, para un
  renglón («SUNAT · 2 sin entregar», «Caja abierta hace 2 días: Jorge Paucar»); `detalle`, una frase; `destino`, el
  nombre de la sección del panel (como en avisos y novedades); `desde`, desde cuándo, en hora de Lima (ISO) o `null` si
  la fuente no lo dice (el certificado y el tanque); `cuenta`, cuántos junta. `clave` es estable mientras el problema
  siga y no lleva cifras: `<tipo>:<sede o «sede»>`, y en la estación bloqueada además su id.
- **Uno por tipo y sede:** varias cajas, tanques, ingresos o equipos se juntan en un pendiente con su `cuenta` («3 cajas
  abiertas de días anteriores») y `desde` es el del más antiguo. Las estaciones bloqueadas van una por una.
- **Orden:** por prioridad; dentro de una prioridad, lo más antiguo primero (`desde`); lo que no tiene fecha va al final
  de su prioridad y, a igual fecha, en el orden de la tabla.
- **No guarda estado.** No hay tabla, ni «leído», ni «descartado»: se calcula del estado real cada vez que se pide, con
  el token de quien mira. Por eso es persistente y no hay cómo descartar un pendiente: sale de la lista cuando la sede
  deja de mostrar el problema. Excepción que conviene conocer: `sunat_rechazados` usa la regla del aviso
  (`rechazadosRecientes`, 7 días desde la emisión) y sale por antigüedad, porque el sistema aún no reemite un rechazado
  y con «todos los rechazados» no saldría nunca.
- **Sin modelo.** Todos los textos son plantillas en código, como las novedades; no hay redacción que verificar y cada
  cifra sale de la API. **Las reglas no se repiten:** SUNAT y las cajas abiertas son los mismos hallazgos de los avisos
  (`avisos_sunat.de_sunat`, `avisos_caja_abierta.de_cajas_abiertas`; un hallazgo de gravedad 0 no es un pendiente) y el
  stock lo calcula la sede.
- **Quién lo recibe:** los mismos roles que el resto del asistente. En una sede, el administrador y el dueño; en el
  centro, solo el dueño (401 sin sesión, 403 a los demás; un centro sin `IA_CENTRO_URL`, que no puede comprobar quién
  mira, responde 403).
- **En el centro** se recorren las sedes de `IA_SEDES` con el mismo token y cada pendiente lleva además `sede` (código)
  y `sedeNombre` (el del registro del centro; el código si el centro no lo da), y su `detalle` dice « en <sede>».
- **Una fuente que falla no tumba las demás:** cada fuente se lee por separado; un 403, 404, 5xx o una respuesta con
  otra forma, o una lectura que agota su tiempo, omite solo esa fuente (queda un WARN en el log) y la ruta responde 200
  con lo demás. Solo si no se puede conectar con la sede se deja de preguntarle por las fuentes que faltan. La respuesta
  no dice qué fuentes faltaron: mientras una fuente esté caída, sus pendientes no aparecen.
- **Carga:** una lectura de identidad (`/auth/yo`) y seis lecturas por sede, en serie; en el centro, además, los
  nombres de las sedes (recordados 5 minutos).
- **En el panel** (`Pendientes.tsx`, dentro de `ChatAbierto`: la página de PetroIA y el chat de la burbuja): una región
  «Pendientes (N)» entre la cabecera y la conversación, fuera de lo que se desplaza. Cada fila es un enlace a su sección
  con su número de orden; SUNAT lleva tono de alerta. Muestra cinco y «y N más». Sin pendientes, o si la consulta
  falla, no se dibuja nada. Se pide al abrir el chat, cada 60 s y con los avisos en vivo `novedad`, `pendientes`,
  `solicitud`, `resuelta`, `activacion`, `activacion-resuelta`, `bloqueo`, `caja` y `comprobante` (a lo más una vez cada
  5 s). La app móvil todavía no la muestra.
- **En nginx:** la ruta tiene su `location =` exacta en la sede y en el borde, con el límite general (como la de las
  novedades): no usa la GPU y, si cayera en `location /api/v1/asistente/`, gastaría el cupo de las preguntas (10 por
  minuto por IP).

**Consulta `que_hago`: «¿qué hago ahora?» en el chat (04/12/26).** La misma lista, como respuesta de PetroIA a
«¿Qué hago ahora?», «¿Qué tengo pendiente?», «¿Hay algo urgente que atender?», «¿Qué me recomiendas revisar hoy?»,
«¿Por dónde empiezo?», «¿Qué falta resolver?» (también «mis pendientes», «mis prioridades», «¿qué hay que atender?»).
Antes caían en fuera de alcance, en charla o, para el administrador, «¿qué falta…?» en asistencia.
- **Fuente:** `herramientas.que_hago` llama a `pendientes.calcular`, la misma función de `GET /asistente/pendientes`, con
  el cliente de quien pregunta y, en el centro, los nombres de las sedes: no repite ninguna regla.
- **Roles:** los de la ruta. En una sede, el administrador y el dueño; en el centro, solo el dueño (el único que entra
  al asistente del centro) y de **todas** las sedes, sin pedir que elija una (está en `SIN_SEDE`): la sede de la
  petición o del turno anterior no la recorta ni nombra la respuesta. Un centro sin `IA_CENTRO_URL` no la ofrece
  (`herramientas_de` no la incluye).
- **Qué responde** (siempre plantilla, `solo_plantilla`: sin modelo; cada cifra está en el título o el detalle de un
  pendiente): «Tienes N pendientes. Empieza por: <título> — <detalle>. Después: <título>; <título>…» («1 pendiente» en
  singular). Tras el primero se nombran hasta cinco por su título y de los demás se dice cuántos son («…; y 2
  pendientes más.»). En el centro cada título lleva delante la sede: «Sede Norte · Estación bloqueada». Bloques:
  «Qué atender primero» (el primero, título — detalle) y «Después» (hasta cinco, con su detalle y la nota «Y N
  pendientes más.»). Ejemplo en una sede: «Tienes 2 pendientes. Empieza por: SUNAT · 2 rechazados — SUNAT rechazó 2
  comprobantes en los últimos días. Después: Caja abierta hace 2 días: Jorge Paucar.»
- **Destino:** la respuesta lleva `destino` = el del primer pendiente (`comprobantes`, `estaciones`, `tanques`,
  `solicitudes` o `cajas`; todos los conoce el panel), y el chat pinta su «Ir a …». `Resultado.destino` es el campo
  general: la respuesta solo lo lleva si una consulta lo pone.
- **Sin pendientes:** «No tienes nada pendiente: no hay problemas con SUNAT, estaciones bloqueadas, tanques sin stock,
  solicitudes en espera ni cajas abiertas de días anteriores.», sin destino. Como la lista, no distingue «no hay
  nada» de «no se pudo leer»: una fuente o una sede caída se omite en silencio.
- **Si el cálculo falla** (`ErrorApi`, error de `httpx`): «No pude revisar los pendientes ahora. Vuelve a preguntarme en
  un momento.», con `datos: null` (sin sugerencias); el chat no recibe un error.
- **Elección:** sin modelo, en dos pasos y nunca si la pregunta nombra otro tema (`NO_ES_QUE_HAGO`: ventas, cajas,
  SUNAT y comprobantes, tanques y stock, terminales, ingresos, turnos, precios… y «mañana») ni con «¿qué hago
  si…/para…?». Las frases (`modelo.QUE_HAGO`: «qué hago / qué hay que hacer», «me recomiendas revisar», «por dónde
  empiezo», «qué falta resolver/atender») van después del quiebre de stock y de comparar las sedes y antes de las cajas
  y del personal. Las palabras sueltas (`QUE_HAGO_SUELTO`: pendiente(s), urgente, prioridades, sin resolver) solo
  cuentan si ninguna otra consulta reconoció la pregunta: «¿el B001-45 está pendiente?» sigue en SUNAT y «¿hay
  anomalías pendientes?» en merma. Con modelo, su línea en `prompts/elegir.md` (de los dos roles); si el modelo la toma por
  charla o por fuera de alcance y las palabras dicen `que_hago`, ganan las palabras (nunca se le quita a una consulta
  con datos). El tutorial (4.31) se revisa antes y no cambia; «hola», «¿qué puedes hacer?», «¿qué comprobantes están
  pendientes?» o «¿hay alguna terminal abierta?» siguen yendo a donde iban.
- **Después** se sugieren las ventas de hoy, las cajas y los envíos a SUNAT.

### 4.29 Novedades: la sede anota lo importante y lo entrega

Primera parte de **PetroIA** (29/11/26): cada vez que pasa algo que el administrador o el dueño deben saber, la sede
anota una **novedad** (tabla `novedad`, V36) con los datos para contarlo en una frase. El asistente la convierte después
en un mensaje del chat con una plantilla, sin el modelo.

| Tipo | Cuándo nace | `datos` | Clave | Autor |
|---|---|---|---|---|
| `comprobante_rechazado` | un comprobante pasa a `RECHAZADO` | `{comprobante: "B003-00047075", motivo}` (el mensaje de SUNAT) | `comprobante_rechazado:<id>` | — |
| `caja_con_faltante` | una caja se cierra con más de S/ 1.00 de diferencia (falte o sobre); S/ 1.00 exacto no | `{operador, turno, diferencia: "-20.00"}` | `caja_con_faltante:<id>` | quien la cerró |
| `estacion_bloqueada` / `estacion_desbloqueada` | cambia el bloqueo (también por orden del dueño, 4.20) | `{motivo}` / `{}` | — | quien lo hizo |
| `precio_cambiado` | cambia el precio vigente de un combustible, en la sede o aplicado desde ms-precios (el de un producto de tienda no deja novedad) | `{combustible, anterior: "17.33" \| null, nuevo: "17.50", origen}` | — | quien lo cambió en la sede; nadie si vino de ms-precios |
| `ingreso_pendiente` | un operador entra a una terminal y espera aprobación | `{operador, terminal, isla}` (nombre, código de terminal y de isla) | `ingreso_pendiente:<sesión>` | — |
| `activacion_pendiente` (03/12/26, V37) | un equipo pide activarse como terminal (4.1) | `{equipo, solicitud}` (la referencia que escribió el equipo y el número de la solicitud) | `activacion_pendiente:<solicitud>` |
| `tanque_sin_stock` | una venta deja el stock teórico de un tanque de sus despachos en 0 o menos (4.26); una vez por vaciada: las ventas siguientes con el tanque en negativo no dejan otra y una nueva recepción de cisterna lo vuelve a armar | `{tanque: "T1", combustible}` (código del tanque y nombre del producto) | `tanque_sin_stock:<tanqueId>:<última recepción de ese tanque, o 0>` | — |

- Los montos van como texto con dos decimales. `operador` es el nombre que ven las pantallas; `origen` es el que
  informa ms-precios (`AUTOMATICO`, `MANUAL`, `FORZADO`, `MANUAL_EMERGENCIA`) y `null` si se cambió en la sede.
- `autor` es siempre el `username` en minúsculas: el asistente no le avisa en rojo a quien hizo la acción. Lo que hace
  el dueño desde el centro (las órdenes de 4.20) lleva `autor = <usuario del centro, hasta 33 caracteres>@centro`: su
  cuenta espejo (`DuenoDelCentro.nombreLocal`), nunca su usuario del centro tal cual, para no confundirlo con un
  administrador de la sede que se llame igual. Quien compare autores para el dueño debe compararlo con ese nombre.
- **Nunca frena la operación.** `OyenteDeNovedades` escucha los eventos después del commit (los de 4.2, más
  `HechosParaNovedad.PrecioAplicado` y `BloqueoCambiado`, que traen el precio anterior, el origen y quién fue), lee lo
  que falta en una transacción de lectura propia y anota en otra (`Novedades.anotar`). Cualquier error queda en el log
  como WARN y la operación responde igual. El stock de `tanque_sin_stock` se calcula en un hilo virtual propio, no en
  el de la venta: la venta responde sin esperarlo. Las pruebas la apagan (`grifo.novedades.revisar-stock=false`) salvo
  `TanqueSinStockTest`; sin la propiedad, como en producción, siempre corre.
- **Sin duplicados.** Un hecho que se avisa dos veces (un reintento) tiene la misma clave: `ON CONFLICT DO NOTHING` y
  `anotar` devuelve `false`.
- **Sin saltos.** Las inserciones toman un candado (`pg_advisory_xact_lock`) antes del `INSERT`: los números se
  confirman en orden y quien pide «después de n» no se salta ninguna. La lista, `ultimo` y `total` se leen en una sola
  transacción `REPEATABLE READ` (en la sede y en el centro): una novedad confirmada mientras se responde no entra en
  `ultimo` sin entrar en la lista.
- **En vivo.** Al confirmarse, sale el evento SSE `novedad` a los administradores con `{numero}`: solo la señal para
  que el panel consulte en ese momento.
- `GET /novedades?despuesDe=<n>&limite=<1..100>` (`ADMIN` y `DUENO`; `limite` 50 por defecto) →
  `{novedades: [{numero, tipo, sede, sedeNombre, cuando, autor, datos}], ultimo, total}`. Con `despuesDe`, las
  siguientes en orden ascendente; sin él, las últimas `limite`, también en orden ascendente. `ultimo` es el mayor
  número existente (0 si no hay) y `total`, cuántas hay después de `despuesDe`. `sede` es `GRIFO_SEDE_CODIGO` y
  `sedeNombre` el nombre de esa estación; fuera del modo celda, ambos `null`.
- **Al centro.** La tabla tiene su vista `analitica.novedad` y su disparador de la bandeja de salida (4.21), solo al
  insertar y nunca para `ingreso_pendiente` ni `activacion_pendiente` (los resuelve el administrador de la sede; V37); la carga inicial tampoco lo
  incluye. Viajan en los lotes de siempre: el centro nunca le pide novedades a la sede.
- **En el centro (V6 de `ms-central`).** `Consolidado.recibir` desvía cada fila `novedad` a
  `NovedadesDelCentro.anotar`, en la transacción del lote: el mismo candado `pg_advisory_xact_lock` que la sede, luego
  `INSERT … ON CONFLICT (sede_id, origen_id) DO NOTHING` en la tabla `novedad` del centro (`numero` propio, `origen_id`
  el de la sede). El mismo lote dos veces, o en las dos copias del centro a la vez, deja una sola; dos sedes con el
  mismo id de origen no chocan. Una fila marcada borrada no borra nada. Una fila sin `tipo`, sin `cuando` legible o sin
  `datos` se ignora sin tocar la base, así el lote no se rompe. Una con un dato que la base no acepta (por ejemplo
  `\u0000` en `datos`) responde 400 como las demás filas, y la celda envía el lote de a una fila. El candado se
  mantiene hasta el commit del lote: los lotes que traen novedades se procesan de a uno.
- **El dueño en el centro.** `GET /api/v1/novedades?despuesDe=&limite=&sede=<código>` (solo `DUENO`; una celda recibe
  403) con la misma forma que en la sede. `numero` es el del centro; `sede` es el código de la sede de origen y
  `sedeNombre` su nombre del registro del centro. `sede` filtra la lista, `ultimo` y `total`. `limite` fuera de 1..100
  responde 400. Cada administrador sigue leyendo solo las de su sede, en su sede.
- Se conservan **30 días**: en la sede, una tarea diaria borra las más viejas; en el centro, que no tiene tareas
  programadas, cada novedad que se anota borra las de más de 30 días (por `cuando`).

### 4.30 Retrospectiva: el asistente anota sus tropiezos y los vuelve pruebas

El asistente ya detectaba sus errores (descarta una redacción con cifras sin respaldo, decide por palabras clave si el
modelo elige mal, corrige en código un periodo), pero cada uno solo dejaba una línea en el log. Desde aquí quedan
guardados y clasificados, y cada uno puede volverse una pregunta del banco de evaluación.

**El árbol** (`ia/asistente/retrospectiva.py`). Solo entran tropiezos que el código ya detecta; no hay heurísticas nuevas.

| Rama | Tipo | Cuándo se anota |
|---|---|---|
| `eleccion` | `eleccion_invalida` | El modelo devolvió una elección que no cumple el esquema |
| `eleccion` | `por_palabras` | Ningún modelo dio una elección válida y se decidió por palabras clave |
| `eleccion` | `consulta_no_permitida` | Eligió una consulta que ese rol no tiene |
| `eleccion` | `periodo_corregido` | El código cambió el periodo o la consulta elegidos («mañana», el horario) |
| `eleccion` | `sin_respuesta` | Terminó en «fuera de alcance» (no siempre es un error: de aquí salen las consultas que faltan) |
| `redaccion` | `cifra_sin_respaldo` | La verificación encontró cifras o códigos que no están en los datos |
| `redaccion` | `texto_vacio` | El modelo redactó vacío |
| `redaccion` | `conversacion_no_aceptable` | Un saludo traía cifras o algo del grifo |
| `redaccion` | `aviso_descartado` | Un aviso con cifras sin respaldo o con reparos |
| `disponibilidad` | `modelo_no_disponible` | Ningún modelo respondió al elegir, redactar, conversar o avisar |

**Qué se guarda.** Fecha, rama, tipo, rol, sede, pregunta, consulta, periodo, quién eligió (modelo o palabras), si era
una pregunta de seguimiento y un detalle (las cifras sin respaldo, el comienzo del texto descartado, la elección antes
y después de la corrección). **No se guarda** el usuario ni los datos de la consulta. Va a un archivo SQLite de la
máquina (`IA_RETROSPECTIVA`, en el mismo volumen que el historial); se conservan los últimos 5 000. Con la variable
vacía no se guarda nada, y si el archivo falla la pregunta se responde igual.

**Reglas.** El asistente nunca lee este registro para elegir ni para redactar: sigue sin recordar cifras. Cada máquina
(cada sede y el centro) tiene el suyo.

| Ruta | Qué devuelve |
|---|---|
| `GET /api/v1/asistente/retrospectiva?dias=30` | El árbol con sus cuentas por rama y tipo, por consulta y por modelo, y los últimos ejemplos de cada tipo |
| `GET /api/v1/asistente/retrospectiva/candidatos` | Una entrada por pregunta distinta, con la forma de un caso del banco más `motivo`, `confianza`, `seguimiento` y `veces` |

Las dos son **solo para el dueño**, comprobado con su propio token: el registro mezcla preguntas de todos los que usan
esa máquina.

**De tropiezo a caso del banco** (`ia/evaluacion/recoger.py`). Los candidatos son propuestas: en una redacción
descartada o un periodo corregido la elección final era buena (confianza alta); si decidieron las palabras clave hay
que confirmarla (media); sin respuesta, o si dependía de la conversación anterior, quizá debía ser otra consulta (baja).
El script los descarga a `ia/evaluacion/candidatos.json` (fuera del repositorio), una persona corrige la consulta y el
periodo, cambia los nombres reales por ficticios y marca `"confirmado": true`; con `--incorporar` entran a `banco.json`
con `"origen": "retrospectiva"`. Nunca entran solos: un caso mal etiquetado mediría mal a todos los modelos. El informe
de `evaluar.py` dice cuántos de esos casos pasan.

### 4.31 Tutorial: PetroIA enseña a usar el panel

Para que el personal administrativo se adapte al sistema sin un manual aparte, el asistente responde «¿cómo se hace…?»
con una guía corta y el botón para ir a esa pantalla.

- **Las guías están escritas en código** (`ia/asistente/tutorial.py`): título, pasos numerados, una nota y la sección
  del panel. El modelo no las redacta ni las elige: si las redactara podría nombrar un botón que no existe. Los nombres
  entre «» son los rótulos reales del panel; si una pantalla cambia uno, se cambia en la guía.
- **Qué guía corresponde lo deciden palabras de la pregunta**, antes de llamar al modelo: debe empezar como una
  pregunta de cómo se hace («cómo», «dónde», «quiero», «necesito»…) y traer el verbo y el objeto de una guía. Una
  pregunta de datos («¿cómo van las ventas?») no encaja y sigue su camino normal. «Tutorial», «guías» o «¿cómo uso el
  sistema?» devuelven la lista de guías.
- **Solo para el administrador**, que es quien usa el panel. El dueño sigue igual.
- **Cada guía es de un rol** (`roles`, por defecto `ADMIN`) y se reparte por el rol **del token** de quien pregunta
  (03/12/26). «Cambiar el precio de un combustible» y «Bloquear una estación» son del `DUENO`: al administrador no se
  le listan ni se le ofrecen como «Guía de esta pantalla», y si las pide con sus palabras recibe una plantilla que dice
  a quién le corresponde, sin pasos y sin `destino`. Coincide con los permisos de la API (sección 5): al administrador
  esas dos rutas le responden 403 y el panel no le muestra «Bloqueo de emergencia» ni «Cambiar precio». Hoy el dueño
  no recibe el tutorial (sus guías describirían la app, no el panel), así que esas dos quedan escritas pero no se
  muestran a nadie.
- La respuesta es `herramienta: "tutorial"`, `origen: "plantilla"`, sin datos, con `destino` (4.28) y `sugerencias`:
  preguntas a un toque (`[{texto, pregunta}]`) que el panel pinta como botones («Ver otras guías», o cada guía en la
  lista). Ambos campos quedan en el historial.
- **En el panel**: el chip «Guías de uso» entre las sugerencias del administrador y, en la burbuja, «Guía de esta
  pantalla» cuando la pantalla abierta tiene guía (cajas, solicitudes, programación, personal, terminales,
  reportes).

Guías del administrador: contar y cerrar una caja, aprobar el ingreso de un operador, activar un equipo, programar
turnos, registrar a un trabajador, sacar a un operador de una terminal y descargar un reporte. Del dueño: cambiar un
precio y bloquear una estación.

Con el chat vacío, al administrador el panel le presenta a PetroIA y le ofrece el botón «Ver las guías de uso».

**Cómo se ven (03/12/26).** Una guía trae `guia` (su clave, por ejemplo `cerrar_caja`) y, en la lista, cada sugerencia
trae además `guia`, `destino` y `pasos` (cuántos tiene). Con eso el panel pinta la lista como **tarjetas** agrupadas por
el área del menú de su sección (Operación, Equipos, Personas, Análisis), con su icono, su pantalla y sus pasos; y una
guía abierta con los **pasos en una línea de tiempo numerada**, los nombres entre «» como rótulos, la nota en un recuadro
e «Ir a …» como acción principal. Una respuesta guardada antes de este cambio no trae `guia` y se pinta como antes. El
texto no cambia: lo sigue escribiendo el asistente en código. Mientras hay una pregunta en curso, al final de la
conversación asoma PetroIA con tres puntos que avanzan como una oruga (decorativo; «Pensando…» sigue en la región de
estado y quien pide menos movimiento ve los puntos quietos).

### 4.32 Conversación fluida: con qué seguir, aclarar, preguntas compuestas y respuesta en dos tiempos

Cuatro mejoras de la conversación. En todas decide el código (`ia/asistente/seguimiento.py`); el modelo sigue haciendo
solo dos cosas: elegir la consulta y redactar con los datos que se le pasan.

- **Con qué seguir.** Toda respuesta con datos trae `sugerencias` (hasta tres `{texto, pregunta}`): la misma consulta
  en otro periodo («Ventas de ayer» tras las de hoy) y consultas vecinas («Cajas de hoy», «Merma del mes»). Son
  preguntas ya escritas de consultas que el rol tiene: el dueño nunca recibe las del personal. Tocar una la envía
  como cualquier otra pregunta, con sus datos y su verificación.
- **Aclarar en vez de cerrar.** Si la pregunta no se entendió (`fuera_de_alcance`), la respuesta trae también
  sugerencias. Si alguna palabra deja reconocer el tema («plata» → ventas y cajas; «gente» → personal, solo al
  administrador), el texto pasa a «No estoy seguro de qué necesitas. ¿Es alguna de estas consultas?» y se ofrecen las
  de ese tema; si no, queda el texto de siempre con las consultas generales a un toque. El tropiezo `sin_respuesta`
  se sigue anotando en la retrospectiva (4.30).
- **Preguntas compuestas.** «¿Cuánto se vendió hoy y cuánto stock queda?» se parte en hasta tres preguntas y cada una
  se responde como una pregunta propia: su elección, sus datos, su redacción y su verificación contra **sus** datos.
  Las respuestas se entregan juntas (`herramienta: "compuesta"`, `eleccion: "partes"`, un bloque por parte; `datos`
  por consulta; el `contexto` es el de la última parte). Solo cuenta como compuesta si cada parte, por sus palabras,
  es una consulta con datos y todas son distintas: «¿quién faltó y quién llegó tarde?» es una sola. A la parte que no
  dice su periodo se le pone el de la parte vecina («ventas y merma de ayer»). Si alguna parte no da datos, la
  pregunta se responde entera, como antes. En el centro la sede se resuelve una vez y vale para todas las partes.
  Ninguna pregunta del banco de evaluación se parte (hay una prueba que lo comprueba).
- **Respuesta en dos tiempos.** `POST /api/v1/asistente/preguntar/progresivo` recibe lo mismo que `/preguntar` y
  responde `application/x-ndjson`: una línea con los datos ya consultados y la plantilla en cuanto están
  (`etapa: "datos"`, `parcial: true`) y otra con la respuesta completa (`etapa: "final"`), idéntica a la de
  `/preguntar`. Sin nada que redactar (un saludo, una guía, una consulta de solo plantilla) llega solo la final. Un
  error antes de la primera línea responde con su estado HTTP; después, con `etapa: "error"`. La cabecera
  `X-Accel-Buffering: no` evita que nginx retenga la primera línea. Se guarda en el historial solo la final. El panel
  pinta los datos con el pie «Datos del sistema · redactando el resumen…» y los reemplaza en su sitio por la completa;
  si la redacción no llega, los datos quedan como respuesta. Con un asistente sin actualizar (404) el panel pregunta
  por `/preguntar`. La app Android sigue usando `/preguntar`.

**En la app del dueño**: las `sugerencias` se pintan como botones bajo la respuesta, y un aviso con `destino` (4.28)
lleva a la pantalla de la app donde se atiende al tocarlo o con su botón «Ir a …»: `comprobantes` → Ventas,
`combustibles` → Precios, `tanques` y `estaciones` → Estaciones. Las secciones que solo tiene el panel (cajas,
personal, solicitudes) no llevan a ninguna.

## 5. Permisos

| Rutas | ADMIN | OPERADOR | DUENO | REPORTES |
|---|---|---|---|---|
| Consultas de configuración e inventario | ✔ | ✔ | ✔ | — |
| Cambios de configuración, inventario, usuarios, estaciones, terminales | ✔ | — | — | — |
| `POST /estaciones/{id}/bloqueo` y `PUT /productos/{id}/precio` (03/12/26: decisiones del dueño) | — | — | ✔ | — |
| `POST /cajas` (abrir la propia), `POST /ventas`, `POST /ventas/cotizacion`, lecturas | ✔* | ✔ | — | — |
| Cerrar cajas, notas de crédito, reintentar envíos | ✔ | — | — | — |
| Consultar ventas, cajas y comprobantes | ✔ | ✔ (las suyas) | ✔ | — |
| `/reportes/**` | ✔ | — | ✔ | ✔ |
| `/monitoreo/**`, `GET /analisis-ia` | ✔ | — | ✔ | — |
| `POST /analisis-ia` | — | — | — | ✔ |
| `GET /historial-configuracion` | ✔ | — | ✔ | — |
| `GET /novedades` (4.29) | ✔ | — | ✔ | — |
| `GET /combustibles/catalogo` (4.18) | ✔ | — | ✔ | — |
| `POST /asistente/preguntar` (servicio `ia/`) | ✔ | — | ✔ | — |
| `GET /asistente/pendientes` (servicio `ia/`, 4.28; en el centro, solo el dueño) | ✔ | — | ✔ | — |
| `GET /jornadas/actual`, `POST /jornadas/actual/cierre` (la propia) | — | ✔ | — | — |
| `PUT /jornadas/{id}`, `/programacion/**`, `/personal/**` (4.14) | ✔ | — | — | — |

\* Vender exige una sesión iniciada en una terminal registrada, también para el administrador.

`GET /v3/api-docs` (documento OpenAPI que usa el front para generar sus tipos; sin Swagger UI) es solo del ADMIN; con `GRIFO_OPENAPI_PUBLICO=true` se lee sin token.

Los nombres de esquema del OpenAPI son únicos: springdoc nombra por nombre simple y, si dos DTO expuestos lo comparten, se queda con uno solo. Al repetir un nombre se usa `@Schema(name = "...")` (hoy `CierreDeCajaRequest`, `CombustibleDelReporte`, `OperadorDelReporte`, `ClienteDelComprobanteRequest`, `PagoDeVentaRequest`, `PagoDeCreditoRequest`); `EsquemasUnicosTest` lo vigila.

## 6. Endpoints implementados

Todos bajo `/api/v1`, con token `Authorization: Bearer`. Errores en formato RFC 9457.

| Área | Endpoints |
|---|---|
| Sesión | `POST /auth/login` (con `terminal` opcional), `POST /auth/terminal/operadores`, `POST /auth/terminal/equipo`, `POST /auth/login-pin`, `POST /auth/renovar`, `POST /auth/renovar-sesion` (cookie del navegador, 4.2), `POST /auth/eventos/ticket`, `GET /eventos` (SSE), `POST /auth/salir`, `GET /auth/yo`, `POST /auth/clave`, `POST /auth/registro` |
| Usuarios y trabajadores | `GET/POST /usuarios`, `GET/PUT /usuarios/{id}`, `POST /usuarios/{id}/clave`, `POST /usuarios/{id}/pin`, `GET/POST /trabajadores`, `GET/PUT /trabajadores/{id}` |
| Empresa y estaciones | `GET/PUT /empresa`, `GET/POST /estaciones`, `GET/PUT /estaciones/{id}`, `POST /estaciones/{id}/bloqueo` |
| Terminales | `GET /terminales/actual` (panel de la terminal donde se trabaja), `GET/POST /terminales`, `GET/PUT /terminales/{id}`, `GET /terminales/activaciones`, `POST /terminales/activaciones/{id}/aprobar`, `POST /terminales/activaciones/{id}/rechazar`, `POST /activacion/solicitudes` y `POST /activacion/canje` (públicos, 4.1), `GET /terminales/sesiones`, `GET /terminales/{id}/sesiones`, `GET /terminales/{id}/equipos`, `POST /terminales/{id}/desvincular` (V22), `POST /terminales/sesiones/{id}/cerrar`, `GET /terminales/solicitudes`, `POST /terminales/sesiones/{id}/aprobar`, `POST /terminales/sesiones/{id}/rechazar` |
| Configuración | productos y precios, tanques, islas, surtidores y mangueras (de la v1, con `estacionId`); `DELETE /islas/{id}`, `/islas/{id}/surtidores/{id}`, `.../mangueras/{id}`, `/tanques/{id}`, `/productos/{id}` (4.11); `GET /ramales?estacionId=&soloLibres=`, `DELETE /tanques/{id}/ramales/{ramalId}` (4.13) |
| Jornadas y personal (4.14) | `GET /jornadas/actual`, `POST /jornadas/actual/cierre`, `PUT /jornadas/{id}`, `GET/PUT /programacion`, `GET /programacion/turnos`, `POST /programacion/copiar-semana`, `GET /personal/resumen`, `GET /personal/{trabajadorId}/jornadas`, `GET /personal/anomalias` |
| Historial | `GET /historial-configuracion?entidad=&entidadId=&limite=` (4.11) |
| Novedades | `GET /novedades?despuesDe=&limite=` (4.29) |
| Asistente (servicio `ia/`) | `POST /asistente/preguntar` `{pregunta}` → `{respuesta, bloques, resumen, origen, herramienta, datos}` (4.12) ; `GET /asistente/pendientes` → `{pendientes, total}` (4.28) |
| Inventario | recepciones, mediciones, stock y mermas (de la v1, con `estacionId`) |
| Cajas | `POST /cajas`, `GET /cajas`, `GET /cajas/actual`, `POST /cajas/actual/entrega`, `GET /cajas/{id}`, `POST /cajas/{id}/movimientos`, `POST /cajas/{id}/cierre` |
| Ventas | `POST /ventas`, `POST /ventas/cotizacion`, `GET /ventas`, `GET /ventas/{id}` |
| Comprobantes | `GET /comprobantes` (también por partes: `limite` y `antesDe`, igual que ventas; `numero` no pagina), `GET /comprobantes/{id}`, `POST /comprobantes/{id}/nota-credito`, `POST /comprobantes/{id}/reintentar` |
| Clientes | `GET/POST /clientes` (el `GET` por partes con `limite` y `antesDe`, por razón social; `q` filtra en la base), `GET/PUT /clientes/{id}`, `GET /clientes/documento/{numero}` (autocompletar) |
| Despachos | `GET /despachos`, `GET /despachos/{id}` (se crean solo al vender) |
| Reportes | `GET /reportes/diario?fecha=`, `/semanal?semana=2026-W43`, `/mensual?mes=2026-10`, todos con `estacionId` opcional; `/reportes/serie?desde=&hasta=` (ventas por día y estación, hasta 92 días) y `/reportes/serie/dias` (por día, todas las estaciones); solo en el centro, `/reportes/meses?desde=AAAA-MM&hasta=AAAA-MM` (por mes y sede, hasta 24 meses, 4.23) |
| Monitoreo | `GET /monitoreo/resumen`, `GET /monitoreo/estaciones`, `GET /monitoreo/estaciones/{id}` |
| IA | `POST /analisis-ia` (cuenta REPORTES), `GET /analisis-ia`, `GET /analisis-ia/{id}` |

## 7. Pendiente

**Del backend:**
- Líneas de crédito (4.15): faltan la tarjeta NFC de flota, los avisos a la empresa, el acceso de la
  empresa a sus consumos y la detección de anomalías (capas 4 a 7 de seguridad).
- Envío directo a SUNAT hecho (4.4). Falta: resumen diario y comunicación de baja de boletas,
  confirmar en producción los códigos de `getStatusCdr`, forma de pago a crédito (cuotas) en
  facturas, y un adaptador de OSE si la empresa queda obligada.
- Confirmar con una consulta real de Decolecta cómo responde a un documento inexistente (hoy 404,
  400 y 422 se toman como inexistente) y los valores de estado y condición del RUC.
- Reemitir un comprobante rechazado y cambiar una boleta por factura después de la venta.

**De las interfaces:**
- Hechas siguiendo el prototipo *Sistema-grifos*, en español: la terminal de playa y el panel
  administrativo en `web/`, y la app del dueño en `movil/`.
- Falta `web/ia/`: el proceso programado que pide el reporte, llama a Claude y registra el
  análisis con `POST /analisis-ia`.

## 8. Pendiente de confirmar fuera del código

- PSE/OSE a contratar y su entorno de pruebas.
- Con el contador: monto desde el que la boleta exige DNI, plazos de envío y resumen diario de
  boletas, y el procedimiento de contingencia.
- Cambio de boleta por factura después de la venta (nota de crédito + nueva venta del mismo
  despacho): queda para una etapa posterior.
