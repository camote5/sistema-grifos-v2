"""
Utilidades de prueba: simulan la API para que las pruebas del panel no la necesiten corriendo.

respuesta_api(200, {...}) arma una respuesta falsa de requests; con_sesion(client, "ADMIN")
inicia sesión en el panel con un login simulado.
"""
import json
from unittest.mock import MagicMock, patch

from django.test import Client


def respuesta_api(estado: int, cuerpo: dict | list | None = None) -> MagicMock:
    respuesta = MagicMock()
    respuesta.status_code = estado
    respuesta.content = json.dumps(cuerpo).encode() if cuerpo is not None else b""
    respuesta.json.return_value = cuerpo
    return respuesta


def login_correcto(rol: str = "ADMIN", username: str = "prueba.admin") -> MagicMock:
    return respuesta_api(200, {
        "token": f"token-de-{username}", "tipo": "Bearer", "expiraEnSegundos": 28800,
        "usuario": {"id": 1, "username": username, "email": None, "rol": rol, "activo": True},
    })


def con_sesion(client: Client, rol: str = "ADMIN") -> None:
    """Inicia sesión en el panel con el rol indicado, simulando la respuesta de la API."""
    with patch("acceso.cliente_api.requests.request", return_value=login_correcto(rol, f"prueba.{rol.lower()}")):
        client.post("/acceso/", {"username": f"prueba.{rol.lower()}", "password": "clave-segura-123"})
