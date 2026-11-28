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
SIN_CENTRO = 30  # y los que se espera para volver a pedirlos si el centro no respondió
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
        # Sin el centro quedan los códigos. Se recuerda poco rato: no se le pregunta otra vez en cada mensaje.
        conocidos = {codigo: codigo for codigo in config.SEDES}
        _recordado.update(hasta=time.monotonic() + SIN_CENTRO, nombres=conocidos)
        return conocidos
    finally:
        cliente.cerrar()
    _recordado.update(hasta=time.monotonic() + VIGENCIA, nombres=conocidos)
    return conocidos


def _distintivo(nombre: str) -> str:
    """Lo que distingue a una sede: su nombre sin las palabras genéricas del inicio («Sede Norte» → «norte»)."""
    palabras = _plano(nombre).split()
    while palabras and palabras[0] in GENERICAS:
        palabras.pop(0)
    return " ".join(palabras)


DE_SEDE = r"(?:sede|estacion|grifo|local|sucursal|tienda)\s+(?:de\s+|del\s+)?(?:la\s+|el\s+)?"
TRAS_PREPOSICION = r"(?:en|de|del|para)\s+(?:la\s+|el\s+)?"
# Tras una preposición, lo que distingue a la sede solo vale si cierra la idea: «en norte», «en norte ayer». Con un
# sustantivo detrás («del principal combustible», «en el sur del país») no es la sede.
Y_NADA_MAS = r"(?=$|\s+(?:hoy|ayer|ahora|esta|este|en|y|o|durante|la\s+semana|el\s+mes)(?![a-z0-9ñ]))"


def _formas(codigo: str, nombre: str, propio_unico: bool, suelto: bool) -> list[str]:
    formas = [re.escape(_plano(codigo))]
    if _plano(nombre) == _plano(codigo):
        return formas
    formas.append(re.escape(_plano(nombre)))
    propio = _distintivo(nombre)
    if len(propio) >= 3 and propio_unico:
        formas.append(DE_SEDE + re.escape(propio))
        formas.append(TRAS_PREPOSICION + re.escape(propio) + Y_NADA_MAS)
        if suelto:
            formas.append(re.escape(propio))
    return formas


def nombradas(pregunta: str, de: dict[str, str], suelto: bool = False) -> list[str]:
    """
    Los códigos de las sedes que la pregunta nombra, en el orden de «de». Vale el código, el nombre completo y, tras la
    palabra «sede» o una preposición, lo que la distingue («la sede sur», «en norte»). Con «suelto» (una pregunta corta
    de seguimiento) vale también esa palabra sola: «¿y la norte?». Siempre palabras completas: «sur» no está en
    «surtidor». Si un nombre contiene a otro («San Juan» y «San Juan de Lurigancho»), gana el más largo.
    """
    texto = _plano(pregunta)
    distintivos = [_distintivo(nombre) for nombre in de.values()]
    halladas: list[tuple[int, int, str]] = []
    for codigo, nombre in de.items():
        for forma in _formas(codigo, nombre, distintivos.count(_distintivo(nombre)) == 1, suelto):
            for m in re.finditer(rf"(?<![a-z0-9ñ])(?:{forma})(?![a-z0-9ñ])", texto):
                halladas.append((m.start(), m.end(), codigo))
    firmes = {codigo for inicio, fin, codigo in halladas
              if not any(otra != codigo and i <= inicio and fin <= f and (f - i) > (fin - inicio)
                         for i, f, otra in halladas)}
    return [codigo for codigo in de if codigo in firmes]


HABLA_DE_SEDES = re.compile(r"\b(?:sedes?|grifos?|estacion(?:es)?|local(?:es)?|sucursal(?:es)?|otr[ao]s?|demas|amb[ao]s"
                            r"|total|tod[ao]s)\b")


def habla_de_sedes(pregunta: str, de: dict[str, str]) -> bool:
    """
    La pregunta dice algo de sedes aunque no se reconozca cuál («la sede Chiclayo», «la otra», «en total», «norte»
    suelto). Entonces no se hereda la sede del turno anterior: se pide elegir, antes que responder de la que no era.
    """
    texto = _plano(pregunta)
    if HABLA_DE_SEDES.search(texto):
        return True
    return any(len(d) >= 3 and re.search(rf"(?<![a-z0-9ñ]){re.escape(d)}(?![a-z0-9ñ])", texto)
               for d in (_distintivo(nombre) for codigo, nombre in de.items() if _plano(nombre) != _plano(codigo)))


def de_toda_la_empresa(pregunta: str) -> bool:
    return bool(TODA_LA_EMPRESA.search(_plano(pregunta)))


def lista(de: dict[str, str]) -> str:
    """«Estación principal (E01), Sede Norte (E02) o Sede Sur (E03)», para pedir que se elija una."""
    partes = [nombre if nombre == codigo else f"{nombre} ({codigo})" for codigo, nombre in de.items()]
    return partes[0] if len(partes) == 1 else ", ".join(partes[:-1]) + " o " + partes[-1]
