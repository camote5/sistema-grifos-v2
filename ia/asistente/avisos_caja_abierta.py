"""
Aviso de cajas que siguen abiertas de días anteriores (docs/v2/backend.md 4.28), otra parte de avisos.py que no sale
de la analítica: se lee de GET /cajas?estado=ABIERTO de cada sede, con el token de quien mira.

Por qué importa: el sistema permite una sola caja abierta por operador. Si nadie la entrega ni la cierra, al día
siguiente el operador ingresa, no se le pide el monto inicial y sus ventas se suman a la caja vieja, sin que nadie
se entere.

Mismo reparto que el resto: aquí solo se leen las cajas, se cuentan los días (en código, con fechas de Lima) y se arma
la plantilla; qué se avisa lo decide avisos.decidir y el modelo solo re-redacta, con cada cifra verificada.
"""
import re
from datetime import date, datetime

from . import formato
from .api_grifo import ClienteGrifo, ErrorApi
from .herramientas import LIMA
from .verificacion import EN_PALABRAS, PALABRAS

TIPO = "caja_abierta_de_dias_anteriores"
MAXIMO_DE_CAJAS = 5   # las que se detallan, las más antiguas primero; de las demás se dice cuántas son


# ---------- juntar ----------

def _momento(texto: str | None) -> datetime | None:
    if not texto:
        return None
    momento = datetime.fromisoformat(texto)
    return (momento if momento.tzinfo else momento.replace(tzinfo=LIMA)).astimezone(LIMA)


def _dia(caja: dict) -> date | None:
    """El día de la caja: su «fecha» (la pone la API al abrirla, en hora de Lima); si no viene, el de «abiertoEn»."""
    if caja.get("fecha"):
        return date.fromisoformat(str(caja["fecha"])[:10])
    abierta = _momento(caja.get("abiertoEn"))
    return abierta.date() if abierta else None


def de_cajas_abiertas(cliente: ClienteGrifo, sede: str | None, hoy: date) -> list[dict]:
    """
    El hallazgo de una sede: las cajas en estado ABIERTO cuyo día es anterior a «hoy» (las de hoy no cuentan). Uno
    solo por sede, con todas sus cajas. Sin ninguna sale con gravedad 0: sirve para dar por corregido lo ya avisado.
    Sin permiso (403) o sin la ruta (404, el centro) no hay hallazgo: no es un error.
    """
    try:
        lista = cliente.get("/api/v1/cajas", estado="ABIERTO")
    except ErrorApi as error:
        if error.estado in (403, 404):
            return []
        raise
    if not isinstance(lista, list):
        return []
    cajas = []
    for c in lista:
        dia = _dia(c)
        # el estado se vuelve a mirar: una sede que ignore el filtro no debe colar cajas entregadas o cerradas
        if c.get("estado", "ABIERTO") != "ABIERTO" or dia is None or dia >= hoy:
            continue
        cajas.append({"cajaId": c.get("id"), "operador": c.get("operadorNombre") or c.get("operador") or "sin nombre",
                      "turno": c.get("turno"), "dia": dia.isoformat(), "abiertoEn": c.get("abiertoEn"),
                      "dias": (hoy - dia).days})
    cajas.sort(key=lambda c: (c["dia"], c["abiertoEn"] or "", c["cajaId"] or 0))
    # 1: alguna quedó abierta ayer; 2: alguna lleva dos días o más. Nunca 3: cerrarla no necesita al dueño.
    gravedad = 0 if not cajas else 2 if cajas[0]["dias"] >= 2 else 1
    desde = cajas[0]["dia"] if cajas else hoy.isoformat()
    return [{"tipo": TIPO, "clave": f"{TIPO}:{sede or 'sede'}", "estacionId": None, "estacionCodigo": sede,
             "sujeto": {"tipo": "sede", "id": sede, "nombre": sede or "la sede"}, "gravedad": gravedad,
             "cuenta": len(cajas), "tendencia": "nuevo" if gravedad else "mejora",
             "ventana": {"desde": desde, "hasta": hoy.isoformat()}, "cifras": {"cantidad": len(cajas), "cajas": cajas},
             "anterior": {}}]


# ---------- armar ----------

def _n(cantidad: int, uno: str, varios: str) -> str:
    return f"{cantidad} {uno if cantidad == 1 else varios}"


def _desde(caja: dict) -> str:
    """«01/12/2026 07:58», en hora de Lima: la misma cadena va en los hechos, la plantilla y el renglón."""
    abierta = _momento(caja.get("abiertoEn"))
    return formato.fecha(caja["dia"]) + (f" {abierta.strftime('%H:%M')}" if abierta else "")


def _detalladas(c: dict) -> tuple[list[dict], int]:
    """Las cajas que se nombran (las más antiguas) y cuántas quedan sin detallar."""
    return c["cajas"][:MAXIMO_DE_CAJAS], max(len(c["cajas"]) - MAXIMO_DE_CAJAS, 0)


