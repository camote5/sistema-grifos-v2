"""
A qué modelo de lenguaje se le habla. Sin nube configurada, el modelo local (Ollama), como siempre. Con
IA_NUBE_URL, IA_NUBE_CLAVE e IA_NUBE_MODELO definidos, primero un proveedor compatible con la API de OpenAI (Groq u
otro) y, si no responde algo útil, el local de respaldo.

Con la nube, la pregunta y los datos con que se redacta salen a un tercero. La clave llega solo por variable de
entorno y nunca se registra; tampoco el texto de la pregunta.
"""
import json
import logging
from dataclasses import dataclass

import httpx

from . import config

registro = logging.getLogger("asistente")


class ModeloNoDisponible(Exception):
    pass


@dataclass(frozen=True)
class Respuesta:
    texto: str
    modelo: str  # el modelo que respondió: llega a quien pregunta, para que sepa de dónde salió la redacción


def descripcion() -> dict:
    """El modelo principal y su respaldo, para /salud."""
    if config.nube_activa():
        return {"principal": config.NUBE_MODELO, "respaldo": config.MODELO}
    return {"principal": config.MODELO, "respaldo": None}


def conversar(sistema: str, usuario: str, formato: dict | None = None, *,
              transporte: httpx.BaseTransport | None = None) -> Respuesta:
    """La respuesta del primer modelo que conteste algo útil: la nube si está configurada, luego el local."""
    if config.nube_activa():
        try:
            return Respuesta(_nube(sistema, usuario, formato, transporte), config.NUBE_MODELO)
        except ModeloNoDisponible as motivo:
            # el motivo es un estado HTTP o un tipo de error: nunca la clave ni la pregunta
            registro.warning("el modelo en la nube no respondió (%s): paso al local", motivo)
    return Respuesta(_ollama(sistema, usuario, formato, transporte), config.MODELO)


def _ollama(sistema: str, usuario: str, formato: dict | None, transporte: httpx.BaseTransport | None) -> str:
    cuerpo = {"model": config.MODELO, "stream": False, "think": False, "keep_alive": "30m",
              "options": {"temperature": 0, "num_ctx": 8192},
              "messages": [{"role": "system", "content": sistema}, {"role": "user", "content": usuario}]}
    if formato:
        cuerpo["format"] = formato
    try:
        with httpx.Client(timeout=config.TIEMPO_MODELO, transport=transporte) as http:
            r = http.post(f"{config.OLLAMA_URL}/api/chat", json=cuerpo)
            r.raise_for_status()
            texto = (r.json().get("message") or {}).get("content")
    except (httpx.HTTPError, ValueError, AttributeError) as error:
        raise ModeloNoDisponible(_motivo(error)) from error
    if not isinstance(texto, str) or not texto.strip():
        raise ModeloNoDisponible("respuesta vacía del modelo local")
    return texto.strip()


def _nube(sistema: str, usuario: str, formato: dict | None, transporte: httpx.BaseTransport | None) -> str:
    cuerpo = {"model": config.NUBE_MODELO, "temperature": 0,
              "messages": [{"role": "system", "content": sistema}, {"role": "user", "content": usuario}]}
    if formato:
        cuerpo["response_format"] = {"type": "json_schema", "json_schema": {"name": "eleccion", "schema": formato}}
    try:
        with httpx.Client(timeout=config.NUBE_TIEMPO, transport=transporte,
                          headers={"Authorization": f"Bearer {config.NUBE_CLAVE}"}) as http:
            r = http.post(f"{config.NUBE_URL}/chat/completions", json=cuerpo)
            if r.status_code == 400 and formato:
                # No todos los modelos admiten un esquema: se pide JSON simple y el esquema va en las instrucciones.
                # Lo que devuelva se valida igual al elegir.
                cuerpo["response_format"] = {"type": "json_object"}
                cuerpo["messages"][0] = {"role": "system", "content": sistema + "\n\nResponde solo con un objeto JSON "
                                         "que cumpla este esquema: " + json.dumps(formato, ensure_ascii=False)}
                r = http.post(f"{config.NUBE_URL}/chat/completions", json=cuerpo)
            if r.status_code >= 400:
                raise ModeloNoDisponible(f"estado {r.status_code}")
            texto = r.json()["choices"][0]["message"]["content"]
    except (httpx.HTTPError, ValueError, KeyError, IndexError, TypeError) as error:
        raise ModeloNoDisponible(_motivo(error)) from error
    if not isinstance(texto, str) or not texto.strip():
        raise ModeloNoDisponible("respuesta vacía")
    return texto.strip()


def _motivo(error: Exception) -> str:
    """Por qué falló, sin el contenido de la petición ni de la respuesta (pueden traer la clave o la pregunta)."""
    if isinstance(error, httpx.HTTPStatusError):
        return f"estado {error.response.status_code}"
    if isinstance(error, httpx.TimeoutException):
        return "tiempo agotado"
    if isinstance(error, httpx.HTTPError):
        return "sin conexión"
    return "respuesta con otro formato"
