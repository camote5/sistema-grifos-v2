# Diccionario de datos — GRIFO v2

Generado desde el esquema real: las migraciones de las tres bases se aplicaron en orden en bases vacías y se leyó el catálogo de PostgreSQL. Las descripciones las escribió el equipo. Modelo entidad-relación: [`modelo-er-v2.md`](modelo-er-v2.md).

**89 tablas y 729 columnas en tres bases**, más las vistas del esquema `analitica`.

| Base | Nombre en la demo | Migraciones | Para qué |
|---|---|---|---|
| Base de cada sede (celda) | `grifo_v2` (una por sede) | `datos/migraciones (V1 a V34)` | La usa la API (Spring Boot) de cada sede. Guarda la operación completa de la sede. |
| Base del centro (ms-central) | `grifo_central` | `central/src/main/resources/db/migration (V1 a V4)` | La usa ms-central. Guarda las sedes, la cuenta del dueño, sus órdenes y la copia consolidada de lo que envía cada sede. |
| Base de ms-precios | `grifo_precios` | `precios/src/main/resources/db/migration (V1 a V7)` | La usa ms-precios. Guarda las fuentes de precios, los cálculos, la revisión y los precios publicados por sede. |

## Convenciones

- Nombres en español, en `snake_case` y sin tildes.
- Dinero en soles con `numeric(12,2)`; volúmenes con `numeric(12,3)`. Nunca `float`.
- Fechas y horas con zona horaria (`timestamptz`); el negocio usa la hora de Lima.
- Estados y tipos como `varchar` con `CHECK` (los valores permitidos se listan en cada columna).
- Las columnas que terminan en `_gal` conservan su nombre de la v1, pero guardan el volumen en la unidad del combustible (gal, L o m³).
- Las contraseñas, PIN, códigos y claves se guardan solo como hash (BCrypt o SHA-256).
- Ninguna aplicación cambia el esquema: solo las migraciones versionadas (Flyway).

# Base de cada sede (celda)

## Empresa, sedes y acceso

Quién es la empresa, sus estaciones, las cuentas y cómo se ingresa desde cada terminal.

### `empresa`

La empresa emisora ante SUNAT: un solo RUC para todas las estaciones (siempre una fila).

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | smallint | no | PK | 1 | Siempre 1: hay una sola empresa. |
| `ruc` | char(11) | no |  |  | RUC (11 dígitos). |
| `razon_social` | varchar(150) | no |  |  | Razón social. |
| `nombre_comercial` | varchar(100) | sí |  |  | Nombre comercial. |
| `direccion_fiscal` | varchar(200) | no |  |  | Domicilio fiscal registrado en SUNAT. |
| `ubigeo` | char(6) | sí |  |  | Ubigeo del domicilio fiscal (6 dígitos). |

Restricciones:

- Regla: `(id = 1)`
- Regla: `(ruc ~ '^(10|15|17|20)[0-9]{9}$')`
- Regla: `(ubigeo ~ '^[0-9]{6}$')`

### `estacion`

Cada estación (sede) de la empresa. Es un establecimiento ante SUNAT y se puede bloquear a distancia.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | smallint | no | PK | autoincremental | Identificador. |
| `codigo` | varchar(10) | no |  |  | Código corto, único dentro de su ámbito. |
| `nombre` | varchar(80) | no |  |  | Nombre para mostrar. |
| `direccion` | varchar(200) | no |  |  | Dirección. |
| `codigo_sunat` | char(4) | no |  |  | Código de establecimiento anexo ante SUNAT (4 dígitos). |
| `activo` | bool | no |  | true | Si está vigente. Lo inactivo no se borra, para conservar el historial. |
| `bloqueada` | bool | no |  | false | Bloqueo remoto: el dueño o el administrador detienen las ventas de la estación. |
| `bloqueo_motivo` | varchar(200) | sí |  |  | Motivo del bloqueo. |
| `bloqueada_en` | timestamptz | sí |  |  | Cuándo se bloqueó. |
| `bloqueada_por` | integer | sí | FK → usuario |  | Quién la bloqueó. |

Restricciones:

- Regla: `((NOT bloqueada) OR ((bloqueada_en IS NOT NULL) AND (bloqueada_por IS NOT NULL) AND (bloqueo_motivo IS NOT NULL)))`
- Única: codigo
- Regla: `(codigo_sunat ~ '^[0-9]{4}$')`
- Única: codigo_sunat

### `rol`

Roles del sistema: ADMIN, OPERADOR, DUENO y REPORTES (cuenta de servicio de la IA).

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | smallint | no | PK | autoincremental | Identificador. |
| `codigo` | varchar(20) | no |  |  | Código del rol: ADMIN, OPERADOR, DUENO o REPORTES. |
| `nombre` | varchar(50) | no |  |  | Nombre para mostrar. |

Restricciones:

- Única: codigo

### `usuario`

Cuentas de acceso. El operador ingresa con contraseña o con PIN; el PIN y la contraseña se guardan solo como hash.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | integer | no | PK | autoincremental | Identificador. |
| `username` | varchar(40) | no |  |  | Nombre de usuario para ingresar. |
| `email` | varchar(120) | sí |  |  | Correo electrónico. |
| `password_hash` | varchar(100) | no |  |  | Hash BCrypt de la contraseña. |
| `rol_id` | smallint | no | FK → rol |  | Rol de la cuenta. |
| `trabajador_id` | integer | sí | FK → trabajador |  | Trabajador al que pertenece la cuenta (las cuentas de servicio no tienen). |
| `activo` | bool | no |  | true | Si está vigente. Lo inactivo no se borra, para conservar el historial. |
| `creado_en` | timestamptz | no |  | now() | Fecha y hora de creación. |
| `pin_hash` | varchar(100) | sí |  |  | Hash BCrypt del PIN del operador (4 a 6 dígitos). |
| `pin_intentos` | smallint | no |  | 0 | PIN incorrectos seguidos; cinco bloquean el PIN 15 minutos. |
| `pin_bloqueado_hasta` | timestamptz | sí |  |  | Hasta cuándo está bloqueado el PIN. |

Restricciones:

- Única: email
- Única: trabajador_id
- Única: username

### `intento_login`

Intentos fallidos de ingreso con contraseña por nombre de usuario: cinco seguidos bloquean 15 minutos.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `username` | varchar(40) | no | PK |  | Nombre de usuario tal como se escribió (en minúsculas y sin espacios). |
| `intentos` | smallint | no |  | 0 | Intentos fallidos o de envío acumulados. |
| `bloqueado_hasta` | timestamptz | sí |  |  | Hasta cuándo está bloqueado el ingreso. |
| `actualizado_en` | timestamptz | no |  |  | Último intento. |

Restricciones:

- Regla: `(intentos >= 0)`

### `terminal`

Terminales de playa de cada estación. La isla n tiene las terminales 2n-1 y 2n.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | integer | no | PK | autoincremental | Identificador. |
| `estacion_id` | smallint | no | FK → estacion |  | Estación a la que pertenece. |
| `isla_id` | smallint | sí | FK → isla |  | Isla donde está la terminal; solo vende mangueras de esa isla. |
| `codigo` | varchar(10) | no |  |  | Código corto, único dentro de su ámbito. |
| `nombre` | varchar(50) | no |  |  | Nombre para mostrar. |
| `credencial_hash` | char(64) | sí |  |  | SHA-256 de la credencial que guarda el equipo activado. |
| `activacion_hash` | char(64) | sí |  |  | SHA-256 del código de activación pendiente. |
| `activacion_vence` | timestamptz | sí |  |  | Vencimiento del código de activación. |
| `activada_en` | timestamptz | sí |  |  | Cuándo se activó el equipo actual. |
| `activo` | bool | no |  | true | Si está vigente. Lo inactivo no se borra, para conservar el historial. |
| `numero` | smallint | sí |  |  | Número de la terminal en la estación (1 a 40). |

Restricciones:

- Regla: `((activacion_hash IS NULL) = (activacion_vence IS NULL))`
- Única: estacion_id, codigo
- Única: estacion_id, numero
- Regla: `((numero >= 1) AND (numero <= 40))`

### `solicitud_activacion`

Pedido de un equipo para activarse como terminal: el administrador lo aprueba y entrega un código de un solo uso.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | bigint | no | PK | autoincremental | Identificador. |
| `referencia` | varchar(50) | no |  |  | Texto con que el equipo se identifica al pedir la activación. |
| `terminal_id` | integer | sí | FK → terminal |  | Terminal. |
| `secreto_hash` | char(64) | no |  |  | SHA-256 del secreto que recibió el equipo al pedir la activación. |
| `codigo_hash` | char(64) | sí |  |  | SHA-256 del código de un solo uso que entrega el administrador. |
| `estado` | varchar(9) | no |  | 'PENDIENTE' | Estado actual. Valores: `PENDIENTE`, `APROBADA`, `RECHAZADA`, `USADA`, `ANULADA`. |
| `intentos` | smallint | no |  | 0 | Intentos fallidos o de envío acumulados. |
| `creada_en` | timestamptz | no |  | now() | Fecha y hora de creación. |
| `vence_en` | timestamptz | no |  |  | Vencimiento de la solicitud. |
| `resuelta_por` | integer | sí | FK → usuario |  | Administrador que la aprobó o rechazó. |
| `resuelta_en` | timestamptz | sí |  |  | Cuándo se resolvió. |
| `motivo_rechazo` | varchar(200) | sí |  |  | Motivo del rechazo. |
| `usada_en` | timestamptz | sí |  |  | Cuándo el equipo canjeó el código. |
| `desvinculada_en` | timestamptz | sí |  |  | Cuándo se desvinculó el equipo de la terminal. |
| `desvinculada_por` | integer | sí | FK → usuario |  | Quién desvinculó el equipo. |

Restricciones:

- Regla: `(((estado) <> ALL ((ARRAY['APROBADA', 'USADA']))) OR ((terminal_id IS NOT NULL) AND (codigo_hash IS NOT NULL)))`
- Regla: `((desvinculada_en IS NULL) OR (((estado) = 'USADA') AND (desvinculada_por IS NOT NULL)))`
- Única: secreto_hash

### `sesion_terminal`

