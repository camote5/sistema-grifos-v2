"""Vistas mínimas del panel (GRIFO-14): inicio y comprobación de salud.

El inicio pide sesión desde GRIFO-20; la salud sigue pública para el monitoreo.
"""
from django.conf import settings
from django.db import connection
from django.http import JsonResponse
from django.shortcuts import render

from acceso.decoradores import requiere_sesion

from .models import Rol, Turno


def _contar_tablas() -> int:
    """Tablas del negocio en la base (excluye el historial de Flyway)."""
    with connection.cursor() as cursor:
        cursor.execute(
            "select count(*) from information_schema.tables "
            "where table_schema = 'public' and table_name not like 'flyway%'"
        )
        return cursor.fetchone()[0]


@requiere_sesion
def inicio(request):
    """Pantalla de arranque: confirma que el panel ve la base y la API."""
    contexto = {
        "tablas": _contar_tablas(),
        "roles": list(Rol.objects.all()),
        "turnos": list(Turno.objects.all()),
        "api_base_url": settings.API_BASE_URL,
    }
    return render(request, "tablero/inicio.html", contexto)


def salud(request):
    """Equivalente a /api/salud de la API, para el panel."""
    try:
        return JsonResponse(
            {
                "estado": "OK",
                "aplicacion": "grifo-panel",
                "baseDeDatos": connection.vendor,
                "tablas": _contar_tablas(),
                "apiBaseUrl": settings.API_BASE_URL,
            }
        )
    except Exception as error:  # la base no responde
        return JsonResponse(
            {"estado": "SIN_BASE_DE_DATOS", "detalle": str(error)}, status=503
        )
