# Reporte de pendientes — líneas de crédito

**Fecha:** 06/11/26 · **Rama:** `api/v2-lineas-de-credito` (local, sin subir)

## Resumen

La revisión final de la rama de líneas de crédito encontró 1 error crítico, 3 importantes y 13 menores. Los 4 primeros ya están corregidos y probados (commit `7364300`). Este reporte documenta los 13 menores, que quedaron para después, más 2 reglas que falta confirmar y 1 prueba que falla por el entorno.

Ninguno de los menores mueve dinero de forma incorrecta. La mayoría son mensajes, errores 500 del panel o rendimiento a futuro.

| # | Error | Dónde | Gravedad |
| --- | --- | --- | --- |
| 1 | Anular una venta de antes de V19 la manda entera a devolución | api/ (crédito) | Baja (solo la demo) |
| 2 | La terminal puede mostrar crédito disponible negativo | api/ (clientes) | Baja |
| 3 | El aviso de línea no activa dice «suspendida: null» | api/ (ventas) | Baja |
| 4 | Nombres de adjunto fuera de latin-1 llegan dañados | api/ (crédito) | Baja |
| 5 | La prueba de 5 MB no refleja el servidor real | api/ (pruebas) | Baja |
| 6 | El CSV de la descarga no trae los galones | api/ (crédito) | Media |
| 7 | Errores 500 en el panel con datos inválidos | web/ (configuración) | Media |
| 8 | El cálculo por mes recorre todo el historial; falta un índice | api/ y datos/ | Baja hoy, media con años de datos |
| 9 | Registrar una devolución no bloquea la fila | api/ (crédito) | Baja |
| 10 | Un pago repartido entre meses aparece con su total en cada mes | api/ (crédito) | Media |
| 11 | RUC inválido con boleta: la terminal pide placa sin enviarla | web/ (terminal) | Baja |
| 12 | A la matriz de permisos le faltan filas del operador | api/ (pruebas) | Baja |
| 13 | El formulario de pago se puede enviar dos veces | web/ (configuración) | Media |

## Seguimiento

Estado de cada punto. Se actualiza en este archivo hasta que todo quede cerrado.

Actualizado el 07/11/26 en la rama `api/v2-credito-contado-y-pendientes`
(`docs/superpowers/specs/2026-11-07-credito-contado-y-pendientes-design.md`).

| # | Estado | Commit |
| --- | --- | --- |
| 1 | Cerrado: la anulación baja el saldo inicial | `e8fee9e` |
| 2 | Cerrado | `98d25ed` |
| 3 | Cerrado | `eaa24ef` |
| 4 | Cerrado: un nombre no ASCII va como `filename*=UTF-8''` | `98d25ed` |
| 5 | Cerrado: 413 en español, probado con el servidor real | `98d25ed` |
| 6 | Cerrado: columnas `cantidad` y `unidad` | `58265fa` |
| 7 | Cerrado | `4a311fd` |
| 8 | Cerrado: índice en V21 y suma por mes en la base | `ef528a5` |
| 9 | Cerrado | `58265fa` |
| 10 | Cerrado: `aplicadoAlMes` en la API y en el panel | `58265fa`, `4a311fd` |
| 11 | Cerrado: la terminal pide la flota solo a crédito | `1abd87b` |
| 12 | Cerrado | `98d25ed` |
| 13 | Cerrado: botón desactivado y `uuid` por formulario (V21) | `eaf8175`, `4a311fd` |
| R1, R2 | Ya no aplican: al contado no se piden placa ni km (regla del 07/11/26) | `eaa24ef`, `1abd87b` |
| E1 | Ambiental, sigue igual | Reiniciar Docker Desktop antes de correr la suite |

## Errores menores

### 1. Anular una venta de antes de V19 la manda entera a devolución

**Dónde:** `api/.../credito/LibroCredito.java:39-42` (`anularConsumo`).

**Cómo se reproduce:** una venta a crédito de octubre, registrada antes de desplegar V19, se anula en noviembre. V19 dejó toda la deuda vieja como saldo inicial del mes del despliegue, así que octubre no tiene movimientos.

**Efecto:** lo pendiente de octubre sale 0 y todo el monto va a devolución, en vez de bajar el saldo inicial. Solo pasa con ventas de antes del despliegue; en la demo, porque no tiene clientes reales.

