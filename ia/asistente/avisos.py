"""
Avisos por iniciativa (docs/v2/backend.md 4.28): sin que nadie pregunte, el asistente revisa los hallazgos de la
analítica (4.27), decide cuáles merecen aviso, los redacta y los deja en el chat de la persona.

Reparto: la analítica calcula; aquí se decide con reglas fijas (qué es nuevo, qué empeoró, qué ya se dijo) y el modelo
redacta. Ninguna cifra sale del modelo: la redacción pasa por la misma verificación que las respuestas, y si no la
pasa sale la plantilla. Todo aviso propone revisar algo; decidir es de la persona.

No hay proceso propio: la revisión la pide el panel o la app con el token de quien mira, así el asistente sigue sin
credenciales. Lo ya avisado se recuerda en el mismo archivo del historial.
"""
import logging
import re
import sqlite3
from contextlib import closing
from dataclasses import dataclass
from datetime import date, datetime, timedelta
from decimal import Decimal

from . import config, formato
from . import historial as guardado
from .api_grifo import ClienteGrifo, ErrorApi
from .herramientas import LIMA, SIN_SERVICIO, bloque

registro = logging.getLogger("asistente")

ESQUEMA = """
CREATE TABLE IF NOT EXISTS aviso (
    quien TEXT NOT NULL, clave TEXT NOT NULL, estado TEXT NOT NULL, gravedad INTEGER NOT NULL, cuando TEXT NOT NULL,
    PRIMARY KEY (quien, clave));
CREATE TABLE IF NOT EXISTS revision (quien TEXT PRIMARY KEY, cuando TEXT NOT NULL, leido INTEGER NOT NULL DEFAULT 0);
"""
PROBLEMA, MEJORA, RECONOCIMIENTO = "problema", "mejora", "reconocimiento"
DIAS = 30   # la ventana de los hallazgos (la fija la analítica)


@dataclass(frozen=True)
class Aviso:
    clave: str
    estado: str          # problema, mejora o reconocimiento
    gravedad: int
    motivo: str          # por qué se avisa ahora: nuevo, empeoro, sigue, mejoro, reconocimiento
    hechos: dict         # lo único que el modelo puede citar
    plantilla: str
    titulo: str
    renglones: list[str]
    contexto: dict


# ---------- juntar ----------

def hallazgos(cliente: ClienteGrifo) -> list[dict] | None:
    """Los hallazgos de la analítica con el token de quien mira; None si no está disponible o no le corresponde."""
    if not config.ANALITICA_URL:
        return None
    lector = cliente.con_base(config.ANALITICA_URL)
    try:
        filas = lector.get("/analitica/v1/hallazgos")
    except ErrorApi as error:
        if SIN_SERVICIO(error.estado) or error.estado == 403:
            return None
        raise
    except ValueError:
        return None
    finally:
        lector.cerrar()
    return filas if isinstance(filas, list) else None


# ---------- decidir ----------

def _estado(h: dict) -> str:
    if h["tipo"] == "caja_impecable_operador":
        return RECONOCIMIENTO
    return PROBLEMA if h.get("gravedad", 0) >= 1 else MEJORA


def decidir(lista: list[dict], avisados: dict[str, dict], hoy: date, tope: int | None = None) -> list[tuple[dict, str]]:
    """
    Qué hallazgos se avisan ahora y por qué. «avisados»: clave → {estado, gravedad, cuando} de lo ya dicho.
    - Nunca avisado: se avisa un problema o un reconocimiento. Una mejora de algo que nunca se avisó no dice nada.
    - Ya avisado como problema: se vuelve si se corrigió (seguimiento), si subió de gravedad, o como recordatorio
      pasados IA_AVISOS_RECORDAR_DIAS.
    - Ya avisado como mejora o reconocimiento: solo se vuelve si ahora es un problema.
    Lo más grave primero; como mucho «tope» por revisión (lo demás espera a la siguiente).
    """
    tope = config.AVISOS_TOPE if tope is None else tope
    elegidos = []
    for h in lista:
        estado, antes = _estado(h), avisados.get(h["clave"])
        if antes is None:
            motivo = "nuevo" if estado == PROBLEMA else "reconocimiento" if estado == RECONOCIMIENTO else None
        elif antes["estado"] == PROBLEMA:
            dias = (hoy - date.fromisoformat(antes["cuando"][:10])).days
            motivo = ("mejoro" if estado == MEJORA
                      else "empeoro" if estado == PROBLEMA and h["gravedad"] > antes["gravedad"]
                      else "sigue" if estado == PROBLEMA and dias >= config.AVISOS_RECORDAR_DIAS else None)
        else:
            motivo = "nuevo" if estado == PROBLEMA else None
        if motivo:
            elegidos.append((h, motivo))
    orden = {"empeoro": 0, "nuevo": 1, "sigue": 2, "mejoro": 3, "reconocimiento": 4}
    elegidos.sort(key=lambda par: (-par[0].get("gravedad", 0), orden[par[1]], par[0]["clave"]))
    return elegidos[:tope]


