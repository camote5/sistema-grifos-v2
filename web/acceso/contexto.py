"""Datos de la sesión disponibles en todas las plantillas (menú y cabecera)."""
from django.http import HttpRequest


def sesion(request: HttpRequest) -> dict:
    return {
        "sesion_usuario": request.session.get("username"),
        "sesion_rol": request.session.get("rol"),
        "es_admin": request.session.get("rol") == "ADMIN",
    }
