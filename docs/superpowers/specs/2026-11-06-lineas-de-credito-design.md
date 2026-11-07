# Líneas de crédito para empresas clientes — diseño

Fecha: 06/11/2026 · Áreas: `api/`, `datos/` (V19), `web/` (panel y terminal), `docs/`.
Contexto: `docs/v2/backend.md` 4.3 (venta), 4.4 (emisión SUNAT), 4.6 (cajas). Lo existente: `cliente`
(RUC, `limite_credito`, `saldo_pendiente`, `activo`), `Cliente.cargar/abonar`, la venta con pago
`CREDITO` y `clienteCreditoId`, y la tabla `pago_cliente` (V1) que hoy nada usa.

## 1. Intención y porqué

Empresas con flotas (por ejemplo, de taxis) firman un contrato con el grifo: reciben una línea de
crédito, sus choferes cargan combustible a cuenta de la empresa durante el mes y la empresa paga todo
a más tardar el día 1 del mes siguiente. Hoy el sistema descuenta el crédito al vender, pero no tiene
ciclo mensual, ni estados de deuda, ni registro de pagos, ni control de qué vehículos pueden cargar.
Además, las facturas a crédito se declaran ante SUNAT como "Contado", lo que es incorrecto.

Se busca que el administrador gestione cada línea en un solo lugar, que la empresa pueda auditar sus
consumos con documentos completos, y que un tercero no pueda cargar a cuenta de la empresa.

## 2. Decisiones del dueño del producto (tal como se tomaron)

1. El administrador asigna a cada empresa (por su RUC) un **monto de línea acordado**. Durante el mes la
   flota consume hasta agotarlo; el disponible baja **en tiempo real** con cada venta.
2. Las facturas y comprobantes se **entregan en el momento de la venta**, a nombre de la empresa, al
   chofer.
3. La deuda del mes se paga **a más tardar el día 1 del mes siguiente**.
4. Estados de la deuda: **pendiente**, **parcialmente pagado**, **pagado**. Los gestiona el
   administrador.
5. **Si el día 1 la deuda no figura como pagada, el sistema deshabilita la línea automáticamente**
   hasta que el administrador actúe: registre el pago o la reactive.
6. El administrador puede **deshabilitar la línea temporal o permanentemente**; todas las terminales lo
   ven.
7. El administrador registra cada **pago**: monto, medio de pago y los **documentos firmados** por
   ambas partes como adjuntos. Ese dinero se cuadra de manera interna, no en la caja del operador.
8. Cada línea muestra el **historial de comprobantes del mes** (sale de lo que ya existe).
9. Los comprobantes de una línea se **descargan por día, semana o mes**, para entregarlos a la empresa
   cuando lo pida (auditoría interna).
10. **No hay saldo a favor** (opción B): no se acepta un pago mayor que la deuda, y si se anula una venta
    de un período ya pagado, el administrador devuelve el dinero por fuera y lo registra como
    **devolución**.
11. Seguridad, capas elegidas:
    1. **Padrón de unidades autorizadas** (placas) por empresa; solo esas cargan a crédito.
    2. **Límites por unidad**: combustibles permitidos, tope por carga y tope por día.
    3. **Placa y kilometraje en cada carga a crédito**, en el ticket y en el historial.

## 3. Objetivos

- Ciclo mensual de crédito con estado de cuenta por período y corte automático el día 1.
- Línea con estados **activa**, **suspendida** (temporal; manual o por falta de pago) y
  **deshabilitada** (permanente), con historial de cambios y motivo.
- Registro de pagos con medio, referencia y documentos adjuntos; el pago completo reactiva la línea.
- Padrón de placas con límites por unidad, validado en el servidor al vender.
- Placa y kilometraje obligatorios en la venta a crédito, en el ticket y en los reportes.
- Factura a crédito correcta ante SUNAT: forma de pago **Crédito**, monto pendiente y **una cuota** con
  vencimiento el **día 1 del mes siguiente**.
- Descarga de los comprobantes de una empresa por día, semana o mes en un zip.
- Pantallas en el panel del administrador y cambios mínimos en la terminal de playa.

## 4. No objetivos

