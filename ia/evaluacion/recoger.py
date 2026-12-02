"""
Vuelve los tropiezos del asistente (docs/v2/backend.md 4.30) casos del banco de preguntas, con una persona en medio:

    GRIFO_TOKEN=<sesión del dueño> python -m evaluacion.recoger --url https://…/api/v1/asistente/retrospectiva/candidatos
    python -m evaluacion.recoger --archivo /ruta/retrospectiva.db
    python -m evaluacion.recoger --incorporar

Los dos primeros dejan en evaluacion/candidatos.json (fuera del repositorio) los candidatos que el banco aún no tiene,
con «confirmado» en false. Ahí se revisan: se corrige la consulta y el periodo si hace falta, se cambian los nombres
reales por ficticios y se marca «confirmado»: true. --incorporar pasa los confirmados al banco. Nada entra solo: un
caso mal etiquetado mediría mal a todos los modelos. El token se lee del entorno y no se escribe en ningún lado.
"""
import argparse
import json
import os
from pathlib import Path

import httpx

from asistente import config, retrospectiva

from . import puntaje

CANDIDATOS = Path(__file__).parent / "candidatos.json"
# Lo que un caso del banco lleva; lo demás de un candidato (confianza, veces…) es para quien lo revisa.
DEL_CASO = ("pregunta", "rol", "herramienta", "periodo", "trabajador", "elemento", "comprobante", "historial")


def _leer(ruta: Path) -> list[dict]:
    return json.loads(ruta.read_text(encoding="utf-8")) if ruta.exists() else []


def _escribir(ruta: Path, casos: list[dict]) -> None:
    ruta.write_text(json.dumps(casos, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")


def _clave(caso: dict) -> tuple:
    return caso.get("rol"), retrospectiva.clave(caso.get("pregunta") or "")


def desde_la_url(url: str, token: str) -> list[dict]:
    respuesta = httpx.get(url, headers={"Authorization": f"Bearer {token}"}, timeout=30)
    respuesta.raise_for_status()
    return respuesta.json()["candidatos"]


def desde_el_archivo(ruta: Path) -> list[dict]:
    anterior, config.RETROSPECTIVA = config.RETROSPECTIVA, str(ruta)
    try:
        return retrospectiva.candidatos()
    finally:
        config.RETROSPECTIVA = anterior


def recoger(recibidos: list[dict], banco: Path = puntaje.BANCO, candidatos: Path = CANDIDATOS) -> int:
    """Agrega a «candidatos» los recibidos que no están en el banco ni ya en la lista; devuelve cuántos agregó."""
    pendientes = _leer(candidatos)
    vistos = {_clave(c) for c in _leer(banco)} | {_clave(c) for c in pendientes}
    nuevos = []
    for caso in recibidos:
        if _clave(caso) in vistos or not (caso.get("pregunta") or "").strip():
            continue
        vistos.add(_clave(caso))
        nuevos.append(caso | {"confirmado": False})
    if nuevos:
        _escribir(candidatos, pendientes + nuevos)
    return len(nuevos)


def incorporar(banco: Path = puntaje.BANCO, candidatos: Path = CANDIDATOS) -> int:
    """
    Pasa al banco los candidatos con «confirmado»: true y deja en la lista los demás. El banco resultante se valida
    entero antes de escribirlo: si un caso confirmado está mal, no se toca nada.
    """
    pendientes = _leer(candidatos)
    actuales = _leer(banco)
    vistos = {_clave(c) for c in actuales}
    entran, quedan = [], []
    for caso in pendientes:
        if caso.get("confirmado") is not True:
            quedan.append(caso)
        elif _clave(caso) not in vistos:
            vistos.add(_clave(caso))
            entran.append({campo: caso[campo] for campo in DEL_CASO if caso.get(campo) is not None}
                          | {"origen": "retrospectiva", "motivo": caso.get("motivo") or ""})
    if not entran:
        if len(quedan) != len(pendientes):
            _escribir(candidatos, quedan)   # los confirmados que el banco ya tenía salen de la lista
        return 0
    prueba = banco.with_suffix(".nuevo.json")
    _escribir(prueba, actuales + entran)
    try:
        puntaje.cargar_banco(prueba)
        os.replace(prueba, banco)
    finally:
        prueba.unlink(missing_ok=True)
    _escribir(candidatos, quedan)
    return len(entran)


def main() -> int:
    parser = argparse.ArgumentParser(description="Vuelve los tropiezos del asistente casos del banco de preguntas.")
    origen = parser.add_mutually_exclusive_group(required=True)
    origen.add_argument("--url", help="la ruta /api/v1/asistente/retrospectiva/candidatos (token del dueño en GRIFO_TOKEN)")
    origen.add_argument("--archivo", type=Path, help="un archivo de retrospectiva (una copia del de la máquina)")
    origen.add_argument("--incorporar", action="store_true", help="pasa al banco los candidatos confirmados")
    args = parser.parse_args()
    if args.incorporar:
        print(f"{incorporar()} casos nuevos en {puntaje.BANCO.name}")
        return 0
    if args.url:
        token = os.environ.get("GRIFO_TOKEN", "").strip()
        if not token:
            parser.error("define GRIFO_TOKEN con el token de la sesión del dueño")
        recibidos = desde_la_url(args.url, token)
    else:
        recibidos = desde_el_archivo(args.archivo)
    print(f"{recoger(recibidos)} candidatos nuevos en {CANDIDATOS} (de {len(recibidos)} recibidos). "
          "Revísalos, marca «confirmado»: true y corre --incorporar.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
