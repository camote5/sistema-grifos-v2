"""
Novedades en el chat (docs/v2/backend.md 4.28 y 4.29): lo que la sede anotó (un comprobante rechazado, una caja que no
cuadra, un precio nuevo…) llega al chat de quien mira como un mensaje del asistente.

Sin modelo: cada texto sale de una plantilla fija con los datos de la novedad, así no gasta GPU ni puede inventar una
cifra. La API que se consulta es la de quien mira, con su token: el administrador ve lo de su sede y el dueño, en el
centro, lo de todas. El último número visto por persona queda en el mismo archivo del historial (tabla «novedad_vista»).
"""
import json
import logging
import sqlite3
from contextlib import closing
from datetime import datetime
from decimal import Decimal

from . import avisos, config, conversacion, formato
from . import historial as guardado
from .api_grifo import ClienteGrifo, ErrorApi
from .herramientas import LIMA

registro = logging.getLogger("asistente")

ESQUEMA = "CREATE TABLE IF NOT EXISTS novedad_vista (quien TEXT PRIMARY KEY, numero INTEGER NOT NULL);"
TOPE = 20          # mensajes por revisión: si hay más, las últimas 19 y un resumen
GUARDADAS = 200    # novedades que se conservan por persona, aparte de los 500 turnos de la conversación
PEDIDAS = 100      # el máximo que entrega la API de una vez
TRANQUILO, ALERTA, CONTENTO, PENSANDO = "tranquilo", "alerta", "contento", "pensando"
GESTOS = {"comprobante_rechazado": ALERTA, "caja_con_faltante": ALERTA, "estacion_bloqueada": ALERTA,
          "estacion_desbloqueada": TRANQUILO, "precio_cambiado": TRANQUILO, "tanque_sin_stock": ALERTA,
          "ingreso_pendiente": TRANQUILO, "activacion_pendiente": TRANQUILO}


# A qué sección del panel lleva cada novedad (4.28): el nombre de la sección, no su ruta, que es cosa del panel.
DESTINOS = {"comprobante_rechazado": "comprobantes", "caja_con_faltante": "cajas", "estacion_bloqueada": "estaciones",
            "estacion_desbloqueada": "estaciones", "precio_cambiado": "combustibles", "tanque_sin_stock": "tanques",
            "ingreso_pendiente": "solicitudes", "activacion_pendiente": "solicitudes"}


def gesto(tipo: str) -> str:
    return GESTOS.get(tipo, TRANQUILO)


def destino(tipo: str) -> str | None:
    return DESTINOS.get(tipo)


def _comprobante(d: dict, en: str) -> str:
    motivo = (d.get("motivo") or "").strip()
    return (f"Se rechazó el comprobante {d['comprobante']}{en}: SUNAT dice «{motivo}»." if motivo
            else f"Se rechazó el comprobante {d['comprobante']}{en}.")


def _caja(d: dict, en: str) -> str:
    diferencia = Decimal(str(d["diferencia"]))
    turno = f" (turno {d['turno']})" if d.get("turno") else ""
    return (f"La caja de {d['operador']}{turno} cerró con {formato.soles(abs(diferencia))} "
            f"de {'menos' if diferencia < 0 else 'más'}{en}.")


def _bloqueo(d: dict, en: str) -> str:
    motivo = (d.get("motivo") or "").strip().rstrip(".")
    return f"La estación quedó bloqueada{en}: {motivo}." if motivo else f"La estación quedó bloqueada{en}."


def _precio(d: dict, en: str) -> str:
    nuevo = formato.soles(str(d["nuevo"]))
    if d.get("anterior") is None:
        return f"{d['combustible']} ahora está a {nuevo}{en}."
    return f"{d['combustible']} pasó de {formato.soles(str(d['anterior']))} a {nuevo}{en}."


