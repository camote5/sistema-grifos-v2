"""
El historial del asistente (docs/v2/backend.md 4.12): cada pregunta respondida y su respuesta, por persona, en un
archivo SQLite de esta máquina (IA_HISTORIAL, sobre un volumen). Así la conversación sigue ahí al actualizar la página,
al reiniciar el servicio o tras un despliegue. Es un registro para volver a mostrar lo ya respondido: el asistente nunca
lo usa para redactar. Si el archivo no se puede abrir o escribir, se registra y la pregunta se responde igual.
"""
import json
import logging
import sqlite3
from contextlib import closing
from datetime import datetime
from zoneinfo import ZoneInfo

from . import config

registro = logging.getLogger("asistente")
LIMA = ZoneInfo("America/Lima")
MAXIMO = 500    # turnos que se conservan por persona
POR_PAGINA = 50
# Lo que se guarda de una respuesta: lo que el panel y la app necesitan para volver a pintarla. El detalle crudo
# («datos») no: ocupa mucho y nadie lo muestra.
GUARDADO = ("respuesta", "bloques", "resumen", "herramienta", "origen", "verificada", "generadoEn", "contexto", "sede",
            "sedeNombre", "modelo", "eleccion", "aviso", "gesto", "novedad", "propio", "destino", "sugerencias", "guia")
ESQUEMA = """
CREATE TABLE IF NOT EXISTS turno (
    id INTEGER PRIMARY KEY AUTOINCREMENT, quien TEXT NOT NULL, cuando TEXT NOT NULL, pregunta TEXT NOT NULL,
    respuesta TEXT NOT NULL, inicio INTEGER NOT NULL DEFAULT 0);
CREATE INDEX IF NOT EXISTS turno_de_quien ON turno (quien, id);
"""


def quien(yo: dict) -> str | None:
    """De quién es el historial: su rol y su usuario, tal como los da /auth/yo con su token. Sin usuario, de nadie."""
    usuario = str(yo.get("username") or "").strip().lower()
    return f"{yo.get('rol')}:{usuario}" if usuario else None


def _abrir() -> sqlite3.Connection:
    conexion = sqlite3.connect(config.HISTORIAL, timeout=5)
    conexion.execute("PRAGMA journal_mode=WAL")   # dos procesos del servicio escriben en el mismo archivo
    conexion.executescript(ESQUEMA)
    return conexion


def guardar(de: str | None, pregunta: str, respuesta: dict, inicio: bool = False) -> int | None:
    """Guarda un turno y devuelve su número; None si no hay archivo configurado, no hay de quién, o no se pudo."""
    if not config.HISTORIAL or not de:
        return None
    cuerpo = json.dumps({k: respuesta[k] for k in GUARDADO if k in respuesta}, ensure_ascii=False, default=str)
    try:
        with closing(_abrir()) as conexion, conexion:
            numero = conexion.execute(
                "INSERT INTO turno (quien, cuando, pregunta, respuesta, inicio) VALUES (?, ?, ?, ?, ?)",
                (de, datetime.now(LIMA).isoformat(timespec="seconds"), pregunta, cuerpo, int(inicio))).lastrowid
            # Las novedades tienen su propio tope (novedades.GUARDADAS): aquí solo cuenta la conversación.
            conexion.execute("DELETE FROM turno WHERE quien = ? AND json_extract(respuesta, '$.novedad') IS NULL AND "
                             "id <= (SELECT id FROM turno WHERE quien = ? AND json_extract(respuesta, '$.novedad') "
                             "IS NULL ORDER BY id DESC LIMIT 1 OFFSET ?)", (de, de, MAXIMO))
            return numero
    except (sqlite3.Error, OSError) as error:
        registro.warning("no se pudo guardar el historial: %s", error)
        return None


def leer(de: str | None, antes: int | None = None, limite: int = POR_PAGINA) -> dict:
    """Los últimos «limite» turnos de esa persona anteriores al turno «antes», del más viejo al más nuevo."""
    vacio = {"turnos": [], "hayMas": False}
    if not config.HISTORIAL or not de:
        return vacio
    try:
        with closing(_abrir()) as conexion:
            filas = conexion.execute(
                "SELECT id, cuando, pregunta, respuesta, inicio FROM turno WHERE quien = ? AND (? IS NULL OR id < ?) "
                "ORDER BY id DESC LIMIT ?", (de, antes, antes, limite + 1)).fetchall()
    except (sqlite3.Error, OSError) as error:
        registro.warning("no se pudo leer el historial: %s", error)
        return vacio
    turnos = []
    for numero, cuando, pregunta, respuesta, inicio in reversed(filas[:limite]):
        try:
            turnos.append({"id": numero, "cuando": cuando, "pregunta": pregunta, "inicio": bool(inicio),
                           "respuesta": json.loads(respuesta)})
        except ValueError:
            continue   # un turno ilegible no impide leer los demás
    return {"turnos": turnos, "hayMas": len(filas) > limite}


def borrar(de: str | None) -> int:
    """Borra el historial de esa persona; devuelve cuántos turnos tenía."""
    if not config.HISTORIAL or not de:
        return 0
    try:
        with closing(_abrir()) as conexion, conexion:
            return conexion.execute("DELETE FROM turno WHERE quien = ?", (de,)).rowcount
    except (sqlite3.Error, OSError) as error:
        registro.warning("no se pudo borrar el historial: %s", error)
        return 0


def copiar(salida) -> bool:
    """Una copia coherente del archivo (aunque se esté escribiendo) hacia «salida»; False si no hay archivo."""
    import os
    import tempfile
    if not config.HISTORIAL or not os.path.exists(config.HISTORIAL):
        return False
    with tempfile.TemporaryDirectory() as carpeta:
        copia = os.path.join(carpeta, "historial.db")
        with closing(sqlite3.connect(config.HISTORIAL)) as origen, closing(sqlite3.connect(copia)) as destino:
            origen.backup(destino)
        with open(copia, "rb") as archivo:
            salida.write(archivo.read())
    return True


if __name__ == "__main__":   # python -m asistente.historial > copia.db  (lo usa despliegue/scripts/respaldo.sh)
    import sys
    sys.exit(0 if copiar(sys.stdout.buffer) else 3)
