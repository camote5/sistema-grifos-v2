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


# Un código de la playa: letras y números unidos por guiones («M-7-1», «S2-I1», «R-R-2», «T-REG-01»).
CODIGO_DE_PIEZA = re.compile(r"\b[A-Za-z][A-Za-z0-9]*(?:-[A-Za-z0-9]+)+\b")


# Del dos al veinte: «un» y «una» son artículos casi siempre, así que el uno solo se verifica escrito en cifras.
PALABRAS = {"dos": 2, "tres": 3, "cuatro": 4, "cinco": 5, "seis": 6, "siete": 7, "ocho": 8, "nueve": 9, "diez": 10,
            "once": 11, "doce": 12, "trece": 13, "catorce": 14, "quince": 15, "dieciséis": 16, "dieciseis": 16,
            "diecisiete": 17, "dieciocho": 18, "diecinueve": 19, "veinte": 20}
EN_PALABRAS = re.compile(r"\b(?:" + "|".join(PALABRAS) + r")\b", re.IGNORECASE)


def piezas_no_respaldadas(respuesta: str, hechos: dict) -> set:
    """
    La verificación de «equipamiento». Ahí casi todo son códigos y conteos pequeños, y la regla general dejaría pasar
    «tiene 7 mangueras» por el 7 de «M-7-1» o «admite 12» por una regla. Aquí:
    - cada código citado debe estar tal cual en los datos (no en las reglas);
    - los números se comparan después de quitar los códigos de la respuesta y de los datos;
    - una regla solo respalda sus números si se cita entera.
    Devuelve los códigos y los números sin respaldo.
    """
    datos = json.dumps({k: v for k, v in hechos.items() if k != "reglas"}, ensure_ascii=False, default=str)
    texto = respuesta
    for regla in hechos.get("reglas", []):
        texto = texto.replace(regla, " ").replace(regla.rstrip("."), " ")
    conocidos = {c.upper() for c in CODIGO_DE_PIEZA.findall(datos)}
    # solo cuentan como código los que llevan un dígito o una mayúscula: «anti-robo» es una palabra
    citados = {c.upper() for c in CODIGO_DE_PIEZA.findall(texto) if re.search(r"[A-Z0-9]", c)}
    sin_respaldo: set = citados - conocidos
    numeros_de_los_datos = numeros(CODIGO_DE_PIEZA.sub(" ", datos))
    # «tiene siete mangueras» es la misma afirmación que «tiene 7»: los conteos en palabras se pasan a cifras
    en_cifras = EN_PALABRAS.sub(lambda m: str(PALABRAS[m.group(0).lower()]), CODIGO_DE_PIEZA.sub(" ", texto))
    return sin_respaldo | (numeros(en_cifras) - numeros_de_los_datos)
