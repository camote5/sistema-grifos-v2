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

from . import avisos_caja_abierta, avisos_sunat, config, formato
from . import historial as guardado
from .api_grifo import ClienteGrifo, ErrorApi
from .herramientas import LIMA, SIN_SERVICIO, Periodo, _sin_tildes, bloque, merma

registro = logging.getLogger("asistente")

ESQUEMA = """
CREATE TABLE IF NOT EXISTS aviso (
    quien TEXT NOT NULL, clave TEXT NOT NULL, estado TEXT NOT NULL, gravedad INTEGER NOT NULL, cuando TEXT NOT NULL,
    cuenta INTEGER NOT NULL DEFAULT 0, PRIMARY KEY (quien, clave));
CREATE TABLE IF NOT EXISTS revision (quien TEXT PRIMARY KEY, cuando TEXT NOT NULL, leido INTEGER NOT NULL DEFAULT 0);
"""
PROBLEMA, MEJORA, RECONOCIMIENTO = "problema", "mejora", "reconocimiento"
DIAS = 30   # la ventana de los hallazgos (la fija la analítica)


@dataclass(frozen=True)
class Parte:
    """Un hallazgo dentro de un aviso: es lo que se recuerda como ya avisado."""
    clave: str
    estado: str          # problema, mejora o reconocimiento
    gravedad: int
    cuenta: int = 0      # cuántos casos traía el hallazgo (comprobantes, pares): más casos que antes es empeorar


@dataclass(frozen=True)
class Aviso:
    partes: list[Parte]
    motivo: str          # por qué se avisa ahora: nuevo, empeoro, sigue, mejoro, reconocimiento
    hechos: dict         # lo único que el modelo puede citar
    plantilla: str
    titulo: str
    renglones: list[str]
    contexto: dict

    @property
    def estado(self) -> str:
        return self.partes[0].estado

    @property
    def gravedad(self) -> int:
        return max(p.gravedad for p in self.partes)


# A qué sección del panel lleva un aviso, según con qué empieza el tipo de su hallazgo: el nombre de la sección, no su
# ruta, que es cosa del panel. «varios» junta puntos de una misma persona.
DESTINOS = {"caja": "cajas", "asistencia": "personal", "merma": "tanques", "precio": "combustibles",
            "sunat": "comprobantes", "venta": "comprobantes", "varios": "personal"}


def destino(tipo: str | None) -> str | None:
    return DESTINOS.get((tipo or "").split("_")[0])


# ---------- juntar ----------

def _de_la_analitica(cliente: ClienteGrifo) -> list[dict]:
    """Los hallazgos de caja (4.27) con el token de quien mira; vacío si no le corresponden."""
    if not config.ANALITICA_URL:
        return []
    lector = cliente.con_base(config.ANALITICA_URL)
    try:
        filas = lector.get("/analitica/v1/hallazgos")
    except ErrorApi as error:
        if error.estado == 403:
            return []
        raise
    finally:
        lector.cerrar()
    return filas if isinstance(filas, list) else []


def _de_asistencia(fila: dict, antes: dict | None, ventana: tuple[date, date]) -> list[dict]:
    """
    Los hallazgos de una persona con el resumen que ya calcula la API (faltas y tardanzas son reglas suyas, 4.14): aquí
    solo se comparan dos períodos contra umbrales.
    """
    def cifras(f: dict | None) -> dict:
        f = f or {}
        return {"programados": f.get("diasProgramados", 0), "trabajados": f.get("diasTrabajados", 0),
                "faltas": f.get("diasFaltados", 0), "tardanzas": f.get("tardanzas", 0),
                "minutosTardanza": f.get("minutosTardanza", 0)}
    actual, anterior = cifras(fila), cifras(antes)
    sujeto = {"tipo": "trabajador", "id": fila["trabajadorId"], "nombre": fila["nombre"]}
    base = {"estacionId": None, "estacionCodigo": None, "sujeto": sujeto, "cifras": actual, "anterior": anterior,
            "ventana": {"desde": ventana[0].isoformat(), "hasta": ventana[1].isoformat()}}

    def uno(tipo: str, campo: str, minimo: int, grave: int, muy_grave: int | None) -> dict | None:
        ahora, previo = actual[campo], anterior[campo]
        if ahora >= minimo:
            gravedad = 3 if muy_grave and ahora >= muy_grave else 2 if ahora >= grave else 1
            tendencia = ("nuevo" if previo < minimo else "empeora" if ahora > previo else "mejora" if ahora < previo
                         else "igual")
        elif previo >= minimo and actual["programados"] >= config.AVISOS_MINIMO_PROGRAMADOS:
            gravedad, tendencia = 0, "mejora"
        else:
            return None
        return base | {"tipo": tipo, "clave": f"{tipo}:{fila['trabajadorId']}", "gravedad": gravedad,
                       "tendencia": tendencia}

    salida = [h for h in (
        uno("asistencia_faltas", "faltas", config.AVISOS_FALTAS, config.AVISOS_FALTAS + 1, config.AVISOS_FALTAS + 3),
        uno("asistencia_tardanzas", "tardanzas", config.AVISOS_TARDANZAS, config.AVISOS_TARDANZAS + 2, None)) if h]
    if (not salida and actual["programados"] >= config.AVISOS_MINIMO_PUNTUAL and actual["faltas"] == 0
            and actual["tardanzas"] == 0):
        salida.append(base | {"tipo": "asistencia_puntual", "clave": f"asistencia_puntual:{fila['trabajadorId']}",
                              "gravedad": 0, "tendencia": "igual"})
    return salida


