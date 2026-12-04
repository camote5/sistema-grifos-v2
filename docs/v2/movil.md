# App del dueño (`movil/`) — estado

App Android (Kotlin + Jetpack Compose) del **dueño** y del administrador. Solo consulta y hace tres cambios remotos:
el precio de un combustible, el bloqueo de emergencia de una estación y las preguntas al asistente. No vende ni
guarda datos sin conexión. Diseño de referencia: [`prototipo/movil/`](prototipo/movil/) (HTML, pantallas de teléfono).

## Rediseño M1 (hecho)

| Sección | Qué muestra | Datos de la API |
|---|---|---|
| Inicio | Saludo, selector de sede, aviso si hay estación bloqueada o alertas, cuatro indicadores de hoy, precios de la sede, tarjeta de cada estación | `GET /api/v1/monitoreo/resumen`, `GET /api/v1/productos/{id}/precios-por-estacion` |
| Ventas | Estadísticas por período (M2, abajo) | `GET /api/v1/monitoreo/resumen`, `GET /api/v1/reportes/{diario|semanal|mensual}`, `GET /api/v1/reportes/serie` |
| Precios | Precios vigentes por sede con su origen, subidas y bajadas de 30 días, últimos cambios, «Cambiar precio» | `GET /api/v1/productos/{id}/precios?estacionId=`, `PUT /api/v1/productos/{id}/precio` |
| Emergencia | Estado de cada sede, bloquear (con motivo) y desbloquear, protocolo de bloqueo | `POST /api/v1/estaciones/{id}/bloqueo` |
| PetroIA (asistente) | Chat con la IA; al abrir muestra lo ya conversado, que guarda el asistente (`GET /api/v1/asistente/historial`); dibuja la respuesta con estructura (`bloques`: título, renglones y grupos; `resumen` si redactó la IA) y, sin ella, el texto; reenvía los últimos 4 turnos en `historial` para que entienda un «¿y ayer?» (backend 4.12). Desde el 28/11/26: «Ver mensajes anteriores» trae páginas más viejas del historial (`?antes=`); y el asistente **avisa por iniciativa propia** (backend 4.28): la barra inferior le pide revisar mientras la app se ve (como mucho cada 10 minutos, `AvisosDelAsistente`) y muestra en la pestaña cuántos avisos hay sin leer; en el chat un aviso va sin pregunta, rotulado «Aviso del asistente», con su propuesta y un botón que pide el detalle; abrir el chat los marca como leídos. Sin notificaciones push: con la app cerrada no llega nada. Desde el 29/11/26 la pestaña se llama «PetroIA» y el asistente tiene cara: la **burbuja de PetroIA** (56 dp, sobre la barra inferior; en todas las pantallas del dueño salvo el ingreso y su pestaña; las listas dejan 80 dp al final) muestra en rojo lo sin leer, su gesto (tranquilo, alerta, contento; pensando mientras espera una respuesta) y un globito de 6 s con lo último que no es propio; al tocarla abre la misma conversación en una hoja inferior y la marca leída. Las **novedades de las sedes** se piden en el acto al pasar a primer plano y cada 20 s mientras sigue en él (`POST /api/v1/asistente/novedades/revisar`), nunca en segundo plano | `POST /api/v1/asistente/preguntar`, `POST /api/v1/asistente/avisos/revisar`, `POST /api/v1/asistente/avisos/leidos`, `POST /api/v1/asistente/novedades/revisar` |

Estaciones y su monitor se abren desde Inicio; Auditoría y Cuenta, desde el menú de perfil de la cabecera.

Con ms-precios activo la API responde 409 «Los precios los publica ms-precios» a `PUT …/precio`: la app muestra ese
mensaje y deja de ofrecer el cambio a mano.

## Rediseño M2 (hecho): estadísticas de ventas por período

- **Ventas:** selector Hoy | Semana | Mes con ‹ › (no pasa del período en curso) y selector de sede. «Hoy» conserva lo
  de M1 en vivo (resumen cada 10 s) y suma ticket promedio, combustible y comprobante del reporte diario. Semana y Mes
  (y un día pasado con ‹) salen de los reportes: total con ▲ ▼ frente al período anterior, volumen por unidad,
  comprobantes (y anuladas), ticket promedio, «Ventas por día» con una línea por sede (continua y punteada) y el mejor
  día, «Por combustible» (importe y volumen), «Por medio de pago» y «Por comprobante».