Cada ingreso a una terminal: quién trabajó, dónde, desde cuándo, si el administrador lo aprobó y cómo terminó.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | bigint | no | PK | autoincremental | Identificador. |
| `usuario_id` | integer | no | FK → usuario |  | Usuario. |
| `terminal_id` | integer | no | FK → terminal |  | Terminal. |
| `inicio` | timestamptz | no |  | now() | Inicio de la sesión. |
| `fin` | timestamptz | sí |  |  | Fin de la sesión (vacío: sigue abierta). |
| `motivo_fin` | varchar(13) | sí |  |  | Cómo terminó la sesión. Valores: `SALIDA`, `REEMPLAZADA`, `CERRADA_ADMIN`, `RECHAZADA`, `VENCIDA`, `REVOCADA`. |
| `estado` | varchar(9) | no |  | 'PENDIENTE' | Aprobación del ingreso por el administrador. Valores: `PENDIENTE`, `APROBADA`, `RECHAZADA`. |
| `resuelta_por` | integer | sí | FK → usuario |  | Administrador que aprobó o rechazó el ingreso. |
| `resuelta_en` | timestamptz | sí |  |  | Cuándo se aprobó o rechazó. |
| `motivo_rechazo` | varchar(200) | sí |  |  | Motivo del rechazo. |
| `asistencia_id` | integer | sí | FK → asistencia |  | Jornada a la que pertenece la sesión. |
| `vence_en` | timestamptz | sí |  |  | Hasta cuándo vale el token de la sesión. |

Restricciones:

- Regla: `((fin IS NULL) = (motivo_fin IS NULL))`
- Regla: `((fin IS NULL) OR (fin >= inicio))`

### `sesion_renovacion`

Renovaciones de la sesión del navegador: el acceso dura 15 minutos y se renueva con una cookie que rota en cada uso.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | bigint | no | PK | autoincremental | Identificador. |
| `usuario_id` | integer | no | FK → usuario |  | Usuario. |
| `sesion_terminal_id` | bigint | sí | FK → sesion_terminal |  | Sesión de terminal que se renueva (vacío en el panel). |
| `familia` | uuid | no |  |  | Cadena de renovaciones: si se reusa una cookie, se revoca toda la familia. |
| `token_hash` | char(64) | no |  |  | SHA-256 de la cookie de renovación. |
| `creado_en` | timestamptz | no |  |  | Fecha y hora de creación. |
| `vence_en` | timestamptz | no |  |  | Vencimiento de la cookie. |
| `usado_en` | timestamptz | sí |  |  | Cuándo se usó (cada cookie se usa una vez). |
| `revocado_en` | timestamptz | sí |  |  | Cuándo se revocó. |

Restricciones:

- Única: token_hash

### `ingreso_rechazado`

Ingresos rechazados porque la cuenta ya tenía una sesión vigente; se muestran como anomalías.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | integer | no | PK | autoincremental | Identificador. |
| `usuario_id` | integer | no | FK → usuario |  | Usuario. |
| `terminal_id` | integer | sí | FK → terminal |  | Terminal donde se intentó ingresar. |
| `fecha_hora` | timestamptz | no |  | now() | Fecha y hora del hecho. |
| `motivo` | varchar(200) | no |  |  | Motivo escrito por quien hizo el cambio. |

## Personal y jornadas

Trabajadores, contratos, turnos programados y la jornada que deja cada turno trabajado.

### `trabajador`

Personal de la empresa. Un trabajador puede tener una cuenta de usuario.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | integer | no | PK | autoincremental | Identificador. |
| `dni` | char(8) | no |  |  | DNI (8 dígitos). |
| `nombres` | varchar(80) | no |  |  | Nombres. |
| `apellidos` | varchar(80) | no |  |  | Apellidos. |
| `telefono` | varchar(15) | sí |  |  | Teléfono. |
| `fecha_ingreso` | date | no |  | CURRENT_DATE | Fecha de ingreso a la empresa. |
| `activo` | bool | no |  | true | Si está vigente. Lo inactivo no se borra, para conservar el historial. |

Restricciones:

- Única: dni

### `contrato_trabajador`

Contratos sucesivos de cada trabajador (D. Leg. 728), con término y anulación auditados.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | integer | no | PK | autoincremental | Identificador. |
| `trabajador_id` | integer | no | FK → trabajador |  | Trabajador. |
| `tipo` | varchar(20) | no |  |  | Modalidad del contrato. Valores: `INDETERMINADO`, `PLAZO_FIJO`, `TIEMPO_PARCIAL`, `LOCACION_SERVICIOS`, `PRACTICAS`. |
| `cargo` | varchar(60) | no |  |  | Cargo en el contrato. |
| `fecha_inicio` | date | no |  |  | Inicio del contrato. |
| `fecha_fin` | date | sí |  |  | Fin pactado (vacío en un contrato indeterminado). |
| `termino` | date | sí |  |  | Fecha en que terminó antes o al fin. |
| `motivo_termino` | varchar(200) | sí |  |  | Motivo del término. |
| `observacion` | varchar(200) | sí |  |  | Observación libre. |
| `anulado_en` | timestamptz | sí |  |  | Cuándo se anuló (un contrato mal registrado). |
| `anulado_por` | integer | sí | FK → usuario |  | Quién lo anuló. |
| `motivo_anulacion` | varchar(200) | sí |  |  | Motivo de la anulación. |
| `registrado_por` | integer | no | FK → usuario |  | Usuario que lo registró. |
| `creado_en` | timestamptz | no |  | now() | Fecha y hora de creación. |

Restricciones:

- Regla: `((fecha_fin IS NULL) OR (fecha_fin >= fecha_inicio))`
- Regla: `(((tipo) <> 'INDETERMINADO') OR (fecha_fin IS NULL))`
- Regla: `(((tipo) = ANY ((ARRAY['INDETERMINADO', 'TIEMPO_PARCIAL']))) OR (fecha_fin IS NOT NULL))`
- Regla: `((termino IS NULL) OR ((termino >= fecha_inicio) AND ((fecha_fin IS NULL) OR (termino <= fecha_fin))))`
- Regla: `((termino IS NULL) = (motivo_termino IS NULL))`
- Regla: `(((anulado_en IS NULL) = (motivo_anulacion IS NULL)) AND ((anulado_en IS NULL) = (anulado_por IS NULL)))`

### `turno`

Plantilla de turnos del grifo: mañana, tarde y noche con su horario.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | smallint | no | PK | autoincremental | Identificador. |
| `nombre` | varchar(30) | no |  |  | Nombre del turno (Mañana, Tarde, Noche). |
| `hora_inicio` | time | no |  |  | Hora de inicio. |
| `hora_fin` | time | no |  |  | Hora de fin (el turno noche cruza la medianoche). |

Restricciones:

- Única: nombre

### `programacion_turno`

Turno que le toca a cada trabajador cada día. Sin fila ese día, el trabajador descansa.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | integer | no | PK | autoincremental | Identificador. |
| `trabajador_id` | integer | no | FK → trabajador |  | Trabajador. |
| `fecha` | date | no |  |  | Día programado. |
| `turno_id` | smallint | no | FK → turno |  | Turno. |
| `registrado_por` | integer | no | FK → usuario |  | Usuario que lo registró. |
| `creado_en` | timestamptz | no |  | now() | Fecha y hora de creación. |

Restricciones:

- Única: trabajador_id, fecha

### `asistencia`

La jornada que deja cada turno trabajado: horas reales frente a las programadas y minutos trabajados, extra, en falta y de tardanza.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | integer | no | PK | autoincremental | Identificador. |
| `trabajador_id` | integer | no | FK → trabajador |  | Trabajador. |
| `fecha` | date | no |  |  | Día de la jornada. |
| `turno_id` | smallint | no | FK → turno |  | Turno. |
| `hora_entrada` | timestamptz | sí |  |  | Primer ingreso de la jornada. |
| `hora_salida` | timestamptz | sí |  |  | Cierre de la jornada. |
| `programada` | bool | no |  | false | Si había un turno programado (si no, todo cuenta como extra). |
| `programado_inicio` | timestamptz | sí |  |  | Inicio del turno programado. |
| `programado_fin` | timestamptz | sí |  |  | Fin del turno programado. |
| `estado` | varchar(7) | no |  | 'ABIERTA' | Si la jornada sigue abierta o ya se cerró. Valores: `ABIERTA`, `CERRADA`. |
| `cierre` | varchar(13) | sí |  |  | Quién la cerró: el trabajador, el administrador o el sistema (sin cierre). Valores: `TRABAJADOR`, `ADMINISTRADOR`, `SIN_CIERRE`. |
| `minutos_trabajados` | integer | no |  | 0 | Minutos trabajados. |
| `minutos_extra` | integer | no |  | 0 | Minutos fuera del turno programado. |
| `minutos_falta` | integer | no |  | 0 | Minutos del turno que no se trabajaron. |
| `minutos_tardanza` | integer | no |  | 0 | Minutos de tardanza pasada la tolerancia de 15 minutos. |
| `cerrada_por` | integer | sí | FK → usuario |  | Usuario que corrigió o cerró la jornada. |
| `motivo_correccion` | varchar(200) | sí |  |  | Motivo de la corrección del administrador. |

Restricciones:

- Regla: `((hora_salida IS NULL) OR (hora_salida >= hora_entrada))`
- Regla: `(((estado) = 'CERRADA') = (cierre IS NOT NULL))`
- Regla: `(programada = (programado_inicio IS NOT NULL))`

### `asignacion_isla`

Reservada del modelo inicial (V1); la v2 no la usa. En la v2 la isla la da la terminal donde ingresa el operador.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | integer | no | PK | autoincremental | Identificador. |
| `fecha` | date | no |  |  | Fecha (día) a la que corresponde. |
| `turno_id` | smallint | no | FK → turno |  | Turno. |
| `isla_id` | smallint | no | FK → isla |  | Isla. |
| `trabajador_id` | integer | no | FK → trabajador |  | Trabajador. |

Restricciones:

- Única: fecha, turno_id, isla_id, trabajador_id

## Playa, tanques y precios

Cómo está construida la playa (isla, surtidor, manguera, ramal, tanque) y qué se vende a qué precio.

### `isla`

Islas de cada estación, numeradas del 1 al 20.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | smallint | no | PK | autoincremental | Identificador. |
| `codigo` | varchar(10) | no |  |  | Código corto, único dentro de su ámbito. |
| `nombre` | varchar(50) | no |  |  | Nombre para mostrar. |
| `activo` | bool | no |  | true | Si está vigente. Lo inactivo no se borra, para conservar el historial. |
| `estacion_id` | smallint | no | FK → estacion |  | Estación a la que pertenece. |
| `creado_en` | timestamptz | no |  | now() | Fecha y hora de creación. |
| `numero` | smallint | sí |  |  | Número de la isla en la estación (1 a 20). |

Restricciones:

- Única: codigo, estacion_id
- Única: estacion_id, numero
- Regla: `((numero >= 1) AND (numero <= 20))`

### `surtidor`

