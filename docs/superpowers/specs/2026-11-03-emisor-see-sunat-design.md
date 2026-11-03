# Emisor propio a SUNAT (SEE-Del Contribuyente) — diseño

Fecha: 03/11/2026 · Área: `api/` (facturación), con puntos acordados en `ia/`, `docs/` y `datos/`.
Contexto: `docs/v2/backend.md` 4.3 (venta), 4.4 (emisión, outbox), 4.5 (anulación), 4.8 (monitoreo).

## 1. Intención y porqué

GRIFO v2 guarda la venta y deja el comprobante en una cola (outbox) que hoy atiende un **PSE simulado**.
El negocio necesita emitir **comprobantes electrónicos reales ante SUNAT** sin contratar un PSE ni un
OSE: el flujo de una empresa **no obligada** al OSE, llamado **SEE-Del Contribuyente** (RS 097-2012 y
modificatorias; la obligación de OSE de la RS 044-2019 solo alcanza a principales contribuyentes con
ingresos ≥ 300 UIT, y esta empresa no está en ese caso por ahora).

GRIFO arma el XML UBL 2.1, lo **firma con el certificado digital de la empresa** y lo envía directo al
servicio web de SUNAT. Se desarrolla y prueba **en local contra el entorno beta de SUNAT** (gratuito,
credenciales públicas de prueba). Pasar a producción debe ser solo cambiar dirección, usuario SOL
secundario y certificado real, sin tocar código. Si más adelante la empresa queda obligada al OSE, el
mismo XML firmado se manda al OSE (los OSE exponen el mismo servicio que SUNAT; se confirmará con el
OSE elegido).

## 2. Decisiones del dueño del producto (tal como se tomaron)

1. **Flujo no obligado, SUNAT directo**, probado ahora contra el beta.
2. **La venta nunca espera a SUNAT.** El sistema vende aunque SUNAT esté caída. Es obligatorio emitir y
   entregar el comprobante al vender; que SUNAT lo reciba puede ser después, dentro del plazo.
3. **Envío automático, sin revisión previa del contador.** La revisión es posterior y va en otro
   proyecto (validación mensual del contador, documento aparte).
4. **Ventas erróneas o anuladas se corrigen con nota de crédito**, como ya hace el sistema.
5. **Avisos de problemas de envío: dentro de las propias aplicaciones** (panel del administrador, app
   del dueño y chat de IA). No hay correo, mensajería ni notificaciones push por ahora (push queda
   para después). El soporte técnico es el desarrollador, que entra con una cuenta de administrador.
6. "grifo-sunat" fue solo un nombre para el flujo: **es un módulo dentro de la API actual**, no un
   servicio aparte.
7. **Comprobantes en duda se resuelven solos**: GRIFO consulta a SUNAT su estado automáticamente; si
   no se puede resolver, el sistema da la alerta.
8. **Todo se implementa y se prueba en local primero.** No se toca GitHub en esta etapa: sin push,
   sin PR y sin fusión. El demo del servidor sigue como está.

## 3. Objetivos

- Facturas (01), boletas (03) y notas de crédito (07) **aceptadas por el beta de SUNAT**, enviadas una
  por una con `sendBill`.
- **Firma local al vender**: el ticket sale con el **hash y el QR reales** en el momento, sin SUNAT.
- **Envío en segundo plano**: la respuesta de `POST /ventas` no espera el envío.
- **Se conserva el XML firmado y el CDR** de cada comprobante (obligación legal), descargables por el
  administrador y el dueño.
- Respuestas de SUNAT traducidas a los estados existentes (ACEPTADO, OBSERVADO, RECHAZADO, en cola).
- **Consulta automática de estado** (`getStatusCdr`, servicio de consulta de SUNAT) para resolver los
  comprobantes en duda y recuperar su CDR. En beta ese servicio no existe: allí el caso queda en alerta.
- Alertas nuevas: comprobantes cerca de vencer su plazo y certificado por vencer.
- Consulta nueva en el chat de IA sobre el estado de los envíos a SUNAT.

## 4. No objetivos (esta etapa)

- Resumen diario de boletas (`sendSummary`/`getStatus`) y comunicación de baja.
- Botones de descarga del XML y del CDR en el panel y en la app (llegan con el proyecto del contador).
- Push a GitHub, PR, fusión y pruebas en el demo del servidor.
- Contingencia en papel (cubre la caída del propio emisor; una caída de SUNAT la cubre la cola).
- Adaptador de PSE u OSE.
- Notificaciones push, correo o Telegram.
- Revisión previa o mensual del contador (proyecto aparte).
- Cambiar boleta por factura después de la venta, reemitir rechazados (ya en "Pendiente").
- Modo sin internet en el grifo (decisión vigente: no hay modo offline).

## 5. Antiobjetivos (fracaso aunque "funcione")

