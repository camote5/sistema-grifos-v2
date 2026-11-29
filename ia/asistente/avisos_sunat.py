"""
Avisos de SUNAT y de ventas parecidas (docs/v2/backend.md 4.28), la parte de avisos.py que no sale de la analítica
de cajas:
- tres hallazgos sobre los envíos de comprobantes, leídos de GET /comprobantes/envios de cada sede: lo que no se
  entrega (con su causa), los rechazos y el certificado digital;
- el armado del aviso de «posible venta duplicada», que llega como hallazgo desde la analítica.

Mismo reparto que el resto: aquí solo se leen cifras y se arma la plantilla; qué se avisa lo decide avisos.decidir y
el modelo solo re-redacta, con cada cifra verificada contra los hechos.
"""
from datetime import date, datetime, timedelta
from decimal import Decimal

from . import config, formato
from .api_grifo import ClienteGrifo, ErrorApi
from .herramientas import LIMA, _fecha_hora

EN_COLA = ("PENDIENTE", "ENVIADO")
TIPOS_DE_SUNAT = ("sunat_sin_entregar", "sunat_rechazados", "sunat_certificado")
MAXIMO_DE_RECHAZOS = 5
# Qué le pasa a lo que sigue en cola (las causas las decide la API de la sede, 4.9) y qué se propone según la principal.
FRASE_DE_CAUSA = {"SIN_RESPUESTA": "SUNAT no respondió",
                  "SUNAT_NO_ATIENDE": "SUNAT respondió que no puede atender ahora",
                  "SIN_FIRMAR": "no se pudieron firmar: revisa el certificado digital",
                  "FALTAN_DATOS_EMPRESA": "faltan los datos de la empresa",
                  "EN_DUDA": "SUNAT dice que ya los tiene y falta confirmarlo",
                  "SIN_INTENTAR": "todavía no se intentó enviarlos"}
PROPUESTA_DE_CAUSA = {
    "SIN_RESPUESTA": "revisar la conexión a internet de la sede; se reenvían solos al volver",
    "SUNAT_NO_ATIENDE": "esperar: se reintentan solos; si pasa de un día, revisar el usuario SOL",
    "SIN_FIRMAR": "cargar o renovar el certificado digital",
    "FALTAN_DATOS_EMPRESA": "registrar los datos de la empresa",
    "EN_DUDA": "consultar esos comprobantes en SUNAT antes de reenviarlos"}
PROPUESTA_POR_DEFECTO = "revisar la cola de envíos en el panel"


# ---------- juntar ----------

def _momento(texto: str | None) -> datetime | None:
    if not texto:
        return None
    momento = datetime.fromisoformat(texto)
    return momento if momento.tzinfo else momento.replace(tzinfo=LIMA)


def _hallazgo(tipo: str, sede: str | None, desde: date, hoy: date, gravedad: int, cuenta: int, cifras: dict) -> dict:
    return {"tipo": tipo, "clave": f"{tipo}:{sede or 'sede'}", "estacionId": None, "estacionCodigo": sede,
            "sujeto": {"tipo": "sede", "id": sede, "nombre": sede or "la sede"}, "gravedad": gravedad, "cuenta": cuenta,
            "tendencia": "nuevo" if gravedad else "mejora",
            "ventana": {"desde": desde.isoformat(), "hasta": hoy.isoformat()}, "cifras": cifras, "anterior": {}}


def _sin_entregar(e: dict, sede: str | None, hoy: date, ahora: datetime) -> dict:
    """Siempre sale: con gravedad 0 sirve para dar por corregido lo ya avisado."""
    desde = _momento(e.get("colaDesde"))
    en_cola = e.get("enCola", 0)
    por_vencer = [v for v in e.get("vencenPronto", []) if v.get("estado") in EN_COLA]
    vencidos = [v for v in e.get("vencidos", []) if v.get("estado") in EN_COLA]
    antigua = en_cola > 0 and desde is not None and ahora - desde > timedelta(hours=config.AVISOS_SUNAT_HORAS_EN_COLA)
    gravedad = 3 if vencidos else 2 if por_vencer else 1 if antigua else 0
    cifras = {"enCola": en_cola, "desde": e.get("colaDesde"), "enDuda": e.get("enDuda", 0),
              "sinFirmar": e.get("sinFirmar", 0), "porVencer": len(por_vencer), "vencidos": len(vencidos),
              "causas": e.get("causas") or [], "faltanDatosEmpresa": e.get("faltanDatosEmpresa", False)}
    return _hallazgo("sunat_sin_entregar", sede, desde.astimezone(LIMA).date() if desde else hoy, hoy, gravedad,
                     len(por_vencer) + len(vencidos), cifras)


