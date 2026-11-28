"""
La conversación (docs/v2/backend.md 4.12): saludos, agradecimientos, despedidas y «¿qué puedes hacer?». En estos
turnos no se consulta ningún dato, así que la respuesta no puede llevar una cifra ni afirmar nada del grifo: la
redacción del modelo se acepta solo si pasa «sin_cifras» y «sin_afirmaciones»; si no, sale la plantilla de aquí.
"""
import re
import unicodedata
from datetime import datetime

TEMAS = {
    "DUENO": "ventas, niveles de los tanques, merma, precios, cuándo se acabará cada combustible y el equipamiento "
             "de la playa",
    "ADMIN": "ventas, tanques, merma, precios, cuándo se acabará cada combustible, el equipamiento de la playa y el "
             "personal: horarios, asistencia y anomalías",
}
EJEMPLO = {
    "DUENO": "¿cuánto se vendió hoy?, ¿hay merma anormal esta semana? o ¿cuándo se acaba el diésel?",
    "ADMIN": "¿cuánto se vendió hoy?, ¿quién llegó tarde esta semana? o ¿cuándo se acaba el diésel?",
}
LARGO_MAXIMO = 400

SALUDO = re.compile(r"^\W*(?:hola|holi|buen(?:os)?\s+d[ií]as?|buenas(?:\s+(?:tardes|noches))?|hey|saludos"
                    r"|qu[eé]\s+tal|c[oó]mo\s+(?:est[aá]s|te\s+va|andas))\b")
GRACIAS = re.compile(r"\b(?:gracias|te\s+agradezco|muy\s+amable)\b")
DESPEDIDA = re.compile(r"\b(?:adi[oó]s|chau|chao|nos\s+vemos|hasta\s+(?:luego|ma[nñ]ana|pronto|la\s+pr[oó]xima))\b")
AYUDA = re.compile(r"qu[eé]\s+(?:puedes|sabes)\s+hacer|en\s+qu[eé]\s+(?:me\s+)?(?:puedes\s+)?ayud|para\s+qu[eé]\s+sirves"
                   r"|qui[eé]n\s+eres|c[oó]mo\s+(?:funcionas|te\s+uso)|qu[eé]\s+(?:te\s+)?puedo\s+preguntar")

# «ok», «listo», «perfecto»: la persona solo acusa recibo. No es una pregunta ni pide repetir la consulta anterior.
ACUSE = re.compile(r"^\W*(?:ok(?:ay|ey)?|listo|perfecto|vale|entendido|de\s+acuerdo|s[ií]|ya|bien|genial|excelente|bueno)\b")
# Solo estas las redacta el modelo; «ayuda» y el acuse salen siempre de la plantilla.
REDACTA = ("saludo", "gracias", "despedida")

# Un número escrito con palabras también es una cifra. «un», «una» y «uno» no cuentan: son artículos en un saludo.
EN_PALABRAS = re.compile(
    r"\b(?:cero|dos|tres|cuatro|cinco|seis|siete|ocho|nueve|diez|once|doce|trece|catorce|quince|diecis[eé]is"
    r"|diecisiete|dieciocho|diecinueve|veint\w*|treinta|cuarenta|cincuenta|sesenta|setenta|ochenta|noventa"
    r"|cien(?:to)?|\w+cient[oa]s|quinient[oa]s|mil|mill[oó]n(?:es)?|por\s+ciento|docenas?"
    r"|par|vari[oa]s|ning[uú]n[oa]?|mitad|doble|triple|medi[oa])\b", re.IGNORECASE)
# Decir cómo va el grifo es un dato, y en una conversación no se consultó ninguno.
AFIRMACION = re.compile(
    r"\b(?:est[aá]n?|va|van|anda|andan|marcha|marchan|sigue|siguen|qued[aó]|quedan)\s+(?:todo\s+|muy\s+|bastante\s+)?"
    r"(?:bien|mal|normal(?:es)?|estables?|en\s+orden|tranquil[oa]s?|llen[oa]s?|vac[ií][oa]s?|baj[oa]s?|alt[oa]s?"
    r"|al\s+d[ií]a|sin\s+(?:problemas|novedad(?:es)?))\b"
    r"|\bno\s+hay\s+(?:problemas|novedad(?:es)?|alertas?|merma|faltas)\b|\bsin\s+novedad(?:es)?\b", re.IGNORECASE)


# El modelo no nombra nada del grifo en una conversación: los temas los agrega el código. Así una redacción no puede
# colar un dato («hay alertas de precios», «Rosa llegó tarde») ni una promesa («yo me encargo de revisar»).
DOMINIO = re.compile(
    r"\b(?:venta\w*|vend\w+|tanques?|merma\w*|precios?|alertas?|nivel(?:es)?|gal[oó]n(?:es)?|combustibles?|di[eé]sel"
    r"|gasohol|gasolina|glp|gnv|turnos?|cisternas?|novedad(?:es)?|problemas?|stock|cajas?|personal|operador\w*"
    r"|trabajador\w*|sedes?|grifos?|estaci[oó]n(?:es)?|surtidor\w*|mangueras?|islas?|comprobantes?|sunat|inventario"
    r"|faltas?|tardanzas?|tarde|asistencia|horarios?|anomal[ií]as?|lleg[oó]|subi[oó]|baj[oó]|acab\w+)\b", re.IGNORECASE)
PROMESA = re.compile(
    r"\bme\s+encargo\b|\b(?:reviso|vigilo|superviso|monitoreo|controlo)\b|\b(?:revisando|vigilando|monitoreando)\b"
    r"|\bno\s+te\s+preocupes\b|\btranquil[oa]s?\b|\btodo\s+(?:bien|en\s+orden|marcha|va)\b|\bde\s+maravilla\b",
    re.IGNORECASE)


