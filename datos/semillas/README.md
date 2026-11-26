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
| Personal | El de la sede (tabla `PERSONAL`: 8 operadores en E01, 6 en E02), todos con PIN, programados hasta el domingo de la semana siguiente |
| Clientes de crédito | 10, con RUC ficticio válido y 13 vehículos (tope de S/ 600 por carga y S/ 1 500 por día); uno sin vehículos |
| Ventas | Los operadores se reparten entre las islas con terminal. El primero de cada isla cierra caja y turno (en una isla, con faltante de S/ 2.00); el segundo deja su caja abierta. Crédito con placa y kilometraje |

El plan y el personal salen del código de la estación (o de `--sede`); una sede sin plan propio usa el de E01.

**Nunca expulsa un equipo:** en cada isla activa la primera terminal libre; si las dos ya están activadas, esa isla
queda sin ventas. Las credenciales de las que activa quedan en `--estado` (`estado-banco-de-celda.json`, permiso 600) y
al volver a correrlo se reutilizan. Volver a ejecutarlo es seguro: reutiliza lo que existe y agrega ventas y turnos; como
el banco de pruebas, vuelve a generar la contraseña y los PIN de sus operadores.

```bash
python3 datos/semillas/banco_de_pruebas.py --api http://localhost:8081 --usuario admin --estacion E02
python3 datos/semillas/banco_de_celda.py   --api http://localhost:8081 --usuario admin
```

Las claves y PIN quedan en `--salida` (`credenciales-banco-de-celda.txt`, permiso 600). **No subas ese archivo ni el de estado.**