def _rechazados(e: dict, sede: str | None, hoy: date) -> dict | None:
    recientes = e.get("rechazadosRecientes") or []
    if not recientes:
        return None
    gravedad = 3 if any(v.get("estado") == "RECHAZADO" for v in e.get("vencidos", [])) else 2
    desde = min(_momento(r["fechaEmision"]).astimezone(LIMA).date() for r in recientes if r.get("fechaEmision")) \
        if any(r.get("fechaEmision") for r in recientes) else hoy
    rechazos = [{"numeroCompleto": r["numeroCompleto"], "codigo": r.get("codigo"), "mensaje": r.get("mensaje")}
                for r in recientes[:MAXIMO_DE_RECHAZOS]]
    return _hallazgo("sunat_rechazados", sede, desde, hoy, gravedad, len(recientes),
                     {"cantidad": len(recientes), "sinResolver": e.get("rechazadosSinResolver", 0), "rechazos": rechazos})


def _certificado(e: dict, sede: str | None, hoy: date) -> dict | None:
    vence = _momento(e.get("certificadoVence"))
    dias = (vence.astimezone(LIMA).date() - hoy).days if vence else None
    if e.get("faltaCertificado"):
        gravedad = 3
    elif dias is None or dias > config.AVISOS_CERTIFICADO_DIAS:
        return None
    else:
        gravedad = (3 if dias < 0 else 2 if dias <= config.AVISOS_CERTIFICADO_DIAS_URGENTE else 1)
    cifras = {"faltaCertificado": bool(e.get("faltaCertificado")),
              "vence": vence.astimezone(LIMA).date().isoformat() if vence and not e.get("faltaCertificado") else None,
              "dias": None if e.get("faltaCertificado") else dias}
    return _hallazgo("sunat_certificado", sede, hoy, hoy, gravedad, 0, cifras)


def de_sunat(cliente: ClienteGrifo, sede: str | None, hoy: date, ahora: datetime | None = None) -> list[dict]:
    """
    Los hallazgos de SUNAT de una sede, con lo que responde su API (4.9). Sin permiso (403) o sin la ruta (404, el
    centro) no hay hallazgos: no es un error. Una sede de versión anterior no trae «causas»: se avisa sin desglose.
    """
    ahora = ahora or datetime.now(LIMA)
    try:
        e = cliente.get("/api/v1/comprobantes/envios")
    except ErrorApi as error:
        if error.estado in (403, 404):
            return []
        raise
    if not isinstance(e, dict):
        return []
    return [h for h in (_sin_entregar(e, sede, hoy, ahora), _rechazados(e, sede, hoy), _certificado(e, sede, hoy)) if h]


# ---------- armar ----------

def _n(cantidad: int, uno: str, varios: str) -> str:
    return f"{cantidad} {uno if cantidad == 1 else varios}"


def _soles(valor) -> str:
    return formato.soles(Decimal(str(valor)))


def _fecha(iso: str) -> str:
    return formato.fecha(iso)


def _causas(cifras: dict) -> list[dict]:
    """Las causas de mayor a menor cantidad, cada una con su frase fija (en OTRA, el mensaje recibido)."""
    ordenadas = sorted(cifras.get("causas") or [], key=lambda c: -c.get("cantidad", 0))
    return [{"causa": c["causa"], "cantidad": c.get("cantidad", 0), "mensaje": c.get("mensaje"),
             "frase": FRASE_DE_CAUSA.get(c["causa"]) or c.get("mensaje") or "otro motivo"} for c in ordenadas]


def _dias(dias: int) -> str:
    return "hoy" if dias == 0 else f"en {_n(dias, 'día', 'días')}"


def _el(iso: str) -> str:
    return date.fromisoformat(iso).strftime("%d/%m/%y")


