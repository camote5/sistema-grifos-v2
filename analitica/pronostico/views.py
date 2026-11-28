"""
GET /analitica/v1/pronostico/consumo?estacionId=&dias= — cuánto se espera que salga de cada tanque en los próximos
días, con el método usado y su error medido. Mismos roles que los reportes. No dice cuándo se acaba un tanque: eso
necesita el stock, que es de Spring; lo junta el asistente.

GET /analitica/v1/pronostico/tanques?estacionId= — solo en el centro: el stock y el mínimo de cada tanque según la
copia que envió su sede, para que el asistente del centro diga cuándo se acaba cada tanque de toda la empresa.
"""
from datetime import datetime, timedelta
from decimal import Decimal
from zoneinfo import ZoneInfo

from rest_framework.decorators import api_view
from rest_framework.response import Response

from django.conf import settings

from nucleo.errores import NoEncontrado, ReglaDeNegocio

from . import consumo, modelo

LIMA = ZoneInfo(consumo.ZONA)
DIAS_POR_DEFECTO, DIAS_MAXIMO = 14, 30
MILESIMA = Decimal("0.001")


def _entero(request, nombre: str, defecto: int | None, maximo: int, minimo: int = 1) -> int | None:
    valor = request.query_params.get(nombre)
    if valor is None or valor == "":
        return defecto
    if not (valor.isascii() and valor.isdigit()) or not minimo <= int(valor) <= maximo:
        raise ReglaDeNegocio(f"«{nombre}» debe ser un número entre {minimo} y {maximo}")
    return int(valor)


@api_view(["GET"])
def de_consumo(request):
    estacion_id = _entero(request, "estacionId", None, 32767)
    dias = _entero(request, "dias", DIAS_POR_DEFECTO, DIAS_MAXIMO)
    hoy = datetime.now(LIMA).date()
    historia = consumo.diario(estacion_id, hoy - timedelta(days=1))
    de_hoy = consumo.de_hoy(estacion_id, hoy)
    respuesta = []
    for tanque in consumo.tanques(estacion_id):
        serie = historia.get(tanque["id"], [])
        p = modelo.pronosticar_con_cache(tanque["id"], serie, dias)
        promedio = (sum((c for _, c in p.valores), Decimal(0)) / len(p.valores)).quantize(MILESIMA) if p.valores else None
        respuesta.append({
            "tanqueId": tanque["id"], "estacionId": tanque["estacion_id"], "tanque": tanque["codigo"],
            "unidad": tanque["unidad"], "diasDeHistoria": len(serie), "metodo": p.metodo, "promedioDiario": promedio,
            "consumoDeHoy": de_hoy.get(tanque["id"], Decimal("0")).quantize(MILESIMA),
            "consumo": [{"fecha": f.isoformat(), "cantidad": c} for f, c in p.valores],
            "error": None if p.error is None else {
                "diasEvaluados": p.error.dias,
                "errorMedio": min(p.error.arbol, p.error.promedio),
                "errorMedioDelArbol": p.error.arbol, "errorMedioDelPromedio": p.error.promedio,
                "errorPorcentual": p.error.porcentual}})
    return Response(respuesta)


@api_view(["GET"])
def de_tanques(request):
    if settings.GRIFO_JWT_EMISOR != settings.EMISOR_DEL_CENTRO:
        raise NoEncontrado("El stock de los tanques lo da la API de la sede")
    return Response(consumo.stock_de_la_copia(_entero(request, "estacionId", None, 32767)))
