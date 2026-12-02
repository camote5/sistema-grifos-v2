"""
Puntaje del banco de preguntas: cuántas veces el asistente elige la consulta y el periodo correctos. No conoce ningún
modelo: recibe la función que elige, así se prueba sin red y sirve para comparar un modelo con otro.
"""
import json
import time
from collections.abc import Callable
from pathlib import Path

from asistente.herramientas import PERIODOS, herramientas_de

BANCO = Path(__file__).parent / "banco.json"
ROLES = ("DUENO", "ADMIN")
FUERA = "fuera_de_alcance"
# Las que no consultan nada: no tienen periodo que evaluar.
SIN_DATOS = ("conversacion", FUERA)


def cargar_banco(ruta: Path = BANCO) -> list[dict]:
    """Los casos del banco, validados: un caso mal escrito mediría mal al modelo sin que nadie lo note."""
    casos = json.loads(Path(ruta).read_text(encoding="utf-8"))
    for numero, caso in enumerate(casos, start=1):
        pregunta = caso.get("pregunta")
        if not isinstance(pregunta, str) or not pregunta.strip():
            raise ValueError(f"caso {numero}: falta la pregunta")
        if caso.get("rol") not in ROLES:
            raise ValueError(f"caso {numero}: el rol debe ser DUENO o ADMIN")
        if caso.get("herramienta") not in {*herramientas_de(caso["rol"]), *SIN_DATOS}:
            raise ValueError(f"caso {numero}: {caso.get('herramienta')} no es una consulta de {caso['rol']}")
        if caso.get("periodo") not in PERIODOS:
            raise ValueError(f"caso {numero}: periodo desconocido {caso.get('periodo')}")
        # Un caso de seguimiento trae los turnos anteriores, como los reenvía el cliente: solo consultas con datos.
        for turno in caso.get("historial", []):
            if not isinstance(turno.get("pregunta"), str) or turno.get("herramienta") not in herramientas_de(caso["rol"]) \
                    or turno.get("periodo") not in PERIODOS:
                raise ValueError(f"caso {numero}: un turno del historial no es de una consulta de {caso['rol']}")
    return casos


def calificar(casos: list[dict], elegir: Callable[..., dict]) -> dict:
    """
    Corre «elegir» sobre cada caso. El periodo solo cuenta si la consulta fue la correcta. Un caso con «historial» es
    una pregunta de seguimiento: se le pasa a «elegir» como tercer argumento y se cuenta además aparte.
    """
    resultado = {"total": len(casos), "herramienta_ok": 0, "periodo_ok": 0, "por_palabras": 0, "fallos": [],
                 "por_herramienta": {}, "segundos": [], "seguimiento": {"total": 0, "ok": 0},
                 "retrospectiva": {"total": 0, "ok": 0}}
    for caso in casos:
        esperada = caso["herramienta"]
        cuenta = resultado["por_herramienta"].setdefault(esperada, {"total": 0, "ok": 0})
        cuenta["total"] += 1
        if caso.get("historial"):
            resultado["seguimiento"]["total"] += 1
        # Un caso que entró por la retrospectiva (4.30) fue un tropiezo real: se cuenta además aparte.
        de_retrospectiva = caso.get("origen") == "retrospectiva"
        if de_retrospectiva:
            resultado["retrospectiva"]["total"] += 1
        inicio = time.perf_counter()
        try:
            eleccion = (elegir(caso["pregunta"], caso["rol"], caso["historial"]) if caso.get("historial")
                        else elegir(caso["pregunta"], caso["rol"]))
            obtenida = eleccion.get("herramienta")
        except Exception as error:  # un modelo que falla es un fallo del caso, no de la corrida
            eleccion, obtenida = {}, f"error: {error}"
        resultado["segundos"].append(time.perf_counter() - inicio)
        if eleccion.get("por") == "palabras":
            resultado["por_palabras"] += 1
        if obtenida != esperada:
            resultado["fallos"].append({"pregunta": caso["pregunta"], "esperada": esperada, "obtenida": obtenida})
            continue
        resultado["herramienta_ok"] += 1
        cuenta["ok"] += 1
        if esperada in SIN_DATOS or eleccion.get("periodo") == caso["periodo"]:
            resultado["periodo_ok"] += 1
            if caso.get("historial"):
                resultado["seguimiento"]["ok"] += 1
            if de_retrospectiva:
                resultado["retrospectiva"]["ok"] += 1
    return resultado