Surtidores de cada isla (S1, S2…), hasta 9 por isla.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | integer | no | PK | autoincremental | Identificador. |
| `isla_id` | smallint | no | FK → isla |  | Isla del surtidor. |
| `codigo` | varchar(20) | no |  |  | Código del surtidor (S2-I6: surtidor 2 de la isla 6). |
| `activo` | bool | no |  | true | Si está vigente. Lo inactivo no se borra, para conservar el historial. |
| `creado_en` | timestamptz | no |  | now() | Fecha y hora de creación. |
| `numero` | smallint | no |  |  | Número del surtidor en la isla (1 a 9). |

Restricciones:

- Única: isla_id, codigo
- Única: isla_id, numero
- Regla: `((numero >= 1) AND (numero <= 9))`

### `manguera`

Mangueras de cada surtidor. Cada una sale de un ramal de un tanque y despacha el combustible de ese tanque.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | integer | no | PK | autoincremental | Identificador. |
| `surtidor_id` | integer | no | FK → surtidor |  | Surtidor de la manguera. |
| `tanque_id` | integer | no | FK → tanque |  | Tanque del que despacha (el del ramal). |
| `numero` | smallint | no |  |  | Número de la manguera; van en bloques de 6 por surtidor. |
| `activo` | bool | no |  | true | Si está vigente. Lo inactivo no se borra, para conservar el historial. |
| `creado_en` | timestamptz | no |  | now() | Fecha y hora de creación. |
| `ramal_id` | integer | no | FK → ramal |  | Ramal del tanque al que está conectada. |

Restricciones:

- Regla: `((numero >= 1) AND (numero <= 54))`
- Única: surtidor_id, numero

### `ramal`

Salidas de cada tanque, numeradas por combustible en la estación (P-R-1, P-R-2…). Un ramal retirado no se reutiliza.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | integer | no | PK | autoincremental | Identificador. |
| `estacion_id` | smallint | no | FK → estacion |  | Estación a la que pertenece. |
| `tanque_id` | integer | no | FK → tanque |  | Tanque. |
| `numero` | smallint | no |  |  | Correlativo del ramal por combustible en la estación. |
| `codigo` | varchar(10) | no |  |  | Código del ramal (P-R-4: Premium, ramal 4). |
| `activo` | bool | no |  | true | Si está vigente. Lo inactivo no se borra, para conservar el historial. |
| `creado_en` | timestamptz | no |  | now() | Fecha y hora de creación. |

Restricciones:

- Única: estacion_id, codigo
- Regla: `(numero > 0)`

### `tanque`

Tanques de combustible de cada estación, con su capacidad y sus niveles mínimo y crítico.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | integer | no | PK | autoincremental | Identificador. |
| `codigo` | varchar(20) | no |  |  | Código del tanque en la estación. |
| `producto_id` | integer | no | FK → producto |  | Producto (combustible). |
| `capacidad_gal` | numeric(12,3) | no |  |  | Capacidad del tanque en su unidad (gal, L o m³; la columna conserva el nombre de la v1). |
| `nivel_minimo_gal` | numeric(12,3) | no |  |  | Nivel bajo el cual el tanque pasa a BAJO. |
| `nivel_critico_gal` | numeric(12,3) | no |  |  | Nivel bajo el cual el tanque pasa a CRITICO. |
| `activo` | bool | no |  | true | Si está vigente. Lo inactivo no se borra, para conservar el historial. |
| `estacion_id` | smallint | no | FK → estacion |  | Estación a la que pertenece. |
| `creado_en` | timestamptz | no |  | now() | Fecha y hora de creación. |

Restricciones:

- Regla: `(capacidad_gal > (0))`
- Regla: `((nivel_critico_gal < nivel_minimo_gal) AND (nivel_minimo_gal < capacidad_gal))`
- Única: codigo, estacion_id

### `combustible`

Catálogo estándar de combustibles (GASOHOL_REGULAR, DIESEL_B5…), común a todas las sedes y a ms-precios.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `clave` | varchar(30) | no | PK |  | Clave estándar del combustible (GASOHOL_REGULAR, DIESEL_B5…). |
| `codigo` | varchar(10) | no |  |  | Código corto. |
| `nombre` | varchar(60) | no |  |  | Nombre para mostrar. |
| `nombre_corto` | varchar(20) | no |  |  | Nombre corto para pantallas pequeñas. |
| `unidad` | varchar(3) | no |  |  | Unidad de venta: GAL, L o M3. |
| `letra_ramal` | char(1) | no |  |  | Letra con que empiezan sus ramales (P, R, G, N…). |
| `orden` | smallint | no |  |  | Orden en las listas. |

Restricciones:

- Única: codigo

### `producto`

Combustibles que vende la estación, enlazados al catálogo estándar.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | integer | no | PK | autoincremental | Identificador. |
| `codigo` | varchar(20) | no |  |  | Código corto, único dentro de su ámbito. |
| `nombre` | varchar(80) | no |  |  | Nombre para mostrar. |
| `tipo` | varchar(12) | no |  |  | COMBUSTIBLE (TIENDA quedó de la v1; la v2 no vende tienda). Valores: `COMBUSTIBLE`, `TIENDA`. |
| `unidad` | varchar(5) | no |  |  | Unidad de venta. Valores: `GAL`, `L`, `M3`, `UND`. |
| `activo` | bool | no |  | true | Si está vigente. Lo inactivo no se borra, para conservar el historial. |
| `creado_en` | timestamptz | no |  | now() | Fecha y hora de creación. |
| `letra_ramal` | char(1) | sí |  |  | Letra con que empiezan los ramales de este combustible. |
| `combustible_clave` | varchar(30) | sí | FK → combustible |  | Combustible del catálogo estándar. |

Restricciones:

- Única: codigo
- Regla: `(letra_ramal ~ '^[A-Z]$')`

### `precio_producto`

Historial de precios por producto y estación. El vigente es el que tiene vigente_hasta vacío.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | integer | no | PK | autoincremental | Identificador. |
| `producto_id` | integer | no | FK → producto |  | Producto (combustible). |
| `precio` | numeric(10,2) | no |  |  | Precio de venta por unidad, en soles. |
| `vigente_desde` | timestamptz | no |  | now() | Desde cuándo rige. |
| `vigente_hasta` | timestamptz | sí |  |  | Hasta cuándo rige (vacío: sigue vigente). |
| `registrado_por` | integer | no | FK → usuario |  | Usuario que lo registró. |
| `estacion_id` | smallint | sí | FK → estacion |  | Estación a la que aplica (los precios son por sede). |
| `version_precios` | bigint | sí |  |  | Versión de ms-precios que lo publicó (vacío si se fijó en la sede). |

Restricciones:

- Regla: `((vigente_hasta IS NULL) OR (vigente_hasta > vigente_desde))`
- Regla: `(precio > (0))`

### `lectura_contometro`

Lecturas inicial y final del contómetro de cada manguera por turno.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | integer | no | PK | autoincremental | Identificador. |
| `manguera_id` | integer | no | FK → manguera |  | Manguera leída. |
| `fecha` | date | no |  |  | Fecha (día) a la que corresponde. |
| `turno_id` | smallint | no | FK → turno |  | Turno. |
| `lectura_inicial` | numeric(14,3) | no |  |  | Lectura al iniciar el turno. |
| `lectura_final` | numeric(14,3) | sí |  |  | Lectura al terminar el turno (no menor que la inicial). |
| `registrado_por` | integer | no | FK → usuario |  | Usuario que lo registró. |

Restricciones:

- Regla: `((lectura_final IS NULL) OR (lectura_final >= lectura_inicial))`
- Regla: `(lectura_inicial >= (0))`
- Única: manguera_id, fecha, turno_id

## Inventario

Lo que entra y lo que se mide en cada tanque. El stock y la merma se calculan, no se guardan.

### `recepcion_cisterna`

Ingreso de combustible a un tanque desde una cisterna, con su guía de remisión.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | integer | no | PK | autoincremental | Identificador. |
| `tanque_id` | integer | no | FK → tanque |  | Tanque. |
| `orden_compra_id` | integer | sí | FK → orden_compra |  | Orden de compra (reservada; la v2 no la usa). |
| `guia_remision` | varchar(30) | no |  |  | Número de la guía de remisión. |
| `volumen_gal` | numeric(12,3) | no |  |  | Volumen recibido en la unidad del tanque. |
| `fecha_hora` | timestamptz | no |  | now() | Fecha y hora del hecho. |
| `registrado_por` | integer | no | FK → usuario |  | Usuario que lo registró. |

Restricciones:

- Regla: `(volumen_gal > (0))`

### `medicion_tanque`

Medición física del volumen de un tanque. Sirve para calcular la merma.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | bigint | no | PK | autoincremental | Identificador. |
| `tanque_id` | integer | no | FK → tanque |  | Tanque. |
| `fecha_hora` | timestamptz | no |  | now() | Fecha y hora del hecho. |
| `volumen_gal` | numeric(12,3) | no |  |  | Volumen medido en la unidad del tanque. |
| `origen` | varchar(12) | no |  |  | MANUAL (la v2 no recibe telemetría). Valores: `MANUAL`, `TELEMETRIA`. |
| `registrado_por` | integer | sí | FK → usuario |  | Usuario que lo registró. |

Restricciones:

- Regla: `(volumen_gal >= (0))`

### `alerta_tanque`

Reservada del modelo inicial (V1); la v2 no la usa. El nivel de cada tanque (NORMAL, BAJO o CRITICO) se calcula al consultar el stock.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | integer | no | PK | autoincremental | Identificador. |
| `tanque_id` | integer | no | FK → tanque |  | Tanque. |
| `medicion_id` | bigint | no | FK → medicion_tanque |  | Medición que disparó la alerta. |
| `nivel` | varchar(8) | no |  |  | Nivel alcanzado. Valores: `MINIMO`, `CRITICO`. |
| `estado` | varchar(10) | no |  | 'ABIERTA' | Estado actual. Valores: `ABIERTA`, `ATENDIDA`. |
| `creada_en` | timestamptz | no |  | now() | Fecha y hora de creación. |
| `atendida_en` | timestamptz | sí |  |  | Cuándo se atendió. |
| `atendida_por` | integer | sí | FK → usuario |  | Quién la atendió. |

### `proveedor`

Reservada del modelo inicial (V1); la v2 no la usa. Proveedores de combustible.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | integer | no | PK | autoincremental | Identificador. |
| `ruc` | char(11) | no |  |  | RUC (11 dígitos). |
| `razon_social` | varchar(150) | no |  |  | Razón social. |
| `contacto` | varchar(100) | sí |  |  | Persona de contacto. |
| `telefono` | varchar(15) | sí |  |  | Teléfono. |
| `email` | varchar(120) | sí |  |  | Correo electrónico. |
| `activo` | bool | no |  | true | Si está vigente. Lo inactivo no se borra, para conservar el historial. |

Restricciones:

- Única: ruc

### `oferta_proveedor`

