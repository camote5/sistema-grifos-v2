"""
La solicitud de activación de este navegador (V14, docs/v2/backend.md 4.1).

Al pedir ser terminal, la API entrega un secreto: solo este navegador podrá canjear el código que
dé el administrador. Se guarda, con el número de solicitud, en una cookie firmada y HttpOnly que
dura un día (la solicitud vence antes).
"""
from django.conf import settings
from django.core import signing
from django.http import HttpRequest, HttpResponse

COOKIE = "grifo_solicitud"
SAL = "grifo.solicitud"
UN_DIA = 24 * 3600


def leer(request: HttpRequest) -> dict | None:
    """{"solicitudId", "secreto"} o None si este navegador no tiene una solicitud."""
    valor = request.COOKIES.get(COOKIE)
    if not valor:
        return None
    try:
        return signing.loads(valor, salt=SAL)
    except signing.BadSignature:
        return None


def guardar(response: HttpResponse, solicitud: dict) -> None:
    """solicitud es la respuesta de POST /api/v1/activacion/solicitudes."""
    datos = {"solicitudId": solicitud["solicitudId"], "secreto": solicitud["secreto"]}
    response.set_cookie(COOKIE, signing.dumps(datos, salt=SAL), max_age=UN_DIA, httponly=True,
                        secure=settings.TERMINAL_COOKIE_SECURE, samesite="Lax")


def borrar(response: HttpResponse) -> None:
    response.delete_cookie(COOKIE, samesite="Lax")
