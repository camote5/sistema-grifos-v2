"""
La retrospectiva del asistente (docs/v2/backend.md 4.30): cada tropiezo que el código ya detecta al responder (una
elección que no vale, una cifra sin respaldo, un periodo que hubo que corregir, el modelo caído…) queda guardado y
clasificado en un árbol, en un archivo SQLite de esta máquina (IA_RETROSPECTIVA, sobre un volumen). Sirve para saber
en qué falla y para volver cada fallo una pregunta del banco de evaluación.

Es un registro para quien mantiene el asistente: el asistente nunca lo lee para elegir ni para redactar. No guarda quién
preguntó (solo su rol) ni los datos de la consulta. Si el archivo no se puede abrir o escribir, se registra y la
pregunta se responde igual.
"""
import json
import logging
import sqlite3
import unicodedata
import uuid
from contextlib import closing
from contextvars import ContextVar
from datetime import datetime, timedelta
from decimal import Decimal
from zoneinfo import ZoneInfo

from . import config

registro = logging.getLogger("asistente")
LIMA = ZoneInfo("America/Lima")
MAXIMO = 5000           # tropiezos que se conservan
LARGO_DEL_TEXTO = 600   # de un texto descartado se guarda el comienzo
EJEMPLOS = 3            # últimos de cada tipo en el resumen
# El árbol: cada tipo de tropiezo y su rama.
TIPOS = {
    "eleccion_invalida": "eleccion", "por_palabras": "eleccion", "consulta_no_permitida": "eleccion",
    "periodo_corregido": "eleccion", "sin_respuesta": "eleccion",
    "cifra_sin_respaldo": "redaccion", "texto_vacio": "redaccion", "conversacion_no_aceptable": "redaccion",
    "aviso_descartado": "redaccion",
    "modelo_no_disponible": "disponibilidad",
}
RAMAS = ("eleccion", "redaccion", "disponibilidad")
ESQUEMA = """
CREATE TABLE IF NOT EXISTS tropiezo (
    id INTEGER PRIMARY KEY AUTOINCREMENT, peticion TEXT NOT NULL, cuando TEXT NOT NULL, rama TEXT NOT NULL, tipo TEXT NOT NULL,
    rol TEXT, sede TEXT, pregunta TEXT NOT NULL DEFAULT '', herramienta TEXT, periodo TEXT, por TEXT, modelo TEXT,
    seguimiento INTEGER NOT NULL DEFAULT 0, detalle TEXT NOT NULL DEFAULT '{}');
CREATE INDEX IF NOT EXISTS tropiezo_por_tipo ON tropiezo (tipo, id);
"""
# Los tropiezos de la petición en curso; None fuera de una petición.
_anotados: ContextVar[list | None] = ContextVar("tropiezos", default=None)


def empezar() -> None:
    """Al comenzar una petición: desde aquí «anotar» junta sus tropiezos."""
    _anotados.set([])


def anotar(tipo: str, **detalle) -> None:
    """Un tropiezo de la petición en curso. Fuera de una petición, o con un tipo que no está en el árbol, no hace nada."""
    lista = _anotados.get()
    if lista is None or tipo not in TIPOS:
        return
    if isinstance(detalle.get("texto"), str):
        detalle["texto"] = detalle["texto"][:LARGO_DEL_TEXTO]
    lista.append((tipo, detalle))


def legibles(valores) -> list[str]:
    """Las cifras o códigos sin respaldo, escritos como se leen («1900», no «1.9E+3») y en orden."""
    return sorted(format(v, "f") if isinstance(v, Decimal) else str(v) for v in valores)


def _abrir() -> sqlite3.Connection:
    conexion = sqlite3.connect(config.RETROSPECTIVA, timeout=5)
    conexion.execute("PRAGMA journal_mode=WAL")   # dos procesos del servicio escriben en el mismo archivo
    conexion.executescript(ESQUEMA)
    return conexion


