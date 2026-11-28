# Asistente de IA (codigo/ia). Habla con la API por la red interna y con Ollama, que corre en este equipo.
FROM python:3.14-slim
ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1 TZ=America/Lima
RUN useradd --system --uid 10001 --no-create-home grifo
# El historial de conversaciones vive en un volumen montado aquí: nace con este dueño para que el servicio pueda escribir.
RUN mkdir /datos && chown grifo /datos
WORKDIR /app
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt
COPY asistente/ asistente/
USER grifo
EXPOSE 8000
HEALTHCHECK --interval=15s --timeout=5s --start-period=15s --retries=5 \
    CMD python -c "import urllib.request; urllib.request.urlopen('http://127.0.0.1:8000/api/v1/asistente/salud', timeout=4)" || exit 1
CMD ["uvicorn", "asistente.app:app", "--host", "0.0.0.0", "--port", "8000", "--workers", "2", "--no-server-header"]