- Portal o acceso para la empresa cliente (capa 7), avisos por correo o WhatsApp (capa 6), tarjeta NFC
  de flota (capa 4) y detección de anomalías (capa 5): etapas posteriores.
- Intereses, moras o penalidades por atraso.
- Planes de cuotas distintos de "todo el mes, una cuota el día 1".
- Cambios en la app móvil del dueño y en el asistente de IA.
- Notas de débito.
- Representación impresa en PDF (el ticket web sigue siendo la representación impresa).

## 5. Antiobjetivos (fracaso aunque "funcione")

- Que una venta a crédito supere el disponible o se registre con una línea suspendida o deshabilitada
  (tiene que validarse en la API, no solo en la pantalla).
- Que una placa fuera del padrón, un combustible no permitido o un tope excedido pase a crédito.
- Que el corte del día 1 bloquee a una empresa que **sí** pagó, o que corra dos veces y duplique algo.
- Que un pago registrado se pierda, se pueda editar sin rastro o deje la deuda en negativo.
- Que los documentos adjuntos (contratos firmados) sean accesibles para el operador o queden en logs.
- Que cambie el comportamiento de las ventas al contado.

## 6. Cómo funciona

### 6.1 La línea y su estado

- `cliente` ya tiene `limite_credito` y `saldo_pendiente` (la deuda total). Se agrega el **estado de la
  línea**: `ACTIVA`, `SUSPENDIDA` (temporal) o `DESHABILITADA` (permanente), con motivo, quién y cuándo.
  `activo` (cliente dado de baja) se mantiene como está.
- Cada cambio de estado queda en un **historial** (estado anterior, nuevo, motivo, usuario o "sistema",
  fecha).
- Solo una línea `ACTIVA` vende a crédito. Al contado la empresa siempre puede comprar.

### 6.2 Período mensual y corte del día 1

- El **período** es el mes calendario, en hora de Lima: desde el **día 1 a las 00:00** hasta el **último
  día del mes** (termina a las 00:00 del día 1 siguiente). Es igual para todas las líneas. El estado de
  cuenta de un período lista sus ventas a crédito (con su comprobante, placa y kilometraje), los pagos
  aplicados y el saldo.
- **Una línea nueva a mitad de mes** (por ejemplo, registrada el día 15) empieza en el **período del mes
  en curso**, desde su fecha de registro, y se paga el día 1 siguiente como cualquier otra. No hay
  períodos de días distintos por cliente.
- Estado del período: `PENDIENTE` (nada pagado), `PARCIAL` (pagado una parte), `PAGADO` (cubierto).
- Los pagos se aplican a los períodos más antiguos primero. Al registrar un pago, `saldo_pendiente`
  baja y el **disponible sube de inmediato** (no espera al día 1).
- **Corte automático:** una tarea programada corre al terminar el **día 1** (00:00 del día 2, hora de
  Lima), así el administrador tiene todo el día 1 para registrar pagos. Para cada línea `ACTIVA` con
  algún período anterior al actual que no esté `PAGADO`, la pasa a `SUSPENDIDA` con motivo "Falta de
  pago del período MM/AAAA" y la marca como suspendida "por el sistema". La tarea es idempotente: si
  corre dos veces o se reinicia la API, no duplica historial ni bloquea a quien ya pagó. Si la API
  estuvo apagada en ese momento, corre al arrancar.
- **Salir de la suspensión:**
  - Registrar pagos que dejen todos los períodos anteriores en `PAGADO` **reactiva la línea sola**, solo
    si la suspendió el sistema por falta de pago.
  - El administrador puede **reactivar a mano** con un motivo, aunque falte pagar (queda en el
    historial). Un pago parcial no reactiva por sí solo.
  - Una línea suspendida o deshabilitada por decisión del administrador solo la reactiva él.

### 6.3 Pagos

- Se usa la tabla `pago_cliente` de V1 (monto, medio, referencia, `registrado_por`), con lo que falte:
  observación y, si hace falta, ampliar los medios (`EFECTIVO`, `TARJETA`, `TRANSFERENCIA`; se agrega
  `BILLETERA` y `DEPOSITO`).