Reservada del modelo inicial (V1); la v2 no la usa. Condiciones que ofrece cada proveedor.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | integer | no | PK | autoincremental | Identificador. |
| `proveedor_id` | integer | no | FK → proveedor |  | Proveedor. |
| `producto_id` | integer | no | FK → producto |  | Producto (combustible). |
| `precio_galon` | numeric(10,4) | no |  |  | Precio por galón. |
| `costo_transporte` | numeric(12,2) | no |  | 0 | Costo del transporte. |
| `dias_despacho` | smallint | no |  |  | Días que tarda en despachar. |
| `vigente_desde` | date | no |  | CURRENT_DATE | Desde cuándo rige. |
| `vigente_hasta` | date | sí |  |  | Hasta cuándo rige (vacío: sigue vigente). |

Restricciones:

- Regla: `(costo_transporte >= (0))`
- Regla: `(dias_despacho >= 0)`
- Regla: `(precio_galon > (0))`

### `orden_compra`

Reservada del modelo inicial (V1); la v2 no la usa. Órdenes de compra a proveedores.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | integer | no | PK | autoincremental | Identificador. |
| `proveedor_id` | integer | no | FK → proveedor |  | Proveedor. |
| `oferta_id` | integer | sí | FK → oferta_proveedor |  | Oferta en que se basa. |
| `producto_id` | integer | no | FK → producto |  | Producto (combustible). |
| `galones` | numeric(12,3) | no |  |  | Galones pedidos. |
| `precio_galon` | numeric(10,4) | no |  |  | Precio por galón. |
| `costo_transporte` | numeric(12,2) | no |  | 0 | Costo del transporte. |
| `costo_total` | numeric(12,2) | no |  |  | Costo total. |
| `estado` | varchar(10) | no |  | 'BORRADOR' | Estado actual. Valores: `BORRADOR`, `APROBADA`, `ENVIADA`, `RECIBIDA`, `ANULADA`. |
| `creado_por` | integer | no | FK → usuario |  | Usuario que lo creó. |
| `creado_en` | timestamptz | no |  | now() | Fecha y hora de creación. |
| `aprobado_por` | integer | sí | FK → usuario |  | Quién la aprobó. |
| `aprobado_en` | timestamptz | sí |  |  | Cuándo se aprobó. |

Restricciones:

- Regla: `(galones > (0))`

## Caja y ventas

La caja de cada operador y la venta, que se guarda en una sola transacción con sus despachos, pagos y comprobante.

### `turno_caja`

Caja de un operador en un turno: se abre, el operador la entrega con el efectivo declarado y el administrador la cierra.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | integer | no | PK | autoincremental | Identificador. |
| `operador_id` | integer | no | FK → usuario |  | Operador dueño de la caja. |
| `turno_id` | smallint | no | FK → turno |  | Turno. |
| `fecha` | date | no |  |  | Día de la caja. |
| `abierto_en` | timestamptz | no |  | now() | Apertura. |
| `cerrado_en` | timestamptz | sí |  |  | Cierre por el administrador. |
| `monto_inicial` | numeric(12,2) | no |  |  | Efectivo con que se abrió. |
| `efectivo_esperado` | numeric(12,2) | sí |  |  | Efectivo que debería haber según las ventas y movimientos. |
| `efectivo_contado` | numeric(12,2) | sí |  |  | Efectivo que contó el administrador al cerrar. |
| `diferencia` | numeric(12,2) | sí |  |  | Contado menos esperado. |
| `estado` | varchar(9) | no |  | 'ABIERTO' | Estado actual. Valores: `ABIERTO`, `ENTREGADO`, `CERRADO`. |
| `estacion_id` | smallint | no | FK → estacion |  | Estación a la que pertenece. |
| `cerrado_por` | integer | sí | FK → usuario |  | Administrador que cerró la caja. |
| `observacion` | varchar(200) | sí |  |  | Observación libre. |
| `efectivo_declarado` | numeric(12,2) | sí |  |  | Efectivo que el operador declaró al entregar la caja. |
| `entregado_en` | timestamptz | sí |  |  | Cuándo el operador entregó la caja. |

Restricciones:

- Regla: `(((estado) <> 'CERRADO') OR ((cerrado_en IS NOT NULL) AND (efectivo_contado IS NOT NULL)))`
- Regla: `(efectivo_declarado >= (0))`
- Regla: `((entregado_en IS NULL) = (efectivo_declarado IS NULL))`
- Regla: `(((estado) <> 'ENTREGADO') OR (entregado_en IS NOT NULL))`
- Regla: `(monto_inicial >= (0))`

### `movimiento_caja`

Ingresos y egresos de efectivo fuera de las ventas, dentro de una caja.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | integer | no | PK | autoincremental | Identificador. |
| `turno_caja_id` | integer | no | FK → turno_caja |  | Caja del movimiento. |
| `tipo` | varchar(7) | no |  |  | Tipo. Valores: `INGRESO`, `EGRESO`. |
| `monto` | numeric(12,2) | no |  |  | Importe en soles. |
| `motivo` | varchar(150) | no |  |  | Motivo escrito por quien hizo el cambio. |
| `fecha_hora` | timestamptz | no |  | now() | Fecha y hora del hecho. |
| `registrado_por` | integer | no | FK → usuario |  | Usuario que lo registró. |

Restricciones:

- Regla: `(monto > (0))`

### `despacho`

Combustible que salió por una manguera. Se crea al vender y guarda el tanque del que salió.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | bigint | no | PK | autoincremental | Identificador. |
| `uuid_dispositivo` | uuid | no |  |  | Identificador único que evita registrar dos veces el mismo despacho. |
| `manguera_id` | integer | no | FK → manguera |  | Manguera por la que salió. |
| `trabajador_id` | integer | no | FK → trabajador |  | Operador que despachó. |
| `fecha_hora` | timestamptz | no |  |  | Fecha y hora del hecho. |
| `galones` | numeric(12,3) | no |  |  | Volumen despachado en la unidad del combustible (la columna conserva el nombre de la v1). |
| `precio_unitario` | numeric(10,2) | no |  |  | Precio por unidad al momento del despacho. |
| `monto` | numeric(12,2) | no |  |  | Importe en soles. |
| `sincronizado_en` | timestamptz | no |  | now() | Cuándo se registró en la API. |
| `tanque_id` | integer | no | FK → tanque |  | Tanque del que salió; reasignar la manguera no cambia el pasado. |

Restricciones:

- Regla: `(galones > (0))`
- Regla: `(monto > (0))`
- Única: uuid_dispositivo

### `venta`

Venta registrada en una terminal. El uuid evita registrarla dos veces si la terminal reintenta.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | bigint | no | PK | autoincremental | Identificador. |
| `turno_caja_id` | integer | no | FK → turno_caja |  | Caja del operador que vendió. |
| `cliente_id` | integer | sí | FK → cliente |  | Empresa cliente si se vendió a crédito. |
| `fecha_hora` | timestamptz | no |  | now() | Fecha y hora del hecho. |
| `subtotal` | numeric(12,2) | no |  |  | Valor gravado. |
| `igv` | numeric(12,2) | no |  |  | IGV (18 %). |
| `total` | numeric(12,2) | no |  |  | Total cobrado: subtotal + IGV. |
| `estado` | varchar(8) | no |  | 'EMITIDA' | Estado actual. Valores: `EMITIDA`, `ANULADA`. |
| `uuid` | uuid | no |  |  | Identificador que manda la terminal: un reintento con el mismo uuid no duplica la venta. |
| `terminal_id` | integer | no | FK → terminal |  | Terminal donde se vendió. |
| `anulada_en` | timestamptz | sí |  |  | Cuándo se anuló. |
| `anulada_por` | integer | sí | FK → usuario |  | Quién la anuló. |
| `motivo_anulacion` | varchar(200) | sí |  |  | Motivo de la anulación. |
| `unidad_id` | integer | sí | FK → unidad_cliente |  | Placa de la empresa que cargó. |
| `kilometraje` | integer | sí |  |  | Kilometraje de la unidad (obligatorio para empresas con línea). |

Restricciones:

- Regla: `(((estado) = 'ANULADA') = ((anulada_en IS NOT NULL) AND (anulada_por IS NOT NULL)))`
- Regla: `(total = (subtotal + igv))`
- Regla: `(kilometraje >= 0)`
- Regla: `(total >= (0))`
- Única: uuid

### `venta_detalle`

Líneas de la venta. Cada línea apunta a su despacho, y un despacho se vende una sola vez.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | bigint | no | PK | autoincremental | Identificador. |
| `venta_id` | bigint | no | FK → venta |  | Venta. |
| `producto_id` | integer | no | FK → producto |  | Producto (combustible). |
| `despacho_id` | bigint | sí | FK → despacho |  | Despacho que se vende (una sola vez). |
| `cantidad` | numeric(12,3) | no |  |  | Volumen vendido. |
| `precio_unitario` | numeric(10,2) | no |  |  | Precio por unidad. |
| `importe` | numeric(12,2) | no |  |  | Importe de la línea. |

Restricciones:

- Regla: `(cantidad > (0))`
- Única: despacho_id

### `pago_venta`

Medios con que se pagó una venta. Deben sumar exactamente el total.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | bigint | no | PK | autoincremental | Identificador. |
| `venta_id` | bigint | no | FK → venta |  | Venta. |
| `medio_pago` | varchar(10) | no |  |  | Medio de pago. Valores: `EFECTIVO`, `TARJETA`, `BILLETERA`, `CREDITO`. |
| `monto` | numeric(12,2) | no |  |  | Monto pagado con este medio. |
| `referencia` | varchar(50) | sí |  |  | Referencia del pago (número de operación, voucher…). |

Restricciones:

- Regla: `(monto > (0))`

## Facturación electrónica

Comprobantes ante SUNAT: series, numeración sin huecos, envío en cola y verificación del cliente.

### `serie_comprobante`

Series de comprobantes de cada estación (F001, B001…) y el último número usado.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | smallint | no | PK | autoincremental | Identificador. |
| `estacion_id` | smallint | no | FK → estacion |  | Estación a la que pertenece. |
| `tipo` | char(2) | no |  |  | Tipo de comprobante SUNAT: 01 factura, 03 boleta, 07 nota de crédito. Valores: `01`, `03`, `07`. |
| `serie` | char(4) | no |  |  | Serie (F001, B001, FC01, BC01…). |
| `ultimo_numero` | integer | no |  | 0 | Último número emitido; se incrementa con bloqueo de fila, sin huecos. |
| `activa` | bool | no |  | true | Si está vigente. |

Restricciones:

