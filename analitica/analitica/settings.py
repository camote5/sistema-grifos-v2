"""
Configuración del servicio de analítica (docs/v2/backend.md 4.16). Solo lee: consulta las vistas del
esquema analitica con un usuario de base de solo lectura y verifica los tokens que emite Spring.

Todo llega por variables de entorno y nada tiene valor por defecto que sirva fuera de las pruebas: si
falta una, el servicio no arranca (ImproperlyConfigured). DEBUG está apagado salvo que se pida.
"""
import os
from pathlib import Path

from django.core.exceptions import ImproperlyConfigured

BASE_DIR = Path(__file__).resolve().parent.parent


def obligatoria(nombre: str) -> str:
    valor = os.environ.get(nombre, "").strip()
    if not valor:
        raise ImproperlyConfigured(f"Falta la variable de entorno {nombre}")
    return valor


SECRET_KEY = obligatoria("GRIFO_ANALITICA_SECRET_KEY")
DEBUG = os.environ.get("GRIFO_ANALITICA_DEBUG", "false").lower() == "true"
ALLOWED_HOSTS = [h.strip() for h in obligatoria("GRIFO_ANALITICA_ALLOWED_HOSTS").split(",") if h.strip()]

# Sin admin, sesiones ni usuarios de Django: la identidad la da el token de Spring.
INSTALLED_APPS = ["rest_framework", "nucleo", "reportes", "pronostico"]
MIDDLEWARE = ["django.middleware.security.SecurityMiddleware", "django.middleware.common.CommonMiddleware"]
ROOT_URLCONF = "analitica.urls"
WSGI_APPLICATION = "analitica.wsgi.application"
TEMPLATES = []

# Solo lectura en la propia conexión: aunque el usuario tuviera permisos de más, cada transacción
# nace de solo lectura, y una consulta que pase de 15 s se corta para no cargar la base.
DATABASES = {
    "default": {
        "ENGINE": "django.db.backends.postgresql",
        "NAME": obligatoria("GRIFO_ANALITICA_DB_NAME"),
        "HOST": obligatoria("GRIFO_ANALITICA_DB_HOST"),
        "PORT": os.environ.get("GRIFO_ANALITICA_DB_PORT", "5432"),
        "USER": obligatoria("GRIFO_ANALITICA_DB_USER"),
        "PASSWORD": obligatoria("GRIFO_ANALITICA_DB_PASSWORD"),
        "CONN_MAX_AGE": 60,
        "CONN_HEALTH_CHECKS": True,
        "OPTIONS": {
            "options": "-c default_transaction_read_only=on -c statement_timeout=15000 -c search_path=analitica",
            "sslmode": os.environ.get("GRIFO_ANALITICA_DB_SSLMODE", "prefer"),
        },
    }
}

# La llave pública de quien firma los tokens (RS256) y su emisor. En una sede: su API (grifo-api). En el centro
# (docs/v2/backend.md 4.22): ms-central, con GRIFO_JWT_EMISOR=grifo-central; entonces solo entra el dueño.
GRIFO_JWKS_URL = obligatoria("GRIFO_JWKS_URL")
GRIFO_JWT_EMISOR = os.environ.get("GRIFO_JWT_EMISOR", "").strip() or "grifo-api"
EMISOR_DEL_CENTRO = "grifo-central"

REST_FRAMEWORK = {
    "DEFAULT_AUTHENTICATION_CLASSES": ["nucleo.autenticacion.TokenDeSpring"],
    "DEFAULT_PERMISSION_CLASSES": ["nucleo.permisos.PuedeLeerReportes"],
    "DEFAULT_RENDERER_CLASSES": ["nucleo.renderizador.JsonExacto"],
    "DEFAULT_PARSER_CLASSES": ["rest_framework.parsers.JSONParser"],
    "EXCEPTION_HANDLER": "nucleo.errores.manejar",
    "UNAUTHENTICATED_USER": None,
}

LANGUAGE_CODE = "es-pe"
TIME_ZONE = "America/Lima"
USE_TZ = True
DEFAULT_AUTO_FIELD = "django.db.models.BigAutoField"

SECURE_CONTENT_TYPE_NOSNIFF = True
SECURE_PROXY_SSL_HEADER = ("HTTP_X_FORWARDED_PROTO", "https")

# Los registros nunca guardan la cabecera Authorization ni el cuerpo de las peticiones.
LOGGING = {
    "version": 1,
    "disable_existing_loggers": False,
    "handlers": {"consola": {"class": "logging.StreamHandler"}},
    "root": {"handlers": ["consola"], "level": "WARNING"},
}
