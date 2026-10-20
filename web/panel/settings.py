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

INSTALLED_APPS = [
    "django.contrib.admin",
    "django.contrib.auth",
    "django.contrib.contenttypes",
    "django.contrib.sessions",
    "django.contrib.messages",
    "django.contrib.staticfiles",
    "tablero",
    "acceso",
    "inventario",
]

MIDDLEWARE = [
    "django.middleware.security.SecurityMiddleware",
    "django.contrib.sessions.middleware.SessionMiddleware",
    "django.middleware.common.CommonMiddleware",
    "django.middleware.csrf.CsrfViewMiddleware",
    "django.contrib.auth.middleware.AuthenticationMiddleware",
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
                "django.contrib.auth.context_processors.auth",
                "django.contrib.messages.context_processors.messages",
                "acceso.contexto.sesion",
            ],
        },
    },
]

WSGI_APPLICATION = "panel.wsgi.application"

# Misma base que la API. Valores por defecto: contenedor de datos/docker-compose.yml.
DATABASES = {
    "default": {
        "ENGINE": "django.db.backends.postgresql",
        "NAME": os.getenv("GRIFO_DB_NAME", "grifo_v2"),
        "USER": os.getenv("GRIFO_DB_USER", "grifo"),
        "PASSWORD": os.getenv("GRIFO_DB_PASSWORD", "grifo"),
        "HOST": os.getenv("GRIFO_DB_HOST", "localhost"),
        "PORT": os.getenv("GRIFO_DB_PORT", "5433"),
    }
}

AUTH_PASSWORD_VALIDATORS = [
    {"NAME": "django.contrib.auth.password_validation.UserAttributeSimilarityValidator"},
    {"NAME": "django.contrib.auth.password_validation.MinimumLengthValidator"},
    {"NAME": "django.contrib.auth.password_validation.CommonPasswordValidator"},
    {"NAME": "django.contrib.auth.password_validation.NumericPasswordValidator"},
]

LANGUAGE_CODE = "es-pe"
TIME_ZONE = "America/Lima"
USE_I18N = True
USE_TZ = True
FORMAT_MODULE_PATH = ["panel.formatos"]

STATIC_URL = "static/"
STATICFILES_DIRS = [BASE_DIR / "estaticos"] if (BASE_DIR / "estaticos").exists() else []
DEFAULT_AUTO_FIELD = "django.db.models.BigAutoField"

LOGIN_URL = "/acceso/"

# La sesión del panel guarda el token de la API, el usuario y el rol (GRIFO-20). Va en una
# cookie firmada e inaccesible desde JavaScript, porque la base es del modelo de datos/ y no
# tiene la tabla django_session: crearla sería tocar el modelo desde Django.
SESSION_ENGINE = "django.contrib.sessions.backends.signed_cookies"
SESSION_COOKIE_HTTPONLY = True
SESSION_COOKIE_SAMESITE = "Lax"
SESSION_COOKIE_SECURE = not DEBUG
CSRF_COOKIE_SECURE = not DEBUG
MESSAGE_STORAGE = "django.contrib.messages.storage.cookie.CookieStorage"

# Las pruebas leen la base compartida de datos/, no una base creada por Django.
TEST_RUNNER = "panel.runner_pruebas.BaseCompartidaRunner"