- **Documentos adjuntos** por pago (uno o varios): PDF, JPG o PNG, hasta 5 MB cada uno, guardados en la
  base (como el XML de V18), descargables solo por ADMIN y DUENO.
- Un pago no se edita ni se borra: si hubo un error, se **anula** con motivo (queda en el historial y la
  deuda vuelve a subir).
- Es una cobranza interna del administrador: **no pasa por la caja del operador** de playa.
- **Un pago no puede superar la deuda** (422). No existe saldo a favor de la empresa.
- Los **adjuntos son opcionales** al registrar el pago y se pueden **agregar después**; agregar un
  documento no cuenta como editar el pago (los adjuntos tampoco se borran).
- **Anular un pago:** la deuda vuelve a subir aunque supere el límite (el disponible queda en 0 y no se
  vende a crédito; el `CHECK (saldo_pendiente <= limite_credito)` de V1 se reemplaza en V19). Si ese pago
  fue el que reactivó la línea automáticamente y ahora queda un período anterior sin pagar, la línea
  vuelve a `SUSPENDIDA` por el sistema.

### 6.3.1 Anular una venta a crédito (nota de crédito)

Hoy `anularConNotaDeCredito` llama a `Cliente.abonar`, que recorta la deuda en 0 sin dejar rastro. Pasa a:

- Si el **período de la venta no está pagado** (o lo está solo en parte): la deuda de ese período baja
  por el monto a crédito anulado, sin quedar negativa.
- Si el **período de la venta ya está `PAGADO`**: la deuda no cambia y se crea una **devolución pendiente**
  por ese monto. El administrador devuelve el dinero por fuera y registra la devolución (fecha, medio,
  referencia, adjuntos opcionales); queda en el estado de cuenta.
- Si solo una parte del período estaba cubierta: primero baja lo pendiente y el resto va a devolución.

### 6.4 Padrón de unidades y límites (capas 1 y 2)

- Cada empresa tiene su **padrón de unidades**: placa (única dentro de la empresa, formato peruano
  normalizado en mayúsculas y sin guiones), descripción opcional, activa o no.
- Límites por unidad, todos opcionales: **combustibles permitidos** (lista de productos; vacía = todos),
  **tope por carga** (soles) y **tope por día** (soles, sumando las cargas a crédito de esa placa en el
  día).
- Lo registra el administrador en el panel. Una placa dada de baja no se borra (queda en el historial
  de ventas).

### 6.5 La venta a crédito (capa 3) y la terminal

- En la terminal, al elegir **Crédito**: se busca la empresa por RUC o razón social (solo líneas
  `ACTIVA`; las suspendidas se ven con su motivo y no se pueden elegir), se elige la **placa** del
  padrón y se escribe el **kilometraje** (obligatorio, entero ≥ 0).
- La API valida en la misma transacción de la venta: línea `ACTIVA`, placa activa del padrón de esa
  empresa, combustible permitido, tope por carga, tope por día y disponible. Cualquier falla → 422 con
  un mensaje claro y no se registra nada.
- La venta guarda la unidad (placa) y el kilometraje. El ticket los imprime.
- El monto a crédito puede ser parte de una venta con varios medios de pago (como hoy).

### 6.6 Factura a crédito ante SUNAT

- La factura con parte a crédito declara `FormaPago` **Credito** con el **monto neto pendiente** (la
  parte a crédito) y **una cuota** (`Cuota001`) por ese monto con vencimiento el **día 1 del mes
  siguiente** a la emisión. Las demás facturas siguen como Contado.
- `DocumentoElectronico` debe llevar la forma de pago, el monto pendiente y la fecha de la cuota; el
  simulador las ignora. Se prueba contra el beta (`SunatBetaManualTest`).
- Si el contador lo confirma, la placa también va en la factura (dato a confirmar; no bloquea).

### 6.7 Descarga para la empresa

- `GET /api/v1/clientes/{id}/comprobantes/descarga?desde=&hasta=` (o por `dia`, `semana`, `mes`): un zip
  con, por cada comprobante del cliente en el rango, su XML firmado y su CDR si existen, más un
  resumen CSV (fecha, número, placa, kilometraje, combustible, cantidad, total, estado SUNAT).
