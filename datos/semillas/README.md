# Semillas: banco de datos de prueba

`banco_de_pruebas.py` carga datos ficticios para probar la v2 de punta a punta. Lo hace **por la
API** (no con SQL): así pasan por las mismas reglas que el uso real y, de paso, prueba el ingreso
a terminal con PIN y la aprobación del administrador (docs/v2/backend.md, 4.2).

## Qué carga

| Dato | Detalle |
|---|---|
| Catálogo | GLP, Regular y Premium (gal) y GNV (m³), un tanque cada uno. Los tanques que crea los llena al 80 %. Si ya existen, los reutiliza |
| Mangueras en la isla `I-06` | Las que falten para que cada combustible se venda desde la terminal 12 (una terminal solo vende en su isla) |
| Personal | 5 trabajadores (DNI 7199000x) con su cuenta de operador: 4 con PIN y 1 solo con contraseña |
| Clientes de crédito | 2, con RUC ficticio válido |
| Terminal 12 | La activa con el flujo del equipo (V14): solicitud, aprobación del administrador asignándole la terminal y canje del código. Una activación nueva deja sin efecto el equipo anterior |
| Ventas | 3 operadores venden en la terminal 12 (`--ventas` por cada uno): por monto y por galones, boletas, facturas, crédito, efectivo, tarjeta y billetera |
| Cajas | Una cerrada cuadrada, una cerrada con faltante de S/ 2.00 y una abierta |
| Ingresos a terminal | Aprobados (los que venden), uno rechazado con motivo y uno que queda **pendiente** en «Solicitudes de ingreso» |

Es idempotente: busca por código, DNI, usuario o RUC antes de crear. Volver a ejecutarlo solo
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

Solo usa la biblioteca estándar de Python 3.10 o superior. Con `--ventas 0` carga todo menos
las ventas. Si la API tiene `GRIFO_APROBAR_INGRESOS=false`, los ingresos entran aprobados y no
quedan solicitudes rechazadas ni pendientes.
