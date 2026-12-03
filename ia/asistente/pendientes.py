"""
Pendientes: lo que sigue sin resolver (docs/v2/backend.md 4.28, «Pendientes»). Es la lista de prioridad que el panel
deja fija sobre el chat de PetroIA: cada pendiente sigue ahí mientras el problema exista.

No guarda nada: ni leído, ni descartado, ni tabla. Se calcula del estado real cada vez que se pide, con el token de
quien mira; por eso un pendiente desaparece solo, cuando la API deja de mostrar el problema. Sin modelo: los textos son
plantillas y cada cifra sale de la API.

Las reglas no se repiten aquí: SUNAT y las cajas abiertas salen de los mismos hallazgos que los avisos
(avisos_sunat.de_sunat, avisos_caja_abierta.de_cajas_abiertas); el stock de un tanque lo calcula la sede (4.26).
"""
import logging
from datetime import datetime
from decimal import Decimal

import httpx

from . import avisos, avisos_caja_abierta, avisos_sunat, config, novedades
from .api_grifo import ClienteGrifo, ErrorApi
from .herramientas import LIMA

registro = logging.getLogger("asistente")

# El orden aprobado por el dueño del producto: 1 SUNAT, 2 estación bloqueada, 3 tanque sin stock, 4 solicitudes que
# esperan, 5 cajas abiertas de días anteriores. Dentro de una prioridad, lo más antiguo primero; a igual antigüedad (o
# sin fecha), en el orden de esta lista.
PRIORIDADES = {"sunat_certificado": 1, "sunat_rechazados": 1, "sunat_sin_entregar": 1,
               "estacion_bloqueada": 2,
               "tanque_sin_stock": 3,
               "ingreso_pendiente": 4, "activacion_pendiente": 4,
               avisos_caja_abierta.TIPO: 5}
ORDEN_DE_TIPOS = list(PRIORIDADES)
NOMBRADOS = 3   # cuántos se nombran en el detalle de un pendiente que junta varios; de los demás se dice cuántos son


def destino(tipo: str) -> str | None:
    """La sección del panel donde se atiende: la misma que ya usan las novedades y los avisos de ese tipo."""
    return novedades.destino(tipo) or avisos.destino(tipo)


def _momento(texto) -> datetime | None:
    """Una fecha o fecha y hora de la API, en hora de Lima; None si no viene o no se entiende."""
    if not texto:
        return None
    try:
        momento = datetime.fromisoformat(str(texto))
    except ValueError:
        return None
    return (momento if momento.tzinfo else momento.replace(tzinfo=LIMA)).astimezone(LIMA)


def _n(cantidad: int, uno: str, varios: str) -> str:
    return f"{cantidad} {uno if cantidad == 1 else varios}"


def _nombrados(nombres: list[str]) -> str:
    """«A», «A y B», «A, B y C» o «A, B, C y 2 más»."""
    if len(nombres) > NOMBRADOS:
        return ", ".join(nombres[:NOMBRADOS]) + f" y {len(nombres) - NOMBRADOS} más"
    return nombres[0] if len(nombres) == 1 else ", ".join(nombres[:-1]) + " y " + nombres[-1]


def _pendiente(tipo: str, sede: str | None, titulo: str, detalle: str, desde, cuenta: int, de: str | None = None) -> dict:
    """«de» distingue dos pendientes del mismo tipo en una sede (el id de la estación). La clave no lleva cifras."""
    momento = _momento(desde)
    return {"clave": f"{tipo}:{sede or 'sede'}" + (f":{de}" if de is not None else ""), "prioridad": PRIORIDADES[tipo],
            "tipo": tipo, "titulo": titulo, "detalle": detalle, "destino": destino(tipo),
            "desde": momento.isoformat(timespec="seconds") if momento else None, "cuenta": cuenta}


# ---------- 1. SUNAT ----------