def _del_personal(cliente: ClienteGrifo, hoy: date) -> list[dict]:
    """Faltas, tardanzas y puntualidad de los últimos 30 días completos contra los 30 anteriores. Solo el administrador."""
    hasta = hoy - timedelta(days=1)
    desde = hasta - timedelta(days=DIAS - 1)
    try:
        actual = cliente.get("/api/v1/personal/resumen", desde=desde.isoformat(), hasta=hasta.isoformat())
        anterior = cliente.get("/api/v1/personal/resumen", desde=(desde - timedelta(days=DIAS)).isoformat(),
                               hasta=(desde - timedelta(days=1)).isoformat())
    except ErrorApi as error:
        if error.estado in (403, 404):
            return []   # el dueño no ve al personal; en el centro la ruta no existe
        raise
    antes = {f["trabajadorId"]: f for f in anterior} if isinstance(anterior, list) else {}
    filas = actual if isinstance(actual, list) else []
    salida = [h for f in filas for h in _de_asistencia(f, antes.get(f["trabajadorId"]), (desde, hasta))]
    # Si «falta» más de la mitad del personal programado, lo que falla es el registro de asistencia, no las personas:
    # avisar de cada una sería una acusación en masa. No se avisa de faltas (ni de puntualidad) hasta que se arregle.
    programados = sum(1 for f in filas if f.get("diasProgramados", 0) > 0)
    con_faltas = sum(1 for h in salida if h["tipo"] == "asistencia_faltas" and h["gravedad"] >= 1)
    if con_faltas >= 3 and con_faltas * 2 > programados:
        registro.warning("avisos: %s de %s personas con faltas repetidas; parece un problema del registro de asistencia",
                         con_faltas, programados)
        salida = [h for h in salida if h["tipo"] == "asistencia_tardanzas"]
    return salida


NIVEL_DE_MERMA = {texto: nivel for nivel, texto in formato.NIVELES.items()}
GRAVEDAD_DE_MERMA = {"FUGA": 3, "OPERATIVA": 2, "TOLERABLE": 0}
NIVEL_EN_AVISO = {"FUGA": "posible fuga (alerta roja)", "OPERATIVA": formato.NIVELES["OPERATIVA"],
                  "TOLERABLE": formato.NIVELES["TOLERABLE"]}


def _de_merma(cliente: ClienteGrifo, sede: str | None, hoy: date) -> list[dict]:
    """La merma de los últimos 7 días completos, con las reglas de merma.py (4.12): un hallazgo por tanque con lecturas."""
    dias = [hoy - timedelta(days=i) for i in range(7, 0, -1)]
    per = Periodo("semanal", "los últimos 7 días", dias, {})
    salida = []
    for t in merma(cliente, per).hechos["tanques"]:
        nivel = NIVEL_DE_MERMA.get(t["nivel"])
        if nivel not in GRAVEDAD_DE_MERMA:
            continue   # sin lecturas no se afirma nada
        gravedad = GRAVEDAD_DE_MERMA[nivel]
        # Un aviso no dice «hurto» por su cuenta: describe la pérdida y propone revisar (la consulta «merma» sí lo nombra).
        t = t | {"nivel": NIVEL_EN_AVISO[nivel], "nivel_codigo": nivel}
        salida.append({"tipo": "merma_tanque", "clave": f"merma_tanque:{sede or ''}:{t['tanque']}", "estacionCodigo": sede,
                       "sujeto": {"tipo": "tanque", "id": t["tanque"], "nombre": t["combustible"]},
                       "ventana": {"desde": dias[0].isoformat(), "hasta": dias[-1].isoformat()}, "cifras": t,
                       "anterior": {}, "gravedad": gravedad, "tendencia": "nuevo" if gravedad else "mejora"})
    return salida


def _cambios(precios: list[dict], desde: date, hasta: date) -> dict:
    """Cuántas veces cambió el precio en la ventana, entre qué valores y cuántas veces invirtió el sentido."""
    orden = sorted((p for p in precios if p.get("vigenteDesde") and p.get("precio") is not None),
                   key=lambda p: p["vigenteDesde"])
    dentro, previo, sentidos = [], None, []
    for p in orden:
        dia = datetime.fromisoformat(p["vigenteDesde"]).astimezone(LIMA).date()
        valor = Decimal(str(p["precio"]))
        if desde <= dia <= hasta:
            if previo is not None and valor != previo:
                sentidos.append(valor > previo)
            dentro.append(valor)
        if dia <= hasta:
            previo = valor
    vaivenes = sum(1 for a, b in zip(sentidos, sentidos[1:]) if a != b)
    return {"cambios": len(dentro), "vaivenes": vaivenes, "minimo": min(dentro) if dentro else None,
            "maximo": max(dentro) if dentro else None}


def _de_precios(cliente: ClienteGrifo, sede: str | None, hoy: date) -> list[dict]:
    """Un combustible cuyo precio cambió muchas veces en 30 días, subiendo y bajando, o mucho más que en los 30 anteriores."""
    hasta = hoy - timedelta(days=1)
    desde = hasta - timedelta(days=DIAS - 1)
    salida = []
    for p in cliente.get("/api/v1/productos", tipo="COMBUSTIBLE", soloActivos="true"):
        historial = cliente.get(f"/api/v1/productos/{p['id']}/precios")
        if not isinstance(historial, list):
            continue
        actual = _cambios(historial, desde, hasta)
        anterior = _cambios(historial, desde - timedelta(days=DIAS), desde - timedelta(days=1))

        def irregular(c: dict, otro: dict) -> bool:
            return c["cambios"] >= config.AVISOS_CAMBIOS_DE_PRECIO and (
                c["vaivenes"] >= 2 or c["cambios"] >= 2 * max(otro["cambios"], 1))
        if irregular(actual, anterior):
            gravedad = 3 if actual["cambios"] >= 2 * config.AVISOS_CAMBIOS_DE_PRECIO else 2
            tendencia = "empeora" if irregular(anterior, {"cambios": 0}) and actual["cambios"] > anterior["cambios"] \
                else "nuevo"
        elif irregular(anterior, {"cambios": 0}):
            gravedad, tendencia = 0, "mejora"
        else:
            continue
        nombre = p.get("nombreCorto") or p["nombre"]
        salida.append({"tipo": "precio_irregular", "clave": f"precio_irregular:{sede or ''}:{p['id']}",
                       "estacionCodigo": sede, "sujeto": {"tipo": "combustible", "id": p["id"], "nombre": nombre},
                       "ventana": {"desde": desde.isoformat(), "hasta": hasta.isoformat()}, "cifras": actual,
                       "anterior": anterior, "gravedad": gravedad, "tendencia": tendencia})
    return salida


