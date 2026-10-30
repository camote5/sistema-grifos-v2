"""
Ninguna cifra inventada llega al dueño: cada número de la respuesta del modelo debe estar en los
datos que salieron de la API (o en la pregunta). Si uno no está, la respuesta se descarta y se usa
la plantilla armada en código.
"""
import json
import re
from decimal import Decimal, InvalidOperation

NUMERO = re.compile(r"\d[\d,]*(?:\.\d+)?")
# Una duración se verifica entera: «3 h 10 min» no se respalda con un 3 y un 10 sueltos de otros datos.
DURACION = re.compile(r"(\d+) h (\d+) min")
# En la respuesta también en palabras: «8 horas y 12 minutos», «1 hora», «95 minutos».
DURACION_LIBRE = re.compile(r"(?:(\d+)\s*(?:h|horas?)\b(?:\s*(?:y\s*)?(\d+)\s*(?:min|minutos?)\b)?"
                            r"|(\d+)\s*(?:min|minutos?)\b)", re.IGNORECASE)


def numeros(texto: str) -> set[Decimal]:
    encontrados = set()
    for crudo in NUMERO.findall(texto):
        try:
            encontrados.add(Decimal(crudo.replace(",", "")).normalize())
        except InvalidOperation:
            continue
    return encontrados


def no_respaldados(respuesta: str, hechos: dict, pregunta: str = "") -> set[Decimal]:
    """Los números de la respuesta que no salen de los datos ni de la pregunta (las duraciones, en minutos)."""
    datos = json.dumps(hechos, ensure_ascii=False, default=str)
    duraciones = {int(h) * 60 + int(m) for h, m in DURACION.findall(datos)}
    inventadas = set()
    for horas, minutos, solo_minutos in DURACION_LIBRE.findall(respuesta):
        total = int(solo_minutos) if solo_minutos else int(horas) * 60 + int(minutos or 0)
        if total not in duraciones:
            inventadas.add(Decimal(total))
    permitidos = numeros(datos) | numeros(pregunta)
    return inventadas | (numeros(DURACION_LIBRE.sub(" ", respuesta)) - permitidos)
