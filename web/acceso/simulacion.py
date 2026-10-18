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


def respuesta_api(estado: int, cuerpo: dict | list | None = None) -> MagicMock:
    respuesta = MagicMock()
    respuesta.status_code = estado
    respuesta.content = json.dumps(cuerpo, default=str).encode() if cuerpo is not None else b""
    respuesta.json.return_value = cuerpo
    return respuesta


def login_correcto(rol: str = "ADMIN", username: str = "prueba.admin") -> MagicMock:
    return respuesta_api(200, {
        "token": f"token-de-{username}", "tipo": "Bearer", "expiraEnSegundos": 28800,
        "usuario": {"id": 1, "username": username, "email": None, "rol": rol, "activo": True},
    })


class ApiSimulada:
    """Responde según (método, ruta); lo no previsto devuelve por_defecto. Guarda cada llamada."""

    def __init__(self, respuestas: dict | None = None, por_defecto: dict | list | None = None):
        self.respuestas = respuestas or {}
        self.por_defecto = por_defecto if por_defecto is not None else []
        self.llamadas = []

    def __call__(self, metodo, url, **kwargs):
        ruta = url.removeprefix("http://localhost:8080")
        self.llamadas.append((metodo, ruta, kwargs.get("json"), kwargs.get("params")))
        return self.respuestas.get((metodo, ruta)) or respuesta_api(200, self.por_defecto)

    def enviado(self, metodo: str, ruta: str):
        """El cuerpo JSON de la primera llamada a (método, ruta), o "no se llamó"."""
        return next((cuerpo for m, r, cuerpo, _ in self.llamadas if (m, r) == (metodo, ruta)), "no se llamó")

    def parametros(self, metodo: str, ruta: str):
        return next((p for m, r, _, p in self.llamadas if (m, r) == (metodo, ruta)), "no se llamó")


def con_sesion(client: Client, rol: str = "ADMIN") -> None:
    """Inicia sesión en el panel con el rol indicado, simulando la respuesta de la API."""
    client.cookies.pop(settings.SESSION_COOKIE_NAME, None)  # parte sin sesión, aunque hubiera otra
    with patch("acceso.cliente_api.requests.request", return_value=login_correcto(rol, f"prueba.{rol.lower()}")):
        client.post("/acceso/", {"username": f"prueba.{rol.lower()}", "password": "clave-segura-123"})