def primer_nombre(yo: dict) -> str | None:
    """El nombre de pila de quien pregunta. Si la API solo devuelve el usuario (no hay trabajador enlazado), ninguno."""
    nombre = str(yo.get("nombre") or "").strip()
    if not nombre or nombre.lower() == str(yo.get("username") or "").strip().lower():
        return None
    primero = nombre.split()[0]
    return primero.capitalize() if primero.isalpha() else None


def tipo_de(pregunta: str) -> str | None:
    """Qué clase de conversación es un mensaje que no pide ningún dato; None si no es conversación."""
    texto = pregunta.lower().strip()
    if AYUDA.search(texto):
        return "ayuda"
    if GRACIAS.search(texto):
        return "gracias"
    if DESPEDIDA.search(texto):
        return "despedida"
    if SALUDO.search(texto):
        return "saludo"
    if ACUSE.search(texto) and len(texto.split()) <= 3:
        return "acuse"
    return None


def momento(ahora: datetime) -> str:
    return "buenos días" if ahora.hour < 12 else "buenas tardes" if ahora.hour < 19 else "buenas noches"


def _a(nombre: str | None) -> str:
    return f", {nombre}" if nombre else ""


def plantilla(tipo: str | None, nombre: str | None, rol: str, ahora: datetime) -> str:
    """La respuesta de conversación armada en código: la que sale sin modelo o si su redacción no pasa."""
    temas = TEMAS.get(rol, TEMAS["DUENO"])
    if tipo == "gracias":
        return f"Con gusto{_a(nombre)}. Si necesitas algo más, aquí estoy."
    if tipo == "despedida":
        return f"Hasta luego{_a(nombre)}. Que te vaya muy bien."
    if tipo == "acuse":
        return f"Perfecto{_a(nombre)}. Si necesitas algo más, aquí estoy."
    if tipo == "ayuda":
        inicio = f"{nombre}, puedo" if nombre else "Puedo"
        return f"{inicio} contarte de {temas}. Pregúntame, por ejemplo: {EJEMPLO.get(rol, EJEMPLO['DUENO'])}"
    return f"Hola{_a(nombre)}, {momento(ahora)}. ¿En qué te puedo ayudar hoy? Puedo contarte de {temas}."


def fuera_de_alcance(nombre: str | None, rol: str) -> str:
    inicio = f"{nombre}, eso" if nombre else "Eso"
    return (f"{inicio} no lo puedo consultar desde aquí. Sí puedo contarte de {TEMAS.get(rol, TEMAS['DUENO'])}. "
            f"Pregúntame, por ejemplo: {EJEMPLO.get(rol, EJEMPLO['DUENO'])}")


def sin_cifras(texto: str) -> bool:
    """Ni un dígito ni un número escrito con palabras."""
    plano = unicodedata.normalize("NFKC", texto)
    return not any(c.isdigit() for c in plano) and not EN_PALABRAS.search(plano)


def sin_afirmaciones(texto: str) -> bool:
    """No dice cómo va el grifo, no nombra nada de él y no promete nada: sería un dato que nadie consultó."""
    return not (AFIRMACION.search(texto) or DOMINIO.search(texto) or PROMESA.search(texto))


def con_temas(texto: str, rol: str) -> str:
    """El saludo del modelo y, detrás, lo que el asistente puede contar: eso lo dice el código, no el modelo."""
    cierre = "" if texto.rstrip().endswith((".", "?", "!", "…")) else "."
    return f"{texto.rstrip()}{cierre} Puedo contarte de {TEMAS.get(rol, TEMAS['DUENO'])}."


def aceptable(texto: str) -> bool:
    """Una redacción de conversación que se puede entregar."""
    return bool(texto) and len(texto) <= LARGO_MAXIMO and sin_cifras(texto) and sin_afirmaciones(texto)


# Los mismos temas de TEMAS, uno por renglón, para la respuesta con estructura.
_COMUNES = ("cuándo se acabará cada combustible", "el equipamiento de la playa")
TEMAS_EN_LISTA = {
    "DUENO": ("ventas", "niveles de los tanques", "merma", "precios") + _COMUNES,
    "ADMIN": ("ventas", "tanques", "merma", "precios") + _COMUNES + ("el personal: horarios, asistencia y anomalías",),
}
PUEDO = re.compile(r"\s*(?:S[ií]\s+)?puedo\s+contarte\s+de\s*$", re.IGNORECASE)


def bloques(texto: str) -> list[dict]:
    """
    La estructura de una respuesta sin datos: el texto como título y, si enumera lo que el asistente puede contar, esa
    lista con un renglón por tema. Solo reordena el texto que ya se iba a entregar: no agrega nada.
    """
    for temas in TEMAS.values():
        antes, hallado, despues = texto.partition(temas)
        if hallado and PUEDO.search(antes):
            titulo = PUEDO.sub("", antes).rstrip(" ,")
            if not titulo or " " not in titulo:   # vacío o solo el nombre: «Manuel, puedo contarte de…»
                titulo = f"{titulo}, esto es lo que puedo contarte" if titulo else "Esto es lo que puedo contarte"
            rol = next(r for r, t in TEMAS.items() if t == temas)
            return [{"titulo": titulo, "grupos": [{"titulo": "Puedo contarte de", "renglones": list(TEMAS_EN_LISTA[rol])}],
                     "nota": despues.lstrip(". ").strip() or None}]
    return [{"titulo": texto, "grupos": [], "nota": None}]