def _de_cada_sede(cliente: ClienteGrifo, hoy: date, ahora: datetime | None = None) -> list[dict]:
    """
    Merma, precios, envíos a SUNAT y cajas que siguen abiertas de días anteriores salen de la API de cada sede: en una
    sede, la suya; en el centro, la de cada una con el mismo token.
    Son fuentes secundarias: si una sede no responde, se sigue con lo demás.
    """
    apis = [(codigo, cliente.con_base(url)) for codigo, url in config.SEDES.items()] if config.SEDES else [(None, cliente)]
    salida = []
    try:
        for sede, api in apis:
            for nombre, leer in (("_de_merma", lambda: _de_merma(api, sede, hoy)),
                                 ("_de_precios", lambda: _de_precios(api, sede, hoy)),
                                 ("_de_sunat", lambda: avisos_sunat.de_sunat(api, sede, hoy, ahora)),
                                 ("_de_cajas_abiertas",
                                  lambda: avisos_caja_abierta.de_cajas_abiertas(api, sede, hoy))):
                try:
                    salida += leer()
                except (ErrorApi, KeyError, TypeError, ValueError) as error:
                    registro.warning("avisos: %s de %s no disponible: %s", nombre, sede or "la sede", error)
    finally:
        for _, api in apis:
            if api is not cliente:
                api.cerrar()
    return salida


TIPOS = {"caja_descuadre_operador", "caja_descuadre_turno", "caja_impecable_operador", "asistencia_faltas",
         "asistencia_tardanzas", "asistencia_puntual", "merma_tanque", "precio_irregular", "venta_posible_duplicada",
         *avisos_sunat.TIPOS_DE_SUNAT, avisos_caja_abierta.TIPO}   # los que esta versión sabe armar


def _conocidos(lista: list[dict]) -> list[dict]:
    """
    Sin los hallazgos de un tipo que esta versión no sabe armar (una analítica más nueva que el asistente del centro):
    se ignoran con una advertencia, para que no tumben la revisión entera.
    """
    salida = []
    for h in lista:
        if h.get("tipo") in TIPOS:
            salida.append(h)
        else:
            registro.warning("avisos: se ignora el hallazgo %s: su tipo %s no lo conoce esta versión", h.get("clave"),
                             h.get("tipo"))
    return salida


def hallazgos(cliente: ClienteGrifo, rol: str | None = None, hoy: date | None = None,
              ahora: datetime | None = None) -> list[dict] | None:
    """
    Todos los hallazgos que le corresponden a quien mira; None si lo principal (la analítica) no está disponible. Lo
    del personal es solo del administrador de una sede. Los de un tipo desconocido se dejan fuera (_conocidos).
    """
    hoy = hoy or (ahora or datetime.now(LIMA)).date()
    try:
        lista = _de_la_analitica(cliente)
        if rol == "ADMIN" and not config.SEDES:
            lista = lista + _del_personal(cliente, hoy)
    except ErrorApi as error:
        if SIN_SERVICIO(error.estado):
            return None
        raise
    except ValueError:
        return None
    return _conocidos(lista + _de_cada_sede(cliente, hoy, ahora))


# ---------- decidir ----------

RECONOCIMIENTOS = {"caja_impecable_operador", "asistencia_puntual"}


def _estado(h: dict) -> str:
    if h["tipo"] in RECONOCIMIENTOS:
        return RECONOCIMIENTO
    return PROBLEMA if h.get("gravedad", 0) >= 1 else MEJORA


def decidir(lista: list[dict], avisados: dict[str, dict], hoy: date) -> list[tuple[dict, str]]:
    """
    Qué hallazgos se avisan ahora y por qué. «avisados»: clave → {estado, gravedad, cuenta, cuando} de lo ya dicho.
    - Nunca avisado: se avisa un problema o un reconocimiento. Una mejora de algo que nunca se avisó no dice nada.
    - Ya avisado como problema: se vuelve si se corrigió (seguimiento), si subió de gravedad o trae más casos
      («cuenta») que lo avisado, o como recordatorio pasados IA_AVISOS_RECORDAR_DIAS (los de SUNAT y las ventas
      parecidas con pares sospechosos y las cajas abiertas de días anteriores, IA_AVISOS_RECORDAR_DIAS_URGENTE;
      avisos_sunat.es_urgente y avisos_caja_abierta.es_urgente).
    - Ya avisado como mejora o reconocimiento: solo se vuelve si ahora es un problema.
    Lo más grave primero. El tope se aplica después de agrupar por persona.
    """
    elegidos = []
    for h in lista:
        estado, antes = _estado(h), avisados.get(h["clave"])
        if antes is None:
            motivo = "nuevo" if estado == PROBLEMA else "reconocimiento" if estado == RECONOCIMIENTO else None
        elif antes["estado"] == PROBLEMA:
            dias = (hoy - date.fromisoformat(antes["cuando"][:10])).days
            urgente = avisos_sunat.es_urgente(h) or avisos_caja_abierta.es_urgente(h)
            recordar = config.AVISOS_RECORDAR_DIAS_URGENTE if urgente else config.AVISOS_RECORDAR_DIAS
            motivo = ("mejoro" if estado == MEJORA
                      else "empeoro" if estado == PROBLEMA and (h["gravedad"] > antes["gravedad"]
                                                                or h.get("cuenta", 0) > antes.get("cuenta", 0))
                      else "sigue" if estado == PROBLEMA and dias >= recordar else None)
        else:
            motivo = "nuevo" if estado == PROBLEMA else None
        if motivo:
            elegidos.append((h, motivo))
    elegidos.sort(key=lambda par: (-par[0].get("gravedad", 0), ORDEN[par[1]], par[0]["clave"]))
    return elegidos


