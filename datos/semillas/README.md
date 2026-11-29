# Semillas: banco de datos de prueba

`banco_de_pruebas.py` carga datos ficticios para probar la v2 de punta a punta. Lo hace **por la
API** (no con SQL): así pasan por las mismas reglas que el uso real y, de paso, prueba el ingreso
a terminal con PIN y la aprobación del administrador (docs/v2/backend.md, 4.2).

## Qué carga

| Dato | Detalle |
|---|---|
| Combustibles | Habilita por su **clave del catálogo** (docs/v2/backend.md, 4.18) `GLP`, `GASOHOL_REGULAR`, `GASOHOL_PREMIUM` y `GNV` (`POST /productos` con `tipo` y `combustible`; el código, el nombre, la unidad y la letra salen del catálogo), un tanque cada uno (`T001`…, con el código del producto). Los tanques que crea los llena al 80 %. Si ya están habilitados, los busca por clave y los reutiliza |
| Mangueras en la isla `I-06` | Las que falten para que cada combustible se venda desde la terminal 12 (una terminal solo vende en su isla) |
| Personal | 5 trabajadores (DNI 7199000x) con su cuenta de operador: 4 con PIN y 1 solo con contraseña |
| Clientes de crédito | 2, con RUC ficticio válido |
| Terminal 12 | La activa con el flujo del equipo (V14): solicitud, aprobación del administrador asignándole la terminal y canje del código. Una activación nueva deja sin efecto el equipo anterior |
| Ventas | 3 operadores venden en la terminal 12 (`--ventas` por cada uno): por monto y por galones, boletas, facturas, crédito, efectivo, tarjeta y billetera |
| Cajas | Una cerrada cuadrada, una cerrada con faltante de S/ 2.00 y una abierta |
| Ingresos a terminal | Aprobados (los que venden), uno rechazado con motivo y uno que queda **pendiente** en «Solicitudes de ingreso» |

Es idempotente: busca por clave de combustible, DNI, usuario o RUC antes de crear. Volver a ejecutarlo solo
agrega ventas y solicitudes nuevas, y cambia los PIN y la contraseña de los operadores de prueba.

Desde la v2 de turnos (4.14) también programa los turnos de los 5 operadores desde hoy hasta el
domingo de la semana siguiente (rotan Mañana, Tarde y Noche, con un descanso por semana) y quien
entrega su caja cierra su turno. Si una cuenta quedó con una sesión abierta de una carga anterior,
el administrador la libera antes de volver a entrar (una cuenta no tiene dos sesiones vigentes).

## Credenciales

No hay ninguna en el código. La clave del administrador se pide al ejecutar (o
`GRIFO_SEMILLA_ADMIN_CLAVE`). Los PIN y la contraseña de los operadores se generan al azar,
salvo que definas `GRIFO_SEMILLA_CLAVE_OPERADORES` y `GRIFO_SEMILLA_PINES` (4 PIN separados por
comas). Al final se muestran y se guardan en `--salida` (por defecto `credenciales-de-prueba.txt`
en la carpeta actual, permiso 600). **No subas ese archivo.**

## Uso

```bash
# Contra la API local (datos/docker-compose.yml + ./mvnw spring-boot:run)
python3 datos/semillas/banco_de_pruebas.py --api http://localhost:8081 --usuario admin

# Contra el despliegue de la demo, desde el servidor (nginx en 127.0.0.1:8088)
python3 datos/semillas/banco_de_pruebas.py --api http://127.0.0.1:8088 --usuario <administrador> --ventas 6
```

`precios_iniciales.py` ya usa las claves del catálogo en las rutas de `ms-precios`.

Las ventas se cotizan contra la API (`POST /ventas/cotizacion`), con el precio de la sede de la terminal. Con
`ms-precios` activo, un combustible recién habilitado recibe su precio unos segundos después y el GNV solo cuando el
dueño lo publica: el script espera hasta 30 s y deja fuera de las ventas lo que siga sin precio (y lo avisa).

Solo usa la biblioteca estándar de Python 3.10 o superior. Con `--ventas 0` carga todo menos
las ventas. Si la API tiene `GRIFO_APROBAR_INGRESOS=false`, los ingresos entran aprobados y no
quedan solicitudes rechazadas ni pendientes.

# Banco de datos de una celda

`banco_de_celda.py` amplía el banco anterior con la operación normal de **una sede** (una celda: su propia API y su
propia base, docs/v2/backend.md 4.19). Se corre **después** de `banco_de_pruebas.py --estacion <sede>`. Reemplaza al
`banco_completo.py` de la rama `datos/v2-banco-completo-y-sede-2`, que creaba la segunda sede dentro de la misma API.

**La última isla queda para pruebas** (la `I-06`, terminal 12, de `banco_de_pruebas.py`): tiene una manguera de cada
combustible, pero el personal de este banco no vende en ella.

