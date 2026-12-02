# ia/ — Asistente de IA del dueño

Servicio aparte (Python + FastAPI) que responde en el chat de la app del dueño con **los números
reales del sistema**. Corre con un modelo local en Ollama (`qwen3.5:9b`, en la GPU del servidor) y, opcionalmente,
con un modelo en la nube como principal y el local de respaldo (`IA_NUBE_*` en `.env.example`).
Diseño: [`../docs/v2/backend.md`](../docs/v2/backend.md), sección 4.12.

```
App ──POST /api/v1/asistente/preguntar (token del dueño)──▶ asistente/app.py
  1. modelo.elegir      el modelo SOLO elige la consulta (JSON con esquema fijo, temperatura 0)
  2. herramientas.py    pide los números a la API con el token de quien pregunta
  3. merma.py           reglas fijas: tolerable ≤ 0.5 % · operativa +0.2 pp · fuga sin ventas
  4. modelo.redactar    redacta solo con esos datos (prompts/redactar.md)
  5. verificacion.py    cada cifra debe estar en los datos; si no, se responde la plantilla
```

Consultas: `ventas`, `tanques`, `merma`, `envios_sunat`, `equipamiento` (cómo está armada la playa: el árbol de
conocimiento de `conocimiento.py`, que responde una pieza con su vecindad), `precios` (pronóstico de la próxima lista de Petroperú y alertas de
precios; lee `/api/v1/precios/panorama`, y con `IA_CENTRO_URL` lo pide al centro, sin exigir sede; siempre responde con plantilla), `quiebre_de_stock` (cuándo llega cada tanque a su mínimo; en el centro, de toda la empresa agrupado por sede o de la sede nombrada, desde la copia del centro) y, para el administrador, las del personal.

Toda respuesta trae `bloques` (título, renglones y grupos armados en código con los datos) y, si redactó el modelo, `resumen`; el panel y la app pintan los bloques.

Con `IA_HISTORIAL` (la ruta de un archivo en un volumen), cada pregunta respondida queda guardada por persona: `GET` y `DELETE /api/v1/asistente/historial`. `POST /api/v1/asistente/novedades/revisar` escribe ahí las novedades de la sede o del centro con plantillas, sin el modelo (docs/v2/backend.md 4.28). Copia para el respaldo: `python -m asistente.historial > copia.db`.

Si el modelo no está disponible, el asistente sigue respondiendo con las plantillas (mismos datos).

## Probar

```bash
cd ia && python -m venv .venv && source .venv/bin/activate && pip install -r requirements.txt
python -m unittest discover -s pruebas -t .
API_URL=http://localhost:8081 uvicorn asistente.app:app --port 8099
```

## Medir un modelo

`evaluacion/banco.json` tiene preguntas reales del dueño y del administrador con la consulta y el periodo correctos de
cada una. Para medir el modelo configurado (habla con el modelo de verdad; no corre en el CI):

```bash
cd ia
.venv/bin/python -m evaluacion.evaluar --redactar --salida evaluacion/resultados/<AAAA-MM-DD>-<modelo>.md
```

Reporta cuántas veces elige bien la consulta y el periodo, cuántas veces el modelo no respondió algo válido y se
decidió por palabras clave, cuántas redacciones se descartan por traer cifras que no están en los datos, y los tiempos.

Para comparar con un modelo en la nube, define `IA_NUBE_URL`, `IA_NUBE_CLAVE` e `IA_NUBE_MODELO` (ver `.env.example`)
y vuelve a correr con otra `--salida`. Los informes quedan en `evaluacion/resultados/`.

Límite conocido: el puntaje mide la consulta y el periodo elegidos, todavía no si `trabajador`, `comprobante` o
`elemento` se extrajeron bien.

Una pregunta nueva que el asistente respondió mal se agrega al banco con su respuesta correcta: así no vuelve a pasar
sin que se note.

## Tutorial

Si el administrador pregunta cómo se hace algo («¿cómo cierro una caja?»), responde una guía escrita en código
(`asistente/tutorial.py`), con el botón a esa sección del panel y las otras guías a un toque. No usa el modelo
(docs/v2/backend.md 4.31).

## Conversación fluida

Cada respuesta con datos trae preguntas a un toque para seguir; una pregunta que no se entendió ofrece las consultas
que parecen venir al caso; «¿cuánto se vendió hoy y cuánto stock queda?» se parte y cada parte se responde y se
verifica con sus propios datos; y `POST /api/v1/asistente/preguntar/progresivo` entrega los datos antes de que el
modelo termine de redactar. Todo lo decide el código (`asistente/seguimiento.py`, docs/v2/backend.md 4.32).

## Retrospectiva

Con `IA_RETROSPECTIVA` (la ruta de un archivo en un volumen), cada tropiezo que el código detecta queda guardado y
clasificado (`asistente/retrospectiva.py`; docs/v2/backend.md 4.30), sin el usuario ni los datos de la consulta. El dueño
lo lee en `GET /api/v1/asistente/retrospectiva` y `…/retrospectiva/candidatos`. Para volver esos tropiezos casos del banco:

```bash
cd ia
GRIFO_TOKEN=<token del dueño> .venv/bin/python -m evaluacion.recoger --url https://<sede>/api/v1/asistente/retrospectiva/candidatos
# revisar evaluacion/candidatos.json: corregir consulta y periodo, quitar nombres reales, marcar "confirmado": true
.venv/bin/python -m evaluacion.recoger --incorporar
```

## Conversación y memoria

- Un saludo o un «gracias» los responde la consulta `conversacion`: sin datos, sin cifras (`asistente/conversacion.py`).
- `POST /api/v1/asistente/preguntar` acepta `historial` (los turnos anteriores, cada uno con su `pregunta` y el
  `contexto` que devolvió su respuesta). Solo se usa para elegir la consulta; nunca llega a la redacción.
- En el centro, la sede se puede nombrar por su nombre («sede norte»): `asistente/sedes.py`.

El detalle y sus reglas están en `docs/v2/backend.md`, 4.12.
