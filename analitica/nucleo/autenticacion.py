"""
Verificación de los tokens que emite Spring (RS256, docs/v2/backend.md 4.16). La analítica no fabrica
tokens: solo tiene la llave pública, que toma de la JWKS de Spring. Como Spring, exige además que el
usuario siga activo.
"""
from dataclasses import dataclass

import jwt
from django.conf import settings
from django.db import connection
from rest_framework import exceptions
from rest_framework.authentication import BaseAuthentication, get_authorization_header

_clientes: dict[str, jwt.PyJWKClient] = {}


def _cliente_jwks() -> jwt.PyJWKClient:
    url = settings.GRIFO_JWKS_URL
    if url not in _clientes:
        _clientes[url] = jwt.PyJWKClient(url, cache_keys=True, lifespan=300, timeout=5)
    return _clientes[url]


@dataclass(frozen=True)
class UsuarioDeToken:
    id: int
    username: str
    rol: str
    pendiente: bool
    is_authenticated: bool = True


class TokenDeSpring(BaseAuthentication):

    def authenticate(self, request):
        partes = get_authorization_header(request).split()
        if not partes or partes[0].lower() != b"bearer":
            return None
        if len(partes) != 2:
            raise exceptions.AuthenticationFailed("El token no es válido")
        token = partes[1].decode("ascii", errors="replace")
        try:
            llave = _cliente_jwks().get_signing_key_from_jwt(token)
        except jwt.PyJWKClientConnectionError as error:
            raise exceptions.APIException("No se pudo verificar el token; intenta en unos minutos") from error
        except jwt.PyJWTError as error:
            raise exceptions.AuthenticationFailed("El token no es válido") from error
        try:
            datos = jwt.decode(token, llave.key, algorithms=["RS256"], issuer=settings.GRIFO_JWT_EMISOR, leeway=60,
                               options={"require": ["exp", "iat", "sub", "iss"]})
        except jwt.PyJWTError as error:
            raise exceptions.AuthenticationFailed("El token no es válido o venció") from error
        # En una sede el usuario es de su base («uid»). En el centro es el dueño («did»), cuya cuenta está en ms-central.
        del_centro = settings.GRIFO_JWT_EMISOR == settings.EMISOR_DEL_CENTRO
        uid = datos.get("did" if del_centro else "uid")
        if not isinstance(uid, int):
            raise exceptions.AuthenticationFailed("El token no es válido")
        with connection.cursor() as cursor:
            cursor.execute("SELECT activo FROM analitica.dueno WHERE id = %s" if del_centro
                           else "SELECT activo FROM analitica.usuario WHERE id = %s", [uid])
            fila = cursor.fetchone()
        if not fila or not fila[0]:
            raise exceptions.AuthenticationFailed("La cuenta está desactivada")
        usuario = UsuarioDeToken(uid, datos["sub"], str(datos.get("rol", "")), datos.get("pendiente") is True)
        return usuario, None

    def authenticate_header(self, request):
        return "Bearer"