# ---------- redactar ----------

def _fecha(iso: str) -> str:
    return date.fromisoformat(iso).strftime("%d/%m/%Y")


def _cifras(c: dict) -> dict:
    return {"cierres": c["cierres"], "descuadrados": c["descuadres"],
            "porcentaje_descuadrado": formato.porcentaje(c["porcentaje"]) if c.get("porcentaje") is not None else None,
            "faltante": formato.soles(c["faltante"]), "sobrante": formato.soles(c["sobrante"])}


def armar(h: dict, motivo: str) -> Aviso:
    """El aviso de un hallazgo: hechos, plantilla y estructura, todo desde sus cifras."""
    estado, c, a = _estado(h), h["cifras"], h["anterior"]
    nombre, sede = h["sujeto"]["nombre"], h["estacionCodigo"]
    desde, hasta = _fecha(h["ventana"]["desde"]), _fecha(h["ventana"]["hasta"])
    es_turno = h["tipo"] == "caja_descuadre_turno"
    quien = f"el turno {nombre} de {sede}" if es_turno else f"{nombre} ({sede})"
    requiere_dueno = estado == PROBLEMA and h["gravedad"] >= 3
    hechos = {"tipo": h["tipo"], "motivo_del_aviso": motivo, "sede": sede,
              "turno" if es_turno else "trabajador": nombre, "desde": desde, "hasta": hasta, "dias_del_periodo": DIAS,
              "periodo": _cifras(c), "periodo_anterior": _cifras(a), "gravedad": h.get("gravedad", 0),
              "requiere_aprobacion_del_dueno": requiere_dueno}
    if es_turno:
        hechos["personas_con_descuadre"] = c["operadoresConDescuadre"]
    antes = (f"En los {DIAS} días anteriores fueron {a['descuadres']} de {a['cierres']}." if a["cierres"]
             else f"En los {DIAS} días anteriores no tuvo cierres.")
    dinero = f"faltante de {formato.soles(c['faltante'])}" + (
        f" y sobrante de {formato.soles(c['sobrante'])}" if c["sobrante"] else "")
    if estado == RECONOCIMIENTO:
        titulo = f"Reconocimiento: {nombre} cuadra todas sus cajas"
        plantilla = (f"{quien} cerró {c['cierres']} cajas entre el {desde} y el {hasta} sin un solo descuadre. "
                     "Conviene reconocérselo; un incentivo lo decide quien administra.")
        propuesta = "Propuesta: reconocer su trabajo; el incentivo lo decides tú."
    elif estado == MEJORA:
        titulo = f"Seguimiento: {nombre} corrigió sus cierres"
        plantilla = (f"{quien} ya no descuadra: {c['descuadres']} de {c['cierres']} cierres entre el {desde} y el "
                     f"{hasta}. {antes}")
        propuesta = "Propuesta: nada que corregir; conviene decírselo."
    elif es_turno:
        titulo = f"Cajas que no cuadran en el turno {nombre} de {sede}"
        plantilla = (f"En {quien} descuadraron {c['descuadres']} de {c['cierres']} cierres entre el {desde} y el "
                     f"{hasta} ({formato.porcentaje(c['porcentaje'])}), con {dinero}, entre "
                     f"{c['operadoresConDescuadre']} personas: no parece cosa de una sola. {antes} Conviene revisar "
                     "cómo se cierra la caja en ese turno y el fondo con que se abre.")
        propuesta = "Propuesta: revisar el procedimiento de cierre y el fondo de caja de ese turno."
    else:
        titulo = f"Cajas que no cuadran: {nombre}"
        plantilla = (f"{quien} descuadró {c['descuadres']} de sus {c['cierres']} cierres entre el {desde} y el "
                     f"{hasta} ({formato.porcentaje(c['porcentaje'])}), con {dinero}. {antes} Conviene revisar con "
                     "esa persona sus cierres y el conteo del efectivo.")
        propuesta = "Propuesta: revisar con esa persona sus cierres y el conteo del efectivo."
    if requiere_dueno:
        plantilla += " Por el monto o la frecuencia, cualquier medida le corresponde aprobarla al dueño."
        propuesta += " Cualquier medida le corresponde aprobarla al dueño."
    renglones = [f"Periodo: del {desde} al {hasta}"]
    if estado != RECONOCIMIENTO:
        renglones += [f"Cierres descuadrados: {c['descuadres']} de {c['cierres']}"
                      + (f" ({formato.porcentaje(c['porcentaje'])})" if c["descuadres"] else ""),
                      f"Faltante: {formato.soles(c['faltante'])}" + (
                          f" · Sobrante: {formato.soles(c['sobrante'])}" if c["sobrante"] else ""),
                      f"{DIAS} días anteriores: {a['descuadres']} de {a['cierres']}"]
    else:
        renglones.append(f"Cierres sin descuadre: {c['cierres']}")
    renglones.append(propuesta)
    contexto = {"herramienta": "aviso", "tipo": h["tipo"], "sede": sede, "motivo": motivo,
                ("turno" if es_turno else "trabajador"): nombre}
    return Aviso(h["clave"], estado, h.get("gravedad", 0), motivo, hechos, plantilla, titulo, renglones, contexto)