- Que un comprobante se **duplique** ante SUNAT, o que se envíe a SUNAT un XML **distinto** del que
  se imprimió en el ticket (el hash del ticket debe coincidir con el XML aceptado).
- Que una venta **se pierda o espere** por SUNAT, el certificado o la firma.
- Que el **certificado, su clave o la clave SOL** terminen en el repositorio, en logs o en respuestas
  de la API.
- Que las pruebas o el CI dependan de internet o del beta de SUNAT.
- Que un comprobante venza su plazo **sin que nadie se entere**.

## 6. Cómo funciona

### 6.1 Al vender (en la petición de la terminal)

1. `VentaService.registrar` guarda la venta y crea el comprobante `PENDIENTE` (sin cambios).
2. Después del commit, en una transacción corta propia: se arma el XML UBL desde el comprobante, se
   **firma** y se guarda el XML firmado, el **hash** (`DigestValue`) y el **texto del QR** en el
   comprobante. Si la firma falla (certificado ausente, vencido o mal configurado), **la venta sigue
   registrada**: el comprobante queda en cola sin XML, se registra el error y la cola volverá a
   intentar firmar; el ticket sale sin hash y salta una alerta.
3. Se **programa el envío en segundo plano** y se responde a la terminal sin esperarlo. Hoy
   `VentaController.java:51-53` espera `emisor.intentar(...)` dentro de la petición: ese llamado pasa
   a ser asíncrono. Lo mismo para la nota de crédito en `ComprobanteController.java:59-60`.

Regla fija: **una vez firmado, el XML de un comprobante no cambia**. Los reintentos envían exactamente
el XML guardado; nunca se vuelve a generar.

**Con el simulador nada cambia** (decisión del constructor): la firma local y el envío en segundo
plano se activan solo con `GRIFO_PSE=sunat`. Con `simulado` la venta sigue enviando al instante y
recibe ACEPTADO con hash y QR, como hoy; así las pruebas actuales (`VentaControllerTest`,
`ComprobanteControllerTest`, `ReporteControllerTest`) y el demo no cambian, y el CI no necesita
certificado. Con `sunat`, `POST /comprobantes/{id}/reintentar` y la nota de crédito también pasan a
segundo plano. La alerta de "sin firmar" solo existe con `sunat`.

### 6.2 Envío (cola existente)

Los pasos de `EmisorComprobantes` (reclamar con `SKIP LOCKED`, enviar fuera de transacción, registrar)
no cambian. El adaptador nuevo `sunat` implementa `ProveedorElectronico`:

- Nombre del archivo: `RUC-TIPO-SERIE-NUMERO` (por ejemplo `20600000005-03-B001-00000004`); el XML
  va dentro de un zip con ese nombre.
- `sendBill` por SOAP con WS-Security (UsernameToken: `RUC` + usuario SOL, y su clave).
- Respuesta: el zip del **CDR** (ApplicationResponse). Se guarda tal cual.
- Si el comprobante no tiene XML firmado todavía (falló la firma al vender), el adaptador lo firma
  en ese momento y lo guarda antes de enviarlo.

Traducción de respuestas (los rangos son los publicados por SUNAT; se confirman en beta):

| Respuesta de SUNAT | Estado en GRIFO |
|---|---|
| CDR con código 0 y sin observaciones | ACEPTADO |
| CDR con código 0 y notas 4000 en adelante | OBSERVADO (válido) |
| CDR o error 2000–3999 (rechazo) | RECHAZADO (lo revisa el administrador) |
| Error 1000–1999 (excepción de formato; SUNAT no lo registró) | RECHAZADO, con el código y mensaje |
| Error 0100–0999, fallas de red, tiempo agotado, HTTP 5xx | Sigue en cola (ERROR_TEMPORAL), reintenta con la espera creciente actual |
| Respuesta ambigua, tiempo agotado tras enviar, o "registrado previamente" | **En duda**: se consulta a SUNAT (ver abajo); **nunca** se reenvía con otro contenido |

**Comprobantes en duda (decisión del dueño: automático).** Un comprobante queda en duda cuando no se
sabe si SUNAT lo recibió: se cortó la conexión después de enviarlo (queda ENVIADO, como hoy) o SUNAT
contestó que ya estaba registrado. Entonces:

1. `consultar()` llama a `getStatusCdr` del servicio de consulta de SUNAT (con el mismo usuario SOL;
   dirección configurable). Si SUNAT lo tiene aceptado u observado, se guarda el CDR que devuelve y el
   comprobante pasa a ACEPTADO u OBSERVADO; si lo tiene rechazado, a RECHAZADO; si no lo tiene, se
   envía (el mismo XML guardado).
