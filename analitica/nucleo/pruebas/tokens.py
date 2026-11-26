"""Tokens de prueba firmados como los de Spring (RS256, emisor grifo-api)."""
import time

import jwt

from . import base_temporal


def token(uid: int, username: str, rol: str, *, vence_en: int = 3600, llave=None, kid=None, **extra) -> str:
    entorno = base_temporal.ACTUAL
    ahora = int(time.time())
    datos = {"iss": "grifo-api", "sub": username, "iat": ahora, "exp": ahora + vence_en, "uid": uid, "rol": rol,
             **extra}
    return jwt.encode(datos, llave or entorno.llave_privada, algorithm="RS256",
                      headers={"kid": kid or entorno.kid})


def cabecera(uid: int, username: str, rol: str, **opciones) -> dict:
    return {"HTTP_AUTHORIZATION": "Bearer " + token(uid, username, rol, **opciones)}


def token_del_centro(did: int, username: str, rol: str = "DUENO", **opciones) -> str:
    """Como los firma ms-central: emisor grifo-central y el id del dueño en «did» (sin «uid»)."""
    entorno = base_temporal.ACTUAL
    ahora = int(time.time())
    datos = {"iss": "grifo-central", "sub": username, "iat": ahora, "exp": ahora + opciones.get("vence_en", 3600),
             "did": did, "rol": rol}
    return jwt.encode(datos, entorno.llave_privada, algorithm="RS256", headers={"kid": entorno.kid})
