"""
Los reportes diario, semanal y mensual (docs/v2/backend.md 4.16): la misma respuesta que
GET /api/v1/reportes/* de Spring, sin la sección inventario. Solo GET; estacionId opcional (sin él,
toda la empresa).
"""
from rest_framework.decorators import api_view
from rest_framework.response import Response

from nucleo.errores import ReglaDeNegocio

from . import consultas
from .periodo import Periodo


def _estacion(request) -> int | None:
    valor = request.query_params.get("estacionId")
    if valor is None or valor == "":
        return None
    if not valor.isdigit() or int(valor) > 32767:
        raise ReglaDeNegocio("La estación debe ser un número")
    return int(valor)


@api_view(["GET"])
def diario(request):
    return Response(consultas.generar(Periodo.diario(request.query_params.get("fecha")), _estacion(request)))


@api_view(["GET"])
def semanal(request):
    return Response(consultas.generar(Periodo.semanal(request.query_params.get("semana")), _estacion(request)))


@api_view(["GET"])
def mensual(request):
    return Response(consultas.generar(Periodo.mensual(request.query_params.get("mes")), _estacion(request)))


@api_view(["GET"])
def estaciones(request):
    """
    Las estaciones de las que se puede pedir un reporte (su id va en estacionId). En una sede es la suya; en el
    centro, una por sede.
    """
    return Response(consultas.estaciones())
