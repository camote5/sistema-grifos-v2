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


def cargar_banco(ruta: Path = BANCO) -> list[dict]:
    """Los casos del banco, validados: un caso mal escrito mediría mal al modelo sin que nadie lo note."""
    casos = json.loads(Path(ruta).read_text(encoding="utf-8"))
    for numero, caso in enumerate(casos, start=1):
        pregunta = caso.get("pregunta")
        if not isinstance(pregunta, str) or not pregunta.strip():
            raise ValueError(f"caso {numero}: falta la pregunta")
        if caso.get("rol") not in ROLES:
            raise ValueError(f"caso {numero}: el rol debe ser DUENO o ADMIN")
        if caso.get("herramienta") not in {*herramientas_de(caso["rol"]), FUERA}:
            raise ValueError(f"caso {numero}: {caso.get('herramienta')} no es una consulta de {caso['rol']}")
        if caso.get("periodo") not in PERIODOS:
            raise ValueError(f"caso {numero}: periodo desconocido {caso.get('periodo')}")
    return casos


def calificar(casos: list[dict], elegir: Callable[[str, str], dict]) -> dict:
    """Corre «elegir» sobre cada caso. El periodo solo cuenta si la consulta fue la correcta."""
    resultado = {"total": len(casos), "herramienta_ok": 0, "periodo_ok": 0, "por_palabras": 0, "fallos": [],
                 "por_herramienta": {}, "segundos": []}
    for caso in casos:
        esperada = caso["herramienta"]
        cuenta = resultado["por_herramienta"].setdefault(esperada, {"total": 0, "ok": 0})
        cuenta["total"] += 1
        inicio = time.perf_counter()
        try:
            eleccion = elegir(caso["pregunta"], caso["rol"])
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
        if esperada == FUERA or eleccion.get("periodo") == caso["periodo"]:
            resultado["periodo_ok"] += 1
    return resultado
