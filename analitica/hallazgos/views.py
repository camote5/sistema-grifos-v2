"""
GET /analitica/v1/hallazgos (docs/v2/backend.md 4.27): los patrones de caja de los últimos 30 días contra los 30
anteriores. Llevan nombres de personas: solo el administrador y el dueño. Solo describe; avisar o no es del asistente.
"""
from datetime import date, datetime, timedelta
from zoneinfo import ZoneInfo

from django.conf import settings
from rest_framework.decorators import api_view, permission_classes
from rest_framework.response import Response

from nucleo.errores import ReglaDeNegocio
from nucleo.permisos import PuedeLeerHallazgos

from . import calculo, consultas

LIMA = ZoneInfo("America/Lima")


def _estacion(request) -> int | None:
    valor = request.query_params.get("estacionId")
    if valor is None or valor == "":
        return None
    if not (valor.isascii() and valor.isdigit()) or int(valor) > 32767:
        raise ReglaDeNegocio("La estación debe ser un número")
    return int(valor)


def _hasta(request) -> date:
    valor = request.query_params.get("hasta")
    hoy = datetime.now(LIMA).date()
    if valor is None or valor == "":
        return hoy
    try:
        fecha = date.fromisoformat(valor)
    except ValueError:
        raise ReglaDeNegocio("«hasta» debe ser una fecha AAAA-MM-DD") from None
    if fecha > hoy:
        raise ReglaDeNegocio("«hasta» no puede ser una fecha futura")
    return fecha


@api_view(["GET"])
@permission_classes([PuedeLeerHallazgos])
def lista(request):
    u = settings.HALLAZGOS
    hasta = _hasta(request)
    cierres = consultas.cierres(_estacion(request), hasta - timedelta(days=2 * u.dias - 1), hasta)
    return Response(calculo.de_caja(cierres, hasta, u))