**Lo esperado:** si el mes de la venta no tiene movimientos, bajar del saldo inicial.

### 2. La terminal puede mostrar crédito disponible negativo

**Dónde:** `api/.../cliente/ClienteService.java:96` (`DocumentoConsultado.creditoDisponible`).

**Cómo se reproduce:** anular un pago deja la deuda sobre el límite (V19 permite eso). Luego se consulta el RUC en la terminal.

**Efecto:** la terminal muestra «Crédito disponible: S/ -X». La venta igual se rechaza, pero el número confunde.

**Lo esperado:** usar `.max(0)`, como ya hace `ClienteResponse`.

### 3. El aviso de línea no activa dice «suspendida: null»

**Dónde:** `api/.../venta/VentaService.java:157`.

**Cómo se reproduce:** se suspende una línea sin motivo, por ejemplo directo en la base, y se intenta vender a crédito.

**Efecto:** el operador lee «La línea de crédito está suspendida: null».

**Lo esperado:** si no hay motivo, terminar la frase sin los dos puntos.

### 4. Nombres de adjunto fuera de latin-1 llegan dañados

**Dónde:** `api/.../credito/CuentaCreditoController.java:93` y `:102`, cabecera `Content-Disposition` armada a mano.

**Cómo se reproduce:** subir un documento llamado, por ejemplo, `constancia–pago.pdf` (con raya larga) o con emojis, y descargarlo.

**Efecto:** el navegador guarda el archivo con un nombre roto.

**Lo esperado:** `ContentDisposition.attachment().filename(nombre, StandardCharsets.UTF_8)`.

### 5. La prueba de 5 MB no refleja el servidor real

**Dónde:** `api/src/test/.../credito/CuentaCreditoTest.java:238` (`adjuntoDeMasDe5MbSeRechaza`).

**Efecto:** la prueba pasa en MockMvc, que no aplica el límite de Tomcat. En el servidor real Tomcat corta antes y responde 413 con un mensaje en inglés. El panel ya evita el caso: no envía archivos de más de 5 MB (commit `7364300`). La API sola sigue respondiendo en inglés.

**Lo esperado:** un manejador de `MaxUploadSizeExceededException` que responda en español, y una prueba con servidor real.

### 6. El CSV de la descarga no trae los galones

**Dónde:** `api/.../credito/CuentaCreditoService.java:230` (cabecera de `resumen.csv`).

**Efecto:** el spec (6.7) lista la cantidad entre las columnas del resumen y hoy no sale. La empresa no puede cuadrar galones por placa con el archivo.

**Lo esperado:** agregar la columna `cantidad` con su unidad (gal, L o m³).

### 7. Errores 500 en el panel con datos inválidos

**Dónde:** `web/configuracion/views.py`.

- `credito` (línea 252): un `?mes=` inválido termina en 500.
- `credito_documento` (línea 366): si la API responde 404, termina en 500.
- `credito_unidad` (línea 347): `int(p)` falla si un producto llega como texto.
- `_a_credito` (línea 242): concatena `mes` en la URL sin codificarlo.

**Efecto:** página de error del servidor en vez de un mensaje. Solo ocurre con URLs editadas a mano o formularios alterados.

**Lo esperado:** validar `mes` como `AAAA-MM`, capturar el `ErrorApi` con un mensaje y codificar con `urlencode`.

### 8. El cálculo por mes recorre todo el historial; falta un índice

**Dónde:**

- `api/.../credito/LibroCredito.java:74` (`periodos`) se recalcula en cada pago, anulación y corte, con todos los movimientos de la empresa.
- `LibroCredito.java:69` (`consumoDelDia`) filtra por `venta.unidad_id`, que no tiene índice.

**Efecto:** hoy no se nota. Con años de datos, cada venta y cada pago serán más lentos.

**Lo esperado:** índice `venta (unidad_id, fecha_hora)` en una migración nueva, y calcular solo los meses con deuda.

### 9. Registrar una devolución no bloquea la fila

**Dónde:** `api/.../credito/CuentaCreditoService.java:190` (`registrarDevolucion`).

**Cómo se reproduce:** doble clic en «Registrar» de una devolución.