- Semana de lunes a domingo y fechas de Lima, como la API. En la semana o el mes en curso no se dibuja ▲ ▼ (la API
  compara contra el período anterior **completo**): se muestra «Período anterior completo: S/ …». Con el período
  terminado sí va la flecha. Las cifras de una sede nunca se ven bajo otra: al cambiar de sede se ve cargando o el error.
- Cabeceras: solo el título queda fijo; los selectores (período, sede) se desplazan con el contenido, para que en
  horizontal quede pantalla (Inicio, Ventas y Precios).
- Solo se pide el último período elegido (se cancela el anterior); sin conexión conserva las cifras anteriores con su
  propio rótulo, avisa y ofrece «Reintentar». Sin ventas: «Sin ventas en este período», sin gráficos.
- **Inicio:** tarjeta «Ventas de la semana» (7 días de la sede elegida o de todas, hoy resaltado, «Ver más» lleva a
  Ventas). Se pide una vez al entrar y al deslizar; si falla o no hay ventas, no se dibuja.
- La app no suma dinero: «Mejor día» y «Ventas de la semana» usan `GET /reportes/serie/dias`; el volumen se compara por
  unidad (`comparacion.variacionPorUnidad` y `volumenesAnterior`), nunca gal con m³. Los selectores forman un solo
  nodo estable en la lista de Ventas mientras llegan los datos.
- No entra «Precio y volumen» del prototipo (cruza precios y ventas): se evalúa en la M4.

## Rediseño M4 (parte de la app, hecha): alertas de precios y pronóstico en el Asistente

- **Asistente:** sobre el chat, la tarjeta «Próxima lista» (título del resultado, «Acertó a de n» y porcentaje solo si
  la API lo manda, condiciones del árbol con su valor de hoy y «se cumple / no se cumple / sin dato», rango en S/ si
  viene y la nota «No cambia ningún precio: solo te avisa») y las alertas con su gravedad en texto y color, la hora de
  Lima y «Revisar en Emergencia» en las que retuvieron algo. Tres sugerencias nuevas envían su pregunta al chat.
- **Inicio:** la campana suma las alertas de gravedad ALTA del panorama y hay un aviso «N alertas de precios» que lleva al
  Asistente (la campana también, si solo cuenta alertas de precios); si el panorama falla queda como antes.
- **Datos:** `GET /api/v1/precios/panorama` (rol DUENO). Con 404, 501, cuerpo ilegible, error de red o
  `disponible=false` no hay tarjetas y se ve «Alertas de precios no disponibles», sin error. Con `desactualizado` se
  dice la hora del dato. Se refresca al entrar y cada minuto mientras se ve, sin cancelar una carga en curso.
- La ruta la publica el otro equipo (ms-precios, centro e IA); mientras no exista la app se ve como sin panorama.

## Partes siguientes (no están en la app)

- **M3:** precio de emergencia, «requieren intervención», fuentes y desglose planta/flete/margen de `ms-precios`
  (necesita una ruta del gateway hacia el servicio).
- **M4 (resto):** panorama en `precios/`, `central/` e `ia/` (el chat responde sobre alertas y pronóstico).

## Limpieza de pantallas (28/11/26)

Fuera lo que no sirve o repite lo evidente: Estaciones y Auditoría ya no tienen subtítulo; Cuenta no dice cada cuánto
se actualizan los datos; «Actualizado a las …» y «Última sincronización: …» ya no añaden «· cada 10 s»; el monitor de una
estación pierde la pastilla fija «En vivo»; la nota del pronóstico queda en «Estimación con las señales de hoy. No cambia
ningún precio.»; y el Asistente dice «Responde con los números reales del sistema.» (ya no «IA local»: redacta el modelo
en la nube cuando está configurado). Se quedan los avisos de datos viejos o sin conexión y la explicación de Emergencia.

## Cambiar precio con topes (28/11/26)

«Precios → Cambiar precio» ya no llama al cambio que el centro rechazaba: fija el precio en `ms-precios` para la **sede
elegida** (`POST /precios/api/v1/precios/emergencia`), con **motivo** obligatorio (10 a 200 letras). Si el precio se
aleja del actual, el diálogo sigue según lo que responda el servicio, igual al subir que al bajar: muestra el salto y
pide «Sí, cambiar» (pasa del máximo configurado), o pide **escribir el precio otra vez** (25 % o más); «Corregir» vuelve
a los datos. Un combustible sin `clave` del catálogo no se puede cambiar desde la app. Detalle en `backend.md` 4.17.