# Lo que un aviso nunca dice: acusa o decide por la persona. Si el modelo lo escribe, sale la plantilla.
PROHIBIDO = re.compile(r"\brob[oóa]\w*|\bhurt\w*|\bculpa\w*|\bfraud\w*|\bdeshonest\w*|\bmint\w+|\bladr\w+"
                       r"|\binvestiga\w*|\bsanci[oó]n\w*|\bdespid\w*|\bdespedir\w*|\bdenunci\w*", re.IGNORECASE)


def reparos(texto: str, aviso: Aviso) -> list[str]:
    """Por qué no se acepta una redacción (aparte de las cifras): vacío si está bien."""
    faltas = []
    sujeto = aviso.contexto.get("trabajador") or aviso.contexto.get("turno") or ""
    if sujeto.lower() not in texto.lower():
        faltas.append("no nombra a quien trata el aviso")
    if PROHIBIDO.search(texto):
        faltas.append("acusa o decide: " + PROHIBIDO.search(texto).group(0))
    if aviso.hechos.get("requiere_aprobacion_del_dueno") and "dueño" not in texto.lower():
        faltas.append("no dice que la medida la aprueba el dueño")
    return faltas


# ---------- recordar ----------

def _abrir() -> sqlite3.Connection:
    conexion = sqlite3.connect(config.HISTORIAL, timeout=5)
    conexion.execute("PRAGMA journal_mode=WAL")
    conexion.executescript(guardado.ESQUEMA + ESQUEMA)   # los avisos se cuentan sobre la tabla de turnos
    return conexion


def avisados(de: str) -> dict[str, dict]:
    with closing(_abrir()) as conexion:
        return {clave: {"estado": estado, "gravedad": gravedad, "cuando": cuando} for clave, estado, gravedad, cuando
                in conexion.execute("SELECT clave, estado, gravedad, cuando FROM aviso WHERE quien = ?", (de,))}


def _anotar(de: str, aviso: Aviso, ahora: datetime) -> None:
    with closing(_abrir()) as conexion, conexion:
        conexion.execute("INSERT INTO aviso (quien, clave, estado, gravedad, cuando) VALUES (?, ?, ?, ?, ?) "
                         "ON CONFLICT (quien, clave) DO UPDATE SET estado = excluded.estado, "
                         "gravedad = excluded.gravedad, cuando = excluded.cuando",
                         (de, aviso.clave, aviso.estado, aviso.gravedad, ahora.isoformat(timespec="seconds")))