- Regla: `(((tipo = '01') AND (serie ~ '^F[A-Z0-9]{3}$')) OR ((tipo = '03') AND (serie ~ '^B[A-Z0-9]{3}$')) OR ((tipo = '07') AND (serie ~ '^[FB][A-Z0-9]{3}$')))`
- Única: serie
- Regla: `((ultimo_numero >= 0) AND (ultimo_numero <= 99999999))`

### `comprobante`

Boletas, facturas y notas de crédito. Nunca se borran ni se editan: solo avanza su estado de envío a SUNAT.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | bigint | no | PK | autoincremental | Identificador. |
| `venta_id` | bigint | no | FK → venta |  | Venta. |
| `serie_id` | smallint | no | FK → serie_comprobante |  | Serie con que se numeró. |
| `tipo` | char(2) | no |  |  | Tipo SUNAT: 01 factura, 03 boleta, 07 nota de crédito. Valores: `01`, `03`, `07`. |
| `serie` | char(4) | no |  |  | Serie impresa. |
| `numero` | integer | no |  |  | Número dentro de la serie (único por serie). |
| `fecha_emision` | timestamptz | no |  |  | Fecha y hora de emisión. |
| `cliente_tipo_doc` | char(1) | no |  |  | Tipo de documento del cliente (catálogo 06 de SUNAT: 1 DNI, 6 RUC, 4 carné, 7 pasaporte, - sin documento). Valores: `-`, `1`, `4`, `6`, `7`. |
| `cliente_num_doc` | varchar(15) | sí |  |  | Número de documento del cliente. |
| `cliente_nombre` | varchar(150) | sí |  |  | Nombre o razón social del cliente. |
| `cliente_direccion` | varchar(200) | sí |  |  | Dirección del cliente. |
| `gravada` | numeric(12,2) | no |  |  | Operación gravada. |
| `igv` | numeric(12,2) | no |  |  | IGV. |
| `total` | numeric(12,2) | no |  |  | Total: gravada + IGV. |
| `comprobante_ref_id` | bigint | sí | FK → comprobante |  | Comprobante que anula (solo en notas de crédito). |
| `motivo_codigo` | char(2) | sí |  |  | Código de motivo de la nota de crédito (catálogo 09 de SUNAT). |
| `motivo_descripcion` | varchar(200) | sí |  |  | Descripción del motivo. |
| `estado` | varchar(10) | no |  | 'PENDIENTE' | Estado del envío a SUNAT. Valores: `PENDIENTE`, `ENVIADO`, `ACEPTADO`, `OBSERVADO`, `RECHAZADO`, `ANULADO`. |
| `intentos` | smallint | no |  | 0 | Intentos fallidos o de envío acumulados. |
| `proximo_intento` | timestamptz | no |  | now() | No se reintenta antes de esta hora. |
| `enviado_en` | timestamptz | sí |  |  | Último envío a SUNAT. |
| `respondido_en` | timestamptz | sí |  |  | Cuándo respondió SUNAT. |
| `codigo_respuesta` | varchar(10) | sí |  |  | Código de respuesta de SUNAT. |
| `mensaje_respuesta` | text | sí |  |  | Mensaje de respuesta de SUNAT. |
| `hash` | varchar(100) | sí |  |  | Resumen (digest) del XML firmado. |
| `qr` | text | sí |  |  | Contenido del código QR impreso. |
| `enlace_pdf` | text | sí |  |  | Enlace al PDF (si el emisor lo genera). |
| `enlace_xml` | text | sí |  |  | Enlace al XML. |
| `enlace_cdr` | text | sí |  |  | Enlace al CDR. |
| `creado_por` | integer | no | FK → usuario |  | Usuario que lo creó. |
| `cliente_verificacion` | varchar(10) | sí |  |  | Cómo se verificó el documento del cliente al emitir (vacío: no aplica). Valores: `VERIFICADO`, `PENDIENTE`, `NO_EXISTE`. |
| `en_duda_desde` | timestamptz | sí |  |  | Desde cuándo no se sabe si SUNAT lo recibió; se resuelve consultando a SUNAT. |

Restricciones:

- Regla: `(total = (gravada + igv))`
- Regla: `((tipo = '07') = (comprobante_ref_id IS NOT NULL))`
- Regla: `((tipo <> '07') OR (motivo_codigo IS NOT NULL))`
- Regla: `((tipo <> '01') OR (cliente_tipo_doc = '6'))`
- Regla: `((cliente_tipo_doc = '-') OR ((cliente_num_doc IS NOT NULL) AND (cliente_nombre IS NOT NULL)))`
- Regla: `(gravada >= (0))`
- Regla: `(igv >= (0))`
- Regla: `((numero >= 1) AND (numero <= 99999999))`
- Única: serie_id, numero
- Regla: `(total > (0))`

### `comprobante_archivo`

XML firmado de cada comprobante, tal como se envía a SUNAT, y el CDR que SUNAT devuelve.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `comprobante_id` | bigint | no | PK, FK → comprobante |  | Comprobante. |
| `nombre` | varchar(60) | no |  |  | Nombre del archivo según SUNAT (RUC-tipo-serie-número). |
| `xml` | bytea | no |  |  | XML firmado. |
| `firmado_en` | timestamptz | no |  |  | Cuándo se firmó. |
| `cdr` | bytea | sí |  |  | Constancia de recepción (CDR) de SUNAT. |
| `cdr_en` | timestamptz | sí |  |  | Cuándo llegó el CDR. |

### `documento_verificado`

Caché de DNI y RUC verificados con RENIEC y SUNAT: el DNI vale 365 días y el RUC 30.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `tipo_doc` | char(1) | no | PK |  | 1 DNI o 6 RUC. Valores: `1`, `6`. |
| `numero` | varchar(11) | no | PK |  | Número del documento. |
| `nombre` | varchar(150) | no |  |  | Nombre (RENIEC) o razón social (SUNAT). |
| `direccion` | varchar(200) | sí |  |  | Dirección fiscal (solo RUC). |
| `estado` | varchar(30) | sí |  |  | Estado del contribuyente (ACTIVO…), solo RUC. |
| `condicion` | varchar(30) | sí |  |  | Condición del domicilio (HABIDO, NO HABIDO), solo RUC. |
| `verificado_en` | timestamptz | no |  |  | Cuándo se consultó. |
| `fuente` | varchar(20) | no |  |  | Proveedor que respondió (decolecta o simulado); solo cuenta el proveedor activo. |

Restricciones:

- Regla: `(((tipo_doc = '1') AND ((numero) ~ '^[0-9]{8}$')) OR ((tipo_doc = '6') AND ((numero) ~ '^[0-9]{11}$')))`
- Regla: `((tipo_doc = '6') OR ((estado IS NULL) AND (condicion IS NULL)))`

## Clientes y crédito

Empresas con línea de crédito mensual, sus unidades autorizadas, consumos, pagos y devoluciones.

### `cliente`

Empresas clientes (por RUC) con su línea de crédito, su deuda y el estado de la línea.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | integer | no | PK | autoincremental | Identificador. |
| `ruc` | char(11) | no |  |  | RUC (11 dígitos). |
| `razon_social` | varchar(150) | no |  |  | Razón social. |
| `direccion` | varchar(200) | sí |  |  | Dirección. |
| `telefono` | varchar(15) | sí |  |  | Teléfono. |
| `email` | varchar(120) | sí |  |  | Correo electrónico. |
| `limite_credito` | numeric(12,2) | no |  | 0 | Límite mensual de la línea de crédito. |
| `saldo_pendiente` | numeric(12,2) | no |  | 0 | Deuda actual; se actualiza en la misma transacción que la venta o el pago. |
| `activo` | bool | no |  | true | Si el cliente está vigente. |
| `estado_linea` | varchar(13) | no |  | 'ACTIVA' | Estado de la línea de crédito. Valores: `ACTIVA`, `SUSPENDIDA`, `DESHABILITADA`. |
| `estado_motivo` | varchar(200) | sí |  |  | Motivo del último cambio de estado. |
| `estado_por` | integer | sí | FK → usuario |  | Quién cambió el estado (vacío si fue el sistema). |
| `estado_desde` | timestamptz | no |  | now() | Desde cuándo tiene ese estado. |
| `estado_por_sistema` | bool | no |  | false | Si el estado lo puso el corte automático. |

Restricciones:

- Regla: `(limite_credito >= (0))`
- Única: ruc
- Regla: `(saldo_pendiente >= (0))`

### `unidad_cliente`

Placas autorizadas de cada empresa, con topes por carga y por día.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | integer | no | PK | autoincremental | Identificador. |
| `cliente_id` | integer | no | FK → cliente |  | Empresa cliente. |
| `placa` | varchar(7) | no |  |  | Placa del vehículo (6 o 7 caracteres). |
| `descripcion` | varchar(100) | sí |  |  | Descripción del vehículo. |
| `activa` | bool | no |  | true | Si está vigente. |
| `tope_por_carga` | numeric(12,2) | sí |  |  | Monto máximo por carga. |
| `tope_por_dia` | numeric(12,2) | sí |  |  | Monto máximo por día. |

Restricciones:

- Única: cliente_id, placa
- Regla: `((placa) ~ '^[A-Z0-9]{6,7}$')`
- Regla: `(tope_por_carga > (0))`
- Regla: `(tope_por_dia > (0))`

### `unidad_cliente_producto`

Combustibles permitidos para una unidad. Si no tiene filas, puede cargar todos.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `unidad_id` | integer | no | PK, FK → unidad_cliente |  | Unidad (placa). |
| `producto_id` | integer | no | PK, FK → producto |  | Producto (combustible). |

### `movimiento_credito`

Libro de la cuenta de crédito por periodo mensual: saldo inicial, consumos, anulaciones, pagos y devoluciones.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | bigint | no | PK | autoincremental | Identificador. |
| `cliente_id` | integer | no | FK → cliente |  | Empresa cliente. |
| `periodo` | date | no |  |  | Mes al que se imputa (siempre día 1). |
| `tipo` | varchar(15) | no |  |  | Tipo. Valores: `SALDO_INICIAL`, `CONSUMO`, `ANULACION`, `PAGO`, `ANULACION_PAGO`. |
| `monto` | numeric(12,2) | no |  |  | Importe en soles. |
| `venta_id` | bigint | sí | FK → venta |  | Venta. |
| `pago_id` | integer | sí | FK → pago_cliente |  | Pago que origina el movimiento. |
| `fecha` | timestamptz | no |  |  | Fecha y hora del movimiento. |
| `registrado_por` | integer | sí | FK → usuario |  | Usuario que lo registró. |

Restricciones:

- Regla: `(monto > (0))`
- Regla: `(EXTRACT(day FROM periodo) = (1))`

### `pago_cliente`