ORDEN = {"empeoro": 0, "nuevo": 1, "sigue": 2, "mejoro": 3, "reconocimiento": 4}


# ---------- armar ----------

def _fecha(iso: str) -> str:
    return date.fromisoformat(iso).strftime("%d/%m/%Y")


def _cifras_de_caja(c: dict) -> dict:
    return {"cierres": c["cierres"], "descuadrados": c["descuadres"],
            "porcentaje_descuadrado": formato.porcentaje(c["porcentaje"]) if c.get("porcentaje") is not None else None,
            "faltante": formato.soles(c["faltante"]), "sobrante": formato.soles(c["sobrante"])}


def _cifras_de_precio(c: dict) -> dict:
    return {"cambios_de_precio": c["cambios"], "veces_que_cambio_de_sentido": c["vaivenes"],
            "precio_minimo": formato.soles(c["minimo"]) if c["minimo"] is not None else None,
            "precio_maximo": formato.soles(c["maximo"]) if c["maximo"] is not None else None}


def _cifras_de_asistencia(c: dict, tipo: str) -> dict:
    """Solo las cifras del tema del aviso: con las demás a la vista, el modelo las mete aunque no vengan al caso."""
    if tipo == "asistencia_faltas":
        return {"dias_programados": c["programados"], "faltas": c["faltas"]}
    if tipo == "asistencia_tardanzas":
        return {"dias_trabajados": c["trabajados"], "tardanzas": c["tardanzas"],
                "tiempo_de_tardanza": formato.duracion(c["minutosTardanza"])}
    return {"dias_programados": c["programados"], "faltas": c["faltas"], "tardanzas": c["tardanzas"]}


def _de_caja(h: dict, estado: str, nombre: str, quien: str, desde: str, hasta: str) -> tuple[str, str, list[str], str]:
    c, a = h["cifras"], h["anterior"]
    es_turno = h["tipo"] == "caja_descuadre_turno"
    antes = (f"En los {DIAS} días anteriores fueron {a['descuadres']} de {a['cierres']}." if a["cierres"]
             else f"En los {DIAS} días anteriores no tuvo cierres.")
    dinero = f"faltante de {formato.soles(c['faltante'])}" + (
        f" y sobrante de {formato.soles(c['sobrante'])}" if c["sobrante"] else "")
    if estado == RECONOCIMIENTO:
        return (f"{nombre} cuadra todas sus cajas",
                f"{quien} cerró {c['cierres']} cajas entre el {desde} y el {hasta} sin un solo descuadre.",
                [f"Cierres sin descuadre: {c['cierres']}"], "reconocer su trabajo; el incentivo lo decides tú")
    cifras = [f"Cierres descuadrados: {c['descuadres']} de {c['cierres']}"
              + (f" ({formato.porcentaje(c['porcentaje'])})" if c["descuadres"] else ""),
              f"Faltante: {formato.soles(c['faltante'])}" + (
                  f" · Sobrante: {formato.soles(c['sobrante'])}" if c["sobrante"] else ""),
              f"{DIAS} días anteriores: {a['descuadres']} de {a['cierres']} descuadrados"]
    if estado == MEJORA:
        return (f"{nombre} corrigió sus cierres",
                f"{quien} ya no descuadra: {c['descuadres']} de {c['cierres']} cierres entre el {desde} y el {hasta}. "
                f"{antes}", cifras, "decírselo: ya no hay nada que corregir")
    if es_turno:
        return (f"cajas que no cuadran en el turno {nombre} de {h['estacionCodigo']}",
                f"En {quien} descuadraron {c['descuadres']} de {c['cierres']} cierres entre el {desde} y el {hasta} "
                f"({formato.porcentaje(c['porcentaje'])}), con {dinero}, entre {c['operadoresConDescuadre']} personas: "
                f"no parece cosa de una sola. {antes}", cifras,
                "revisar cómo se cierra la caja en ese turno y el fondo con que se abre")
    return (f"cajas que no cuadran: {nombre}",
            f"{quien} descuadró {c['descuadres']} de sus {c['cierres']} cierres entre el {desde} y el {hasta} "
            f"({formato.porcentaje(c['porcentaje'])}), con {dinero}. {antes}", cifras,
            "revisar con esa persona sus cierres y el conteo del efectivo")


def _de_personal(h: dict, estado: str, nombre: str, desde: str, hasta: str) -> tuple[str, str, list[str], str]:
    c, a = h["cifras"], h["anterior"]
    if estado == RECONOCIMIENTO:
        return (f"{nombre}, sin faltas ni tardanzas",
                f"{nombre} cumplió sus {c['programados']} días programados entre el {desde} y el {hasta} sin faltas ni "
                "tardanzas.", [f"Días programados cumplidos: {c['programados']}", "Faltas: 0 · Tardanzas: 0"],
                "reconocer su puntualidad; el incentivo lo decides tú")
    if h["tipo"] == "asistencia_faltas":
        cifras = [f"Faltas: {c['faltas']} de {c['programados']} días programados",
                  f"{DIAS} días anteriores: {a['faltas']} de {a['programados']}"]
        if estado == MEJORA:
            return (f"{nombre} dejó de faltar",
                    f"{nombre} faltó {c['faltas']} de sus {c['programados']} días programados entre el {desde} y el "
                    f"{hasta}; en los {DIAS} días anteriores fueron {a['faltas']} de {a['programados']}.", cifras,
                    "decírselo: ya no hay nada que corregir")
        return (f"faltas repetidas: {nombre}",
                f"{nombre} faltó {c['faltas']} de sus {c['programados']} días programados entre el {desde} y el "
                f"{hasta}. En los {DIAS} días anteriores fueron {a['faltas']} de {a['programados']}.", cifras,
                "conversarlo con esa persona y tenerlo en cuenta al calcular su pago y sus bonos")
    cifras = [f"Tardanzas: {c['tardanzas']} ({formato.duracion(c['minutosTardanza'])} en total)",
              f"{DIAS} días anteriores: {a['tardanzas']} ({formato.duracion(a['minutosTardanza'])})"]
    if estado == MEJORA:
        return (f"{nombre} mejoró su puntualidad",
                f"{nombre} llegó tarde {c['tardanzas']} veces entre el {desde} y el {hasta}; en los {DIAS} días "
                f"anteriores fueron {a['tardanzas']}.", cifras, "decírselo: ya no hay nada que corregir")
    return (f"tardanzas repetidas: {nombre}",
            f"{nombre} llegó tarde {c['tardanzas']} veces entre el {desde} y el {hasta}, "
            f"{formato.duracion(c['minutosTardanza'])} en total. En los {DIAS} días anteriores fueron {a['tardanzas']}.",
            cifras, "conversarlo con esa persona y tenerlo en cuenta en los bonos de puntualidad")