**Efecto:** las dos peticiones pasan la validación y la segunda reescribe medio y referencia. No mueve dinero.

**Lo esperado:** cargar la devolución con bloqueo (`PESSIMISTIC_WRITE`).

### 10. Un pago repartido entre meses aparece con su total en cada mes

**Dónde:** `api/.../credito/CuentaCreditoService.java:96` (`pagosRespuesta` del estado de cuenta).

**Cómo se reproduce:** un pago de S/ 500 cubre S/ 300 de octubre y S/ 200 de noviembre. Se abre el estado de cuenta de cada mes.

**Efecto:** «Pagos del mes» muestra S/ 500 en octubre y en noviembre. Los totales del mes (pagado, pendiente) sí están bien, porque salen del libro.

**Lo esperado:** mostrar lo aplicado a ese mes (ya está en `aplicacionesDe`) y el total como dato secundario.

### 11. RUC inválido con boleta: la terminal pide placa sin enviarla

**Dónde:** `web/estaticos/js/terminal.js:214` (`flotaCompleta`) y `:372` (`armar`, que solo envía la unidad si `d.valido`).

**Efecto:** el botón Generar espera la placa, pero la venta se arma sin ella. No causa daño (la API decide), pero la terminal es incoherente.

**Lo esperado:** que `flotaCompleta` use la misma condición que `armar`.

### 12. A la matriz de permisos le faltan filas del operador

**Dónde:** `api/src/test/.../comun/PermisosPorRolTest.java`.

**Efecto:** faltan las filas OPERADOR → 403 de `GET /clientes/{id}/documentos/{id}`, `GET /clientes/{id}/cuenta` y `GET /clientes/{id}/comprobantes/descarga`. Otras pruebas cubren esos casos, pero si alguien cambia `SeguridadConfig`, la matriz no lo detectaría.

**Lo esperado:** agregar las tres filas.

### 13. El formulario de pago se puede enviar dos veces

**Dónde:** `web/plantillas/configuracion/linea_credito.html`, formulario «Registrar pago».

**Cómo se reproduce:** doble clic en «Registrar pago» con conexión lenta.

**Efecto:** la API registra dos pagos mientras haya deuda. El mensaje separado de los adjuntos (commit `7364300`) evita que se registre dos veces por confusión, pero no el doble clic.

**Lo esperado:** desactivar el botón al enviar y, en la API, una clave de idempotencia por formulario.

## Reglas por confirmar

Vienen de la decisión del 06/11: con el RUC de una empresa con línea, la terminal pide placa y kilometraje con cualquier medio de pago.

- **R1.** Una empresa con línea **deshabilitada** (contrato terminado) sigue obligada a dar una placa del padrón aunque pague al contado.
- **R2.** Una empresa recién registrada **sin placas** no puede recibir ninguna factura, ni al contado, hasta que el administrador registre sus unidades. La terminal muestra el aviso, pero Generar queda bloqueado.

Si alguna no es lo esperado, el cambio está en `VentaService` (regla de empresa con línea) y en `terminal.js` (`pintarFlota`).

## Observaciones del revisor (sin error hoy)

- **Defensa en `registrarPago`:** si al terminar el reparto queda monto sin aplicar, debería lanzar un error. Hoy no pasa, porque el pago nunca supera la deuda. Pero así se notaría cualquier diferencia entre el saldo y la suma de los meses, en vez de agrandarla.
- **Anular un pago vuelve a suspender** si la línea está activa y la reactivó el sistema, aunque no haya sido ese pago el que la reactivó. Es una aproximación razonable; queda documentada aquí.

## Prueba que falla por el entorno

**E1.** `ConcurrenciaDeJornadaTest.dosIngresosALaVezDeLaMismaCuentaDanUnoYUnRechazo` falla en la Mac, también en `develop` sin los cambios de crédito.

**Causa:** después de suspender la Mac, la hora de la JVM va 1–6 ms adelante del reloj de Postgres en Docker. La prueba abre la sesión con la hora de Java y la cierra con `now()` de la base, así que el fin queda antes del inicio y salta el CHECK `sesion_terminal_check1`.

**Solución:** reiniciar Docker Desktop antes de la suite. En CI no pasa. Una solución de fondo sería que la API use una sola fuente de hora para abrir y cerrar sesiones.