Pagos de una empresa a su cuenta de crédito. Se aplican al mes más antiguo.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | integer | no | PK | autoincremental | Identificador. |
| `cliente_id` | integer | no | FK → cliente |  | Empresa cliente. |
| `fecha_hora` | timestamptz | no |  | now() | Fecha y hora del hecho. |
| `monto` | numeric(12,2) | no |  |  | Importe en soles. |
| `medio_pago` | varchar(15) | no |  |  | Medio de pago. Valores: `EFECTIVO`, `TARJETA`, `TRANSFERENCIA`, `BILLETERA`, `DEPOSITO`. |
| `referencia` | varchar(50) | sí |  |  | Referencia del pago (número de operación, voucher…). |
| `registrado_por` | integer | no | FK → usuario |  | Usuario que lo registró. |
| `observacion` | varchar(200) | sí |  |  | Observación. |
| `anulado` | bool | no |  | false | Si el pago se anuló. |
| `anulado_motivo` | varchar(200) | sí |  |  | Motivo de la anulación. |
| `anulado_por` | integer | sí | FK → usuario |  | Quién lo anuló. |
| `anulado_en` | timestamptz | sí |  |  | Cuándo se anuló. |
| `uuid` | uuid | sí |  |  | Identificador del formulario: un doble envío registra un solo pago. |

Restricciones:

- Regla: `(monto > (0))`

### `devolucion_credito`

Lo que se le devuelve a la empresa al anular una venta de un mes ya pagado (no hay saldo a favor).

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | integer | no | PK | autoincremental | Identificador. |
| `cliente_id` | integer | no | FK → cliente |  | Empresa cliente. |
| `venta_id` | bigint | no | FK → venta |  | Venta. |
| `monto` | numeric(12,2) | no |  |  | Importe en soles. |
| `estado` | varchar(10) | no |  | 'PENDIENTE' | Estado actual. Valores: `PENDIENTE`, `REGISTRADA`, `CANCELADA`. |
| `creada_en` | timestamptz | no |  |  | Fecha y hora de creación. |
| `medio_pago` | varchar(15) | sí |  |  | Medio con que se devolvió. |
| `referencia` | varchar(50) | sí |  |  | Referencia del pago (número de operación, voucher…). |
| `devuelta_en` | timestamptz | sí |  |  | Cuándo se devolvió. |
| `registrada_por` | integer | sí | FK → usuario |  | Quién registró la devolución. |

Restricciones:

- Regla: `(monto > (0))`

### `documento_adjunto`

Documentos firmados de un pago o una devolución (PDF, JPG o PNG de hasta 5 MB).

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | integer | no | PK | autoincremental | Identificador. |
| `pago_id` | integer | sí | FK → pago_cliente |  | Pago al que pertenece (o la devolución, nunca ambos). |
| `devolucion_id` | integer | sí | FK → devolucion_credito |  | Devolución a la que pertenece. |
| `nombre` | varchar(150) | no |  |  | Nombre del archivo. |
| `tipo_contenido` | varchar(30) | no |  |  | Tipo del archivo (application/pdf, image/jpeg, image/png). |
| `contenido` | bytea | no |  |  | Contenido del archivo (validado por su contenido, no por su extensión). |
| `subido_por` | integer | no | FK → usuario |  | Quién lo subió. |
| `subido_en` | timestamptz | no |  |  | Cuándo se subió. |

Restricciones:

- Regla: `((pago_id IS NULL) <> (devolucion_id IS NULL))`

### `historial_linea_credito`

Cambios de estado y de límite de cada línea de crédito, con motivo y responsable.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | integer | no | PK | autoincremental | Identificador. |
| `cliente_id` | integer | no | FK → cliente |  | Empresa cliente. |
| `estado_anterior` | varchar(13) | sí |  |  | Estado antes del cambio. |
| `estado_nuevo` | varchar(13) | sí |  |  | Estado después del cambio. |
| `limite_anterior` | numeric(12,2) | sí |  |  | Límite antes del cambio. |
| `limite_nuevo` | numeric(12,2) | sí |  |  | Límite después del cambio. |
| `motivo` | varchar(200) | no |  |  | Motivo escrito por quien hizo el cambio. |
| `por` | integer | sí | FK → usuario |  | Quién hizo el cambio (vacío: el sistema). |
| `en` | timestamptz | no |  |  | Cuándo. |

### `corte_credito`

Cortes mensuales ya ejecutados: el corte de cada mes corre una sola vez.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `mes` | date | no | PK |  | Mes cortado (día 1). |
| `ejecutado_en` | timestamptz | no |  |  | Cuándo se ejecutó el corte. |

Restricciones:

- Regla: `(EXTRACT(day FROM mes) = (1))`

## Auditoría, IA e integración

Historial de cambios, análisis de la IA y lo que la sede intercambia con el centro y con ms-precios.

### `historial_configuracion`

Cada alta, cambio o eliminación de la configuración, con el estado antes y después.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | bigint | no | PK | autoincremental | Identificador. |
| `fecha_hora` | timestamptz | no |  | now() | Fecha y hora del hecho. |
| `usuario_id` | integer | no | FK → usuario |  | Quién hizo el cambio. |
| `entidad` | varchar(10) | no |  |  | Qué se cambió (ISLA, SURTIDOR, MANGUERA, TANQUE…). Valores: `ISLA`, `SURTIDOR`, `MANGUERA`, `TANQUE`, `PRODUCTO`, `PROGRAMA`, `CONTRATO`. |
| `entidad_id` | integer | no |  |  | Identificador de lo cambiado (sin FK: lo eliminado ya no existe). |
| `accion` | varchar(10) | no |  |  | CREAR, MODIFICAR o ELIMINAR. Valores: `CREAR`, `MODIFICAR`, `ELIMINAR`. |
| `descripcion` | varchar(150) | no |  |  | Resumen legible del cambio. |
| `antes` | jsonb | sí |  |  | Estado antes del cambio (JSON). |
| `despues` | jsonb | sí |  |  | Estado después del cambio (JSON). |

Restricciones:

- Regla: `(((accion) = 'CREAR') OR (antes IS NOT NULL))`
- Regla: `(((accion) = 'ELIMINAR') OR (despues IS NOT NULL))`

### `analisis_ia`

Análisis de la IA sobre los reportes. Solo los escribe la cuenta REPORTES, después de que Spring verifica sus cifras.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | bigint | no | PK | autoincremental | Identificador. |
| `tipo_periodo` | varchar(7) | no |  |  | Periodo del reporte analizado. Valores: `DIARIO`, `SEMANAL`, `MENSUAL`. |
| `periodo` | varchar(10) | no |  |  | Periodo concreto (2026-11-27, 2026-W48, 2026-11). |
| `estacion_id` | smallint | sí | FK → estacion |  | Estación analizada (vacío: todas). |
| `resumen` | text | no |  |  | Resumen redactado por la IA. |
| `hallazgos` | jsonb | no |  |  | Hallazgos con la evidencia de cada uno (JSON). |
| `modelo` | varchar(60) | no |  |  | Modelo de IA que lo redactó. |
| `creado_en` | timestamptz | no |  | now() | Fecha y hora de creación. |
| `creado_por` | integer | no | FK → usuario |  | Usuario que lo creó. |

### `evento_salida`

Bandeja de salida hacia el centro: cada cambio relevante se anota en la misma transacción y se envía por lotes.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | bigint | no | PK | autoincremental | Identificador. |
| `tabla` | varchar(30) | no |  |  | Tabla cambiada. |
| `fila_id` | bigint | no |  |  | Fila cambiada. |
| `borrada` | bool | no |  | false | Si la fila se borró. |
| `creado_en` | timestamptz | no |  | now() | Fecha y hora de creación. |
| `enviado_en` | timestamptz | sí |  |  | Cuándo se envió. |
| `error` | varchar(300) | sí |  |  | Motivo si el centro rechazó la fila (se aparta para no detener a las demás). |

### `sincronizacion_central`

Estado del envío al centro (una sola fila): si está activo, la carga inicial y el último lote.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | smallint | no | PK |  | Siempre 1. |
| `activa` | bool | no |  | false | Si la sede envía al centro. |
| `carga_inicial_en` | timestamptz | sí |  |  | Cuándo se anotó todo lo que ya existía. |
| `lote` | bigint | no |  | 0 | Último lote enviado. |
| `ultimo_envio_en` | timestamptz | sí |  |  | Último envío correcto. |

Restricciones:

- Regla: `(id = 1)`

### `orden_del_centro`

Órdenes del centro que la sede ya ejecutó (por ejemplo, bloquear), para no repetirlas.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | bigint | no | PK |  | Identificador de la orden en el centro. |
| `tipo` | varchar(30) | no |  |  | Tipo de orden (BLOQUEAR, DESBLOQUEAR). |
| `resultado` | varchar(200) | no |  |  | Resultado de ejecutarla. |
| `ejecutada_en` | timestamptz | no |  | now() | Cuándo se ejecutó. |
| `confirmada_en` | timestamptz | sí |  |  | Cuándo el centro recibió la confirmación. |

### `sincronizacion_precios`

Hasta qué versión de ms-precios aplicó la sede sus precios (una sola fila).

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | smallint | no | PK |  | Siempre 1. |
| `version` | bigint | no |  | 0 | Última versión de precios aplicada. |
| `actualizado_en` | timestamptz | sí |  |  | Cuándo se aplicó. |

Restricciones:

- Regla: `(id = 1)`

## Vistas de analítica (esquema `analitica`)

Vistas de solo lectura para la analítica y la IA: exponen lo necesario y nada sensible (sin hashes ni datos personales de más).

| Vista | Columnas | Lee de |
|---|---|---|
| `analitica.comprobante` | `id`, `venta_id`, `serie_id`, `tipo`, `serie`, `numero`, `total`, `estado`, `fecha_emision`, `mensaje_respuesta` | comprobante |
| `analitica.despacho` | `id`, `manguera_id`, `tanque_id`, `galones`, `fecha_hora` | despacho |
| `analitica.despacho_de_tanque` | `id`, `tanque_id`, `fecha_hora`, `galones` | despacho |
| `analitica.estacion` | `id`, `codigo`, `nombre`, `activo` | estacion |
| `analitica.isla` | `id`, `estacion_id`, `codigo` | isla |
| `analitica.manguera` | `id`, `surtidor_id`, `numero` | manguera |
| `analitica.operador` | `id`, `username`, `nombre` | trabajador |
| `analitica.pago_venta` | `venta_id`, `medio_pago`, `monto` | pago_venta |
| `analitica.producto` | `id`, `codigo`, `nombre`, `unidad`, `combustible_clave` | producto |
| `analitica.serie_comprobante` | `id`, `estacion_id` | serie_comprobante |
| `analitica.surtidor` | `id`, `isla_id`, `codigo` | surtidor |
| `analitica.tanque` | `id`, `estacion_id`, `codigo`, `producto_id`, `capacidad_gal`, `nivel_minimo_gal`, `nivel_critico_gal`, `activo` | tanque |
| `analitica.terminal` | `id`, `codigo` | terminal |
| `analitica.turno` | `id`, `nombre` | turno |
| `analitica.turno_caja` | `id`, `estacion_id`, `operador_id`, `turno_id`, `fecha`, `estado`, `abierto_en`, `cerrado_en`, `efectivo_esperado`, `efectivo_contado`, `diferencia` | turno_caja |
| `analitica.usuario` | `id`, `username`, `rol`, `activo` | rol |
| `analitica.venta` | `id`, `turno_caja_id`, `terminal_id`, `fecha_hora`, `estado`, `subtotal`, `igv`, `total` | venta |
| `analitica.venta_detalle` | `venta_id`, `producto_id`, `despacho_id`, `cantidad`, `importe` | venta_detalle |

