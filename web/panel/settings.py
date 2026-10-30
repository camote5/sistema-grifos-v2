"""
Configuración del panel administrativo (GRIFO-14).

El panel NO define el modelo de datos: las tablas las crea la migración de
datos/migraciones (GRIFO-12) y aquí se leen con managed = False.
"""
import os
from pathlib import Path

from dotenv import load_dotenv

BASE_DIR = Path(__file__).resolve().parent.parent
load_dotenv(BASE_DIR / ".env")

SECRET_KEY = os.getenv("GRIFO_SECRET_KEY", "clave-solo-para-desarrollo-no-usar-en-produccion")
DEBUG = os.getenv("GRIFO_DEBUG", "true").lower() == "true"
ALLOWED_HOSTS = os.getenv("GRIFO_ALLOWED_HOSTS", "localhost,127.0.0.1").split(",")

# URL de la API de Spring Boot (api/). El panel pide los datos ahí, no calcula reglas.
API_BASE_URL = os.getenv("API_BASE_URL", "http://localhost:8081")
# Servicio del asistente de IA (ia/): en desarrollo en el 8099 (ia/README.md); en el despliegue, http://ia:8000.
IA_URL = os.getenv("IA_URL", "http://localhost:8099")
# Dónde abre el navegador los avisos en vivo de la API (docs/v2/backend.md 4.2). Vacío: el mismo
# dominio del panel (nginx los lleva a la API). En desarrollo: http://localhost:8081, y en la API
# GRIFO_AVISOS_ORIGENES=http://localhost:8000.
API_EVENTOS_URL = os.getenv("GRIFO_API_EVENTOS_URL", "")

# El panel no tiene base de datos propia ni lee la del negocio: todo pasa por la API
# (docs/v2/backend.md, decisión "solo la API escribe y lee el dominio"). Por eso no hay
# django.contrib.auth, admin ni contenttypes.
INSTALLED_APPS = [
    "django.contrib.sessions",
    "django.contrib.messages",
    "django.contrib.staticfiles",
    "acceso",
    "playa",
    "tablero",
    "inventario",
    "personal",
    "configuracion",
]

MIDDLEWARE = [
    "django.middleware.security.SecurityMiddleware",
    "django.contrib.sessions.middleware.SessionMiddleware",
    # Enlace del administrador o de las terminales (V14): rutas y sesión por canal.
    "acceso.canal.CanalMiddleware",
    "django.middleware.common.CommonMiddleware",
    "django.middleware.csrf.CsrfViewMiddleware",
    "django.contrib.messages.middleware.MessageMiddleware",
    "django.middleware.clickjacking.XFrameOptionsMiddleware",
]

ROOT_URLCONF = "panel.urls"

TEMPLATES = [
    {
        "BACKEND": "django.template.backends.django.DjangoTemplates",
        "DIRS": [BASE_DIR / "plantillas"],
        "APP_DIRS": True,
        "OPTIONS": {
            "context_processors": [
                "django.template.context_processors.request",
                "django.contrib.messages.context_processors.messages",
                "acceso.contexto.sesion",
            ],
        },
    },
]

WSGI_APPLICATION = "panel.wsgi.application"

# Sin base de datos: el panel es un cliente de la API.
DATABASES = {}

LANGUAGE_CODE = "es-pe"
TIME_ZONE = "America/Lima"
USE_I18N = True
USE_TZ = True
FORMAT_MODULE_PATH = ["panel.formatos"]

STATIC_URL = "static/"
STATICFILES_DIRS = [BASE_DIR / "estaticos"] if (BASE_DIR / "estaticos").exists() else []

LOGIN_URL = "/acceso/"

# La sesión del panel guarda el token de la API, el usuario, su rol y su terminal. Va en una
# cookie firmada e inaccesible desde JavaScript: el panel no tiene base de datos.
SESSION_ENGINE = "django.contrib.sessions.backends.signed_cookies"
SESSION_COOKIE_HTTPONLY = True
SESSION_COOKIE_SAMESITE = "Lax"
SESSION_COOKIE_SECURE = not DEBUG
CSRF_COOKIE_SECURE = not DEBUG
MESSAGE_STORAGE = "django.contrib.messages.storage.cookie.CookieStorage"

# Sin base de datos, las pruebas no crean una (panel/runner_pruebas.py).
TEST_RUNNER = "panel.runner_pruebas.SinBaseRunner"

# Cookie con la credencial de la terminal (acceso/terminal_local.py): dura años, va firmada y
# JavaScript no la lee. La pone el administrador al activar el equipo.
TERMINAL_COOKIE = "grifo_terminal"
TERMINAL_COOKIE_SECURE = not DEBUG