def hechos(h: dict) -> dict:
    """Lo que el modelo puede citar de estos avisos, tal como se muestra: cada cifra del texto sale de aquí."""
    c = h["cifras"]
    if h["tipo"] == "sunat_sin_entregar":
        return {"comprobantes_sin_entregar": c["enCola"],
                  "desde": _fecha_hora(c["desde"]) if c.get("desde") else None,
                  "por_causa": [{k: v for k, v in x.items() if k != "causa" and v is not None} for x in _causas(c)],
                  "vencen_en_menos_de": "24 h 0 min (24 horas)", "vencen_pronto": c["porVencer"], "ya_vencieron": c["vencidos"]}
    if h["tipo"] == "sunat_rechazados":
        return {"rechazados": c["cantidad"], "sin_resolver": c["sinResolver"], "rechazos": [
            {"comprobante": r["numeroCompleto"], "codigo": r.get("codigo"), "mensaje": r.get("mensaje")}
            for r in c["rechazos"]]}
    if h["tipo"] == "sunat_certificado":
        return {"certificado_cargado": not c["faltaCertificado"], "vence": _el(c["vence"]) if c["vence"] else None,
                "dias_para_vencer": c["dias"]}
    return {"pares": c["pares"], "fecha_de_las_ventas": _fecha(c["fecha"]), "intervalo": "menos de 0 h 2 min (2 minutos)",
            "monto_repetido": _soles(c["montoRepetido"]), "confirmadas": c["confirmadas"],
            "caja_abierta": c["cajaEstado"] == "ABIERTO",
            "faltante_de_caja": _soles(c["faltanteDeCaja"]) if c["respaldoDeCaja"] else None,
            "pares_detalle": [_par(d) for d in c["detalle"]]}


def _par(d: dict) -> str:
    medios = " y ".join(m.replace("_", " ").lower() for m in d.get("medios") or []) or "sin medio de pago"
    return (f"{d.get('primera') or 'sin comprobante'} y {d.get('segunda') or 'sin comprobante'}, a las {d['hora']}"
            + (f", manguera {d['manguera']}" if d.get("manguera") else "") + f", por {_soles(d['importe'])}, "
            f"pagado con {medios}")


def _sin_entregar_armado(h: dict, estado: str, donde: str) -> tuple[str, str, list[str], str]:
    c = h["cifras"]
    if estado == "mejora":
        return ("comprobantes entregados a SUNAT",
                f"Seguimiento: los comprobantes pendientes ya se entregaron a SUNAT{donde}.",
                ["Sin comprobantes pendientes por entregar"], "seguir mirando que no se acumulen: ya no hay nada que corregir")
    causas = _causas(c)
    principal = causas[0] if causas else None
    desde = f", desde el {_fecha_hora(c['desde'])}" if c.get("desde") else ""
    desglose = "; ".join(f"{x['cantidad']} porque {x['frase']}" if x["causa"] != "OTRA" else f"{x['cantidad']}: {x['frase']}"
                         for x in causas)
    cita = (f" De la causa principal, SUNAT contestó «{principal['mensaje']}»."
            if principal and principal["causa"] != "OTRA" and principal.get("mensaje") else "")
    plazos = []
    if c["porVencer"]:
        plazos.append(f"vencen en menos de 24 horas: {c['porVencer']}")
    if c["vencidos"]:
        plazos.append(f"ya vencieron: {c['vencidos']}")
    texto = (f"Hay {_n(c['enCola'], 'comprobante', 'comprobantes')} sin entregar a SUNAT{donde}{desde}."
             + (f" Por causa: {desglose}." if desglose else "") + cita
             + (f" Plazo de envío, {'; '.join(plazos)}." if plazos else ""))
    renglones = [f"Sin entregar: {c['enCola']}" + (f", desde el {_fecha_hora(c['desde'])}" if c.get("desde") else "")]
    renglones += [f"{x['cantidad']}: {x['frase']}" for x in causas]
    if c["porVencer"]:
        renglones.append(f"Vencen en menos de 24 horas: {c['porVencer']}")
    if c["vencidos"]:
        renglones.append(f"Ya vencieron: {c['vencidos']}")
    propuesta = PROPUESTA_DE_CAUSA.get(principal["causa"], PROPUESTA_POR_DEFECTO) if principal else PROPUESTA_POR_DEFECTO
    return "comprobantes sin entregar a SUNAT", texto, renglones, propuesta