| Dato | Detalle |
|---|---|
| Combustibles | Habilita `DIESEL_B5_S50` además de los cuatro del banco de pruebas |
| Tanques | Uno por combustible, llenado al 80 % (recepción) y con su medición inicial |
| Islas | Las mangueras del plan de la sede (tabla `ISLAS`, por clave del catálogo), cada una en un ramal libre de su tanque |
| Personal | El de la sede (tabla `PERSONAL`: 8 operadores en E01, 6 en E02, 3 en E03), todos con PIN, programados hasta el domingo de la semana siguiente |
| Clientes de crédito | Los de la sede (tabla `CLIENTES`, con RUC ficticio válido; tope de S/ 600 por carga y S/ 1 500 por día). E01 y E02: 10, con 13 vehículos (uno sin vehículos). E03: 2, con 10 vehículos cada uno |
| Ventas | Los operadores se reparten entre las islas con terminal. El primero de cada isla cierra caja y turno (en una isla, con faltante de S/ 2.00); el segundo deja su caja abierta. Crédito con placa y kilometraje |

El plan, el personal y los clientes salen del código de la estación (o de `--sede`); una sede sin plan propio usa el de E01.

**E03 es una sede chica y no tiene isla de pruebas** (`SIN_ISLA_DE_PRUEBAS`): 2 islas con los 5 combustibles cada una
(10 mangueras, 5 tanques), 3 trabajadores nuevos (DNI `71990031` a `71990033`; el operador `manuel.vega` ya existe y no se
toca) y 2 clientes de crédito con 10 vehículos cada uno. **No se corre `banco_de_pruebas.py` en E03** (crearía personal,
clientes y ventas en la terminal 12): el banco de celda habilita él mismo los 5 combustibles y quita las islas que su plan
no tiene (la API solo quita la última isla, dentro de la hora de creada y si no tiene mangueras ni terminales activadas;
si ya no se puede quitar, la **desactiva**: «2 islas» son 2 activas, y las inactivas no se vuelven a tocar). `--ventas 0` deja la estructura sin ventas, que es lo que exige el historial simulado.

**Nunca expulsa un equipo:** en cada isla activa la primera terminal libre; si las dos ya están activadas, esa isla
queda sin ventas. Las credenciales de las que activa quedan en `--estado` (`estado-banco-de-celda.json`, permiso 600) y
al volver a correrlo se reutilizan. Volver a ejecutarlo es seguro: reutiliza lo que existe y agrega ventas y turnos; como
el banco de pruebas, vuelve a generar la contraseña y los PIN de sus operadores.

```bash
python3 datos/semillas/banco_de_pruebas.py --api http://localhost:8081 --usuario admin --estacion E02
python3 datos/semillas/banco_de_celda.py   --api http://localhost:8081 --usuario admin
```

Las claves y PIN quedan en `--salida` (`credenciales-banco-de-celda.txt`, permiso 600). **No subas ese archivo ni el de estado.**

## Historial simulado (`historial_simulado.py`)

Fabrica **meses de operación SIMULADA** de una sede sin ventas, para entrenar y demostrar el pronóstico de consumo
(docs/v2/backend.md 4.16). A diferencia de los bancos de arriba, escribe con SQL: la API no admite fechas pasadas.
Por eso respeta a mano las mismas reglas, y una prueba con base real lo comprueba.

| Genera | Cómo |
|---|---|
| Precios | Precios propios de la sede por tramos de unas 4 semanas, que terminan donde empieza el vigente |
| Cajas | Una por turno (mañana, tarde, noche), rotando entre los operadores; cerradas y cuadradas, con la observación «Historial simulado» |
| Ventas | Boletas al contado (efectivo, tarjeta, billetera) con despacho, detalle, pago y comprobante `ACEPTADO` de correlativo continuo. Más ventas de 6 a 9 y de 17 a 20, el viernes y el sábado, y en quincena |
| Recepciones | Una cisterna llena el tanque al 90 % cuando baja cerca de su mínimo: ningún tanque queda negativo |
| Mediciones | Una por tanque y día (telemetría), con una merma pequeña |

También genera la **programación de turnos y las jornadas** del personal (una por caja; un 3.5 % de faltas, que cubre
alguien que descansaba, y un 7 % de tardanzas fuera de la tolerancia de 15 min) y adelanta la fecha de ingreso de los
operadores al primer día del historial.

La misma semilla da el mismo SQL (la sede entra en la semilla: dos sedes no repiten `uuid`). **Se niega a correr si la
sede ya tiene cajas, recepciones o mediciones**, y el SQL lo vuelve a comprobar al aplicarse. Si la sede envía su
operación al centro exige `--con-centro`: **las ventas simuladas llegan a los reportes consolidados del dueño** (solo la
observación de las cajas y el mensaje de los comprobantes dicen que son simuladas). Los tramos de precio simulados
terminan donde empieza el primer precio que ya existe, y desde ahí se cobra el precio real (el de la sede o, si no hay,
el de la empresa). `--excluir carga.` deja fuera a los operadores de las pruebas de carga y `--escala` sube o baja el
volumen. Para preparar una sede de demostración que ya opera, `vaciar_operacion.sql` borra solo su operación (sacar
antes un respaldo y borrar en el centro sus filas de operación). Lee el equipamiento de la base
(mangueras con terminal en su isla, tanques, operadores con trabajador, la serie de boletas y los precios vigentes) y
dice qué falta si algo falta. No contiene credenciales: la conexión va en `--psql`.