def hechos(h: dict) -> dict:
    """Lo que el modelo puede citar: cuántas cajas, de quién es cada una, desde cuándo y cuántos días lleva."""
    c = h["cifras"]
    cajas, resto = _detalladas(c)
    salida = {"cajas_abiertas_de_dias_anteriores": c["cantidad"],
              "cajas": [{k: v for k, v in (("operador", x["operador"]), ("turno", x["turno"]),
                                           ("abierta_desde", _desde(x)), ("dias_abierta", x["dias"])) if v is not None}
                        for x in cajas]}
    if resto:
        salida["cajas_sin_detallar"] = resto
    return salida


def armar(h: dict, estado: str, donde: str) -> tuple[str, str, list[str], str | None]:
    """(título, texto, renglones, propuesta); «estado» es «problema» o «mejora». El seguimiento no propone nada."""
    c = h["cifras"]
    if estado == "mejora":
        return ("ya no quedan cajas abiertas de días anteriores",
                f"Seguimiento: ya no quedan cajas abiertas de días anteriores{donde}.",
                ["Sin cajas abiertas de días anteriores"], None)
    cajas, resto = _detalladas(c)
    una = c["cantidad"] == 1
    cada = [f"la de {x['operador']}, abierta desde el {_desde(x)} (lleva {_n(x['dias'], 'día', 'días')})" for x in cajas]
    texto = (f"Hay {_n(c['cantidad'], 'caja que sigue abierta', 'cajas que siguen abiertas')} desde un día "
             f"anterior{donde}: " + "; ".join(cada) + (f"; y {resto} más" if resto else "") + ". "
             + ("Mientras siga abierta, a ese operador no se le pide el monto inicial al ingresar y sus ventas se suman "
                "a esa misma caja." if una else
                "Mientras sigan abiertas, a esos operadores no se les pide el monto inicial al ingresar y sus ventas se "
                "suman a esas mismas cajas."))
    renglones = [f"Cajas abiertas de días anteriores: {c['cantidad']}"]
    renglones += [f"{x['operador']}" + (f" (turno {x['turno']})" if x.get("turno") else "")
                  + f": abierta desde el {_desde(x)}, lleva {_n(x['dias'], 'día', 'días')}" for x in cajas]
    if resto:
        renglones.append(f"Sin detallar: {resto} más")
    propuesta = ("que el operador la entregue y que el administrador la cuente y la cierre" if una else
                 "que cada operador entregue la suya y que el administrador las cuente y las cierre")
    titulo = (f"caja que sigue abierta: {cajas[0]['operador']}" if una
              else f"{c['cantidad']} cajas que siguen abiertas de días anteriores")
    return titulo, texto, renglones, propuesta


# «2 días», «1 día», «3 cajas»: la cifra principal del aviso, con su unidad.
DIAS_CITADOS = re.compile(r"\b(\d+)\s+d[ií]as?\b", re.IGNORECASE)
CAJAS_CITADAS = re.compile(r"\b(\d+)\s+cajas?\b", re.IGNORECASE)


def reparo(texto: str, hechos_del_aviso: dict) -> str | None:
    """
    Lo que la verificación general no ve en este aviso. Esa solo comprueba que cada número exista en los hechos, y aquí
    las fechas («01/12/2026 07:58») traen números sueltos que respaldarían por casualidad «lleva 1 día» o «hay 12
    cajas». Por eso: todo «N días» debe ser el «dias_abierta» de alguna caja, y todo «N cajas», la cantidad o las que
    quedan sin detallar (también escritos en letras, del dos al veinte). Y el aviso dice de quién es cada caja: si la
    redacción se deja a algún operador de los hechos, no se acepta. Devuelve el reparo, o None.
    """
    if hechos_del_aviso.get("tipo") != TIPO:
        return None
    cajas = hechos_del_aviso.get("cajas", [])
    en_cifras = EN_PALABRAS.sub(lambda m: str(PALABRAS[m.group(0).lower()]), texto)
    dias = {x["dias_abierta"] for x in cajas}
    if mal := next((d for d in DIAS_CITADOS.findall(en_cifras) if int(d) not in dias), None):
        return f"dice {mal} día(s) y ninguna caja lleva eso"
    cantidades = {hechos_del_aviso.get("cajas_abiertas_de_dias_anteriores"), hechos_del_aviso.get("cajas_sin_detallar")}
    if mal := next((n for n in CAJAS_CITADAS.findall(en_cifras) if int(n) not in cantidades), None):
        return f"dice {mal} caja(s) y no son esas"
    falta = next((x["operador"] for x in cajas if x["operador"].lower() not in texto.lower()), None)
    return f"no dice de quién es una caja abierta: {falta}" if falta else None


def es_de_este_modulo(tipo: str) -> bool:
    return tipo == TIPO


def es_urgente(h: dict) -> bool:
    """Se recuerda cada día (IA_AVISOS_RECORDAR_DIAS_URGENTE) mientras siga: cada día que pasa la caja junta más ventas."""
    return h["tipo"] == TIPO
