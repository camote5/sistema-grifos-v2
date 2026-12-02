"""
Mide el modelo configurado contra el banco de preguntas. Habla con el modelo de verdad, así que no corre en el CI:

    python -m evaluacion.evaluar [--redactar] [--salida evaluacion/resultados/<fecha>-<modelo>.md]

Reporta cuántas veces elige la consulta y el periodo correctos, cuántas veces el modelo no respondió y se decidió por
palabras clave, y cuánto tarda. Con --redactar mide además cuántas redacciones se descartan por traer cifras que no
están en los datos (con datos fijos de ejemplo: no necesita la API).
"""
import argparse
import statistics
import time
from datetime import datetime
from pathlib import Path

from asistente import modelo
from asistente.herramientas import LIMA
from asistente.verificacion import no_respaldados

from . import puntaje

# Datos de ejemplo con la forma real de cada consulta: sirven para medir la redacción sin llamar a la API.
HECHOS = {
    "ventas": {"periodo": "hoy", "total": "S/ 12,480.50", "ventas": 214, "anuladas": 2,
               "variacion": "8.40 % más que el 2026-11-26",
               "porMedioDePago": {"efectivo": "S/ 7,310.00", "tarjeta": "S/ 3,920.50", "billetera": "S/ 1,250.00"},
               "combustibles": [{"combustible": "Regular", "volumen": "412.300 gal", "importe": "S/ 7,145.16"},
                                {"combustible": "Diésel", "volumen": "244.600 gal", "importe": "S/ 5,335.34"}]},
    "tanques": {"tanques": [
        {"estacion": "Estación principal", "tanque": "T-REG-01", "combustible": "Gasohol Regular",
         "stock": "1,180.250 gal", "capacidad": "6,000.000 gal", "porcentaje": "19.70 %", "nivel": "bajo"},
        {"estacion": "Estación principal", "tanque": "T-DIE-01", "combustible": "Diésel B5 S-50",
         "stock": "4,912.000 gal", "capacidad": "8,000.000 gal", "porcentaje": "61.40 %", "nivel": "normal"}]},
}


def _texto(redaccion) -> str:
    return getattr(redaccion, "texto", redaccion)


def medir_redaccion(casos: list[dict]) -> dict:
    """Redacta los casos de ventas y tanques con los datos de ejemplo y cuenta las redacciones que se descartarían."""
    medidos = [c for c in casos if c["herramienta"] in HECHOS]
    descartadas, sin_modelo, segundos, ejemplos = 0, 0, [], []
    for caso in medidos:
        hechos = HECHOS[caso["herramienta"]]
        inicio = time.perf_counter()
        try:
            redaccion = _texto(modelo.redactar(caso["pregunta"], hechos))
        except modelo.ModeloNoDisponible:
            sin_modelo += 1
            continue
        finally:
            segundos.append(time.perf_counter() - inicio)
        inventadas = no_respaldados(redaccion, hechos, caso["pregunta"])
        if inventadas or not redaccion:
            descartadas += 1
            ejemplos.append({"pregunta": caso["pregunta"], "cifras": sorted(map(str, inventadas))})
    return {"total": len(medidos), "descartadas": descartadas, "sin_modelo": sin_modelo, "segundos": segundos,
            "ejemplos": ejemplos}


def _porcentaje(parte: int, total: int) -> str:
    return f"{parte} de {total} ({parte * 100 / total:.1f} %)" if total else "0 de 0"


def _tiempos(segundos: list[float]) -> str:
    return f"mediana {statistics.median(segundos):.2f} s · máximo {max(segundos):.2f} s" if segundos else "sin datos"


def informe(nombre_del_modelo: str, eleccion: dict, redaccion: dict | None) -> str:
    """El resultado en Markdown, para guardarlo junto a los de otros modelos y compararlos."""
    lineas = [f"# Evaluación del asistente: {nombre_del_modelo}", "",
              f"**Fecha:** {datetime.now(LIMA):%d/%m/%y %H:%M} · **Casos:** {eleccion['total']}", "",
              "## Elegir la consulta", "",
              "| Medida | Resultado |", "|---|---|",
              f"| Consulta correcta | {_porcentaje(eleccion['herramienta_ok'], eleccion['total'])} |",
              f"| Consulta y periodo correctos | {_porcentaje(eleccion['periodo_ok'], eleccion['total'])} |",
              f"| Decididas por palabras clave (el modelo no respondió algo válido) | "
              f"{_porcentaje(eleccion['por_palabras'], eleccion['total'])} |",
              *([f"| Preguntas de seguimiento (con historial): consulta y periodo correctos | "
                 f"{_porcentaje(eleccion['seguimiento']['ok'], eleccion['seguimiento']['total'])} |"]
                if eleccion.get("seguimiento", {}).get("total") else []),
              *([f"| Tropiezos reales que entraron por la retrospectiva: consulta y periodo correctos | "
                 f"{_porcentaje(eleccion['retrospectiva']['ok'], eleccion['retrospectiva']['total'])} |"]
                if eleccion.get("retrospectiva", {}).get("total") else []),
              f"| Tiempo por pregunta | {_tiempos(eleccion['segundos'])} |", "",
              "### Por consulta", "", "| Consulta | Aciertos |", "|---|---|"]
    lineas += [f"| `{nombre}` | {c['ok']} de {c['total']} |" for nombre, c in sorted(eleccion["por_herramienta"].items())]
    lineas += ["", "### Fallos", ""]
    lineas += ([f"- «{f['pregunta']}»: esperaba `{f['esperada']}`, eligió `{f['obtenida']}`" for f in eleccion["fallos"]]
               or ["Ninguno."])
    if redaccion is not None:
        lineas += ["", "## Redactar", "", "| Medida | Resultado |", "|---|---|",
                   f"| Redacciones descartadas por cifras sin respaldo | "
                   f"{_porcentaje(redaccion['descartadas'], redaccion['total'])} |",
                   f"| Sin respuesta del modelo | {_porcentaje(redaccion['sin_modelo'], redaccion['total'])} |",
                   f"| Tiempo por redacción | {_tiempos(redaccion['segundos'])} |", ""]
        lineas += [f"- «{e['pregunta']}»: cifras sin respaldo {', '.join(e['cifras']) or '(respuesta vacía)'}"
                   for e in redaccion["ejemplos"]]
    return "\n".join(lineas).rstrip() + "\n"


def main() -> int:
    parser = argparse.ArgumentParser(description="Mide el modelo del asistente contra el banco de preguntas.")
    parser.add_argument("--redactar", action="store_true", help="mide también las redacciones descartadas")
    parser.add_argument("--salida", type=Path, help="archivo .md donde guardar el informe")
    parser.add_argument("--nombre", help="nombre del modelo en el informe (por defecto, el configurado)")
    args = parser.parse_args()
    casos = puntaje.cargar_banco()
    eleccion = puntaje.calificar(casos, modelo.elegir)
    redaccion = medir_redaccion(casos) if args.redactar else None
    texto = informe(args.nombre or modelo.nombre_del_modelo(), eleccion, redaccion)
    print(texto)
    if args.salida:
        args.salida.parent.mkdir(parents=True, exist_ok=True)
        args.salida.write_text(texto, encoding="utf-8")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
