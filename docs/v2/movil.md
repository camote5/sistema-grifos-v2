# App del dueño (`movil/`) — estado

App Android (Kotlin + Jetpack Compose) del **dueño** y del administrador. Solo consulta y hace tres cambios remotos:
el precio de un combustible, el bloqueo de emergencia de una estación y las preguntas al asistente. No vende ni
guarda datos sin conexión. Diseño de referencia: [`prototipo/movil/`](prototipo/movil/) (HTML, pantallas de teléfono).

## Rediseño M1 (hecho)

| Sección | Qué muestra | Datos de la API |
|---|---|---|
| Inicio | Saludo, selector de sede, aviso si hay estación bloqueada o alertas, cuatro indicadores de hoy, precios de la sede, tarjeta de cada estación | `GET /api/v1/monitoreo/resumen`, `GET /api/v1/productos/{id}/precios-por-estacion` |
| Ventas | Ventas de hoy: total con variación, barras por sede, reparto por medio de pago, últimas ventas | `GET /api/v1/monitoreo/resumen` |
| Precios | Precios vigentes por sede con su origen, subidas y bajadas de 30 días, últimos cambios, «Cambiar precio» | `GET /api/v1/productos/{id}/precios?estacionId=`, `PUT /api/v1/productos/{id}/precio` |
| Emergencia | Estado de cada sede, bloquear (con motivo) y desbloquear, protocolo de bloqueo | `POST /api/v1/estaciones/{id}/bloqueo` |
| Asistente | Chat con la IA local | `POST /api/v1/asistente/preguntar` |

Estaciones y su monitor se abren desde Inicio; Auditoría y Cuenta, desde el menú de perfil de la cabecera.

Con ms-precios activo la API responde 409 «Los precios los publica ms-precios» a `PUT …/precio`: la app muestra ese
mensaje y deja de ofrecer el cambio a mano.

## Partes siguientes (no están en la app)

- **M2:** estadísticas por período (semana, mes), por día y por combustible; gráfico de la semana en Inicio.
- **M3:** precio de emergencia, «requieren intervención», fuentes y desglose planta/flete/margen de `ms-precios`
  (necesita una ruta del gateway hacia el servicio).
- **M4:** alertas y predicción del asistente (árbol de conocimiento).