PLANTILLAS = {
    "comprobante_rechazado": _comprobante,
    "caja_con_faltante": _caja,
    "estacion_bloqueada": _bloqueo,
    "estacion_desbloqueada": lambda d, en: f"La estación volvió a operar{en}.",
    "precio_cambiado": _precio,
    "tanque_sin_stock": lambda d, en: (f"El tanque {d['tanque']} ({d['combustible']}) se quedó sin stock según las "
                                       f"ventas{en}."),
    "ingreso_pendiente": lambda d, en: (f"{d['operador']} pide ingresar en la terminal {d['terminal']} y espera tu "
                                        f"aprobación{en}."),
    # un equipo nuevo (4.1): el administrador le asigna su terminal y lo aprueba en «Solicitudes de ingreso»
    "activacion_pendiente": lambda d, en: (f"El equipo «{d['equipo']}» pide activarse como terminal{en}: asígnale su "
                                           f"terminal y apruébalo."),
}


def texto(novedad: dict, rol: str) -> str:
    """
    La frase de una novedad. Al dueño se le dice de qué sede es (« en <sede>» antes del punto o de los dos puntos).
    Un tipo desconocido o un dato que falta lanza KeyError, TypeError o ValueError: esa novedad no se cuenta.
    """
    donde = (novedad.get("sedeNombre") or novedad.get("sede")) if rol == "DUENO" else None
    return PLANTILLAS[novedad["tipo"]](novedad["datos"], f" en {donde}" if donde else "")


def _propio(novedad: dict, rol: str, usuario: str) -> bool:
    """
    Lo hizo quien mira: queda en su chat ya leído. El dueño no tiene cuenta propia en la sede: lo que ordena desde el
    centro (un bloqueo) lo firma su cuenta espejo, «<usuario del centro, 33 letras como mucho>@centro»
    (DuenoDelCentro.nombreLocal); solo cuenta si mira a través del centro, así un administrador que se llame igual no
    pasa por el dueño. En el centro se compara solo con ese nombre espejo: lo que hizo un administrador de la sede con
    el mismo usuario que el dueño no es del dueño. Un precio que no fijó el sistema (origen distinto de AUTOMATICO, y
    no cambiado en la sede) se toma como suyo.
    """
    autor = novedad.get("autor")
    if autor and autor == (f"{usuario[:33]}@centro" if config.SEDES else usuario):
        return True
    datos = novedad.get("datos")
    origen = datos.get("origen") if isinstance(datos, dict) else None
    return rol == "DUENO" and novedad.get("tipo") == "precio_cambiado" and origen not in (None, "AUTOMATICO")


def _mensaje(novedad: dict, rol: str, usuario: str) -> dict:
    escrito = texto(novedad, rol)
    return {"respuesta": escrito, "bloques": conversacion.bloques(escrito), "resumen": None, "herramienta": "novedad",
            "origen": "plantilla", "verificada": True, "generadoEn": novedad.get("cuando"),
            "sede": novedad.get("sede"), "sedeNombre": novedad.get("sedeNombre"), "modelo": None,
            "eleccion": "iniciativa", "aviso": True, "novedad": novedad["tipo"], "gesto": gesto(novedad["tipo"]),
            "propio": _propio(novedad, rol, usuario)} | ({"destino": destino(novedad["tipo"])} if destino(novedad["tipo"]) else {})


def _resumen(cuantas: int, resumidas: list[dict], rol: str, usuario: str, cuando: str | None) -> dict:
    """«Y N novedades más…»: alerta si alguna de las que se conocen lo era; propio solo si todas lo eran."""
    escrito = f"Y {cuantas} novedades más mientras no mirabas."
    sedes = {n.get("sede") for n in resumidas}
    una = resumidas[0] if len(sedes) == 1 and resumidas else {}
    return {"respuesta": escrito, "bloques": conversacion.bloques(escrito), "resumen": None, "herramienta": "novedad",
            "origen": "plantilla", "verificada": True, "generadoEn": cuando, "sede": una.get("sede"),
            "sedeNombre": una.get("sedeNombre"), "modelo": None, "eleccion": "iniciativa", "aviso": True,
            "novedad": "resumen",
            "gesto": ALERTA if any(gesto(n.get("tipo")) == ALERTA for n in resumidas) else TRANQUILO,
            "propio": bool(resumidas) and cuantas == len(resumidas) and all(_propio(n, rol, usuario) for n in resumidas)}


