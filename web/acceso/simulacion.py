"""
Utilidades de prueba: simulan la API para que las pruebas del panel no la necesiten corriendo.

respuesta_api(200, {...}) arma una respuesta falsa de requests; con_sesion(client, "ADMIN")
inicia sesión en el panel con un login simulado; ApiSimulada responde según método y ruta y
guarda lo que se le envió.
"""
import json
from unittest.mock import MagicMock, patch

from django.conf import settings
from django.test import Client


def _a_json(cuerpo) -> bytes:
    """
    JSON como lo escribe la API: los Decimal como números con sus decimales exactos (16.90, no
    16.9 ni "16.90"). json.dumps no lo hace solo, así que se marcan y se reemplazan.
    """
    import re
    from decimal import Decimal

    def marcar(valor):
        if isinstance(valor, Decimal):
            return f"@@{valor}@@"
        return str(valor)

    texto = json.dumps(cuerpo, default=marcar)
    return re.sub(r'"@@(-?[0-9.E+-]+)@@"', r"\1", texto).encode()


def respuesta_api(estado: int, cuerpo: dict | list | None = None) -> MagicMock:
    respuesta = MagicMock()
    respuesta.status_code = estado
    respuesta.content = _a_json(cuerpo) if cuerpo is not None else b""
    # Como requests: lee el contenido; con parse_float=Decimal los montos llegan como en la API real.
    respuesta.json.side_effect = lambda **opciones: json.loads(respuesta.content, **opciones)
    return respuesta


TERMINAL = {"id": 7, "codigo": "P1", "nombre": "Playa isla 1", "estacionId": 1, "estacionCodigo": "E01",
            "estacionNombre": "Los Olivos", "islaId": 1, "islaCodigo": "I1", "sesionId": 99}
ESTACIONES = [{"id": 1, "codigo": "E01", "nombre": "Los Olivos", "direccion": "Av. 1", "codigoSunat": "0000",
               "activo": True, "bloqueada": False, "bloqueoMotivo": None, "bloqueadaEn": None}]


def login_correcto(rol: str = "ADMIN", username: str = "prueba.admin", terminal: dict | None = None) -> MagicMock:
    return respuesta_api(200, {
        "token": f"token-de-{username}", "tipo": "Bearer", "expiraEnSegundos": 28800,
        "usuario": {"id": 1, "username": username, "nombre": "Rosa Quispe", "email": None, "rol": rol,
                    "activo": True},
        "terminal": terminal,
    })


class ApiSimulada:
    """Responde según (método, ruta); lo no previsto devuelve por_defecto. Guarda cada llamada."""

    def __init__(self, respuestas: dict | None = None, por_defecto: dict | list | None = None):
        self.respuestas = respuestas or {}
        self.por_defecto = por_defecto if por_defecto is not None else []
        self.llamadas = []

    def __call__(self, metodo, url, **kwargs):
        ruta = url.removeprefix(settings.API_BASE_URL)
        self.llamadas.append((metodo, ruta, kwargs.get("json"), kwargs.get("params")))
        return self.respuestas.get((metodo, ruta)) or respuesta_api(200, self.por_defecto)

    def enviado(self, metodo: str, ruta: str):
        """El cuerpo JSON de la primera llamada a (método, ruta), o "no se llamó"."""
        return next((cuerpo for m, r, cuerpo, _ in self.llamadas if (m, r) == (metodo, ruta)), "no se llamó")

    def llamado(self, metodo: str, ruta: str) -> bool:
        return any((m, r) == (metodo, ruta) for m, r, _, _ in self.llamadas)

    def parametros(self, metodo: str, ruta: str):
        return next((p for m, r, _, p in self.llamadas if (m, r) == (metodo, ruta)), "no se llamó")


def con_sesion(client: Client, rol: str = "ADMIN", en_terminal: bool | None = None) -> None:
    """
    Inicia sesión en el panel con el rol indicado, simulando la respuesta de la API. El operador
    entra desde una terminal (en_terminal por defecto es True para él).
    """
    client.cookies.pop(settings.SESSION_COOKIE_NAME, None)  # parte sin sesión, aunque hubiera otra
    terminal = TERMINAL if (rol == "OPERADOR" if en_terminal is None else en_terminal) else None
    api = ApiSimulada({("POST", "/api/v1/auth/login"): login_correcto(rol, f"prueba.{rol.lower()}", terminal),
                       ("GET", "/api/v1/estaciones"): respuesta_api(200, ESTACIONES)})
    with patch("acceso.cliente_api.requests.request", api):
        client.post("/acceso/", {"username": f"prueba.{rol.lower()}", "password": "clave-segura-123"})