2. Si la consulta no está disponible (el beta no la tiene) o no se puede resolver, el comprobante
   **no pasa a RECHAZADO** (eso le quitaría el comprobante vigente a la venta y la posibilidad de
   anularlo): queda **en cola como ENVIADO**, sin reenviarse, consultando de nuevo con la espera
   creciente, y aparece en la alerta "comprobantes en duda". Mientras tanto la venta sigue con su
   comprobante vigente.

Cómo responde exactamente SUNAT a un reenvío idéntico se verifica en beta y se documenta.

### 6.3 Contenido del XML

- UBL 2.1, `CustomizationID` 2.0. Factura y boleta con `Invoice`; nota de crédito con `CreditNote`
  (con `BillingReference` y motivo del catálogo 09, que el sistema ya guarda).
- Emisor: RUC, razón social, nombre comercial, dirección fiscal y ubigeo de `Empresa`; código de
  establecimiento de la estación (`Estacion.codigoSunat`, hoy `0000`).
- Cliente: tipo y número de documento (catálogo 06) y nombre, como ya los guarda el comprobante.
- Líneas: el `DocumentoElectronico.Linea` actual (unidad GLL/LTR/MTQ, catálogo 03), operación gravada
  (catálogo 07, código 10), tributo IGV (catálogo 05, 1000), tipo de operación venta interna (0101).
- Montos: los que ya calcula `Montos` (precio con IGV; gravada e IGV a 2 decimales). Leyenda del
  monto en letras (catálogo 52, 1000).
- Moneda PEN.

### 6.4 Firma

- XMLDSig "enveloped" dentro de `ext:UBLExtensions`, con el certificado X.509 en `KeyInfo`.
- Algoritmo RSA-SHA256 (si el beta exige otro, se ajusta y se documenta).
- Solo con lo que trae Java 21 (`javax.xml.crypto`, `java.util.zip`, `java.net.http`): **sin
  dependencias nuevas** en `pom.xml`.
- Certificado: archivo PKCS#12 (`.p12`/`.pfx`) **fuera del repositorio**, cargado al iniciar. Para
  local y beta, un certificado autofirmado generado con `keytool` (se documenta el comando).

### 6.5 Configuración (variables de entorno, con `.env.example`)

- `GRIFO_PSE=sunat` activa el adaptador; el valor por defecto sigue siendo `simulado`.
- `GRIFO_SUNAT_URL` (beta por defecto: `https://e-beta.sunat.gob.pe/ol-ti-itcpfegem-beta/billService`).
- `GRIFO_SUNAT_URL_CONSULTA` (servicio de consulta de producción; vacío en beta = sin consulta).
- `GRIFO_SUNAT_USUARIO`, `GRIFO_SUNAT_CLAVE` (en beta: `MODDATOS` / `MODDATOS`; el RUC sale de
  `Empresa`).
- `GRIFO_SUNAT_CERTIFICADO` (ruta del `.p12`), `GRIFO_SUNAT_CERTIFICADO_CLAVE`.
- Plazos para alertas: 3 días factura y su nota; 7 días boleta y su nota (configurables, porque una
  norma de 2026 que rige desde 2027 podría cambiarlos).
- Tiempo máximo de conexión y de respuesta con SUNAT.

Con `GRIFO_PSE=sunat` y sin certificado configurado, la API **arranca igual** (para no impedir vender)
y lo muestra como alerta.

### 6.6 Almacenamiento

Migración nueva **V18**: tabla aparte para no engordar `comprobante`, con el comprobante, el nombre del
archivo, el XML firmado, el zip del CDR y sus fechas. Endpoints de descarga:
`GET /api/v1/comprobantes/{id}/xml` y `GET /api/v1/comprobantes/{id}/cdr`, solo ADMIN y DUENO (hoy
`GET /comprobantes/**` lo ven todos los roles; hace falta una regla más específica en
`SeguridadConfig`). Los campos `enlaceXml`/`enlaceCdr` apuntan a estos endpoints; `enlacePdf` queda
vacío (el ticket es la representación impresa). En esta etapa las descargas son **solo por la API**
(decisión del constructor): el panel guarda el token en el servidor, así que un botón necesita una
vista intermedia en `web/`; eso llega con el proyecto del contador, que ya incluye las descargas.

### 6.7 Alertas (monitoreo existente, `MonitoreoService.java:137-160`)

Se ven en el panel del administrador y en la app del dueño, como las actuales:

- Se mantienen "rechazados hoy" y "sin enviar"; el umbral de "sin enviar" sube de 30 a 60 minutos
  (`COLA_DEMORADA`), para no alarmar por una caída corta.
- Nueva: **"N comprobantes vencen su plazo de envío en menos de 24 horas"** (factura y su nota:
  emitidas hace 2 días o más; boleta y su nota: 6 días o más) mientras sigan en cola o rechazados.