# ---------- recordar ----------

def _abrir() -> sqlite3.Connection:
    conexion = sqlite3.connect(config.HISTORIAL, timeout=5)
    conexion.execute("PRAGMA journal_mode=WAL")   # dos procesos del servicio escriben en el mismo archivo
    conexion.executescript(guardado.ESQUEMA + ESQUEMA)
    return conexion


def visto(de: str | None) -> int | None:
    """El último número de novedad que esa persona ya tiene en su chat; None si nunca revisó."""
    if not config.HISTORIAL or not de:
        return None
    with closing(_abrir()) as conexion:
        fila = conexion.execute("SELECT numero FROM novedad_vista WHERE quien = ?", (de,)).fetchone()
    return fila[0] if fila else None


def _partir(de: str, numero: int) -> None:
    """El punto de partida de quien revisa por primera vez. Si otra revisión ya lo puso, se queda el suyo."""
    with closing(_abrir()) as conexion, conexion:
        conexion.execute("INSERT INTO novedad_vista (quien, numero) VALUES (?, ?) ON CONFLICT (quien) DO NOTHING",
                         (de, numero))


def _pagina(respuesta) -> tuple[list[dict], int, int]:
    """(novedades, ultimo, total) de lo que respondió la API; ValueError si no tiene esa forma."""
    try:
        lista = [n for n in respuesta["novedades"] if isinstance(n, dict) and isinstance(n.get("numero"), int)]
        return lista, int(respuesta.get("ultimo") or 0), int(respuesta.get("total") or 0)
    except (KeyError, TypeError, AttributeError, ValueError) as error:
        raise ValueError("la API no respondió una lista de novedades") from error


def _pedir(cliente: ClienteGrifo, desde: int) -> tuple[list[dict], int, int]:
    """
    Las novedades posteriores a «desde», fuera de toda transacción: (las que se conocen, cuántas hay en total, hasta qué
    número se dan por vistas). Si son más de las que la API entrega de una vez, llegan las más viejas: se piden además
    las últimas, que son las que se escriben. Se avanza hasta la mayor que llegó, no hasta «ultimo» (se calcula aparte
    y podría ir por delante de la lista).
    """
    lista, ultimo, total = _pagina(cliente.get("/api/v1/novedades", despuesDe=desde, limite=PEDIDAS))
    if not lista:
        # Si los números volvieron a empezar (una base restaurada), se parte de nuevo desde el último.
        return [], 0, ultimo if ultimo < desde else desde
    if len(lista) < PEDIDAS:
        total = len(lista)   # llegaron todas: «total» se cuenta aparte y podría incluir una que nació entre medias
    else:
        recientes, _, _ = _pagina(cliente.get("/api/v1/novedades", limite=TOPE - 1))
        nuevas = [n for n in recientes if n["numero"] > lista[-1]["numero"]]
        total += len([n for n in nuevas if n["numero"] > ultimo])   # las que nacieron entre las dos consultas
        lista += nuevas
    return lista, max(total, len(lista)), lista[-1]["numero"]