def _de_sunat(api: ClienteGrifo, sede: str | None, donde: str, ahora: datetime) -> list[dict]:
    """
    Los tres hallazgos de avisos_sunat, con sus mismas reglas (certificado ausente, vencido o por vencer; rechazados de
    los últimos días; cola con más de una hora o con plazos por vencer). La gravedad 0 es «ya no hay problema».
    """
    salida = []
    for h in avisos_sunat.de_sunat(api, sede, ahora.date(), ahora):
        if h["gravedad"] <= 0:
            continue
        c = h["cifras"]
        if h["tipo"] == "sunat_certificado":
            titulo = ("SUNAT · falta el certificado digital" if c["faltaCertificado"]
                      else "SUNAT · certificado digital vencido" if c["dias"] < 0
                      else "SUNAT · el certificado vence hoy" if c["dias"] == 0
                      else f"SUNAT · el certificado vence en {_n(c['dias'], 'día', 'días')}")
            # la frase es la del aviso: una sola, con la fecha de vencimiento
            salida.append(_pendiente(h["tipo"], sede, titulo, avisos_sunat.armar(h, "problema", donde)[1], None, 1))
        elif h["tipo"] == "sunat_rechazados":
            cantidad = c["cantidad"]
            salida.append(_pendiente(
                h["tipo"], sede, f"SUNAT · {_n(cantidad, 'rechazado', 'rechazados')}",
                f"SUNAT rechazó {_n(cantidad, 'comprobante', 'comprobantes')}{donde} en los últimos días.",
                h["ventana"]["desde"], cantidad))
        elif h["tipo"] == "sunat_sin_entregar":
            en_cola = c["enCola"]
            plazo = (f"; {_n(c['vencidos'], 'ya venció', 'ya vencieron')} su plazo de envío" if c["vencidos"]
                     else f"; {_n(c['porVencer'], 'vence', 'vencen')} en menos de un día" if c["porVencer"] else "")
            cola_desde = _momento(c.get("desde"))
            desde = f" desde el {cola_desde.strftime('%d/%m/%Y %H:%M')}" if cola_desde else ""
            salida.append(_pendiente(
                h["tipo"], sede, f"SUNAT · {en_cola} sin entregar",
                f"Hay {_n(en_cola, 'comprobante', 'comprobantes')} sin entregar a SUNAT{donde}{desde}{plazo}.",
                c.get("desde"), en_cola))
    return salida


# ---------- 2. estación bloqueada ----------

def _de_estaciones(api: ClienteGrifo, sede: str | None, donde: str, ahora: datetime) -> list[dict]:
    """Una por estación bloqueada, de GET /estaciones (`bloqueada`, `bloqueoMotivo`, `bloqueadaEn`)."""
    bloqueadas = [e for e in api.get("/api/v1/estaciones") if e.get("bloqueada") and e.get("activo", True)]
    salida = []
    for e in bloqueadas:
        motivo = (e.get("bloqueoMotivo") or "").strip().rstrip(".")
        nombre = e.get("nombre") or e.get("codigo") or "La estación"
        salida.append(_pendiente(
            "estacion_bloqueada", sede,
            "Estación bloqueada" + (f": {e.get('codigo') or nombre}" if len(bloqueadas) > 1 else ""),
            f"{nombre} está bloqueada{donde}" + (f": {motivo}." if motivo else "."),
            e.get("bloqueadaEn"), 1, str(e.get("id"))))
    return salida


# ---------- 3. tanque sin stock ----------

def _de_tanques(api: ClienteGrifo, sede: str | None, donde: str, ahora: datetime) -> list[dict]:
    """
    Los tanques activos con stock teórico ≤ 0 (4.26). El stock no se calcula aquí: es el `stockGal` de GET
    /tanques/stock, la misma lectura con que el monitoreo arma su alerta. No trae desde cuándo: `desde` va en null.
    """
    vacios = sorted(f"{t['tanque']} ({t['producto']})" for t in api.get("/api/v1/tanques/stock", soloActivos="true")
                    if t.get("activo", True) and Decimal(str(t["stockGal"])) <= 0)
    if not vacios:
        return []
    una = len(vacios) == 1
    return [_pendiente(
        "tanque_sin_stock", sede, f"Tanque sin stock: {vacios[0]}" if una else f"{len(vacios)} tanques sin stock",
        (f"El tanque {vacios[0]} está sin stock según el sistema{donde}: revisa si falta registrar una recepción." if una
         else f"Hay {len(vacios)} tanques sin stock según el sistema{donde}: {_nombrados(vacios)}."),
        None, len(vacios))]


# ---------- 4. solicitudes que esperan ----------

def _de_ingresos(api: ClienteGrifo, sede: str | None, donde: str, ahora: datetime) -> list[dict]:
    """Los operadores cuyo ingreso espera aprobación: las terminales de GET /terminales con `ocupante.pendiente`."""
    esperan = sorted(((t["ocupante"], t.get("codigo")) for t in api.get("/api/v1/terminales")
                      if (t.get("ocupante") or {}).get("pendiente")),
                     key=lambda par: (_momento(par[0].get("desde")) or ahora, str(par[1])))
    if not esperan:
        return []
    nombres = [o.get("nombre") or "un operador" for o, _ in esperan]
    una = len(esperan) == 1
    return [_pendiente(
        "ingreso_pendiente", sede, f"Ingreso por aprobar: {nombres[0]}" if una else f"{len(esperan)} ingresos por aprobar",
        (f"{nombres[0]} pide ingresar en la terminal {esperan[0][1]} y espera aprobación{donde}." if una
         else f"{len(esperan)} operadores esperan que se apruebe su ingreso{donde}: {_nombrados(nombres)}."),
        esperan[0][0].get("desde"), len(esperan))]


