# Asistente conversacional y quiebre de stock de toda la empresa

**Fecha:** 27/11/26

## Intención

El asistente responde bien pero como un formulario: a un «hola» contesta con la lista fija de temas, no sabe con quién
habla, no entiende un «¿y ayer?» y el dueño tiene que escribir el código de la sede. Además, el dueño no puede
preguntar desde el centro cuándo se acaba un combustible. Se quiere un asistente con el que se pueda conversar y que
responda del quiebre de stock de toda la empresa en una sola respuesta. **La regla que manda sobre todas: no inventa
datos.**

## Metas, no metas y lo que sería un fracaso

- **Metas:** saludar y conversar por el nombre; redactar con naturalidad; entender preguntas de seguimiento;
  reconocer una sede por su nombre («sede norte»); quiebre de stock de todas las sedes desde el centro, también con
  una sede sin conexión.
- **No metas:** que el asistente cambie algo (sigue siendo solo consulta); guardar conversaciones en el servidor;
  charla libre sobre temas ajenos al grifo; memoria entre sesiones.
- **Fracaso:** una cifra que no salió de una consulta hecha en ese mismo turno; una respuesta de la sede equivocada
  sin decir de cuál es; que la precisión al elegir consulta, medida con el banco, caiga sin que se sepa cuánto.

## Enfoques

**Quiebre de stock en el centro** (elegido por el usuario el 27/11/26):

| Enfoque | A favor | En contra |
|---|---|---|
| **A. El centro calcula con su copia** (elegido) | Responde con una sede caída; mismo código de pronóstico; el centro sigue leyendo solo su copia. | Crece lo que viaja en la sincronización; hay que reenviar el año de ventas. |
| B. El centro pregunta a cada sede | Sin tocar la sincronización. | La analítica de cada sede tendría que aceptar el token del dueño; sin la sede, falta su parte. |
| C. Cada sede envía su pronóstico calculado | Viaja poco. | Spring tendría que llamar a la analítica con una credencial nueva; pronóstico tan viejo como el último envío. |

**Memoria de la conversación** (el usuario pidió incluirla):

| Enfoque | A favor | En contra |
|---|---|---|
| **El cliente reenvía un contexto corto, que solo se usa para elegir** (elegido) | El modelo nunca ve una cifra vieja al redactar; el servidor sigue sin estado. | Panel y app tienen que enviarlo. |
| El historial completo, con las respuestas, al modelo | Conversación más rica. | El modelo puede repetir cifras viejas: rompe la regla principal. |
| Guardar la conversación en el servidor | El cliente no cambia. | Estado nuevo que cuidar, borrar y proteger. |

## Cómo queda

### 1. Conversación (asistente, panel y app)

- **Consulta nueva «conversacion»**: saludo, agradecimiento, despedida y «¿qué puedes hacer?». La redacta el modelo
  con el nombre de pila de quien pregunta (`nombre` de `/auth/yo`), la hora del día y la lista de temas de su rol.
  **No puede llevar ninguna cifra**: si la redacción trae un dígito o un número en palabras, se descarta y sale la
  plantilla («Hola, Manuel. ¿En qué te ayudo? Puedo contarte de…»). Sin modelo, también la plantilla.
- **Lo que no es del grifo** sigue siendo «fuera de alcance», pero dicho con amabilidad y por el nombre.
- **Tono al redactar**: se quita «sin saludos»; puede dirigirse a la persona por su nombre y hablar con naturalidad.
  Las reglas de cifras no cambian y la verificación número por número tampoco.
- **Memoria**: cada respuesta trae `contexto` (consulta, periodo, fecha, sede, trabajador, elemento, comprobante: lo
  elegido, sin cifras ni texto de la respuesta). El cliente guarda los últimos 4 turnos y los reenvía en `historial`
  junto con la pregunta de cada turno. El asistente lo usa **solo para elegir** («¿y ayer?» → la misma consulta, con
  periodo ayer). El paso de redactar recibe únicamente los datos recién consultados. El servidor valida el historial
  (viene del cliente): consultas y periodos fuera de la lista se ignoran, y las preguntas se recortan.
- **Sedes por nombre** (solo en el centro): los nombres salen de `GET /api/v1/sedes` del centro. «Sede norte»,
  «norte» o «E02» nombran la misma sede; se compara sin tildes ni mayúsculas, por palabras completas. Dos sedes
  nombradas o ninguna: pide elegir, diciendo los nombres. La respuesta dice siempre de qué sede es.
- **Precios referenciales de una sede**: es la consulta «precios» que ya lee el panorama real de ms-precios; con la
  sede reconocida por su nombre, agrega los precios vigentes de esa sede. Sigue saliendo de plantilla.
- **Medición**: el banco suma saludos, charla y conversaciones de dos y tres turnos. Se mide antes y después con el
  modelo local y se guarda el resultado.

### 2. El despacho completo viaja al centro (API de la sede y ms-central)

- Sede (V34): la vista `analitica.despacho` suma `tanque_id`, `galones` y `fecha_hora`. La venta ya lleva sus
  despachos; no cambia el código de envío.
- Centro (V4): `consolidado.despacho` suma esas columnas y nace `analitica.despacho_de_tanque` con el id global, la
  misma forma que en la sede. El contrato de eventos solo crece: una sede sin actualizar sigue entrando.
- Reenvío del año de E01 y E02: se vuelven a anotar sus ventas en la bandeja de salida (una vez, en la demo).

### 3. Pronóstico y respuesta de toda la empresa (analítica del centro y asistente)

- La analítica del centro corre el mismo `pronostico/` sobre su copia; `estacionId` es la sede.
- El stock y el mínimo de cada tanque salen de la copia del centro, con la hora en que la sede los calculó.
- Asistente del centro, «quiebre de stock»: **sin sede**, todos los tanques de la empresa agrupados por sede y
  ordenados por urgencia; **con sede**, solo esa. Siempre de plantilla. Si los datos de una sede tienen más de una
  hora, lo dice («datos de la Sede Norte hasta el 27/11 a las 14:30»).

## Entregas

Tres PR, en este orden; cada uno se despliega solo y deja el sistema funcionando: (1) conversación, (2) el despacho
completo al centro, (3) pronóstico de toda la empresa.

## Decisiones de quien lo construye

- 4 turnos de memoria; el contexto no incluye el texto de la respuesta.
- La app móvil entra en la entrega 1 (envía `historial`); se prueba con su CI, no en un teléfono.
- La terminal del operador no usa el asistente: no cambia.
- El saludo usa el primer nombre; si `/auth/yo` no trae nombre, saluda sin él.

## Límites

- La memoria puede hacer elegir mal la consulta en un seguimiento ambiguo: el resultado es un dato real de otra
  consulta, nunca uno inventado. La respuesta nombra la consulta y el periodo para que se note.
- El quiebre de stock del centro es tan reciente como la última sincronización de cada sede.
- El pronóstico es una estimación; se dice en cada respuesta, con su error medido.
