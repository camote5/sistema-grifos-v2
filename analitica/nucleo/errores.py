"""
Errores con la forma RFC 9457 que usa Spring (title, status, detail, instance). Nunca salen trazas ni
detalles internos: lo inesperado responde 500 con un texto genérico y queda en el registro.
"""
import logging

from rest_framework import exceptions, status
from rest_framework.response import Response

log = logging.getLogger(__name__)


class ReglaDeNegocio(exceptions.APIException):
    """Un pedido bien formado que no se puede atender (periodo mal escrito, estación inactiva): 422."""

    status_code = status.HTTP_422_UNPROCESSABLE_ENTITY


class NoEncontrado(exceptions.NotFound):
    pass


TITULOS = {400: "Datos inválidos", 401: "No autenticado", 403: "Acceso denegado", 404: "No encontrado",
           405: "Método no permitido", 422: "Operación no permitida", 503: "Servicio no disponible"}


def problema(estado: int, detalle: str, instancia: str) -> Response:
    return Response({"type": "about:blank", "title": TITULOS.get(estado, "Error"), "status": estado,
                     "detail": detalle, "instance": instancia}, status=estado,
                    content_type="application/problem+json")


def manejar(error, contexto):
    request = contexto.get("request")
    instancia = request.path if request is not None else ""
    if isinstance(error, exceptions.NotAuthenticated):
        return problema(401, "Inicia sesión y envía el token en la cabecera Authorization", instancia)
    if isinstance(error, exceptions.AuthenticationFailed):
        return problema(401, str(error.detail), instancia)
    if isinstance(error, exceptions.PermissionDenied):
        return problema(403, "Tu rol no tiene permiso para esta operación", instancia)
    if isinstance(error, exceptions.MethodNotAllowed):
        return problema(405, "La analítica solo consulta", instancia)
    if isinstance(error, ReglaDeNegocio | exceptions.NotFound):
        return problema(error.status_code, str(error.detail), instancia)
    if isinstance(error, exceptions.APIException) and error.status_code == 500:
        return problema(503, str(error.detail), instancia)
    if isinstance(error, exceptions.APIException):
        return problema(error.status_code, str(error.detail), instancia)
    log.exception("Error inesperado en %s", instancia)
    return problema(500, "Ocurrió un error inesperado", instancia)