def _de_un_tanque(h: dict, estado: str, donde: str, desde: str, hasta: str) -> tuple[str, str, list[str], str]:
    t, nombre = h["cifras"], h["sujeto"]["nombre"]
    quien = f"{nombre} (tanque {t['tanque']}{donde})"
    cifras = [f"Nivel: {t['nivel']}"]
    texto = f"{quien}: {t['nivel']} entre el {desde} y el {hasta}"
    if t.get("merma_porcentaje"):
        texto += f", con merma de {t['merma']} ({t['merma_porcentaje']}) sobre {t['despachado']} despachados"
        cifras.append(f"Merma: {t['merma']} ({t['merma_porcentaje']}) sobre {t['despachado']} despachados")
    texto += "."
    p = t.get("perdida_sin_ventas")
    if p:
        texto += f" Sin ventas perdió {p['cantidad']} entre {p['desde']} y {p['hasta']}."
        cifras.append(f"Sin ventas perdió {p['cantidad']} entre {p['desde']} y {p['hasta']}")
    for x in t.get("sospechosos", []):
        cifras.append(f"Revisar {x['nombre']}: {x['merma']} en {x['veces']} intervalos")
    if estado == MEJORA:
        return (f"la merma de {nombre} volvió a lo tolerable", texto, cifras,
                "seguir midiendo: ya no hay nada que corregir")
    if t.get("nivel_codigo") == "FUGA":
        return (f"posible fuga en {nombre} (tanque {t['tanque']})", texto, cifras,
                "revisar el tanque y sus tuberías, y las lecturas de las horas sin ventas")
    return (f"merma fuera de lo normal en {nombre} (tanque {t['tanque']})", texto, cifras,
            "revisar la calibración de las mangueras y los despachos señalados")


def _de_un_precio(h: dict, estado: str, donde: str, desde: str, hasta: str) -> tuple[str, str, list[str], str]:
    c, a, nombre = h["cifras"], h["anterior"], h["sujeto"]["nombre"]
    cifras = [f"Cambios de precio: {c['cambios']}" + (f" (cambió de sentido {c['vaivenes']} veces)" if c["vaivenes"] else ""),
              f"{DIAS} días anteriores: {a['cambios']} cambios"]
    if c["minimo"] is not None:
        cifras.insert(1, f"Entre {formato.soles(c['minimo'])} y {formato.soles(c['maximo'])}")
    if estado == MEJORA:
        return (f"el precio de {nombre} se estabilizó",
                f"El precio de {nombre}{donde} cambió {c['cambios']} veces entre el {desde} y el {hasta}; en los {DIAS} "
                f"días anteriores fueron {a['cambios']}.", cifras, "seguir así: ya no hay nada que corregir")
    rango = f", entre {formato.soles(c['minimo'])} y {formato.soles(c['maximo'])}" if c["minimo"] is not None else ""
    vaiven = f", cambiando de sentido {c['vaivenes']} veces" if c["vaivenes"] else ""
    return (f"el precio de {nombre} cambia de forma irregular",
            f"El precio de {nombre}{donde} cambió {c['cambios']} veces entre el {desde} y el {hasta}{rango}{vaiven}. En "
            f"los {DIAS} días anteriores cambió {a['cambios']} veces.", cifras,
            "revisar quién cambia el precio y por qué, y compararlo con la lista de Petroperú")


SIGUE_CON = {"caja": ("cajas", "mes"), "asistencia": ("asistencia", "mes"), "merma": ("merma", "semana"),
             "precio": ("precios", "hoy"), "sunat": ("envios_sunat", "hoy"), "venta": None,   # venta: sin consulta
             # la consulta «cajas» habla de cierres y descuadres, no de las que siguen abiertas: este tipo va sin consulta
             avisos_caja_abierta.TIPO: None}


def _mayuscula(texto: str) -> str:
    return texto[:1].upper() + texto[1:]


