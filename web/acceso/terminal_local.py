"""
La terminal de este navegador (v2, docs/v2/backend.md 4.1).

Cuando el administrador activa el equipo, la API entrega una credencial secreta. Se guarda en
una cookie firmada que dura años y que JavaScript no puede leer; el panel la envía en cada inicio
de sesión para que la API sepa desde qué terminal entra el operador.
"""
from django.conf import settings
from django.core import signing
from django.http import HttpRequest, HttpResponse

SAL = "grifo.terminal"
CINCO_ANIOS = 5 * 365 * 24 * 3600


def leer(request: HttpRequest) -> dict | None:
    """{"credencial", "codigo", "nombre", "estacion", "isla"} o None si el equipo no está activado."""
    valor = request.COOKIES.get(settings.TERMINAL_COOKIE)
    if not valor:
        return None
    try:
        return signing.loads(valor, salt=SAL)
    except signing.BadSignature:
        return None


def guardar(response: HttpResponse, activacion: dict) -> None:
    """activacion es la respuesta de POST /api/v1/terminales/activar."""
    terminal = activacion["terminal"]
    datos = {
        "credencial": activacion["credencial"],
        "codigo": terminal["codigo"],
        "nombre": terminal["nombre"],
        "estacion": terminal["estacionCodigo"],
        "isla": terminal.get("islaCodigo"),
    }
    response.set_cookie(settings.TERMINAL_COOKIE, signing.dumps(datos, salt=SAL), max_age=CINCO_ANIOS,
                        httponly=True, secure=settings.TERMINAL_COOKIE_SECURE, samesite="Lax")


def borrar(response: HttpResponse) -> None:
    response.delete_cookie(settings.TERMINAL_COOKIE, samesite="Lax")