## Estadística para decidir (04/12/26)

La app deja de ser un panel genérico: le da al dueño lo que el administrador de una sede no ve (solo ve la suya), para
comparar sedes y períodos y encontrar falencias.

**Precios: vigente frente a lo que propone ms-precios.**

- Cada combustible de la sede elegida muestra, bajo su precio vigente, el **último cálculo de ms-precios**: «Propuesto
  S/ x.xx» con su estado (Publicado, Retenido, Forzado, Pendiente), el motivo si quedó retenido, «Costo de planta S/ … ·
  lista …» (la lista de Petroperú de la que salió) y la diferencia vigente − propuesto («Cobra S/ 0.57 menos que lo
  propuesto»); si son iguales, «✓ Coincide con lo propuesto». Es una resta de dos cifras del servidor (`BigDecimal`).
- Datos: `GET /precios/api/v1/calculos?sede=E01&limite=60` (DUENO y ADMIN; la entrada del centro lo lleva a ms-precios).
  La API los da del más reciente al más antiguo; por combustible se toma el de mayor `id`. El cruce es
  `CalculoDto.producto` = `ProductoDto.clave` (clave del catálogo). Se piden al cargar y al cambiar de sede (una
  respuesta tardía de otra sede se descarta). Sin cálculo, sin precio o sin clave: «Sin propuesta de ms-precios».
- Si ms-precios no responde (error, 404, 5xx, cuerpo ilegible, sin red) los precios se ven igual y cada fila dice
  «Propuesta no disponible». Nunca rompe la pantalla.
- **Mercado hoy:** tarjeta arriba de Precios con Brent y WTI (US$ / barril) y el dólar de venta (S/), con su variación
  en N días tal como la da `GET /api/v1/precios/panorama` (`senales`). Sin panorama, `disponible=false` o sin señales no
  hay tarjeta.

**Ventas: tarjetas por sede.** Con «Todas», bajo los totales del período (Hoy, Semana o Mes) va una tarjeta por sede con
su total, ventas, ticket promedio y ▲ ▼ frente al período anterior (o «Período anterior completo» si sigue en curso),
del reporte de cada sede (`GET /api/v1/reportes/{diario|semanal|mensual}?estacionId=`). En «Hoy» el total, las ventas y
la variación (vs. ayer a esta hora) salen del resumen en vivo, igual que «Ventas por sede»; del reporte diario de cada
sede solo el ticket. Si fallan los reportes, solo las tarjetas lo dicen.

**Ventas → Comparar.** Arriba de Ventas, «Período | Comparar». Comparar tiene tres opciones:

| Opción | Qué elige | Qué muestra | Llamadas |
|---|---|---|---|
| Meses | Dos meses (‹ ›, hasta el mes en curso; por defecto los dos últimos cerrados) | Por sede: total, ventas y ticket de cada mes y la variación % del primero al segundo | `GET /api/v1/reportes/meses?desde=M&hasta=M`, una por mes |
| Años | Dos años y la sede de las barras | 12 barras por año de la sede elegida (una sola escala, el mejor mes con su cifra) y el total del año por sede con su variación | `desde=AAAA-01&hasta=AAAA-12`, una por año |
| Sedes | Últimos 3, 6 o 12 meses (el mes en curso incluido) | Ranking por total con barras horizontales, ventas y ticket de cada sede, la que más y la que menos vendió, y «Preguntar a PetroIA» | `desde=hoy−(n−1) meses&hasta=mes en curso` |

- **La app no suma dinero:** los totales de cada mes y de cada año por sede son los de la API (`meses`,
  `totalesPorSede`); las variaciones son `(b − a) × 100 / a` con un decimal, y sin ventas en el primero no hay porcentaje
  («sin ventas en …»). Por eso **no hay un total de «todas las sedes»** por mes o por año: cada sede va por separado.
- «Preguntar a PetroIA» envía al chat «Compara las ventas de los últimos N meses de todas las sedes» (N, el rango
  elegido; 6 por defecto) en la conversación compartida y abre la pestaña PetroIA.
- `reportes/meses` es una ruta nueva del centro (contrato en `CompararViewModel`/`MesesDto`). Mientras no exista, el
  centro responde 404 (o 403, porque su seguridad niega toda ruta que no conoce): la vista dice «Comparación no
  disponible todavía» con «Reintentar». Otro error muestra su texto. Nada se pide hasta abrir Comparar; un pedido a la
  vez, el último gana; lo elegido se guarda en el `SavedStateHandle`.