def armar(h: dict, motivo: str) -> Aviso:
    """El aviso de un hallazgo: hechos, plantilla y estructura, todo desde sus cifras."""
    estado, nombre, sede = _estado(h), h["sujeto"]["nombre"], h.get("estacionCodigo")
    desde, hasta = _fecha(h["ventana"]["desde"]), _fecha(h["ventana"]["hasta"])
    de_caja, es_turno = h["tipo"].startswith("caja_"), h["tipo"] == "caja_descuadre_turno"
    campo = {"turno": "turno", "tanque": "combustible", "combustible": "combustible", "sede": "sede"}.get(
        h["sujeto"]["tipo"], "trabajador")
    # El precio lo fija el dueño: todo problema de precios es suyo. Lo demás, solo lo grave.
    requiere_dueno = estado == PROBLEMA and (h["gravedad"] >= 3 or h["tipo"] == "precio_irregular")
    hechos = {"tipo": h["tipo"], "motivo_del_aviso": motivo, campo: nombre,
              "desde": desde, "hasta": hasta, "requiere_aprobacion_del_dueno": requiere_dueno}
    if sede:
        hechos["sede"] = sede
    donde = f" en {sede}" if sede else ""
    if h["tipo"] == "merma_tanque":
        titulo, texto, cifras, propuesta = _de_un_tanque(h, estado, donde, desde, hasta)
        hechos |= {"tanque": h["cifras"]["tanque"], "periodo": h["cifras"]}
    elif h["tipo"] == "precio_irregular":
        titulo, texto, cifras, propuesta = _de_un_precio(h, estado, donde, desde, hasta)
        hechos |= {"dias_del_periodo": DIAS, "periodo": _cifras_de_precio(h["cifras"]),
                   "periodo_anterior": _cifras_de_precio(h["anterior"])}
    elif avisos_sunat.es_de_este_modulo(h["tipo"]):
        titulo, texto, cifras, propuesta = avisos_sunat.armar(h, estado, donde)
        hechos |= avisos_sunat.hechos(h)
    elif avisos_caja_abierta.es_de_este_modulo(h["tipo"]):   # antes que «de_caja»: también empieza por «caja_»
        titulo, texto, cifras, propuesta = avisos_caja_abierta.armar(h, estado, donde)
        hechos |= avisos_caja_abierta.hechos(h)
    elif de_caja:
        hechos["dias_del_periodo"] = DIAS
        quien = f"el turno {nombre} de {sede}" if es_turno else f"{nombre} ({sede})"
        titulo, texto, cifras, propuesta = _de_caja(h, estado, nombre, quien, desde, hasta)
        hechos |= {"periodo": _cifras_de_caja(h["cifras"]), "periodo_anterior": _cifras_de_caja(h["anterior"])}
        if es_turno:
            hechos["personas_con_descuadre"] = h["cifras"]["operadoresConDescuadre"]
    else:
        hechos["dias_del_periodo"] = DIAS
        titulo, texto, cifras, propuesta = _de_personal(h, estado, nombre, desde, hasta)
        hechos |= {"periodo": _cifras_de_asistencia(h["cifras"], h["tipo"]),
                   "periodo_anterior": _cifras_de_asistencia(h["anterior"], h["tipo"])}
    # Un seguimiento de SUNAT, de ventas parecidas o de cajas abiertas no propone nada: sin «Conviene …» ni renglón
    # de propuesta.
    if propuesta:
        hechos["propuesta"] = propuesta
    prefijo = "Reconocimiento: " if estado == RECONOCIMIENTO else "Seguimiento: " if estado == MEJORA else ""
    plantilla = f"{texto} Conviene {propuesta}." if propuesta else texto
    aprueba = "Cualquier medida le corresponde aprobarla al dueño."
    renglones = [f"Periodo: del {desde} al {hasta}", *cifras] + ([f"Propuesta: {propuesta}."] if propuesta else [])
    if requiere_dueno:
        # Un certificado ausente o un plazo vencido no son cosa de frecuencia ni de monto.
        porque = "Por su gravedad" if h["tipo"].startswith("sunat_") else "Por la frecuencia o el monto"
        plantilla += f" {porque}, {aprueba[0].lower()}{aprueba[1:]}"
        renglones.append(aprueba)
    # «herramienta» y «periodo» son la consulta con la que sigue la conversación si la persona pregunta por el aviso.
    sigue = SIGUE_CON[h["tipo"] if h["tipo"] in SIGUE_CON else h["tipo"].split("_")[0]]
    contexto = ({"herramienta": sigue[0], "periodo": sigue[1]} if sigue else {}) \
        | {"tipo": h["tipo"], "motivo": motivo, campo: nombre} | ({"sede": sede} if sede else {})
    return Aviso([Parte(h["clave"], estado, h.get("gravedad", 0), h.get("cuenta", 0))], motivo, hechos, plantilla,
                 prefijo + _mayuscula(titulo) if prefijo else _mayuscula(titulo), renglones, contexto)


def _persona(aviso: Aviso) -> str | None:
    nombre = aviso.contexto.get("trabajador")
    return " ".join(sorted(_sin_tildes(nombre).split())) if nombre else None


def vigentes(lista: list[dict], avisados: dict[str, dict], elegidos: list[tuple[dict, str]]) -> dict[str, list[Aviso]]:
    """
    Los problemas ya avisados que siguen ahí y no se vuelven a avisar ahora, por persona: si hoy hay algo nuevo de esa
    misma persona, el aviso nuevo los recuerda. Lo valioso es saber que es la misma persona.
    """
    ahora = {h["clave"] for h, _ in elegidos}
    por_persona: dict[str, list[Aviso]] = {}
    for h in lista:
        if h["clave"] in ahora or h["clave"] not in avisados or _estado(h) != PROBLEMA:
            continue
        aviso = armar(h, "sigue")
        if persona := _persona(aviso):
            por_persona.setdefault(persona, []).append(aviso)
    return por_persona


def _con_lo_ya_avisado(aviso: Aviso, antes: list[Aviso]) -> Aviso:
    """El aviso nuevo, diciendo además lo que ya se avisó de esa persona y sigue. Solo se recuerda lo nuevo como avisado."""
    nombre = aviso.contexto["trabajador"]
    hechos = aviso.hechos | {"ya_avisado_y_sigue": [
        {k: v for k, v in a.hechos.items() if k in ("tipo", "sede", "desde", "hasta", "periodo")} for a in antes]}
    recuerdo = " ".join(a.plantilla.split(" Conviene ")[0] for a in antes)
    cifras = lambda a: [r for r in a.renglones if not r.startswith(("Periodo:", "Propuesta:", "Cualquier medida"))]  # noqa: E731
    renglones = aviso.renglones + [r for a in antes for r in [f"Ya avisado y sigue — {a.titulo}:", *cifras(a)]]
    titulo = f"Varios puntos sobre {nombre}" if aviso.estado == PROBLEMA else aviso.titulo
    return Aviso(aviso.partes, aviso.motivo, hechos, f"{aviso.plantilla} Ya te había avisado y sigue: {recuerdo}",
                 titulo, renglones, aviso.contexto)


