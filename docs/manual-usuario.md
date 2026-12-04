# Manual de usuario — Sistema de Gestión de Grifos

Historia: **GRIFO-70**. Describe el uso de la terminal de venta, el panel del administrador y la app del dueño.
Las imágenes son capturas del panel en funcionamiento.

## 1. Para quién es este manual

El sistema tiene tres formas de uso, una por tipo de persona. Busca la tuya y ve directo a su capítulo.

- **Operador de playa:** vende desde la **terminal** de su isla. Capítulo 2.
- **Administrador de la sede:** controla su sede desde el **panel**. Capítulo 3.
- **Dueño:** ve todas las sedes desde la **app** en su teléfono. Capítulo 4.

En las tres hay un asistente, **PetroIA**, que avisa lo importante y responde preguntas con los datos del sistema. PetroIA solo consulta: nunca cambia un dato. Capítulo 5.

## 2. Operador: la terminal de venta

### 2.1 Ingresar

1. En la pantalla **¿Quién atiende?** toca tu nombre.
2. Escribe tu **PIN** (de 4 a 6 dígitos).
3. Si aparece **«Tu ingreso está en proceso de aprobación»**, espera: el administrador debe aprobarlo desde su panel. La pantalla avanza sola cuando lo hace.

> Si tu nombre no aparece o no tienes PIN, pídeselo al administrador. Si el equipo dice «Activar este equipo», escribe una referencia para reconocerlo (por ejemplo, «tablet de la isla 2») y pide al administrador el código de activación.

### 2.2 Abrir tu caja

Para vender necesitas una caja abierta. Cuenta tu efectivo inicial, escríbelo en **Abre tu caja** (puede ser 0) y confirma.

### 2.3 Registrar una venta

1. **01 · Combustible:** elige el combustible y la manguera.
2. **02 · Monto:** escribe el monto en soles o cambia a **Volumen** y escribe lo que marcó el surtidor. También puedes tocar **Tanque lleno**. La terminal muestra a cuánto equivale.
3. **03 · Medio de pago:** Efectivo, Tarjeta, Billetera digital o Crédito (el crédito es solo para clientes con línea y se emite con factura).
4. **04 · Comprobante:** para boleta, el DNI del cliente es opcional; para factura, escribe su RUC.
5. Toca **Generar venta**.

> Si la venta es igual a otra que acabas de hacer, la terminal pregunta **«Venta parecida»**. Toca «Sí, registrar» si es otra venta de verdad, o «No, cancelar» si la tocaste dos veces. Nunca te impide vender.

### 2.4 Si se corta la red

Verás **«Venta por confirmar»**: la terminal reintenta sola con la misma clave, así que no se cobra dos veces. No entregues el comprobante hasta que se confirme. Con **«Sin conexión con el servidor»** no se pueden registrar ventas nuevas hasta que vuelva la conexión.

### 2.5 Entregar tu caja

Al terminar tu turno toca **Entregar caja**, escribe el efectivo que entregas y confirma. Desde ese momento ya no vendes con esa caja; el administrador la cuenta y la cierra.

## 3. Administrador: el panel de la sede

El panel se abre desde el navegador con tu usuario y contraseña. El menú de la izquierda agrupa todo en cinco bloques: Operación, Personas, Análisis, Equipos y tu cuenta.

![Resumen: ventas del día, niveles de cada tanque, ventas por medio de pago y alertas.](manual-usuario/resumen.jpg)

*Resumen: ventas del día, niveles de cada tanque, ventas por medio de pago y alertas.*

### 3.1 Aprobar ingresos y activar equipos

En **Solicitudes de ingreso** aparecen dos listas: **Ingresos por aprobar** (operadores que escribieron su PIN) y **Equipos que piden activarse**. Aprueba o rechaza cada uno; para un equipo, elige a qué terminal corresponde y dale el código al operador.

![Terminales: cada isla tiene sus terminales, con su estado y el equipo vinculado.](manual-usuario/terminales.jpg)

*Terminales: cada isla tiene sus terminales, con su estado y el equipo vinculado.*

### 3.2 Cerrar una caja

1. Entra a **Turnos y cajas**. La pestaña **Por cerrar** muestra las cajas que los operadores ya entregaron.
2. Abre la caja: verás el monto inicial, el efectivo esperado y lo declarado por el operador.
3. Cuenta el dinero, escribe el **Efectivo contado** y, si hace falta, una observación.
4. Cierra la caja. El sistema guarda la **diferencia** (contado menos esperado).

> Si la diferencia pasa de S/ 1.00, de más o de menos, PetroIA lo avisa al dueño. A quien cerró la caja no se le alerta de su propio cierre.

### 3.3 Comprobantes

![Comprobantes: los del día con su estado en SUNAT y los que necesitan atención.](manual-usuario/comprobantes.jpg)

*Comprobantes: los del día con su estado en SUNAT y los que necesitan atención.*

Filtra por fecha, estado en SUNAT, tipo o número. La fila superior cuenta aceptados, pendientes, rechazados y anulados; la inferior, los que están en cola o por vencer. Para anular un comprobante se emite una nota de crédito que anula también la venta: **no se puede deshacer**.

### 3.4 Tanques y combustibles

![Tanques: capacidad, nivel mínimo y nivel crítico de cada uno.](manual-usuario/tanques.jpg)

*Tanques: capacidad, nivel mínimo y nivel crítico de cada uno.*

En **Tanques** registras cada tanque con su combustible, su capacidad y sus niveles mínimo y crítico. En **Combustibles** ves el precio vigente de cada uno. En una sede conectada al centro los precios los publica el centro y no se cambian desde el panel.