def cerrar(pregunta: str | None, rol: str | None, respuesta: dict | None, seguimiento: bool = False) -> int:
    """
    Al terminar la petición: guarda lo anotado con el contexto de la respuesta (lo elegido, sin cifras) y devuelve
    cuántos guardó. Sin tropiezos, sin archivo configurado o si no se pudo escribir, 0.
    """
    lista, _ = _anotados.get(), _anotados.set(None)
    if not lista or not config.RETROSPECTIVA:
        return 0
    respuesta = respuesta or {}
    contexto = respuesta.get("contexto") or {}
    # «peticion» junta los tropiezos de una misma pregunta: así se cuenta cuántas veces pasó, no cuántos tropiezos dejó.
    comun = (uuid.uuid4().hex, datetime.now(LIMA).isoformat(timespec="seconds"), rol, respuesta.get("sede"), " ".join((pregunta or "").split()),
             contexto.get("herramienta") or respuesta.get("herramienta"), contexto.get("periodo"), respuesta.get("eleccion"),
             respuesta.get("modelo"), int(seguimiento))
    try:
        with closing(_abrir()) as conexion, conexion:
            conexion.executemany(
                "INSERT INTO tropiezo (peticion, cuando, rol, sede, pregunta, herramienta, periodo, por, modelo, seguimiento, "
                "rama, tipo, detalle) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                [comun + (TIPOS[tipo], tipo, json.dumps(detalle, ensure_ascii=False, default=str)) for tipo, detalle in lista])
            conexion.execute("DELETE FROM tropiezo WHERE id <= (SELECT id FROM tropiezo ORDER BY id DESC LIMIT 1 OFFSET ?)",
                             (MAXIMO,))
        return len(lista)
    except (sqlite3.Error, OSError) as error:
        registro.warning("no se pudo guardar la retrospectiva: %s", error)
        return 0


def _leer(consulta: str, parametros: tuple = ()) -> list[sqlite3.Row]:
    if not config.RETROSPECTIVA:
        return []
    try:
        with closing(_abrir()) as conexion:
            conexion.row_factory = sqlite3.Row
            return conexion.execute(consulta, parametros).fetchall()
    except (sqlite3.Error, OSError) as error:
        registro.warning("no se pudo leer la retrospectiva: %s", error)
        return []


def _detalle(texto: str) -> dict:
    try:
        return json.loads(texto)
    except ValueError:
        return {}


def resumen(dias: int = 30) -> dict:
    """El árbol de los últimos «dias» días: cuántos tropiezos por rama y tipo, por consulta y por modelo, y los últimos de cada tipo."""
    desde = (datetime.now(LIMA) - timedelta(days=dias)).isoformat(timespec="seconds")
    filas = _leer("SELECT * FROM tropiezo WHERE cuando >= ? ORDER BY id DESC", (desde,))
    ramas = {rama: {"total": 0, "tipos": {}} for rama in RAMAS}
    por_consulta, por_modelo, ejemplos = {}, {}, {}
    for fila in filas:
        rama = ramas[fila["rama"]] if fila["rama"] in ramas else ramas.setdefault(fila["rama"], {"total": 0, "tipos": {}})
        rama["total"] += 1
        rama["tipos"][fila["tipo"]] = rama["tipos"].get(fila["tipo"], 0) + 1
        detalle = _detalle(fila["detalle"])
        if fila["herramienta"]:
            por_consulta[fila["herramienta"]] = por_consulta.get(fila["herramienta"], 0) + 1
        modelo = detalle.get("modelo") or fila["modelo"]
        if modelo:
            por_modelo[modelo] = por_modelo.get(modelo, 0) + 1
        if len(ejemplos.setdefault(fila["tipo"], [])) < EJEMPLOS:
            ejemplos[fila["tipo"]].append({"cuando": fila["cuando"], "rol": fila["rol"], "sede": fila["sede"],
                                           "pregunta": fila["pregunta"], "herramienta": fila["herramienta"],
                                           "periodo": fila["periodo"], "detalle": detalle})
    return {"activo": bool(config.RETROSPECTIVA), "dias": dias, "total": len(filas), "ramas": ramas,
            "porConsulta": por_consulta, "porModelo": por_modelo, "ejemplos": ejemplos}


# Qué tan segura es la respuesta que se propone para el banco, según el tropiezo: en una redacción descartada o un
# periodo que corrigió el código, la elección final era buena; por palabras clave hay que confirmarla; sin respuesta,
# quizá debía ser una consulta.
CONFIANZA = {"periodo_corregido": "alta", "cifra_sin_respaldo": "alta", "texto_vacio": "alta",
             "conversacion_no_aceptable": "alta", "eleccion_invalida": "media", "por_palabras": "media",
             "sin_respuesta": "baja", "consulta_no_permitida": "baja"}
ORDEN = ("baja", "media", "alta")


def clave(pregunta: str) -> str:
    """La pregunta sin mayúsculas, tildes ni signos, para reconocer la misma escrita de otro modo."""
    plana = unicodedata.normalize("NFD", pregunta.lower())
    return " ".join("".join(c if c.isalnum() else " " for c in plana if unicodedata.category(c) != "Mn").split())


def candidatos() -> list[dict]:
    """
    Los tropiezos como casos propuestos para el banco de preguntas (ia/evaluacion): una entrada por pregunta distinta,
    con la consulta y el periodo con que se respondió la última vez, los motivos, cuántas veces pasó y la confianza de
    la propuesta (la más baja de sus motivos; «baja» siempre que dependía de la conversación anterior). Son propuestas:
    una persona las confirma antes de que entren al banco.
    """
    filas = _leer("SELECT * FROM tropiezo WHERE pregunta <> '' AND rol IN ('DUENO', 'ADMIN') ORDER BY id")
    casos: dict[tuple, dict] = {}
    for fila in filas:
        if fila["tipo"] not in CONFIANZA:
            continue
        caso = casos.setdefault((fila["rol"], clave(fila["pregunta"])), {"motivos": [], "veces": set(), "confianza": "alta"})
        caso |= {"pregunta": fila["pregunta"], "rol": fila["rol"], "herramienta": fila["herramienta"] or "fuera_de_alcance",
                 "periodo": fila["periodo"] or "hoy", "ultima": fila["cuando"]}
        caso["veces"].add(fila["peticion"])
        caso["seguimiento"] = caso.get("seguimiento", False) or bool(fila["seguimiento"])
        if fila["tipo"] not in caso["motivos"]:
            caso["motivos"].append(fila["tipo"])
        caso["confianza"] = min(caso["confianza"], CONFIANZA[fila["tipo"]], key=ORDEN.index)
    return [{"pregunta": c["pregunta"], "rol": c["rol"], "herramienta": c["herramienta"], "periodo": c["periodo"],
             "motivo": ", ".join(c["motivos"]), "confianza": "baja" if c["seguimiento"] else c["confianza"],
             "seguimiento": c["seguimiento"], "veces": len(c["veces"]), "ultima": c["ultima"]}
            for c in casos.values()]
