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
    duraciones = {f"{h} h {m} min" for h, m in DURACION.findall(datos)}
    inventadas = {Decimal(int(h) * 60 + int(m)) for h, m in DURACION.findall(respuesta)
                  if f"{h} h {m} min" not in duraciones}
    permitidos = numeros(datos) | numeros(pregunta)
    return inventadas | (numeros(DURACION.sub(" ", respuesta)) - permitidos)