- Nueva: **"El certificado digital vence en N días"** desde 30 días antes, y "no hay certificado"
  si falta con `GRIFO_PSE=sunat`.
- Nueva: **"N comprobantes sin firmar"** si la firma falló al vender.
- Nueva: **"N comprobantes en duda ante SUNAT"** (6.2) cuando la consulta automática no los resolvió.

### 6.8 Chat de IA

Consulta nueva para ADMIN y DUENO (estado de envíos a SUNAT): cuántos comprobantes hay en cola y
desde cuándo, cuántos vencen pronto su plazo, rechazados con su código y motivo, y el estado de un
comprobante por su número ("¿por qué rechazaron la F001-312?"). Sigue las reglas actuales del
asistente: solo lectura con el token de quien pregunta, cifras verificadas, plantilla si el modelo no
está. Se registra en `HERRAMIENTAS` si ambos roles la tienen (o donde corresponda según el rol).

La API de hoy no da esos datos (`GET /comprobantes` filtra un solo día y no busca por número), así
que se agrega **un endpoint de solo lectura** con el resumen de envíos (en cola, en duda, vencen pronto,
rechazados recientes con código y motivo) y la búsqueda de un comprobante por su número (decisión del
constructor, avisada por la regla 8). En `ia/`, además de la herramienta, `modelo.py`, `app.py` y los
prompts aprenden a extraer el número de comprobante, como se hizo con `ventas_operador`.

## 7. Pruebas

- **Automáticas, sin internet** (corren en CI): XML generado (estructura, montos, catálogos) para
  factura, boleta y nota; firma verificable con la API de Java; lectura de CDR de ejemplo (aceptado,
  observado, rechazado) y de errores SOAP; adaptador contra un servidor HTTP local que imita a SUNAT;
  que la respuesta de la venta **no espera** al envío (proveedor que se bloquea); que un reintento
  manda el **mismo XML**; que la venta se registra aunque la firma falle; alertas nuevas.
- **Manual contra el beta real** (fuera del CI, con un perfil o etiqueta propia): una factura, una
  boleta y una nota de crédito aceptadas; se anotan en el PR las respuestas reales.
- **IA:** pruebas unitarias de `ia/` en local (modelo simulado) y de punta a punta con plantillas. La
  prueba con el chat real se hará **cuando se fusione**, en el servidor que tiene Ollama; esta etapa
  no fusiona.
- **De punta a punta en local:** API con `GRIFO_PSE=sunat` contra el beta, venta desde la terminal
  local, ticket con hash y QR al instante, comprobante aceptado segundos después, descarga del XML y
  del CDR, alertas en el panel y consulta en el chat (plantillas).
- Antes de cada commit local: `./mvnw verify` contra una base temporal (como en sesiones anteriores,
  no la de desarrollo), pruebas de `ia/` y de `web/` si se tocan.

## 8. Restricciones

- Regla 8 de `AGENTS.md`: solo los puntos acordados. Archivos previstos:
  - Nuevos: clases en `api/.../facturacion/sunat/`, `datos/migraciones/V18__...sql`, pruebas, este
    documento.
  - Líneas agregadas o puntuales: `application.properties` (variables `GRIFO_SUNAT_*`),
    `.env.example`, `.gitignore` (certificados), `SeguridadConfig` (regla de descargas),
    `ComprobanteController`/`ComprobanteService`/`ComprobanteRepository` (descargas, envío
    asíncrono, resumen de envíos y búsqueda por número), `VentaController` (envío asíncrono),
    `EmisorComprobantes`/`Comprobante` (guardar XML firmado y hash al firmar), `MonitoreoService`
    (alertas), `docs/v2/backend.md` 4.4 y 4.8, y en `ia/` la consulta nueva (`herramientas.py`,
    `modelo.py`, `app.py`, prompts y pruebas).
  - `web/` no debería cambiar (el ticket ya muestra hash y QR si existen); si hace falta, se avisa
    antes.
- Nada de credenciales en el código (regla 4). Dinero con `BigDecimal` (regla 5).
- Commits `V2: ...` **solo locales** en la rama `api/v2-emisor-see-sunat`. Nada se sube a GitHub en
  esta etapa; el PR a `develop` se hará cuando el dueño lo pida.

## 9. Lo que se deja al constructor

- Nombres de clases y paquetes dentro de `facturacion/sunat/`, y cómo se arma el XML (DOM o plantilla).
- Mecanismo del envío asíncrono (ejecutor propio o evento tras commit), siempre que la respuesta de la
  venta no lo espere y la cola siga siendo la red de seguridad.
- Esquema exacto de la tabla de V18 y tiempos máximos con SUNAT.
- Texto exacto de las alertas y de la consulta de IA.
- Cómo responder a un reenvío idéntico, una vez visto en beta, dentro de la regla de no duplicar.
