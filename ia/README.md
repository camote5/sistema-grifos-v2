# ia/ — Asistente de IA del dueño

Servicio aparte (Python + FastAPI) que responde en el chat de la app del dueño con **los números
reales del sistema**. Corre con un modelo local en Ollama (`qwen3.5:9b`, en la GPU del servidor).
Diseño: [`../docs/v2/backend.md`](../docs/v2/backend.md), sección 4.12.

```
App ──POST /api/v1/asistente/preguntar (token del dueño)──▶ asistente/app.py
  1. modelo.elegir      el modelo SOLO elige la consulta (JSON con esquema fijo, temperatura 0)
  2. herramientas.py    pide los números a la API con el token de quien pregunta
  3. merma.py           reglas fijas: tolerable ≤ 0.5 % · operativa +0.2 pp · fuga sin ventas
  4. modelo.redactar    redacta solo con esos datos (prompts/redactar.md)
  5. verificacion.py    cada cifra debe estar en los datos; si no, se responde la plantilla
```

Consultas: `ventas`, `tanques`, `merma`, `envios_sunat`, `precios` (pronóstico de la próxima lista de Petroperú y alertas de
precios; lee `/api/v1/precios/panorama`, y con `IA_CENTRO_URL` lo pide al centro, sin exigir sede; siempre responde con plantilla) y, para el administrador, las del personal.

Si el modelo no está disponible, el asistente sigue respondiendo con las plantillas (mismos datos).

## Probar

```bash
cd ia && python -m venv .venv && source .venv/bin/activate && pip install -r requirements.txt
python -m unittest discover -s pruebas -t .
API_URL=http://localhost:8081 uvicorn asistente.app:app --port 8099
```
