# Analítica (Django + DRF, solo lectura) con gunicorn. Contexto: codigo/analitica.
FROM python:3.14-slim
ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    TZ=America/Lima \
    DJANGO_SETTINGS_MODULE=analitica.settings
RUN useradd --system --uid 10001 --no-create-home grifo
WORKDIR /app
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt gunicorn==23.0.0
# Sin las pruebas: la imagen solo sirve la API.
COPY manage.py .
COPY analitica/ analitica/
COPY nucleo/ nucleo/
COPY reportes/ reportes/
COPY pronostico/ pronostico/
COPY hallazgos/ hallazgos/
RUN rm -rf nucleo/pruebas nucleo/tests.py reportes/tests.py pronostico/tests.py hallazgos/tests.py analitica/settings_pruebas.py
USER grifo
EXPOSE 8000
HEALTHCHECK --interval=15s --timeout=5s --start-period=20s --retries=5 \
    CMD python -c "import urllib.request; urllib.request.urlopen('http://127.0.0.1:8000/analitica/salud', timeout=4)" || exit 1
CMD ["gunicorn", "analitica.wsgi:application", "--bind", "0.0.0.0:8000", "--workers", "3", \
     "--timeout", "30", "--access-logfile", "-", "--forwarded-allow-ips", "*"]