def agrupar(avisos: list[Aviso], tope: int | None = None, ya_avisado: dict[str, list[Aviso]] | None = None) -> list[Aviso]:
    """
    Cruza: los avisos de una misma persona salen como uno solo (sus descuadres y sus tardanzas juntos; o su puntualidad y
    sus cajas cuadradas en un mismo reconocimiento), y recuerdan lo que ya se avisó de ella y sigue («ya_avisado»).
    Como mucho «tope» avisos; lo demás espera a la siguiente revisión.
    """
    tope = config.AVISOS_TOPE if tope is None else tope
    if ya_avisado:
        return agrupar([_con_lo_ya_avisado(a, ya_avisado[p]) if (p := _persona(a)) in ya_avisado else a
                        for a in agrupar(avisos, tope=len(avisos) or 1)], tope)
    grupos: dict[str, list[Aviso]] = {}
    for i, aviso in enumerate(avisos):
        grupos.setdefault(_persona(aviso) or f"#{i}", []).append(aviso)
    salida = []
    for varios in grupos.values():
        if len(varios) == 1:
            salida.append(varios[0])
            continue
        primero, nombre = varios[0], varios[0].contexto["trabajador"]
        estados = {a.estado for a in varios}
        titulo = (f"Reconocimiento: {nombre}, puntual y con sus cajas cuadradas" if estados == {RECONOCIMIENTO}
                  else f"Varios puntos sobre {nombre}" if PROBLEMA in estados else f"Seguimiento: {nombre}")
        hechos = {"trabajador": nombre, "motivo_del_aviso": primero.motivo,
                  "requiere_aprobacion_del_dueno": any(a.hechos["requiere_aprobacion_del_dueno"] for a in varios),
                  "puntos": [{k: v for k, v in a.hechos.items() if k not in ("trabajador",)} for a in varios]}
        if primero.contexto.get("sede") or any(a.contexto.get("sede") for a in varios):
            hechos["sede"] = next(a.contexto["sede"] for a in varios if a.contexto.get("sede"))
        renglones = [r for a in varios for r in [a.titulo + ":", *a.renglones]]
        contexto = primero.contexto | {"tipo": "varios", "tipos": [a.contexto["tipo"] for a in varios]}
        salida.append(Aviso([p for a in varios for p in a.partes], primero.motivo, hechos,
                            " ".join(a.plantilla for a in varios), titulo, renglones, contexto))
    return _con_tope(salida, tope)


def _con_tope(avisos: list[Aviso], tope: int) -> list[Aviso]:
    """
    Como mucho «tope» avisos, en su orden. Los recordatorios («sigue») ocupan un solo cupo mientras haya otros avisos
    esperando: con el recordatorio diario, varios de SUNAT taparían cada día lo nuevo de menor gravedad. Si sobran
    cupos, se llenan con más recordatorios.
    """
    primero_sigue = next((i for i, a in enumerate(avisos) if a.motivo == "sigue"), None)
    elegidos = [i for i, a in enumerate(avisos) if a.motivo != "sigue" or i == primero_sigue][:tope]
    elegidos += [i for i, a in enumerate(avisos) if a.motivo == "sigue" and i not in elegidos][:tope - len(elegidos)]
    return [avisos[i] for i in sorted(elegidos)]


# Lo que un aviso nunca dice: acusa o decide por la persona. Si el modelo lo escribe, sale la plantilla.
PROHIBIDO = re.compile(r"\brob[oóa]\w*|\bhurt\w*|\bculpa\w*|\bfraud\w*|\bdeshonest\w*|\bmint\w+|\bladr\w+"
                       r"|\binvestiga\w*|\bsanci[oó]n\w*|\bdespid\w*|\bdespedir\w*|\bdenunci\w*", re.IGNORECASE)


POSIBLE = re.compile(r"\bposibles?\b", re.IGNORECASE)
DUPLICADA = re.compile(r"duplicad", re.IGNORECASE)
REPETIDA = re.compile(r"repetid", re.IGNORECASE)
# Las oraciones se cortan tras «.», «!» o «?» seguidos de espacio: «S/ 50.00» no corta.
ORACION = re.compile(r"(?<=[.!?])\s+")


def _sin_posible(texto: str, aviso: Aviso) -> str | None:
    """
    Un aviso de posible venta duplicada nunca afirma que lo es: alguna oración dice «posible» junto a «duplicad…» o
    «repetid…», y ninguna dice «duplicad…» sin «posible». Devuelve el reparo, o None.
    """
    if not any(p.estado == PROBLEMA and p.clave.startswith("venta_posible_duplicada:") for p in aviso.partes):
        return None
    oraciones = ORACION.split(texto)
    if not any(POSIBLE.search(o) and (DUPLICADA.search(o) or REPETIDA.search(o)) for o in oraciones):
        return "no dice que es una posible venta duplicada"
    afirma = next((o for o in oraciones if DUPLICADA.search(o) and not POSIBLE.search(o)), None)
    return f"afirma que es una venta duplicada: {afirma}" if afirma else None


def reparos(texto: str, aviso: Aviso) -> list[str]:
    """Por qué no se acepta una redacción (aparte de las cifras): vacío si está bien."""
    faltas = []
    sujeto = (aviso.contexto.get("trabajador") or aviso.contexto.get("turno") or aviso.contexto.get("combustible")
              or "")
    if sujeto.lower() not in texto.lower():
        faltas.append("no nombra a quien trata el aviso")
    if PROHIBIDO.search(texto):
        faltas.append("acusa o decide: " + PROHIBIDO.search(texto).group(0))
    if aviso.hechos.get("requiere_aprobacion_del_dueno") and "dueño" not in texto.lower():
        faltas.append("no dice que la medida la aprueba el dueño")
    if duplicada := _sin_posible(texto, aviso):
        faltas.append(duplicada)
    if sin_operador := avisos_caja_abierta.reparo(texto, aviso.hechos):
        faltas.append(sin_operador)
    return faltas


