"""
Cómo sigue la conversación (docs/v2/backend.md 4.32): las preguntas a un toque que acompañan a una respuesta, lo que
se ofrece cuando la pregunta no se entendió y las partes de una pregunta que pide dos o tres cosas a la vez.

Todo lo decide el código: el modelo no propone preguntas ni parte la pregunta. Cada sugerencia es una pregunta ya
escrita, de una consulta que el rol tiene; al tocarla se responde como cualquier otra, con sus datos y su verificación.
"""
import re
import unicodedata

from . import modelo
from .herramientas import herramientas_de

MAXIMO = 3
PARTES_MAXIMAS = 3

# La misma consulta en otro periodo: «Ventas de ayer» tras las de hoy.
OTRO_PERIODO = {"hoy": "ayer", "ayer": "semana", "semana": "mes", "mes": "hoy"}
DICHO = {"hoy": ("de hoy", "hoy"), "ayer": ("de ayer", "ayer"), "semana": ("de la semana", "esta semana"),
         "mes": ("del mes", "este mes")}
CON_PERIODO = {
    "ventas": ("Ventas", "¿Cuánto se vendió {}?"),
    "merma": ("Merma", "¿Cómo va la merma {}?"),
    "cajas": ("Cajas", "¿Cómo cuadraron las cajas {}?"),
    "asistencia": ("Tardanzas", "¿Quién llegó tarde {}?"),
    "anomalias": ("Anomalías", "¿Qué anomalías del personal hubo {}?"),
}

# (rótulo, pregunta, consulta que la responde). Las del personal solo llegan al administrador.
VENTAS = ("Ventas de hoy", "¿Cuánto se vendió hoy?", "ventas")
STOCK = ("Stock de tanques", "¿Cuánto stock queda en los tanques?", "tanques")
SE_ACABA = ("¿Cuándo se acaba?", "¿Cuándo se acaba cada combustible?", "quiebre_de_stock")
MERMA = ("Merma del mes", "¿Cómo va la merma de este mes?", "merma")
PRECIOS = ("Precios", "¿Cómo van los precios?", "precios")
CAJAS = ("Cajas de hoy", "¿Cómo cuadraron las cajas hoy?", "cajas")
TARDANZAS = ("Tardanzas de hoy", "¿Quién llegó tarde hoy?", "asistencia")
TURNOS = ("Turnos de mañana", "¿Quién trabaja mañana?", "horario")
ANOMALIAS = ("Anomalías de la semana", "¿Qué anomalías del personal hubo esta semana?", "anomalias")
SUNAT = ("Envíos a SUNAT", "¿Cómo van los envíos a SUNAT?", "envios_sunat")
TERMINALES = ("Terminales ahora", "¿Qué terminales están ocupadas ahora?", "terminales")

DESPUES_DE = {
    "ventas": (CAJAS, MERMA, STOCK),
    "tanques": (SE_ACABA, MERMA, VENTAS),
    "quiebre_de_stock": (STOCK, PRECIOS, VENTAS),
    "merma": (STOCK, VENTAS),
    "precios": (VENTAS, SE_ACABA),
    "cajas": (VENTAS, TARDANZAS, SUNAT),
    "horario": (TARDANZAS, ANOMALIAS),
    "asistencia": (TURNOS, ANOMALIAS),
    "anomalias": (TARDANZAS, TURNOS),
    "ventas_operador": (VENTAS, TERMINALES, TARDANZAS),
    "sesiones_operador": (TERMINALES, TARDANZAS, ANOMALIAS),
    "terminales": (VENTAS, CAJAS, TARDANZAS),
    "envios_sunat": (VENTAS, CAJAS),
    "equipamiento": (STOCK, VENTAS),
    # Solo en el centro (el dueño): tras comparar las sedes, lo de hoy, los precios y cuándo se acaba el combustible.
    "comparar_sedes": (VENTAS, PRECIOS, SE_ACABA),
    # Tras los pendientes: lo de hoy (ventas y cajas) y SUNAT, que es lo primero de la lista.
    "que_hago": (VENTAS, CAJAS, SUNAT),
}

# Cuando la pregunta no se entendió: de qué tema parece ser, por palabras sueltas, y qué se le ofrece.
TEMAS = (
    (re.compile(r"plata|dinero|ganan|ingres|soles|factur|cobr|vend|venta|client|despach"), (VENTAS, CAJAS)),
    (re.compile(r"combustible|gasolina|gasohol|diesel|glp|gnv|tanque|galon|cisterna|pedido|proveedor|abastec"),
     (STOCK, SE_ACABA, PRECIOS)),
    (re.compile(r"perdi|falta|fuga|robo|merma|sobra|diferencia"), (MERMA, CAJAS)),
    (re.compile(r"precio|caro|barato|competencia|dolar|sube|baja"), (PRECIOS,)),
    (re.compile(r"personal|trabajador|emplead|operador|playero|grifero|gente|turno|horario|quien|llega|asist"),
     (TURNOS, TARDANZAS, ANOMALIAS)),
    (re.compile(r"boleta|comprobante|sunat|factura|ticket"), (SUNAT,)),
    (re.compile(r"caja|efectivo|cierre|arqueo|cuadr"), (CAJAS,)),
)
POR_DEFECTO = (VENTAS, STOCK, MERMA)
NO_ENTENDI = "No estoy seguro de qué necesitas{}. ¿Es alguna de estas consultas? Si no, dímelo con otras palabras."