def _de_activaciones(api: ClienteGrifo, sede: str | None, donde: str, ahora: datetime) -> list[dict]:
    """Los equipos que piden activarse como terminal (4.1), de GET /terminales/activaciones (`referencia`, `creadaEn`)."""
    equipos = sorted(api.get("/api/v1/terminales/activaciones"),
                     key=lambda e: (_momento(e.get("creadaEn")) or ahora, e.get("id") or 0))
    if not equipos:
        return []
    nombres = [f"«{e.get('referencia') or 'sin referencia'}»" for e in equipos]
    una = len(equipos) == 1
    return [_pendiente(
        "activacion_pendiente", sede, f"Equipo por activar: {nombres[0]}" if una else f"{len(equipos)} equipos por activar",
        (f"El equipo {nombres[0]} pide activarse como terminal{donde}." if una
         else f"{len(equipos)} equipos piden activarse como terminal{donde}: {_nombrados(nombres)}."),
        equipos[0].get("creadaEn"), len(equipos))]


# ---------- 5. cajas abiertas de días anteriores ----------

def _de_cajas(api: ClienteGrifo, sede: str | None, donde: str, ahora: datetime) -> list[dict]:
    """El hallazgo de avisos_caja_abierta (las cajas en ABIERTO de un día anterior a hoy), con su misma regla."""
    salida = []
    for h in avisos_caja_abierta.de_cajas_abiertas(api, sede, ahora.date()):
        cajas = h["cifras"]["cajas"]   # la más antigua primero
        if h["gravedad"] <= 0 or not cajas:
            continue
        primera, una = cajas[0], len(cajas) == 1
        desde, dias = avisos_caja_abierta._desde(primera), _n(primera["dias"], "día", "días")
        salida.append(_pendiente(
            h["tipo"], sede,
            f"Caja abierta hace {dias}: {primera['operador']}" if una else f"{len(cajas)} cajas abiertas de días anteriores",
            (f"La caja de {primera['operador']} sigue abierta desde el {desde}{donde} (lleva {dias})." if una
             else f"Hay {len(cajas)} cajas que siguen abiertas de días anteriores{donde}; la más antigua es la de "
                  f"{primera['operador']}, desde el {desde} (lleva {dias})."),
            primera.get("abiertoEn") or primera["dia"], len(cajas)))
    return salida


# ---------- juntar ----------

FUENTES = (("sunat", _de_sunat), ("estaciones", _de_estaciones), ("tanques", _de_tanques), ("ingresos", _de_ingresos),
           ("activaciones", _de_activaciones), ("cajas", _de_cajas))


def de_una_sede(api: ClienteGrifo, sede: str | None, nombre: str | None, ahora: datetime) -> list[dict]:
    """
    Los pendientes de una sede. Cada fuente va por separado (el patrón de avisos._de_cada_sede): si una falla (403,
    404, 5xx, una lectura que tarda de más, una respuesta con otra forma) se omite esa y las demás se entregan. Solo
    si no se puede conectar con la sede se deja de preguntarle: cada fuente esperaría lo mismo para nada.
    """
    donde = f" en {nombre or sede}" if sede else ""
    salida = []
    for fuente, leer in FUENTES:
        try:
            salida += leer(api, sede, donde, ahora)
        except (ErrorApi, KeyError, TypeError, ValueError, AttributeError, ArithmeticError) as error:
            registro.warning("pendientes: %s de %s no disponible: %r", fuente, sede or "la sede", error)
            if isinstance(error.__cause__, (httpx.ConnectError, httpx.ConnectTimeout)):
                break
    if sede:
        salida = [p | {"sede": sede, "sedeNombre": nombre or sede} for p in salida]
    return salida


def _orden(p: dict) -> tuple:
    desde = _momento(p["desde"])
    return (p["prioridad"], desde is None, desde.timestamp() if desde else 0, ORDEN_DE_TIPOS.index(p["tipo"]),
            p.get("sede") or "", p["clave"])


def calcular(cliente: ClienteGrifo, nombres: dict[str, str] | None = None, ahora: datetime | None = None) -> dict:
    """
    {pendientes, total} de quien mira, ya ordenados. En una sede, los de su API (el propio «cliente»); en el centro, los
    de cada sede de IA_SEDES con el mismo token, cada uno con su `sede` y su `sedeNombre` («nombres»: código → nombre).
    """
    ahora = (ahora or datetime.now(LIMA)).astimezone(LIMA)
    apis = ([(codigo, cliente.con_base(url)) for codigo, url in config.SEDES.items()] if config.SEDES
            else [(None, cliente)])
    lista = []
    try:
        for sede, api in apis:
            lista += de_una_sede(api, sede, (nombres or {}).get(sede) if sede else None, ahora)
    finally:
        for _, api in apis:
            if api is not cliente:
                api.cerrar()
    lista.sort(key=_orden)
    return {"pendientes": lista, "total": len(lista)}