def _rechazados_armado(h: dict, donde: str) -> tuple[str, str, list[str], str]:
    c = h["cifras"]
    cada = [f"{r['numeroCompleto']}: código {r['codigo']}, «{r['mensaje']}»" if r.get("codigo")
            else f"{r['numeroCompleto']}: «{r.get('mensaje')}»" for r in c["rechazos"]]
    texto = (f"SUNAT rechazó {_n(c['cantidad'], 'comprobante', 'comprobantes')}{donde} en los últimos días: "
             + "; ".join(cada) + ".")
    renglones = [f"Rechazados: {c['cantidad']}", *cada] + (
        [f"Rechazados sin resolver en total: {c['sinResolver']}"] if c["sinResolver"] else [])
    return ("comprobantes rechazados por SUNAT", texto, renglones,
            "revisar el motivo y emitir un comprobante nuevo para esas ventas (el sistema aún no reemite un rechazado)")


def _certificado_armado(h: dict, donde: str) -> tuple[str, str, list[str], str]:
    c = h["cifras"]
    if c["faltaCertificado"]:
        texto = f"El certificado digital{donde} no está cargado: los comprobantes no se pueden firmar."
        propuesta = "cargar el certificado digital cuanto antes"
        renglon = "Certificado digital: no está cargado"
    elif c["dias"] < 0:
        texto = f"El certificado digital{donde} ya venció (el {_el(c['vence'])})."
        propuesta = "renovar el certificado digital cuanto antes"
        renglon = f"Certificado digital: venció el {_el(c['vence'])}"
    else:
        texto = f"El certificado digital{donde} vence {_dias(c['dias'])} (el {_el(c['vence'])})."
        propuesta = f"renovar el certificado digital antes del {_el(c['vence'])}"
        renglon = f"Certificado digital: vence el {_el(c['vence'])}"
    return "certificado digital por vencer" if not c["faltaCertificado"] and c["dias"] >= 0 else \
        "certificado digital sin vigencia", texto, [renglon], propuesta


def _duplicada_armado(h: dict, estado: str) -> tuple[str, str, list[str], str]:
    c, operador, sede = h["cifras"], h["sujeto"]["nombre"], h.get("estacionCodigo")
    fecha = _fecha(c["fecha"])
    if estado == "mejora":
        return (f"ventas repetidas de {operador} corregidas",
                f"Seguimiento: las ventas repetidas de {operador} del {fecha} ya se corrigieron.",
                [f"Ventas repetidas del {fecha}: corregidas"], "no hay nada más que revisar")
    detalle = [_par(d) for d in c["detalle"]]
    texto = (f"{operador} ({sede}) registró el {fecha} {_n(c['pares'], 'par', 'pares')} de ventas iguales con menos de 2 "
             f"minutos entre una y otra, por {_soles(c['montoRepetido'])} en total (posible venta duplicada). "
             + " ".join(f"{d}." for d in detalle))
    if c.get("respaldoDeCaja"):
        texto += (f" Su caja cerró con un faltante de {_soles(c['faltanteDeCaja'])}, que coincide con lo repetido en "
                  "efectivo.")
    elif c.get("cajaEstado") == "ABIERTO":
        texto += " La caja de ese turno sigue abierta."
    if c.get("confirmadas"):
        texto += f" En {c['confirmadas']} de ellas confirmó en la terminal que era otra venta."
    renglones = [f"Pares de ventas iguales: {c['pares']} (el {fecha})", f"Monto repetido: {_soles(c['montoRepetido'])}",
                 *detalle]
    propuesta = (f"revisarlo con {operador} y, si se confirma, anular la segunda venta con una nota de crédito"
                 + (" cuando SUNAT acepte su comprobante" if any(d.get("segundaEnCola") for d in c["detalle"]) else ""))
    return f"posible venta duplicada de {operador}", texto, renglones, propuesta


def armar(h: dict, estado: str, donde: str) -> tuple[str, str, list[str], str]:
    """(título, texto, renglones, propuesta) de los tipos de este módulo; «estado» es «problema» o «mejora»."""
    if h["tipo"] == "sunat_sin_entregar":
        return _sin_entregar_armado(h, estado, donde)
    if h["tipo"] == "sunat_rechazados":
        return _rechazados_armado(h, donde)
    if h["tipo"] == "sunat_certificado":
        return _certificado_armado(h, donde)
    return _duplicada_armado(h, estado)


def es_de_este_modulo(tipo: str) -> bool:
    return tipo in TIPOS_DE_SUNAT or tipo == "venta_posible_duplicada"


def es_urgente(tipo: str) -> bool:
    """Lo que se recuerda cada día (IA_AVISOS_RECORDAR_DIAS_URGENTE) y no cada dos semanas."""
    return tipo.startswith("sunat_") or tipo == "venta_posible_duplicada"
