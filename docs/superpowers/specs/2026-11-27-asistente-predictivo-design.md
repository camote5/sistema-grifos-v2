# Asistente predictivo: modelo en la nube, árbol de conocimiento y predicción de stock

**Fecha:** 27/11/26 · **Estado:** aprobado por el usuario el 27/11/26 · **Sustentación:** 04/12/26

## Objetivo

Que el asistente pase de leer cifras de hoy a **ubicar** cualquier pieza del grifo y **predecir** (primero, cuándo un
tanque llegará a su nivel mínimo y cuánto pedir), sin perder la garantía actual: **el modelo de lenguaje nunca calcula
cifras** y cada número de su respuesta se verifica contra los datos.

## Decisiones

1. **La predicción la hace un modelo estadístico** (árboles de decisión, scikit-learn) entrenado con el historial del
   sistema. El modelo de lenguaje solo elige la consulta y redacta.
2. **El modelo de lenguaje pasa a ser configurable:** un proveedor en la nube compatible con la API de OpenAI (Groq con
   `openai/gpt-oss-120b`, u otro de pago) como principal y **Ollama local como respaldo automático**. Sin clave
   configurada, todo funciona como hoy.
3. **Se decide con datos:** un banco de preguntas mide cada modelo (acierto al elegir la consulta, redacciones
   descartadas, tiempo). El cambio de modelo se justifica con esa medición.
4. **Peticiones pequeñas.** La capa gratuita limita los tokens por minuto: el conocimiento se consulta por partes
   (un nodo y su vecindad), nunca se vuelca entero.
5. **El historial para entrenar es simulado** (aprobado): seis meses con patrón realista, declarado como simulado.
6. **Los datos salen a un tercero** cuando el proveedor es la nube: la pregunta y los datos con que se redacta. Se
   documenta; la clave vive solo en el `.env` de cada máquina.

## Etapas

| Etapa | Qué | Dónde | Plan |
|---|---|---|---|
| 0 | Banco de evaluación y medición del modelo actual | `ia/evaluacion/` | A |
| 1 | Proveedor de modelo configurable con respaldo local | `ia/asistente/` | A |
| 2 | Árbol de conocimiento del equipamiento y sus reglas | `ia/asistente/` | A |
| 3 | Historial simulado de seis meses | `datos/semillas/` | B |
| 4 | Recepciones y mediciones llegan al centro | `datos/migraciones`, `api/`, `central/` | B |
| 5 | Predicción de quiebre de stock con su error medido | `analitica/`, `ia/` | B |
| 6 | Consultas predictivas en el asistente, la app y el panel | `ia/`, `front/`, `movil/` | C |
| 7 | (Si alcanza) pronóstico de ventas por hora y anomalías | `analitica/` | C |

## Etapa 0 — Banco de evaluación

- `ia/evaluacion/banco.json`: al menos 50 preguntas en español, cada una `{pregunta, rol, herramienta, periodo}` y,
  cuando aplica, `trabajador`, `comprobante` o `elemento`. Cubre todas las consultas de cada rol, fuera de alcance,
  errores de tipeo y formas distintas de nombrar lo mismo.
- `ia/evaluacion/evaluar.py`: corre `modelo.elegir` contra el proveedor configurado y reporta acierto de herramienta,
  acierto de periodo, cuántas se resolvieron por palabras clave (el modelo falló) y tiempo por pregunta. Con
  `--redactar` mide además cuántas redacciones se descartan con datos fijos de ejemplo.
- El cálculo del puntaje es código puro con su prueba; la corrida contra un modelo real **no** va en el CI.
- Resultados en `ia/evaluacion/resultados/<AAAA-MM-DD>-<modelo>.md`.

## Etapa 1 — Proveedor configurable

- Variables: `IA_NUBE_URL` (base compatible con OpenAI, por ejemplo `https://api.groq.com/openai/v1`),
  `IA_NUBE_CLAVE`, `IA_NUBE_MODELO`, `IA_NUBE_TIEMPO` (segundos, por defecto 20). Con URL, clave y modelo definidos la
  nube es el principal; si falta alguno, solo Ollama.
- Orden: nube → (error de red, tiempo agotado, 429, 5xx o respuesta vacía) → Ollama → `ModeloNoDisponible`. Un 401 o
  403 de la nube también cae a Ollama y se registra como error de configuración.
- La elección sigue validándose contra el esquema; si el modelo devuelve algo fuera de él se decide por palabras clave
  (como hoy).
- La respuesta de `/preguntar` gana `modelo`: el nombre del modelo que redactó, o `null` si salió la plantilla.
  `/salud` informa el principal y el respaldo.
- Nunca se registra la clave ni el contenido de las preguntas en los logs del proveedor.

## Etapa 2 — Árbol de conocimiento

- Árbol: empresa → estación → isla → surtidor → manguera → ramal → tanque → combustible. Se arma con el token de quien
  pregunta desde `GET /islas`, `/tanques`, `/tanques/stock` y `/ramales` de la sede.
- Consulta nueva `equipamiento`, con un campo `elemento` (un código como `M-8-6`, `S2-I6`, `I-02`, `P-R-2`, el código
  de un tanque, o `null` para el resumen de la sede). Para dueño y administrador.
- Devuelve **solo el nodo, su camino hacia arriba y sus hijos directos**, más las reglas que aplican a ese tipo de nodo
  (por ejemplo, para un surtidor: «hasta 6 mangueras; su bloque de números es 7 a 12»).
- Las reglas viven en código (`conocimiento.py`), con las mismas cifras que valida la API. Un código que no existe
  responde «No encuentro … en esta sede» sin inventar.
- Sin modelo se decide por patrón: un código de manguera, surtidor, isla o ramal en la pregunta elige `equipamiento`.

## Etapas 3 a 7

Se detallan en los planes B y C. Compromisos ya tomados: el historial simulado respeta todas las reglas del sistema (la
auditoría de cuadre debe pasar); cada predicción se entrega con su error medido sobre un mes que el modelo no vio; las
predicciones llegan al asistente como datos verificables.

## Fuera de alcance

Entrenar o afinar un modelo de lenguaje; predicción de precios (ya existe en ms-precios); bloquear ventas por stock.
