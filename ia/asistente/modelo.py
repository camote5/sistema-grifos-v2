"""
El modelo local (Ollama) solo hace dos cosas: elegir la consulta y redactar con los datos dados.
Temperatura 0 y sin "thinking": respuestas repetibles. La elección sale en JSON con esquema fijo.
"""
import json
import re
from pathlib import Path

import httpx

from . import config
from .herramientas import HERRAMIENTAS, PERIODOS

PROMPTS = Path(__file__).parent / "prompts"
ESQUEMA_ELECCION = {
    "type": "object",
    "properties": {
        "herramienta": {"type": "string", "enum": [*HERRAMIENTAS, "fuera_de_alcance"]},
        "periodo": {"type": "string", "enum": list(PERIODOS)},
        "fecha": {"type": ["string", "null"]},
    },
    "required": ["herramienta", "periodo", "fecha"],
}


class ModeloNoDisponible(Exception):
    pass


def _chat(sistema: str, usuario: str, formato: dict | None = None) -> str:
    cuerpo = {"model": config.MODELO, "stream": False, "think": False, "keep_alive": "30m",
              "options": {"temperature": 0, "num_ctx": 8192},
              "messages": [{"role": "system", "content": sistema}, {"role": "user", "content": usuario}]}
    if formato:
        cuerpo["format"] = formato
    try:
        r = httpx.post(f"{config.OLLAMA_URL}/api/chat", json=cuerpo, timeout=config.TIEMPO_MODELO)
        r.raise_for_status()
    except httpx.HTTPError as error:
        raise ModeloNoDisponible(str(error)) from error
    return r.json()["message"]["content"].strip()


def elegir(pregunta: str) -> dict:
    """Qué consulta responde la pregunta. Si el modelo falla, se decide por palabras clave."""
    try:
        eleccion = json.loads(_chat((PROMPTS / "elegir.md").read_text(encoding="utf-8"), pregunta, ESQUEMA_ELECCION))
        if eleccion.get("herramienta") in (*HERRAMIENTAS, "fuera_de_alcance") and eleccion.get("periodo") in PERIODOS:
            return eleccion | {"por": "modelo"}
    except (ModeloNoDisponible, ValueError, KeyError):
        pass
    return elegir_por_palabras(pregunta)


def elegir_por_palabras(pregunta: str) -> dict:
    texto = pregunta.lower()
    if re.search(r"merma|p[eé]rdid|fuga|robo|hurto|evapora|anomal|descalibr|faltante", texto):
        herramienta = "merma"
    elif re.search(r"tanque|stock|nivel|queda|capacidad", texto):
        herramienta = "tanques"
    elif re.search(r"vend|venta|ingres|factur|cobr|gal[oó]n|recaud|operari|medio de pago", texto):
        herramienta = "ventas"
    else:
        herramienta = "fuera_de_alcance"
    periodo = ("ayer" if "ayer" in texto else "semana" if "semana" in texto else "mes" if re.search(r"\bmes\b", texto)
               else "hoy")
    return {"herramienta": herramienta, "periodo": periodo, "fecha": None, "por": "palabras"}


def redactar(pregunta: str, hechos: dict) -> str:
    datos = json.dumps(hechos, ensure_ascii=False, indent=1, default=str)
    return _chat((PROMPTS / "redactar.md").read_text(encoding="utf-8"), f"PREGUNTA: {pregunta}\n\nDATOS:\n{datos}")
