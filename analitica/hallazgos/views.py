"""
GET /analitica/v1/hallazgos (docs/v2/backend.md 4.27): los patrones de caja de los últimos 30 días contra los 30
anteriores y las ventas iguales seguidas de los últimos 7 días. Llevan nombres de personas: solo el administrador y
el dueño. Solo describe; avisar o no es del asistente.
"""
from datetime import date, datetime, timedelta
from zoneinfo import ZoneInfo

from django.conf import settings
from rest_framework.decorators import api_view, permission_classes
from rest_framework.response import Response

from nucleo.errores import ReglaDeNegocio
from nucleo.permisos import PuedeLeerHallazgos

from . import calculo, consultas, duplicadas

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
    estacion = _estacion(request)
    cierres = consultas.cierres(estacion, hasta - timedelta(days=2 * u.dias - 1), hasta)
    d = settings.HALLAZGOS_DUPLICADAS
    ventas = consultas.ventas_para_duplicadas(estacion, hasta - timedelta(days=d.dias - 1), hasta)
    # La ventana de las duplicadas es la suya (7 días); lo más grave primero y los reconocimientos al final.
    todos = calculo.de_caja(cierres, hasta, u) + duplicadas.de_ventas(ventas, hasta, d)
    return Response(sorted(todos, key=lambda h: -h["gravedad"]))