# Base del centro (ms-central)

## Centro: dueño, sedes y órdenes

Lo que es de toda la empresa en ms-central.

### `dueno`

Cuenta del dueño en el centro: ingresa una vez y ve todas las sedes.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | integer | no | PK | autoincremental | Identificador. |
| `username` | varchar(50) | no |  |  | Usuario del dueño. |
| `nombre` | varchar(120) | no |  |  | Nombre para mostrar. |
| `password_hash` | varchar(100) | no |  |  | Hash BCrypt de la contraseña. |
| `activo` | bool | no |  | true | Si está vigente. Lo inactivo no se borra, para conservar el historial. |
| `intentos_fallidos` | smallint | no |  | 0 | Contraseñas incorrectas seguidas. |
| `bloqueado_hasta` | timestamptz | sí |  |  | Hasta cuándo está bloqueado el ingreso. |
| `creado_en` | timestamptz | no |  | now() | Fecha y hora de creación. |

Restricciones:

- Única: username

### `sede`

Registro de sedes (celdas): su número de serie, su clave, su último latido y lo que informó de sí misma.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | smallint | no | PK | autoincremental | Identificador. |
| `codigo` | varchar(10) | no |  |  | Código corto, único dentro de su ámbito. |
| `nombre` | varchar(120) | no |  |  | Nombre para mostrar. |
| `direccion` | varchar(200) | sí |  |  | Dirección. |
| `anexo` | char(4) | sí |  |  | Código de establecimiento anexo ante SUNAT. |
| `numero_serie` | smallint | no |  |  | Número de sus series de comprobantes (F00n, B00n…), único en la empresa. |
| `url_publica` | varchar(200) | sí |  |  | Dirección por la que la app del dueño llega a la celda. |
| `clave_hash` | char(64) | no |  |  | SHA-256 de la clave con que la celda se identifica (se muestra una sola vez). |
| `activa` | bool | no |  | true | Si está vigente. |
| `bloqueada` | bool | no |  | false | Lo que el dueño quiere; la celda lo recoge en su siguiente latido. |
| `bloqueo_motivo` | varchar(200) | sí |  |  | Motivo del bloqueo. |
| `ultimo_latido` | timestamptz | sí |  |  | Último latido de la celda (cada 30 s). |
| `version_api` | varchar(60) | sí |  |  | Versión de la API que informó la celda. |
| `ultima_venta_en` | timestamptz | sí |  |  | Última venta que informó la celda. |
| `pendientes_de_envio` | integer | sí |  |  | Filas que la celda aún no envía. |
| `bloqueada_informada` | bool | sí |  |  | Si la celda informa que está bloqueada. |
| `numero_serie_informado` | smallint | sí |  |  | Número de serie que informa la celda (para detectar errores de configuración). |
| `creada_en` | timestamptz | no |  | now() | Fecha y hora de creación. |
| `ultimo_lote` | bigint | sí |  |  | Último lote recibido. |
| `ultimo_lote_en` | timestamptz | sí |  |  | Cuándo llegó el último lote. |
| `filas_recibidas` | bigint | no |  | 0 | Filas recibidas en total. |

Restricciones:

- Regla: `((numero_serie >= 1) AND (numero_serie <= 99))`
- Única: codigo
- Única: numero_serie

### `orden`

Órdenes del dueño a una sede (BLOQUEAR o DESBLOQUEAR), que la celda recoge en su latido y confirma.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | bigint | no | PK | autoincremental | Identificador. |
| `sede_id` | smallint | no | FK → sede |  | Sede. |
| `tipo` | varchar(12) | no |  |  | Tipo. Valores: `BLOQUEAR`, `DESBLOQUEAR`. |
| `motivo` | varchar(200) | sí |  |  | Motivo escrito por quien hizo el cambio. |
| `creada_en` | timestamptz | no |  | now() | Fecha y hora de creación. |
| `creada_por` | varchar(50) | no |  |  | Usuario del dueño que dio la orden. |
| `entregada_en` | timestamptz | sí |  |  | Cuándo se entregó a la celda por primera vez. |
| `confirmada_en` | timestamptz | sí |  |  | Cuándo la celda confirmó haberla ejecutado. |
| `resultado` | varchar(200) | sí |  |  | Resultado. |

## Copia consolidada de las sedes (esquema `consolidado`)

Cada sede envía al centro el estado actual de estas filas. La llave es `(sede_id, id)` y `recibido_en` dice cuándo llegó. Las columnas significan lo mismo que en la base de la sede.

| Tabla | Columnas |
|---|---|
| `consolidado.comprobante` | `sede_id`, `id`, `venta_id`, `serie_id`, `tipo`, `serie`, `numero`, `total`, `estado`, `fecha_emision`, `mensaje_respuesta`, `recibido_en` |
| `consolidado.despacho` | `sede_id`, `id`, `manguera_id`, `recibido_en`, `tanque_id`, `galones`, `fecha_hora` |
| `consolidado.estacion` | `sede_id`, `id`, `codigo`, `nombre`, `activo`, `recibido_en` |
| `consolidado.isla` | `sede_id`, `id`, `estacion_id`, `codigo`, `recibido_en` |
| `consolidado.manguera` | `sede_id`, `id`, `surtidor_id`, `numero`, `recibido_en` |
| `consolidado.operador` | `sede_id`, `id`, `username`, `nombre`, `recibido_en` |
| `consolidado.pago_venta` | `sede_id`, `venta_id`, `medio_pago`, `monto` |
| `consolidado.producto` | `sede_id`, `id`, `codigo`, `nombre`, `unidad`, `combustible_clave`, `recibido_en` |
| `consolidado.serie_comprobante` | `sede_id`, `id`, `estacion_id`, `recibido_en` |
| `consolidado.surtidor` | `sede_id`, `id`, `isla_id`, `codigo`, `recibido_en` |
| `consolidado.tanque` | `sede_id`, `id`, `estacion_id`, `codigo`, `producto_id`, `capacidad_gal`, `nivel_minimo_gal`, `nivel_critico_gal`, `activo`, `stock_gal`, `porcentaje`, `nivel`, `stock_en`, `recibido_en` |
| `consolidado.terminal` | `sede_id`, `id`, `codigo`, `recibido_en` |
| `consolidado.turno` | `sede_id`, `id`, `nombre`, `recibido_en` |
| `consolidado.turno_caja` | `sede_id`, `id`, `estacion_id`, `operador_id`, `turno_id`, `fecha`, `estado`, `abierto_en`, `cerrado_en`, `efectivo_esperado`, `efectivo_contado`, `diferencia`, `recibido_en` |
| `consolidado.usuario` | `sede_id`, `id`, `username`, `rol`, `activo`, `recibido_en` |
| `consolidado.venta` | `sede_id`, `id`, `turno_caja_id`, `terminal_id`, `fecha_hora`, `estado`, `subtotal`, `igv`, `total`, `recibido_en` |
| `consolidado.venta_detalle` | `sede_id`, `venta_id`, `producto_id`, `despacho_id`, `cantidad`, `importe` |

## Vistas de analítica (esquema `analitica`)

Vistas de solo lectura para la analítica y la IA: exponen lo necesario y nada sensible (sin hashes ni datos personales de más).

| Vista | Columnas | Lee de |
|---|---|---|
| `analitica.comprobante` | `id`, `venta_id`, `serie_id`, `tipo`, `serie`, `numero`, `total`, `estado`, `fecha_emision`, `mensaje_respuesta` | consolidado.comprobante |
| `analitica.despacho` | `id`, `manguera_id` | consolidado.despacho |
| `analitica.despacho_de_tanque` | `id`, `tanque_id`, `fecha_hora`, `galones` | consolidado.despacho |
| `analitica.dueno` | `id`, `username`, `activo` | dueno |
| `analitica.estacion` | `id`, `codigo`, `nombre`, `activo` | sede |
| `analitica.isla` | `id`, `estacion_id`, `codigo` | consolidado.isla |
| `analitica.manguera` | `id`, `surtidor_id`, `numero` | consolidado.manguera |
| `analitica.operador` | `id`, `username`, `nombre` | consolidado.operador |
| `analitica.pago_venta` | `venta_id`, `medio_pago`, `monto` | consolidado.pago_venta |
| `analitica.producto` | `id`, `codigo`, `nombre`, `unidad`, `combustible_clave` | consolidado.producto |
| `analitica.serie_comprobante` | `id`, `estacion_id` | consolidado.serie_comprobante |
| `analitica.surtidor` | `id`, `isla_id`, `codigo` | consolidado.surtidor |
| `analitica.tanque` | `id`, `estacion_id`, `codigo`, `producto_id`, `capacidad_gal`, `nivel_minimo_gal`, `nivel_critico_gal`, `activo`, `stock_gal`, `porcentaje`, `nivel`, `stock_en` | consolidado.tanque |
| `analitica.terminal` | `id`, `codigo` | consolidado.terminal |
| `analitica.turno` | `id`, `nombre` | consolidado.turno |
| `analitica.turno_caja` | `id`, `estacion_id`, `operador_id`, `turno_id`, `fecha`, `estado`, `abierto_en`, `cerrado_en`, `efectivo_esperado`, `efectivo_contado`, `diferencia` | consolidado.turno_caja |
| `analitica.usuario` | `id`, `username`, `rol`, `activo` | consolidado.usuario |
| `analitica.venta` | `id`, `turno_caja_id`, `terminal_id`, `fecha_hora`, `estado`, `subtotal`, `igv`, `total` | consolidado.venta |
| `analitica.venta_detalle` | `venta_id`, `producto_id`, `despacho_id`, `cantidad`, `importe` | consolidado.venta_detalle |

# Base de ms-precios

## ms-precios

Cálculo, revisión y publicación del precio de cada combustible en cada sede.

### `sede`