def _toca_revisar(de: str, ahora: datetime) -> bool:
    with closing(_abrir()) as conexion:
        fila = conexion.execute("SELECT cuando FROM revision WHERE quien = ?", (de,)).fetchone()
    return fila is None or ahora - datetime.fromisoformat(fila[0]) >= timedelta(hours=config.AVISOS_CADA_HORAS)


def _revisado(de: str, ahora: datetime) -> None:
    with closing(_abrir()) as conexion, conexion:
        conexion.execute("INSERT INTO revision (quien, cuando) VALUES (?, ?) ON CONFLICT (quien) DO UPDATE SET "
                         "cuando = excluded.cuando", (de, ahora.isoformat(timespec="seconds")))


def sin_leer(de: str | None) -> int:
    """Cuántos avisos tiene esa persona en su historial después del último que marcó como leído."""
    if not config.HISTORIAL or not de:
        return 0
    try:
        with closing(_abrir()) as conexion:
            fila = conexion.execute("SELECT leido FROM revision WHERE quien = ?", (de,)).fetchone()
            return conexion.execute("SELECT count(*) FROM turno WHERE quien = ? AND id > ? AND pregunta = ''",
                                    (de, fila[0] if fila else 0)).fetchone()[0]
    except (sqlite3.Error, OSError) as error:
        registro.warning("no se pudieron contar los avisos: %s", error)
        return 0


def marcar_leidos(de: str | None) -> None:
    if not config.HISTORIAL or not de:
        return
    try:
        with closing(_abrir()) as conexion, conexion:
            ultimo = conexion.execute("SELECT coalesce(max(id), 0) FROM turno WHERE quien = ?", (de,)).fetchone()[0]
            conexion.execute("INSERT INTO revision (quien, cuando, leido) VALUES (?, ?, ?) ON CONFLICT (quien) DO "
                             "UPDATE SET leido = excluded.leido", (de, "2000-01-01T00:00:00-05:00", ultimo))
    except (sqlite3.Error, OSError) as error:
        registro.warning("no se pudieron marcar los avisos: %s", error)


# ---------- revisar ----------

def revisar(de: str | None, cliente: ClienteGrifo, redactar, ahora: datetime | None = None,
            forzar: bool = False) -> list[dict]:
    """
    La revisión que pide el panel o la app: devuelve los avisos nuevos (ya guardados en el historial de la persona).
    «redactar(aviso) -> (texto, modelo) | None» escribe el aviso con el modelo y verifica sus cifras; None deja la
    plantilla. Sin historial configurado no hay dónde recordar lo avisado: no se avisa nada.
    """
    if not config.HISTORIAL or not de:
        return []
    ahora = ahora or datetime.now(LIMA)
    try:
        if not forzar and not _toca_revisar(de, ahora):
            return []
        lista = hallazgos(cliente)
        if lista is None:
            return []   # sin analítica no se da por revisado: se vuelve a intentar en la siguiente
        _revisado(de, ahora)
        nuevos = []
        for h, motivo in decidir(lista, avisados(de), ahora.date()):
            aviso = armar(h, motivo)
            escrito = redactar(aviso)
            texto, modelo = escrito if escrito else (aviso.plantilla, None)
            respuesta = {"respuesta": texto, "resumen": texto, "bloques": [bloque(aviso.titulo, aviso.renglones)],
                         "herramienta": "aviso", "origen": "modelo" if escrito else "plantilla", "verificada": True,
                         "generadoEn": ahora.isoformat(timespec="seconds"), "contexto": aviso.contexto,
                         "modelo": modelo, "eleccion": "iniciativa", "aviso": True}
            numero = guardado.guardar(de, "", respuesta)
            if numero is None:
                continue   # no se pudo guardar: no se da por avisado
            _anotar(de, aviso, ahora)
            nuevos.append({"id": numero, "cuando": respuesta["generadoEn"], "pregunta": "", "inicio": False,
                           "respuesta": respuesta})
        return nuevos
    except (sqlite3.Error, OSError) as error:
        registro.warning("no se pudo revisar los avisos: %s", error)
        return []