![Combustibles y precios: el precio vigente y la unidad de cada combustible.](manual-usuario/combustibles.jpg)

*Combustibles y precios: el precio vigente y la unidad de cada combustible.*

### 3.5 Personal y programación

![Personal: contrato, cuenta, estado del día y calificación de la quincena.](manual-usuario/personal.jpg)

*Personal: contrato, cuenta, estado del día y calificación de la quincena.*

En **Personal** registras trabajadores, sus contratos y sus cuentas, y ves su asistencia por quincena o por mes. En **Programación** asignas el turno de cada persona para cada día de la semana; puedes copiar la semana anterior. **Anomalías** reúne las faltas y tardanzas.

![Programación de turnos: un turno por persona y por día.](manual-usuario/programacion.jpg)

*Programación de turnos: un turno por persona y por día.*

### 3.6 Reportes

En **Reportes** eliges Diario, Semanal o Mensual y una fecha. Verás ventas, volumen, transacciones, la diferencia de cajas y el detalle por medio de pago y por comprobante. **Descargar CSV** exporta lo que estás viendo.

### 3.7 Otras secciones

- **Islas:** la estructura física de la sede: islas, surtidores y mangueras, y de qué tanque toma cada una.
- **Clientes:** clientes con línea de crédito, sus unidades y sus pagos.
- **Estaciones:** datos de la sede y su estado. El bloqueo de emergencia lo hace solo el dueño, desde su app.
- **Historial de cambios:** quién registró, modificó o eliminó cada cosa.
- **Cambiar contraseña:** al final del menú.

## 4. Dueño: la app en el teléfono

La app muestra todas las sedes. Solo consulta, salvo tres cosas que el dueño sí puede hacer: cambiar un precio, bloquear una sede en una emergencia y preguntar a PetroIA. La barra inferior tiene cinco secciones.

- **Inicio:** indicadores de hoy, precios de la sede elegida, una tarjeta por estación y las ventas de la semana. Arriba eliges la sede.
- **Ventas:** estadísticas por Hoy, Semana o Mes, con la comparación frente al período anterior, por combustible, por medio de pago y por comprobante.
- **Precios:** el precio vigente de cada combustible por sede, sus subidas y bajadas de 30 días y los últimos cambios.
- **Emergencia:** el estado de cada sede, con los botones para bloquearla o desbloquearla.
- **PetroIA:** el chat con el asistente.

### 4.1 Cambiar un precio

1. En **Precios**, elige la sede y toca **Cambiar precio** en el combustible.
2. Escribe el precio nuevo y el **motivo** (es obligatorio, de 10 a 200 letras).
3. Si el precio se aleja mucho del actual, la app te pide confirmarlo o escribirlo otra vez. No rechaza el cambio: se asegura de que no sea un error de tipeo.

### 4.2 Bloquear una sede

En **Emergencia**, toca **Bloquear** en la sede y escribe el motivo. Las terminales de esa sede dejan de vender hasta que la desbloquees. El administrador de la sede recibe el aviso.

> Si no hay conexión, la app conserva las últimas cifras, lo avisa y ofrece «Reintentar». Nunca muestra las cifras de una sede bajo el nombre de otra.

## 5. PetroIA, el asistente

![PetroIA como burbuja sobre el resumen, con el chat desplegado.](manual-usuario/petroia-burbuja.jpg)

*PetroIA como burbuja sobre el resumen, con el chat desplegado.*

PetroIA aparece como una burbuja en la esquina de todas las pantallas del panel y de la app. Cuando tiene algo que decir asoma un globito con el texto durante unos segundos; el número rojo cuenta los mensajes que aún no leíste. Toca la burbuja para abrir el chat.

### 5.1 Qué avisa por su cuenta

- Una caja que cerró con dinero de más o de menos.
- Un comprobante que SUNAT rechazó.
- Una sede que se bloqueó o volvió a operar.
- Un cambio de precio de un combustible.
- Un tanque que se quedó sin stock según las ventas.
- Un operador que espera aprobación para ingresar (solo al administrador).

El administrador recibe lo de su sede; el dueño, lo de todas. Cada mensaje dice la hora en que ocurrió el hecho.

### 5.2 Preguntarle

![La página de PetroIA en el panel, con preguntas sugeridas bajo la conversación.](manual-usuario/petroia.jpg)

*La página de PetroIA en el panel, con preguntas sugeridas bajo la conversación.*

Escribe tu pregunta o toca una sugerencia, como «Ventas de ayer», «Stock de tanques» o «Merma del mes». Las cifras de la respuesta salen del sistema y se verifican antes de mostrarse. La primera respuesta puede tardar unos segundos.

> PetroIA avisa y propone; quien administra decide. No registra ventas, no cierra cajas ni cambia precios.

## 6. Problemas frecuentes

- **«Tu ingreso está en proceso de aprobación» no avanza:** el administrador aún no lo aprobó en Solicitudes de ingreso.
- **«Activar este equipo»:** el equipo no está vinculado a una terminal. Pide el código al administrador.
- **«Venta por confirmar»:** se cortó la red. Espera; la terminal reintenta sola.
- **No puedo cambiar un precio ni bloquear la sede desde el panel:** son decisiones del dueño; el administrador no tiene esos botones.
- **El resumen dice que faltan los datos de la empresa:** complétalos en la sección de la empresa emisora; sin ellos no se emiten comprobantes.
- **No puedo eliminar una isla o un tanque:** solo se puede en la primera hora y si no tiene movimientos.
