"""
Las sedes por su nombre (docs/v2/backend.md 4.22). Solo en el centro: el dueño escribe «sede norte» y no «E02». Los
nombres salen de GET /api/v1/sedes del centro y se recuerdan unos minutos; si el centro no responde, quedan los códigos.
"""
import re
import time
import unicodedata
from collections.abc import Callable

from . import config
from .api_grifo import ClienteGrifo, ErrorApi

VIGENCIA = 300  # segundos que se recuerdan los nombres
_recordado: dict = {"hasta": 0.0, "nombres": {}}

# Palabras que no distinguen a una sede de otra: «Sede Norte» se distingue por «norte».
GENERICAS = {"sede", "estacion", "grifo", "local", "sucursal", "tienda", "de", "del", "la", "el", "los", "las"}
TODA_LA_EMPRESA = re.compile(r"\btod[oa]s\s+l[oa]s\s+(?:sedes|grifos|estaciones|locales)\b|\btoda\s+la\s+empresa\b"
                             r"|\bcada\s+sede\b|\blas\s+(?:tres|dos)\s+sedes\b")


def olvidar() -> None:
    _recordado.update(hasta=0.0, nombres={})


def _plano(texto: str) -> str:
    """En minúsculas, sin tildes y con todo lo que no es letra o número vuelto espacio."""
    sin_tildes = "".join(c for c in unicodedata.normalize("NFD", texto.lower()) if unicodedata.category(c) != "Mn")
    return " ".join(re.sub(r"[^a-z0-9ñ]+", " ", sin_tildes).split())


def nombres(abrir: Callable[[], ClienteGrifo] | None) -> dict[str, str]:
    """
    Código → nombre de cada sede de IA_SEDES. Una sede sin nombre conocido lleva su código. «abrir» da un cliente del
    centro con el token de quien pregunta; solo se usa si lo recordado ya venció. Sin él (no se conoce el centro), o si
    el centro no responde o no deja entrar, quedan los códigos y no se recuerda nada.
    """
    if time.monotonic() < _recordado["hasta"] and set(_recordado["nombres"]) == set(config.SEDES):
        return _recordado["nombres"]
    conocidos = {codigo: codigo for codigo in config.SEDES}
    if abrir is None:
        return conocidos
    cliente = abrir()
    try:
        for sede in cliente.get("/api/v1/sedes"):
            codigo = str(sede.get("codigo") or "").upper()
            if codigo in conocidos and str(sede.get("nombre") or "").strip():
                conocidos[codigo] = " ".join(str(sede["nombre"]).split())
    except (ErrorApi, ValueError, TypeError, AttributeError):
        return {codigo: codigo for codigo in config.SEDES}
    finally:
        cliente.cerrar()
    _recordado.update(hasta=time.monotonic() + VIGENCIA, nombres=conocidos)
    return conocidos


def _distintivo(nombre: str) -> str:
    return " ".join(p for p in _plano(nombre).split() if p not in GENERICAS)


def nombradas(pregunta: str, de: dict[str, str]) -> list[str]:
    """
    Los códigos de las sedes que la pregunta nombra, en el orden de «de». Vale el código, el nombre completo y, tras una
    preposición o la palabra «sede», lo que la distingue («en norte», «la sede sur»). Siempre palabras completas: «sur»
    no está en «surtidor», y «el principal problema» no es la Estación principal.
    """
    texto = _plano(pregunta)
    distintivos = [_distintivo(nombre) for nombre in de.values()]
    encontradas = []
    for codigo, nombre in de.items():
        formas = [re.escape(_plano(codigo))]
        if _plano(nombre) != _plano(codigo):
            formas.append(re.escape(_plano(nombre)))
            propio = _distintivo(nombre)
            if len(propio) >= 3 and distintivos.count(propio) == 1:
                formas.append(r"(?:(?:sede|estacion|grifo|local|sucursal|tienda)\s+(?:de\s+|del\s+)?(?:la\s+|el\s+)?"
                              r"|(?:en|de|del|para)\s+(?:la\s+|el\s+)?)" + re.escape(propio))
        if any(re.search(rf"(?<![a-z0-9ñ])(?:{forma})(?![a-z0-9ñ])", texto) for forma in formas):
            encontradas.append(codigo)
    return encontradas


def de_toda_la_empresa(pregunta: str) -> bool:
    return bool(TODA_LA_EMPRESA.search(_plano(pregunta)))


def lista(de: dict[str, str]) -> str:
    """«Estación principal (E01), Sede Norte (E02) o Sede Sur (E03)», para pedir que se elija una."""
    partes = [nombre if nombre == codigo else f"{nombre} ({codigo})" for codigo, nombre in de.items()]
    return partes[0] if len(partes) == 1 else ", ".join(partes[:-1]) + " o " + partes[-1]
