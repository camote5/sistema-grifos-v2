# API de analítica en Django y retiro del panel web

**Fecha:** 19/11/26

## Intención

El sistema se reparte por tecnología (decidido por el usuario el 18 y 19/11/26):

| Servicio | Responsabilidad | Con los datos |
| --- | --- | --- |
| Spring Boot (`api/`) | Toda la lógica del negocio | Único que escribe; Flyway es dueño del esquema |
| Django + DRF (`analitica/`) | Toda la analítica de lo que ya pasó | Solo lectura |
| FastAPI (`ia/`) | Asistente | Más adelante |
| React | Panel de administración y terminal de playa | Más adelante |
| Kotlin (`movil/`) | App del dueño | Al final, con las estadísticas de Django |

Esta etapa hace solo Spring y Django. **El panel web Django (`web/`) se retira** del repositorio y de
la demo sin convivir con lo nuevo: la demo queda sin pantallas hasta React. El usuario lo aceptó.

## Metas

1. `analitica/`: un proyecto Django + DRF que sirve los reportes diario, semanal y mensual con
   **los mismos números** que Spring (`GET /api/v1/reportes/*`).
2. Django **no puede escribir** en la base, y **no puede leer datos sensibles**.
3. Un solo emisor de tokens: Spring. Django verifica, no fabrica.
4. `web/` fuera del repositorio, del CI y de la demo, recuperable por la etiqueta `v2-panel-django`.

## Fuera de alcance

FastAPI, React, Kotlin, estadísticas nuevas y quitar los reportes de Spring: siguen ahí hasta que la IA
y React se pasen a Django (si no, se quedan sin fuente).

## Decisiones

**Frontera entre Spring y Django.** Lo que pasa ahora (monitoreo en vivo, avisos) y los documentos
con reglas (estado de cuenta de crédito y su CSV) se quedan en Spring. Lo que ya pasó (reportes,
tendencias, exportaciones) es de Django.

**El inventario del reporte no se muda.** El stock teórico y la merma son cálculos del negocio
(`StockService`, `MermaService`); copiarlos en Django duplicaría reglas. El reporte de Django es el de
Spring sin la sección `inventario`. *(Decisión de Claude.)*

**Solo lectura, en tres capas.**
1. Rol de base `grifo_analitica` (NOLOGIN, lo crea Flyway en V24) con `USAGE` y `SELECT` solo sobre el
   esquema `analitica`. El usuario con contraseña que lo hereda lo crea el despliegue: Flyway no guarda
   credenciales.
2. La conexión de Django abre las transacciones en solo lectura (`default_transaction_read_only`) y
   con `statement_timeout` de 15 s.
3. DRF solo expone GET (y POST de consulta cuando haga falta); Django no tiene migraciones propias.

**Sin datos sensibles: un esquema de vistas.** Flyway (V24) crea `analitica.*`, vistas con solo las
columnas que los reportes usan. Quedan fuera los hashes de contraseña y PIN, las credenciales y
secretos de terminales, los intentos de login, los XML/CDR, los documentos de clientes y el DNI. Las
vistas corren con los permisos de su dueño: el rol de Django no toca ninguna tabla.

**Tokens con firma asimétrica.** Spring pasa de HS256 a **RS256**: firma con una llave privada
(`GRIFO_JWT_CLAVE_PRIVADA`, PEM PKCS#8) y publica la pública en `GET /api/v1/auth/jwks` (público).
Sin llave configurada genera una de corta vida al arrancar y avisa: sirve en desarrollo y pruebas;
en la demo se configura. Django verifica con la JWKS y además exige, como Spring, que el usuario siga
activo (vista `analitica.usuario`) y que el ingreso no esté pendiente.

**Permisos.** Los mismos de Spring para reportes: ADMIN, DUENO y REPORTES. Estación inactiva → 422
«La estación X está inactiva»; inexistente → 404. Errores con la forma RFC 9457 de Spring
(`title`, `status`, `detail`), sin trazas.

**Números exactos.** Las sumas las hace PostgreSQL; la respuesta conserva los decimales tal cual
(sin pasar por `float`).

**Secretos.** Todo por variables de entorno, sin valores por defecto fuera de las pruebas: si falta
uno, Django no arranca. `DEBUG` apagado por defecto.

## Rutas de la API de analítica

| Ruta | Qué devuelve |
| --- | --- |
| `GET /analitica/v1/reportes/diario?fecha=&estacionId=` | Reporte del día |
| `GET /analitica/v1/reportes/semanal?semana=2026-W43&estacionId=` | Reporte de la semana ISO |
| `GET /analitica/v1/reportes/mensual?mes=2026-10&estacionId=` | Reporte del mes |
| `GET /analitica/salud` | Estado del servicio y de su conexión (público) |

## Lo que queda al constructor

Nombres internos de módulos y pruebas, la forma exacta de las vistas mientras cubran lo que los
reportes leen, y el texto de los mensajes siguiendo los de Spring.
