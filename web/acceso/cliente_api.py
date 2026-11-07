"""
Cliente de la API para todo el panel (GRIFO-20, v2).

Una sola función, llamar(), agrega el token de la sesión, pone timeout y traduce
las respuestas de error (RFC 9457) a excepciones. Los cliente_api.py de las demás
apps la reutilizan para sus rutas.
"""
from decimal import Decimal

import requests
from django.conf import settings
from django.http import HttpRequest

TIMEOUT = 5  # segundos: una llamada sin timeout puede colgar el panel entero


class ErrorApi(Exception):
    """La API respondió con un error. problema es el cuerpo RFC 9457."""

    def __init__(self, estado: int, problema: dict):
        super().__init__(problema.get("detail") or problema.get("title") or "Error de la API")
        self.estado = estado
        self.problema = problema

    @property
    def errores(self) -> dict:
        """Errores por campo de un 400 de validación: {"codigo": "El código es obligatorio"}."""
        return self.problema.get("errores") or {}


class ApiNoDisponible(Exception):
    """La API no respondió: está apagada, no hay red o tardó más que el timeout."""


def llamar(request: HttpRequest | None, metodo: str, ruta: str, **kwargs) -> dict | list:
    """Llama a la API con el token de la sesión (si hay) y devuelve el JSON de la respuesta."""
    cabeceras = {}
    token = request.session.get("token") if request is not None else None
    if token:
        cabeceras["Authorization"] = f"Bearer {token}"
    try:
        respuesta = requests.request(metodo, f"{settings.API_BASE_URL}{ruta}", headers=cabeceras,
                                     timeout=TIMEOUT, **kwargs)
    except requests.RequestException as error:
        raise ApiNoDisponible("No se pudo conectar con el servidor") from error
    if respuesta.status_code >= 400:
        try:
            problema = respuesta.json()
        except ValueError:
            problema = {"detail": "La API no respondió correctamente"}
        raise ErrorApi(respuesta.status_code, problema)
    # Los decimales de la API (precios, galones) se leen como Decimal, nunca como float.
    return respuesta.json(parse_float=Decimal) if respuesta.content else {}


def llamar_archivo(request: HttpRequest | None, metodo: str, ruta: str, **kwargs) -> tuple[bytes, dict]:
    """Como llamar, pero para una descarga: devuelve los bytes y las cabeceras (tipo y nombre del archivo)."""
    cabeceras = {}
    token = request.session.get("token") if request is not None else None
    if token:
        cabeceras["Authorization"] = f"Bearer {token}"
    try:
        respuesta = requests.request(metodo, f"{settings.API_BASE_URL}{ruta}", headers=cabeceras,
                                     timeout=TIMEOUT, **kwargs)
    except requests.RequestException as error:
        raise ApiNoDisponible("No se pudo conectar con el servidor") from error
    if respuesta.status_code >= 400:
        try:
            problema = respuesta.json()
        except ValueError:
            problema = {"detail": "La API no respondió correctamente"}
        raise ErrorApi(respuesta.status_code, problema)
    return respuesta.content, dict(respuesta.headers)


def iniciar_sesion(username: str, password: str, terminal: str | None = None) -> dict:
    """
    POST /api/v1/auth/login. Devuelve token, expiraEnSegundos, usuario (con su rol y nombre) y
    la terminal si se envió su credencial.
    """
    cuerpo = {"username": username, "password": password}
    if terminal:
        cuerpo["terminal"] = terminal
    return llamar(None, "POST", "/api/v1/auth/login", json=cuerpo)


def operadores_de_terminal(terminal: str) -> list:
    """POST /api/v1/auth/terminal/operadores: los operadores con PIN, [{usuarioId, nombre}]."""
    return llamar(None, "POST", "/api/v1/auth/terminal/operadores", json={"terminal": terminal})


def iniciar_sesion_pin(usuario_id: int, pin: str, terminal: str) -> dict:
    """POST /api/v1/auth/login-pin. Responde lo mismo que iniciar_sesion con terminal."""
    return llamar(None, "POST", "/api/v1/auth/login-pin",
                  json={"terminal": terminal, "usuarioId": usuario_id, "pin": pin})


def renovar(request: HttpRequest) -> dict:
    """POST /api/v1/auth/renovar: cambia el token pendiente por uno de trabajo, una vez aprobado."""
    return llamar(request, "POST", "/api/v1/auth/renovar")


def ticket_avisos(request: HttpRequest) -> str:
    """POST /api/v1/auth/eventos/ticket: ticket de un solo uso para abrir los avisos en vivo."""
    return llamar(request, "POST", "/api/v1/auth/eventos/ticket")["ticket"]


def solicitar_activacion(referencia: str) -> dict:
    """POST /api/v1/activacion/solicitudes: {solicitudId, secreto, venceEn}."""
    return llamar(None, "POST", "/api/v1/activacion/solicitudes", json={"referencia": referencia})


def canjear_activacion(solicitud_id: int, secreto: str, codigo: str) -> dict:
    """POST /api/v1/activacion/canje: {terminal, credencial}, como la activación de antes."""
    return llamar(None, "POST", "/api/v1/activacion/canje",
                  json={"solicitudId": solicitud_id, "secreto": secreto, "codigo": codigo})


def salir_con_token(token: str) -> None:
    """POST /api/v1/auth/salir con un token que no llegó a guardarse en la sesión del panel."""
    try:
        requests.request("POST", f"{settings.API_BASE_URL}/api/v1/auth/salir",
                         headers={"Authorization": f"Bearer {token}"}, timeout=TIMEOUT)
    except requests.RequestException:
        pass  # el token vence solo


def cerrar_sesion(request: HttpRequest) -> None:
    """POST /api/v1/auth/salir: la API registra la salida de la terminal."""
    llamar(request, "POST", "/api/v1/auth/salir")


def cambiar_clave(request: HttpRequest, actual: str, nueva: str) -> None:
    llamar(request, "POST", "/api/v1/auth/clave", json={"actual": actual, "nueva": nueva})


def estaciones(request: HttpRequest) -> list:
    return llamar(request, "GET", "/api/v1/estaciones", params={"soloActivas": "true"})