def _escribir(de: str, rol: str, usuario: str, lista: list[dict], total: int, hasta: int) -> list[dict]:
    """
    Escribe los mensajes y avanza el último visto en una sola transacción (el patrón de avisos._reclamar): dos
    pestañas o los dos procesos del servicio no escriben la misma novedad dos veces, porque la segunda relee lo ya
    visto y descarta lo que la primera escribió. Una novedad que no se puede contar (tipo desconocido, un dato que
    falta) se salta, pero se da por vista: no traba las siguientes.
    """
    ahora = datetime.now(LIMA).isoformat(timespec="seconds")
    with closing(_abrir()) as conexion:
        conexion.isolation_level = None
        conexion.execute("BEGIN IMMEDIATE")
        try:
            fila = conexion.execute("SELECT numero FROM novedad_vista WHERE quien = ?", (de,)).fetchone()
            actual = fila[0] if fila else 0
            conocidas = [n for n in lista if n["numero"] > actual]
            # Nada nuevo (otra revisión ya lo escribió): no se toca nada, y el último visto nunca retrocede, salvo que
            # la API no traiga ninguna y sus números hayan vuelto a empezar.
            if not conocidas and (lista or hasta >= actual):
                conexion.execute("ROLLBACK")
                return []
            pendientes = total - (len(lista) - len(conocidas))
            mensajes = []
            if pendientes > TOPE:
                escritas, resumidas = conocidas[-(TOPE - 1):], conocidas[:-(TOPE - 1)]
                cuando = (resumidas or escritas)[-1].get("cuando")
                mensajes.append(_resumen(pendientes - len(escritas), resumidas, rol, usuario, cuando))
            else:
                escritas = conocidas
            for novedad in escritas:
                try:
                    mensajes.append(_mensaje(novedad, rol, usuario))
                except (KeyError, TypeError, ValueError, ArithmeticError) as error:
                    registro.warning("novedad %s sin contar (%s): %r", novedad.get("numero"), novedad.get("tipo"), error)
            nuevos = []
            for respuesta in mensajes:
                cuerpo = json.dumps({k: respuesta[k] for k in guardado.GUARDADO if k in respuesta}, ensure_ascii=False,
                                    default=str)
                numero = conexion.execute(
                    "INSERT INTO turno (quien, cuando, pregunta, respuesta, inicio) VALUES (?, ?, '', ?, 0)",
                    (de, ahora, cuerpo)).lastrowid
                nuevos.append({"id": numero, "cuando": ahora, "pregunta": "", "inicio": False, "respuesta": respuesta})
            # Tope propio: las novedades no expulsan la conversación ni la conversación a las novedades.
            conexion.execute(
                "DELETE FROM turno WHERE quien = ? AND json_extract(respuesta, '$.novedad') IS NOT NULL AND id <= "
                "(SELECT id FROM turno WHERE quien = ? AND json_extract(respuesta, '$.novedad') IS NOT NULL "
                "ORDER BY id DESC LIMIT 1 OFFSET ?)", (de, de, GUARDADAS))
            conexion.execute("INSERT INTO novedad_vista (quien, numero) VALUES (?, ?) ON CONFLICT (quien) DO UPDATE "
                             "SET numero = excluded.numero", (de, hasta))
            conexion.execute("COMMIT")
            return nuevos
        except BaseException:
            conexion.execute("ROLLBACK")
            raise


# ---------- revisar ----------

def revisar(de: str | None, rol: str, usuario: str, cliente: ClienteGrifo) -> dict:
    """
    La revisión que piden el panel y la app cada pocos segundos: escribe en el chat de la persona las novedades que aún
    no vio y devuelve {nuevos, sinLeer}. La primera vez solo toma el punto de partida: no vuelca el pasado. Si la API
    no responde, no se escribe nada y no se avanza: la siguiente revisión lo intenta de nuevo.
    """
    nuevos: list[dict] = []
    if config.HISTORIAL and de:
        try:
            desde = visto(de)
            if desde is None:
                _partir(de, _pagina(cliente.get("/api/v1/novedades", limite=1))[1])
            else:
                lista, total, hasta = _pedir(cliente, desde)
                if hasta != desde:
                    nuevos = _escribir(de, rol, usuario.lower(), lista, total, hasta)
        except (ErrorApi, ValueError) as error:
            registro.warning("novedades: no se pudo consultar la API: %s", error)
        except (sqlite3.Error, OSError) as error:
            registro.warning("novedades: no se pudo guardar en el historial: %s", error)
    return {"nuevos": nuevos, "sinLeer": avisos.sin_leer(de)}