# ---------- recordar ----------

def _abrir() -> sqlite3.Connection:
    conexion = sqlite3.connect(config.HISTORIAL, timeout=5)
    conexion.execute("PRAGMA journal_mode=WAL")
    conexion.executescript(guardado.ESQUEMA + ESQUEMA)   # los avisos se cuentan sobre la tabla de turnos
    # Una instalación en uso tiene la tabla «aviso» de antes de la columna «cuenta»: se le añade una sola vez.
    if "cuenta" not in {fila[1] for fila in conexion.execute("PRAGMA table_info(aviso)")}:
        with conexion:
            conexion.execute("ALTER TABLE aviso ADD COLUMN cuenta INTEGER NOT NULL DEFAULT 0")
    return conexion


def avisados(de: str) -> dict[str, dict]:
    with closing(_abrir()) as conexion:
        return {clave: {"estado": estado, "gravedad": gravedad, "cuenta": cuenta, "cuando": cuando}
                for clave, estado, gravedad, cuenta, cuando
                in conexion.execute("SELECT clave, estado, gravedad, cuenta, cuando FROM aviso WHERE quien = ?", (de,))}


def _anotar(de: str, aviso: Aviso, ahora: datetime) -> None:
    with closing(_abrir()) as conexion, conexion:
        conexion.executemany("INSERT INTO aviso (quien, clave, estado, gravedad, cuando, cuenta) "
                             "VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT (quien, clave) DO UPDATE SET "
                             "estado = excluded.estado, gravedad = excluded.gravedad, cuando = excluded.cuando, "
                             "cuenta = excluded.cuenta",
                             [(de, p.clave, p.estado, p.gravedad, ahora.isoformat(timespec="seconds"), p.cuenta)
                              for p in aviso.partes])


NUNCA = "2000-01-01T00:00:00-05:00"


def _reclamar(de: str, ahora: datetime, forzar: bool = False) -> str | None:
    """
    Toma la revisión de esta persona si ya toca, en una sola transacción: dos pestañas, una recarga o los dos procesos
    del servicio no revisan a la vez (cada una escribiría los mismos avisos). Devuelve la marca anterior, para
    devolverla si la revisión no se pudo hacer; None si no toca.
    """
    with closing(_abrir()) as conexion:
        conexion.isolation_level = None
        conexion.execute("BEGIN IMMEDIATE")
        try:
            fila = conexion.execute("SELECT cuando FROM revision WHERE quien = ?", (de,)).fetchone()
            anterior = fila[0] if fila else NUNCA
            if not forzar and ahora - datetime.fromisoformat(anterior) < timedelta(hours=config.AVISOS_CADA_HORAS):
                conexion.execute("ROLLBACK")
                return None
            conexion.execute("INSERT INTO revision (quien, cuando) VALUES (?, ?) ON CONFLICT (quien) DO UPDATE SET "
                             "cuando = excluded.cuando", (de, ahora.isoformat(timespec="seconds")))
            conexion.execute("COMMIT")
            return anterior
        except BaseException:
            conexion.execute("ROLLBACK")
            raise


def _soltar(de: str, anterior: str) -> None:
    """La revisión no se pudo hacer: se devuelve la marca para que la siguiente lo intente."""
    with closing(_abrir()) as conexion, conexion:
        conexion.execute("UPDATE revision SET cuando = ? WHERE quien = ?", (anterior, de))


def sin_leer(de: str | None) -> int:
    """
    Cuántos avisos y novedades tiene esa persona en su historial después del último que marcó como leído. Lo que hizo
    ella misma («propio», 4.28) queda en el chat pero no cuenta.
    """
    if not config.HISTORIAL or not de:
        return 0
    try:
        with closing(_abrir()) as conexion:
            fila = conexion.execute("SELECT leido FROM revision WHERE quien = ?", (de,)).fetchone()
            return conexion.execute("SELECT count(*) FROM turno WHERE quien = ? AND id > ? AND pregunta = '' "
                                    "AND COALESCE(json_extract(respuesta, '$.propio'), 0) = 0",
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
                             "UPDATE SET leido = excluded.leido", (de, NUNCA, ultimo))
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
        anterior = _reclamar(de, ahora, forzar)
        if anterior is None:
            return []
        try:
            lista = hallazgos(cliente, de.split(":")[0], ahora.date(), ahora)
        except BaseException:
            _soltar(de, anterior)
            raise
        if lista is None:
            _soltar(de, anterior)   # sin analítica no se da por revisado: se vuelve a intentar en la siguiente
            return []
        nuevos = []
        ya_dicho = avisados(de)
        elegidos = decidir(lista, ya_dicho, ahora.date())
        for aviso in agrupar([armar(h, motivo) for h, motivo in elegidos], ya_avisado=vigentes(lista, ya_dicho, elegidos)):
            escrito = redactar(aviso)
            texto, modelo = escrito if escrito else (aviso.plantilla, None)
            respuesta = {"respuesta": texto, "resumen": texto, "bloques": [bloque(aviso.titulo, aviso.renglones)],
                         "herramienta": "aviso", "origen": "modelo" if escrito else "plantilla", "verificada": True,
                         "generadoEn": ahora.isoformat(timespec="seconds"), "contexto": aviso.contexto,
                         "modelo": modelo, "eleccion": "iniciativa", "aviso": True,
                         "gesto": "alerta" if any(p.estado == PROBLEMA for p in aviso.partes) else "contento"}
            if seccion := destino(aviso.contexto.get("tipo")):
                respuesta["destino"] = seccion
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