```bash
python3 datos/semillas/historial_simulado.py --psql "psql <conexión de la sede>" --dias 180 --salida historial.sql
psql <conexión de la sede> -v ON_ERROR_STOP=1 -f historial.sql
```

**Pruebas:** la lógica, sin base: `python3 -m unittest discover -s datos/semillas/pruebas -t datos/semillas`. Contra una
base real y vacía (la crea, le aplica todas las migraciones, carga un equipamiento mínimo, aplica 180 días y audita el
cuadre con las mismas consultas de `test-rendimiento/auditoria.sh`; nunca toca la de desarrollo):
`ADMIN_URL=postgresql://…/postgres datos/semillas/pruebas/probar_en_base.sh 180`. Ninguna de las dos corre en el CI.

## Patrones de caja sembrados (para medir los hallazgos)

`patrones_de_caja.sql` siembra **descuadres con respuesta conocida** sobre el historial simulado de una sede. Ese
historial cuadra todas sus cajas en 0, así que sin esto los hallazgos de caja (docs/v2/backend.md, 4.27) no tienen nada
que encontrar. **Solo para bases de demostración o de prueba.**

| Variable | Qué siembra | Hallazgo esperado |
|---|---|---|
| `nuevo` | Un usuario que descuadra la mitad de sus cierres de los últimos 30 días | `caja_descuadre_operador`, tendencia `nuevo` |
| `empeora` | Un usuario que descuadraba 1 de cada 3 cierres y ahora 2 de cada 3 | `caja_descuadre_operador`, tendencia `empeora` |
| `mejora` | Un usuario que descuadraba la mitad hace 31 a 60 días y ahora cuadra todo | `caja_descuadre_operador`, tendencia `mejora`, gravedad 0 |
| `turno` | Los 2 cierres más recientes de cada persona en ese turno | `caja_descuadre_turno`, sin hallazgo individual de esas personas |

```bash
psql -v ON_ERROR_STOP=1 -v nuevo=jorge.huaman -v empeora='' -v mejora=raul.castillo -v turno='' \
     -f datos/semillas/patrones_de_caja.sql      # '' = ese patrón no se siembra
```

- Las ventanas se cuentan desde el **último cierre de la sede**, no desde hoy: para medir, pide los hallazgos con
  `hasta=<esa fecha>`. Con el paso de los días los patrones salen de la ventana de 30 días.
- Es **repetible**: antes de sembrar vuelve a 0 todo descuadre de esos 60 días (por eso no sirve sobre datos reales).
- Cada caja cambiada viaja al centro sola (disparador `al_centro`), así que el dueño ve lo mismo.
- Quien no fue sembrado y tiene 10 cierres o más sale como `caja_impecable_operador`.

## Asistencia reciente simulada (para ver y medir los avisos de faltas y tardanzas)

El historial simulado termina en un día fijo, pero la programación de turnos sigue: desde el día siguiente todo el
personal figura faltando (y el asistente, al ver faltas en masa, calla esos avisos; docs/v2/backend.md 4.28).
`asistencia_reciente.sql` completa la asistencia de los turnos programados que ya terminaron y siembra dos patrones.
**Solo para bases de demostración o de prueba.**

| Variable | Qué hace | Aviso esperado |
|---|---|---|
| `hasta` | Último día del historial simulado de la sede | — |
| `falton` | No asiste a sus turnos posteriores a `hasta`; si no llega a 3 faltas en 30 días, se le programan turnos en días pasados en que no trabajó | `asistencia_faltas` |
| `tardon` | Llega tarde en uno de cada dos turnos de los 30 días hasta `hasta` y en todos los recientes | `asistencia_tardanzas` |

```bash
psql -v ON_ERROR_STOP=1 -v hasta=2026-11-26 -v falton=carmen.flores -v tardon=jorge.huaman \
     -f datos/semillas/asistencia_reciente.sql      # '' = ese patrón no se siembra
```

- Es **repetible**: cada pasada agrega solo la asistencia de los turnos ya terminados que faltan. Hay que volver a
  correrlo cuando pasen los días, o las faltas en masa regresan.
- Los demás entran entre 0 y 4 minutos después de su hora (no cuenta como tardanza) y salen a su hora.
- No toca ventas ni cajas: la operación simulada sigue terminando en `hasta`.
- Si el tardón es además quien descuadra sus cajas (`patrones_de_caja.sql`), el asistente los cruza en un solo aviso.