def _plano(texto: str) -> str:
    sin_tildes = "".join(c for c in unicodedata.normalize("NFD", texto.lower()) if unicodedata.category(c) != "Mn")
    return " ".join(sin_tildes.split())


def _para(rol: str, opciones) -> list[dict]:
    tiene = herramientas_de(rol)
    vistas, lista = set(), []
    for texto, pregunta, consulta in opciones:
        if consulta in tiene and pregunta not in vistas:
            vistas.add(pregunta)
            lista.append({"texto": texto, "pregunta": pregunta})
    return lista[:MAXIMO]


def despues_de(herramienta: str, periodo: str | None, rol: str) -> list[dict]:
    """Con qué se puede seguir tras una respuesta con datos: la misma consulta en otro periodo y dos o tres vecinas."""
    if herramienta not in DESPUES_DE:
        return []
    opciones = []
    if herramienta in CON_PERIODO and periodo in OTRO_PERIODO:
        nombre, pregunta = CON_PERIODO[herramienta]
        rotulo, dicho = DICHO[OTRO_PERIODO[periodo]]
        opciones.append((f"{nombre} {rotulo}", pregunta.format(dicho), herramienta))
    return _para(rol, [*opciones, *DESPUES_DE[herramienta]])


def aclarar(pregunta: str, rol: str) -> tuple[bool, list[dict]]:
    """
    Para una pregunta que no se entendió: (si se reconoció el tema, las consultas que se ofrecen). Con el tema
    reconocido se ofrecen las de ese tema; si no, las de siempre.
    """
    texto = _plano(pregunta)
    opciones = [opcion for patron, del_tema in TEMAS if patron.search(texto) for opcion in del_tema]
    del_tema = _para(rol, opciones)
    return (True, del_tema) if del_tema else (False, _para(rol, POR_DEFECTO))


def no_entendi(nombre: str | None) -> str:
    return NO_ENTENDI.format(f", {nombre}" if nombre else "")


# Dónde se parte una pregunta: «y», «además», una coma o el cierre de una pregunta seguido de otra.
CORTE = re.compile(r"\s*\?\s*¿?\s*|\s*[;,]\s*(?:y\s+|e\s+)?(?:adem[aá]s\s+|tambi[eé]n\s+)?|\s+(?:y|e)\s+(?:adem[aá]s\s+|tambi[eé]n\s+)?"
                   r"|\s+(?:adem[aá]s|tambi[eé]n)\s+", re.IGNORECASE)
PERIODO_DICHO = re.compile(r"(?:\bde\s+|\bdel\s+)?(?:\bhoy\b|\bayer\b|\b(?:esta|la)\s+semana\b|\b(?:este|el)\s+mes\b)", re.IGNORECASE)
SIN_DATOS = ("fuera_de_alcance", "conversacion")


def partes(pregunta: str) -> list[str]:
    """
    Las dos o tres preguntas que trae una pregunta compuesta («¿cuánto se vendió hoy y cuánto stock queda?»), o una
    lista vacía si no lo es. Solo cuenta como compuesta si cada parte, por sus palabras, es una consulta con datos y
    todas son consultas distintas: «¿quién faltó y quién llegó tarde?» es una sola. A la parte que no dice su periodo
    se le pone el de la parte que sigue («ventas y merma de ayer») o, si no hay, el de la anterior; entre dos oraciones
    distintas («¿…? ¿…?») no se hereda.
    """
    trozos = [t.strip(" ¿?.!") for t in CORTE.split(pregunta.strip())]
    trozos = [t for t in trozos if t]
    if not 2 <= len(trozos) <= PARTES_MAXIMAS:
        return []
    consultas = [modelo._por_palabras(t, "ADMIN")["herramienta"] for t in trozos]
    if any(c in SIN_DATOS for c in consultas) or len(set(consultas)) != len(consultas):
        return []
    una_oracion = len([o for o in pregunta.split("?") if o.strip(" ¿.!")]) == 1
    dichos = [(PERIODO_DICHO.search(t) or [None])[0] if una_oracion else None for t in trozos]
    completas = []
    for i, trozo in enumerate(trozos):
        if dichos[i] is None and "mañana" not in trozo.lower():
            vecino = next((d for d in dichos[i + 1:] if d), None) or next((d for d in reversed(dichos[:i]) if d), None)
            trozo = f"{trozo} {vecino}" if vecino else trozo
        completas.append(f"¿{trozo[0].upper()}{trozo[1:]}?")
    return completas