Sedes a las que ms-precios les calcula precio, con la planta de Petroperú que les corresponde.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | bigint | no | PK |  | Identificador. |
| `codigo` | varchar(10) | no |  |  | Código corto, único dentro de su ámbito. |
| `nombre` | varchar(100) | no |  |  | Nombre para mostrar. |
| `planta` | varchar(60) | no |  |  | Planta de Petroperú de la que se abastece. |
| `activa` | bool | no |  | true | Si está vigente. |

Restricciones:

- Única: codigo

### `producto`

Combustibles con precio calculado (AUTOMATICO) o fijado a mano (MANUAL).

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | bigint | no | PK |  | Identificador. |
| `codigo` | varchar(30) | no |  |  | Clave del combustible en el catálogo estándar. |
| `nombre` | varchar(60) | no |  |  | Nombre para mostrar. |
| `modo` | varchar(12) | no |  |  | AUTOMATICO (lo calcula ms-precios) o MANUAL. Valores: `AUTOMATICO`, `MANUAL`. |

Restricciones:

- Única: codigo

### `fuente_producto`

Dónde está cada combustible en la lista de Petroperú (tabla, columna y unidad).

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | bigint | no | PK |  | Identificador. |
| `producto_id` | bigint | no | FK → producto |  | Producto (combustible). |
| `tabla` | varchar(20) | no |  |  | Tabla de la lista de Petroperú. Valores: `PAGINA_1`, `AMAZONIA`, `ADENDA_1`, `ADENDA_2`. |
| `columna` | varchar(80) | no |  |  | Columna de la lista. |
| `unidad` | varchar(3) | no |  |  | Unidad de la lista (GAL o KG; el GLP se convierte de kg a galón). Valores: `GAL`, `KG`. |

Restricciones:

- Única: producto_id

### `lista_petroperu`

Listas de precios de Petroperú leídas (página y PDF), con su huella para no leerlas dos veces.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | bigint | no | PK |  | Identificador. |
| `numero` | varchar(30) | sí |  |  | Número de la lista. |
| `url` | varchar(500) | no |  |  | Dirección del PDF. |
| `vigente_desde` | timestamptz | sí |  |  | Desde cuándo rige. |
| `huella` | varchar(64) | no |  |  | SHA-256 del archivo, para no leerlo dos veces. |
| `estado` | varchar(10) | no |  |  | LEIDA o ILEGIBLE (una lista ilegible se reintenta). Valores: `LEIDA`, `ILEGIBLE`. |
| `leida_en` | timestamptz | no |  | now() | Último intento de lectura. |
| `ilegible_desde` | timestamptz | sí |  |  | Desde cuándo está ilegible. |

Restricciones:

- Única: url
- Única: huella

### `valor_lista`

Valores leídos de cada lista de Petroperú por planta y columna.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | bigint | no | PK |  | Identificador. |
| `lista_id` | bigint | no | FK → lista_petroperu |  | Lista leída. |
| `tabla` | varchar(20) | no |  |  | Tabla de la lista. |
| `planta` | varchar(200) | no |  |  | Planta. |
| `columna` | varchar(300) | no |  |  | Columna (combustible). |
| `valor` | numeric(10,4) | no |  |  | Precio de planta. |

### `senal`

Señales de mercado: tipo de cambio de compra y venta, Brent y WTI.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | bigint | no | PK |  | Identificador. |
| `tipo` | varchar(10) | no |  |  | Tipo de cambio de compra o venta, Brent o WTI. Valores: `TC_COMPRA`, `TC_VENTA`, `BRENT`, `WTI`. |
| `valor` | numeric(20,14) | no |  |  | Valor leído. |
| `fuente` | varchar(20) | no |  |  | Fuente (SUNAT, BCRP, er-api, OilPriceAPI). |
| `fecha_dato` | timestamptz | sí |  |  | Fecha del dato según la fuente. |
| `leida_en` | timestamptz | no |  | now() | Cuándo se leyó. |

### `parametro`

Parámetros por sede y combustible: flete, margen, redondeo y límites de cambio que usa el revisor.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | bigint | no | PK |  | Identificador. |
| `sede_id` | bigint | no | FK → sede |  | Sede. |
| `producto_id` | bigint | no | FK → producto |  | Producto (combustible). |
| `flete` | numeric(10,2) | no |  |  | Flete por unidad, en soles. |
| `margen` | numeric(10,2) | no |  |  | Margen por unidad, en soles. |
| `margen_minimo` | numeric(10,2) | no |  |  | Margen mínimo que exige el revisor. |
| `redondeo` | numeric(4,2) | no |  |  | Paso de redondeo hacia arriba del precio. |
| `max_cambio` | numeric(10,2) | no |  |  | Cambio máximo por publicación. |
| `max_cambio_dia` | numeric(10,2) | no |  |  | Cambio máximo por día. |
| `max_salto_lista` | numeric(5,2) | no |  |  | Salto máximo entre listas de Petroperú (porcentaje). |
| `actualizado_por` | integer | sí |  |  | Usuario del dueño que lo cambió. |
| `actualizado_en` | timestamptz | no |  | now() | Cuándo se cambió. |

Restricciones:

- Regla: `(flete >= (0))`
- Regla: `(margen >= (0))`
- Regla: `(margen_minimo >= (0))`
- Regla: `(redondeo > (0))`
- Regla: `(max_cambio >= (0))`
- Regla: `(max_cambio_dia >= (0))`
- Regla: `(max_salto_lista >= (0))`
- Única: sede_id, producto_id

### `calculo`

Cada precio calculado (costo + flete + margen) y lo que decidió el revisor automático.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | bigint | no | PK |  | Identificador. |
| `sede_id` | bigint | no | FK → sede |  | Sede. |
| `producto_id` | bigint | no | FK → producto |  | Producto (combustible). |
| `lista_id` | bigint | sí | FK → lista_petroperu |  | Lista de Petroperú usada. |
| `costo` | numeric(10,4) | sí |  |  | Costo: precio de planta convertido. |
| `precio` | numeric(10,2) | sí |  |  | Precio calculado: costo + flete + margen, redondeado. |
| `resultado` | varchar(10) | no |  |  | Decisión del revisor: PENDIENTE, APROBADO, RETENIDO o FORZADO. Valores: `PENDIENTE`, `APROBADO`, `RETENIDO`, `FORZADO`, `PUBLICADO`. |
| `motivo` | text | sí |  |  | Por qué se retuvo. |
| `vigente_desde` | timestamptz | no |  |  | Desde cuándo rige. |
| `creado_en` | timestamptz | no |  | now() | Fecha y hora de creación. |
| `recalculo` | bool | no |  | false | Si recalcula uno ya publicado o forzado (no se reescribe lo publicado). |

### `precio_publicado`

Precios publicados por versión global, que las sedes aplican en orden.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | bigint | no | PK |  | Identificador. |
| `sede_id` | bigint | no | FK → sede |  | Sede. |
| `producto_id` | bigint | no | FK → producto |  | Producto (combustible). |
| `precio` | numeric(10,2) | no |  |  | Precio publicado. |
| `version` | bigint | no |  |  | Versión global (crece con cada publicación). |
| `vigente_desde` | timestamptz | no |  |  | Desde cuándo rige. |
| `origen` | varchar(20) | no |  |  | AUTOMATICO, MANUAL, FORZADO o MANUAL_EMERGENCIA. Valores: `AUTOMATICO`, `MANUAL`, `FORZADO`, `MANUAL_EMERGENCIA`. |
| `calculo_id` | bigint | sí | FK → calculo |  | Cálculo que lo originó. |
| `publicado_por` | integer | sí |  |  | Usuario del dueño, si fue manual. |
| `motivo` | text | sí |  |  | Motivo escrito por quien hizo el cambio. |
| `creado_en` | timestamptz | no |  | now() | Fecha y hora de creación. |

Restricciones:

- Regla: `(precio > (0))`
- Única: version

### `precio_emergencia`

Precio manual de emergencia del dueño, con motivo obligatorio, hasta que algo lo reemplace.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | bigint | no | PK |  | Identificador. |
| `sede_id` | bigint | no | FK → sede |  | Sede. |
| `producto_id` | bigint | no | FK → producto |  | Producto (combustible). |
| `precio` | numeric(10,2) | no |  |  | Precio de emergencia. |
| `precio_anterior` | numeric(10,2) | sí |  |  | Precio que reemplazó. |
| `motivo` | text | no |  |  | Motivo escrito por quien hizo el cambio. |
| `creado_por` | integer | sí |  |  | Usuario que lo creó. |
| `creado_en` | timestamptz | no |  | now() | Fecha y hora de creación. |
| `lista_base_id` | bigint | sí | FK → lista_petroperu |  | Lista vigente al fijarlo. |
| `version_publicada` | bigint | sí |  |  | Versión con que se publicó. |
| `estado` | varchar(12) | no |  | 'VIGENTE' | Estado actual. Valores: `VIGENTE`, `REANUDADO`, `LIBERADO`, `REEMPLAZADO`. |
| `terminado_en` | timestamptz | sí |  |  | Cuándo dejó de regir. |
| `terminado_por` | integer | sí |  |  | Quién lo terminó. |
| `terminado_motivo` | text | sí |  |  | Por qué terminó. |
| `version_fin` | bigint | sí |  |  | Versión que lo reemplazó. |

Restricciones:

- Regla: `(precio > (0))`

### `evento_salida`

Bandeja de salida hacia las sedes: cada precio publicado se notifica con reintentos.

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `id` | bigint | no | PK |  | Identificador. |
| `version` | bigint | no |  |  | Versión del precio publicado. |
| `tipo` | varchar(30) | no |  |  | Tipo. |
| `datos` | jsonb | no |  |  | Precios publicados (JSON). |
| `creado_en` | timestamptz | no |  | now() | Fecha y hora de creación. |
| `enviado_en` | timestamptz | sí |  |  | Cuándo se envió. |
| `intentos` | integer | no |  | 0 | Intentos fallidos o de envío acumulados. |
| `proximo_intento` | timestamptz | sí |  |  | No se reintenta antes de esta hora. |

Restricciones:

- Regla: `((tipo) = 'PRECIO_PUBLICADO')`

### `revision_fuente`

Última revisión sin error de conexión de cada fuente (avisa si pasan 24 h).

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `fuente` | varchar(20) | no | PK |  | Fuente revisada. |
| `revisada_en` | timestamptz | no |  |  | Última revisión sin error de conexión. |

### `ajuste`

Ajustes numéricos generales del servicio (clave y valor).

| Columna | Tipo | Nulo | Clave | Predeterminado | Descripción |
|---|---|---|---|---|---|
| `clave` | varchar(40) | no | PK |  | Nombre del ajuste. |
| `valor` | numeric(10,4) | no |  |  | Valor. |

