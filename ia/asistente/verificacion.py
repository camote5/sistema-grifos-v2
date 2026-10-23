"""
Ninguna cifra inventada llega al dueño: cada número de la respuesta del modelo debe estar en los
datos que salieron de la API (o en la pregunta). Si uno no está, la respuesta se descarta y se usa
la plantilla armada en código.
"""
import json
import re
from decimal import Decimal, InvalidOperation

NUMERO = re.compile(r"\d[\d,]*(?:\.\d+)?")


def numeros(texto: str) -> set[Decimal]:
    encontrados = set()
    for crudo in NUMERO.findall(texto):
        try:
            encontrados.add(Decimal(crudo.replace(",", "")).normalize())
        except InvalidOperation:
            continue
    return encontrados


def no_respaldados(respuesta: str, hechos: dict, pregunta: str = "") -> set[Decimal]:
    """Los números de la respuesta que no salen de los datos ni de la pregunta."""
    permitidos = numeros(json.dumps(hechos, ensure_ascii=False, default=str)) | numeros(pregunta)
    return numeros(respuesta) - permitidos
