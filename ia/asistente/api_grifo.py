"""
Cliente de la API del grifo. Usa el token de quien pregunta: el asistente ve exactamente lo que ese
usuario puede ver, y no guarda credenciales propias. La IA nunca lee la base de datos.
"""
from decimal import Decimal

import httpx

from . import config


class ErrorApi(Exception):
    def __init__(self, estado: int, detalle: str):
        super().__init__(detalle)
        self.estado = estado


class ClienteGrifo:
    def __init__(self, token: str, base: str | None = None, transporte: httpx.BaseTransport | None = None):
        self._token = token
        self._transporte = transporte
        self._http = httpx.Client(base_url=base or config.API_URL, timeout=config.TIEMPO_API, transport=transporte,
                                  headers={"Authorization": f"Bearer {token}"})

    def con_base(self, base: str, tiempo: float | None = None) -> "ClienteGrifo":
        """Otro cliente con el mismo token (y transporte) pero contra otra URL base y, si se indica, otra espera."""
        otro = ClienteGrifo(self._token, base, self._transporte)
        if tiempo is not None:
            otro._http.timeout = httpx.Timeout(tiempo)
        return otro

    def get(self, ruta: str, **params):
        try:
            respuesta = self._http.get(ruta, params={k: v for k, v in params.items() if v is not None})
        except httpx.HTTPError as error:
            raise ErrorApi(503, "No se pudo conectar con la API del grifo") from error
        if respuesta.status_code >= 400:
            try:
                detalle = respuesta.json().get("detail") or respuesta.reason_phrase
            except ValueError:
                detalle = respuesta.reason_phrase
            raise ErrorApi(respuesta.status_code, detalle)
        # Montos y volúmenes como Decimal: nunca float.
        return respuesta.json(parse_float=Decimal)

    def cerrar(self) -> None:
        self._http.close()
