"""
Hallazgos de caja (docs/v2/backend.md 4.27): patrones en los cierres de los últimos 30 días, comparados con los 30
anteriores. Es estadística sobre cierres ya hechos (contar, sumar y comparar períodos), no una regla del negocio:
aquí no se decide si se avisa ni qué hacer; eso es del asistente y de quien administra.

Un cierre «descuadra» si su diferencia pasa la tolerancia. Un patrón existe solo con suficientes cierres y
suficientes descuadres: un día suelto no es un hallazgo.
"""
from collections import defaultdict
from dataclasses import dataclass
from datetime import date, timedelta
from decimal import ROUND_HALF_UP, Decimal

CERO = Decimal("0.00")
DECIMA = Decimal("0.1")


@dataclass(frozen=True)
class Umbrales:
    dias: int = 30
    tolerancia: Decimal = Decimal("1.00")       # soles; hasta aquí el cierre cuenta como cuadrado
    minimo_cierres: int = 5                     # cierres del sujeto en la ventana para opinar
    minimo_descuadres: int = 3
    porcentaje: Decimal = Decimal("30")         # % de cierres con descuadre para que sea un patrón
    cambio: Decimal = Decimal("10")             # puntos de % para decir que empeora o mejora
    minimo_impecable: int = 10                  # cierres sin un solo descuadre para reconocerlo
    faltante_medio: Decimal = Decimal("80")     # soles en la ventana: gravedad 2
    faltante_grave: Decimal = Decimal("200")    # gravedad 3


@dataclass(frozen=True)
class Cierre:
    estacion_id: int
    estacion: str
    operador_id: int
    operador: str
    turno: str
    fecha: date
    diferencia: Decimal


def _cifras(cierres: list[Cierre], u: Umbrales) -> dict:
    malos = [c for c in cierres if abs(c.diferencia) > u.tolerancia]
    faltante = sum((-c.diferencia for c in malos if c.diferencia < 0), CERO)
    sobrante = sum((c.diferencia for c in malos if c.diferencia > 0), CERO)
    porcentaje = (Decimal(len(malos)) * 100 / len(cierres)).quantize(DECIMA, ROUND_HALF_UP) if cierres else None
    return {"cierres": len(cierres), "descuadres": len(malos), "faltante": faltante, "sobrante": sobrante,
            "neto": sobrante - faltante, "porcentaje": porcentaje,
            "operadoresConDescuadre": len({c.operador_id for c in malos})}


def _es_patron(c: dict, u: Umbrales) -> bool:
    return (c["cierres"] >= u.minimo_cierres and c["descuadres"] >= u.minimo_descuadres
            and c["porcentaje"] >= u.porcentaje)


def _gravedad(c: dict, u: Umbrales) -> int:
    if c["porcentaje"] >= 2 * u.porcentaje or c["faltante"] >= u.faltante_grave:
        return 3
    if c["porcentaje"] >= u.porcentaje * Decimal("1.5") or c["faltante"] >= u.faltante_medio:
        return 2
    return 1


def _tendencia(actual: dict, anterior: dict, u: Umbrales) -> str | None:
    """None: no hay nada que decir (ni es patrón ahora ni lo era antes)."""
    ahora, antes = _es_patron(actual, u), _es_patron(anterior, u)
    if not ahora:
        # dejó de serlo, y con cierres suficientes para afirmarlo: se dice una vez, para el seguimiento
        return "mejora" if antes and actual["cierres"] >= u.minimo_cierres else None
    if not antes:
        return "nuevo"
    cambio = actual["porcentaje"] - anterior["porcentaje"]
    return "empeora" if cambio >= u.cambio else "mejora" if cambio <= -u.cambio else "igual"


def _hallazgo(tipo: str, sujeto: dict, estacion: tuple[int, str], ventana: tuple[date, date], actual: dict,
              anterior: dict, tendencia: str, gravedad: int) -> dict:
    return {"tipo": tipo, "clave": f"{tipo}:{estacion[0]}:{sujeto['id']}", "estacionId": estacion[0],
            "estacionCodigo": estacion[1], "sujeto": sujeto,
            "ventana": {"desde": ventana[0].isoformat(), "hasta": ventana[1].isoformat()},
            "cifras": actual, "anterior": anterior, "tendencia": tendencia, "gravedad": gravedad}


def de_caja(cierres: list[Cierre], hasta: date, u: Umbrales = Umbrales()) -> list[dict]:
    """
    Los hallazgos de la ventana que termina en «hasta» (inclusive). «cierres» debe traer al menos las dos ventanas.
    Orden: lo más grave primero; los reconocimientos al final.
    """
    desde = hasta - timedelta(days=u.dias - 1)
    antes_desde = desde - timedelta(days=u.dias)
    ventana = (desde, hasta)
    por_operador: dict[tuple, dict[str, list[Cierre]]] = defaultdict(lambda: {"actual": [], "anterior": []})
    por_turno: dict[tuple, dict[str, list[Cierre]]] = defaultdict(lambda: {"actual": [], "anterior": []})
    for c in cierres:
        cual = "actual" if desde <= c.fecha <= hasta else "anterior" if antes_desde <= c.fecha < desde else None
        if cual is None:
            continue
        por_operador[(c.estacion_id, c.estacion, c.operador_id, c.operador)][cual].append(c)
        por_turno[(c.estacion_id, c.estacion, c.turno)][cual].append(c)

    hallazgos = []
    con_patron: set[tuple[int, int]] = set()
    for (estacion_id, estacion, operador_id, operador), v in por_operador.items():
        actual, anterior = _cifras(v["actual"], u), _cifras(v["anterior"], u)
        sujeto = {"tipo": "operador", "id": operador_id, "nombre": operador}
        tendencia = _tendencia(actual, anterior, u)
        if tendencia is not None:
            if _es_patron(actual, u):
                con_patron.add((estacion_id, operador_id))
            hallazgos.append(_hallazgo("caja_descuadre_operador", sujeto, (estacion_id, estacion), ventana, actual,
                                       anterior, tendencia, _gravedad(actual, u) if _es_patron(actual, u) else 0))
        elif actual["cierres"] >= u.minimo_impecable and actual["descuadres"] == 0:
            hallazgos.append(_hallazgo("caja_impecable_operador", sujeto, (estacion_id, estacion), ventana, actual,
                                       anterior, "igual" if anterior["cierres"] and not anterior["descuadres"]
                                       else "nuevo", 0))

    for (estacion_id, estacion, turno), v in por_turno.items():
        actual, anterior = _cifras(v["actual"], u), _cifras(v["anterior"], u)
        tendencia = _tendencia(actual, anterior, u)
        if tendencia is None:
            continue
        # Un turno que descuadra por una sola persona es un hallazgo de esa persona, no del turno.
        if _es_patron(actual, u) and actual["operadoresConDescuadre"] < 2:
            continue
        hallazgos.append(_hallazgo("caja_descuadre_turno", {"tipo": "turno", "id": turno, "nombre": turno},
                                   (estacion_id, estacion), ventana, actual, anterior, tendencia,
                                   _gravedad(actual, u) if _es_patron(actual, u) else 0))

    return sorted(hallazgos, key=lambda h: (-h["gravedad"], -h["cifras"]["faltante"], h["clave"]))