- Rango máximo: un mes. ADMIN y DUENO.

### 6.8 Panel del administrador

- **Clientes → línea de crédito** (pantalla nueva por empresa):
  - cabecera con límite, deuda, disponible, estado de la línea y botones para suspender, deshabilitar,
    reactivar o cambiar el límite (con motivo);
  - estado de cuenta por mes (selector de período) con el **historial de comprobantes** del mes,
    sus pagos, sus devoluciones pendientes o registradas y su estado;
  - registrar pago (con adjuntos) y anular pago;
  - padrón de unidades con sus límites;
  - descarga por día, semana o mes;
  - historial de cambios de la línea.
- La lista de clientes muestra el estado de cada línea y el disponible.
- El monitoreo agrega una alerta: "N línea(s) de crédito suspendida(s) por falta de pago".

### 6.9 Decisiones del constructor (tras la revisión del diseño)

- **Una venta a crédito es siempre factura** a nombre de la empresa (la boleta no lleva cuotas ante
  SUNAT). La API rechaza una boleta con pago a crédito. En la terminal, elegir Crédito fija Factura.
- **Historial y descargas** de una empresa: sus ventas a crédito (`venta.cliente_id`) y las notas de
  crédito que las anulan. Las facturas al contado con el mismo RUC no entran.
- **Datos existentes al desplegar V19** (hoy solo la demo):
  - Los períodos cuentan desde el despliegue. La deuda que ya tenga cada empresa queda como **saldo
    inicial**, pagable como cualquier período.
  - El primer corte no suspende a nadie por meses anteriores al despliegue.
  - El padrón se exige desde el inicio: una empresa sin placas no carga a crédito hasta que el
    administrador las registre.
- **Una reactivación manual vale hasta el corte del mes siguiente.** Cada corte mensual ejecutado se
  registra (mes y fecha), así un reinicio de la API no vuelve a suspender una línea que el administrador
  reactivó.
- **El tope por carga** se mide sobre la parte a crédito de la venta.

## 7. Permisos

- Gestionar líneas, padrón, pagos y reactivaciones: **ADMIN**.
- Consultar estado de cuenta, pagos, adjuntos y descargas: **ADMIN** y **DUENO**.
- El **OPERADOR** solo ve, al vender, las empresas con línea activa, sus placas y el disponible; nunca
  pagos ni adjuntos.
- Rutas nuevas en la matriz de `SeguridadConfig` y en `PermisosPorRolTest`.

## 8. Pruebas

- API: reglas de la venta a crédito (cada validación de 6.5), corte del día 1 (pagó / no pagó / pago
  parcial / idempotencia / reactivación sola o manual / reinicio tras reactivación manual), aplicación
  de pagos al período más antiguo, pago mayor que la deuda (rechazado), anulación de pagos (supera el
  límite, vuelve a suspender), anulación de una venta de un período pagado (devolución pendiente),
  boleta a crédito (rechazada), primer corte tras el despliegue, adjuntos (tipo y tamaño), descarga (contenido del zip), XML de la factura a
  crédito (forma de pago, monto, cuota y fecha).
- Web: la terminal pide placa y kilometraje con Crédito; el panel muestra la línea y registra pagos.
- Contra el beta real: una factura a crédito aceptada.
- Todo contra la base temporal `grifo_v2_pruebas`.

## 9. Restricciones

- Regla 8 de `AGENTS.md`: solo los puntos de este diseño; avisar antes de tocar otros.
- Una migración nueva **V19**; nada se edita en migraciones anteriores.
- `BigDecimal` / `numeric` para todo monto. Fechas en hora de Lima con `Fechas`.
- Commits `V2: ...`, rama `api/v2-lineas-de-credito`, PR a `develop` cuando el dueño lo pida.

## 10. Lo que se deja al constructor

- Esquema exacto de V19 (tablas de unidades, períodos o cálculo al vuelo, historial de la línea,
  adjuntos), siempre que cumpla 6.1–6.7.
- Si el estado del período se guarda o se calcula, mientras sea consistente con los pagos.
- Diseño visual de las pantallas, siguiendo el estilo del panel actual.
- Formato del CSV de la descarga.
