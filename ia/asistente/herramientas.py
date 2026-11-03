"""
Las consultas que puede responder el asistente. Cada una pide los números a la API y devuelve los
hechos (textos ya formateados) y una respuesta de plantilla armada en código, sin el modelo, que se
usa si el modelo no está disponible o si su redacción no pasa la verificación.
"""
import calendar
import unicodedata
from collections.abc import Callable
from dataclasses import dataclass
from datetime import date, datetime, timedelta
from decimal import Decimal
from zoneinfo import ZoneInfo

from . import formato
from .api_grifo import ClienteGrifo
from .merma import Lectura, Movimiento, clasificar

LIMA = ZoneInfo("America/Lima")
PERIODOS = ("hoy", "ayer", "semana", "mes", "fecha", "quincena")


@dataclass
class Periodo:
    tipo: str            # diario, semanal o mensual (los reportes de la API)
    etiqueta: str        # cómo se nombra en la respuesta
    dias: list[date]
    parametro: dict
    hasta: date | None = None  # fin del periodo de calendario (semana, quincena o mes), aunque no haya llegado


@dataclass
class Resultado:
    herramienta: str
    hechos: dict
    plantilla: str
    # Con cifras de varias personas la verificación no sabe de quién es cada número: no se redacta.
    solo_plantilla: bool = False


def periodo(nombre: str | None, fecha: str | None = None, hoy: date | None = None) -> Periodo:
    hoy = hoy or datetime.now(LIMA).date()
    if nombre == "ayer":
        dia = hoy - timedelta(days=1)
    elif nombre == "fecha" and fecha:
        try:
            dia = date.fromisoformat(fecha)
        except ValueError:
            dia = hoy
    elif nombre == "semana":
        lunes = hoy - timedelta(days=hoy.weekday())
        anio, semana, _ = hoy.isocalendar()
        return Periodo("semanal", f"la semana del {lunes:%d/%m/%Y}", [lunes + timedelta(days=i) for i in range((hoy - lunes).days + 1)],
                       {"semana": f"{anio}-W{semana:02d}"}, lunes + timedelta(days=6))
    elif nombre == "mes":
        primero = hoy.replace(day=1)
        return Periodo("mensual", f"el mes de {hoy:%m/%Y}", [primero + timedelta(days=i) for i in range((hoy - primero).days + 1)],
                       {"mes": f"{hoy:%Y-%m}"}, hoy.replace(day=calendar.monthrange(hoy.year, hoy.month)[1]))
    elif nombre == "quincena":
        # Quincenas del pago: 1–15 y 16–fin de mes (4.14). Solo para las consultas del personal.
        primero = hoy.replace(day=1 if hoy.day <= 15 else 16)
        fin = hoy.replace(day=15) if hoy.day <= 15 else hoy.replace(day=calendar.monthrange(hoy.year, hoy.month)[1])
        return Periodo("quincenal", f"la quincena del {primero:%d/%m} al {fin:%d/%m/%Y}",
                       [primero + timedelta(days=i) for i in range((hoy - primero).days + 1)], {}, fin)
    else:
        dia = hoy
    etiqueta = "hoy" if dia == hoy else "ayer" if dia == hoy - timedelta(days=1) else f"el {dia:%d/%m/%Y}"
    return Periodo("diario", etiqueta, [dia], {"fecha": dia.isoformat()})


# ---------- ventas ----------

def ventas(cliente: ClienteGrifo, per: Periodo) -> Resultado:
    r = cliente.get(f"/api/v1/reportes/{per.tipo}", **per.parametro)
    v, c = r["ventas"], r["comparacion"]
    combustibles = [{"combustible": p["nombre"], "cantidad": formato.cantidad(p["galones"], p.get("unidad")),
                     "importe": formato.soles(p["importe"])} for p in r["combustible"]["porProducto"]]
    operadores = sorted(r["operadores"], key=lambda o: o["total"], reverse=True)
    hechos = {
        "periodo": per.etiqueta,
        "total_vendido": formato.soles(v["total"]),
        "ventas": v["cantidad"],
        "anuladas": v["anuladas"],
        "volumen": formato.volumenes(r["combustible"].get("volumenes")),
        "por_medio_de_pago": {m.lower(): formato.soles(x) for m, x in v["porMedioDePago"].items() if x},
        "por_combustible": combustibles,
        "operador_con_mas_ventas": {"nombre": operadores[0]["nombre"], "total": formato.soles(operadores[0]["total"])}
        if operadores else None,
        "variacion_vs_periodo_anterior": formato.porcentaje(c.get("variacionTotal")),
        "periodo_anterior": c.get("periodoAnterior"),
    }
    if not v["cantidad"]:
        plantilla = f"No hubo ventas {per.etiqueta}."
    else:
        partes = [f"Ventas de {per.etiqueta}: {hechos['total_vendido']} en {v['cantidad']} ventas "
                  f"({hechos['volumen']})."]
        if combustibles:
            partes.append("Por combustible: " + "; ".join(f"{x['combustible']} {x['cantidad']} ({x['importe']})"
                                                         for x in combustibles) + ".")
        if hechos["operador_con_mas_ventas"]:
            o = hechos["operador_con_mas_ventas"]
            partes.append(f"Quien más vendió: {o['nombre']} con {o['total']}.")
        if hechos["variacion_vs_periodo_anterior"]:
            partes.append(f"Frente al periodo anterior: {hechos['variacion_vs_periodo_anterior']}.")
        if v["anuladas"]:
            partes.append(f"Anuladas: {v['anuladas']}.")
        plantilla = " ".join(partes)
    return Resultado("ventas", hechos, plantilla)


# ---------- tanques ----------

def tanques(cliente: ClienteGrifo, per: Periodo) -> Resultado:
    resumen = cliente.get("/api/v1/monitoreo/resumen")
    lista = []
    for estacion in resumen["detalle"]:
        for t in estacion["tanques"]:
            lista.append({"estacion": estacion["nombre"], "tanque": t["tanque"], "combustible": t["producto"],
                          "stock": formato.cantidad(t["stockGal"], t.get("unidad")),
                          "capacidad": formato.cantidad(t["capacidadGal"], t.get("unidad")),
                          "porcentaje": formato.porcentaje(t["porcentaje"]), "nivel": t["nivel"].lower()})
    hechos = {"tanques": lista}
    if not lista:
        return Resultado("tanques", hechos, "No hay tanques registrados.")
    lineas = [f"{t['combustible']} (tanque {t['tanque']}): {t['stock']} de {t['capacidad']}, {t['porcentaje']}"
              + ("" if t["nivel"] == "normal" else f", nivel {t['nivel']}") for t in lista]
    return Resultado("tanques", hechos, "Niveles de combustible: " + "; ".join(lineas) + ".")


# ---------- merma en tres niveles ----------

def merma(cliente: ClienteGrifo, per: Periodo) -> Resultado:
    desde, hasta = per.dias[0].isoformat(), per.dias[-1].isoformat()
    lista_tanques = [t for t in cliente.get("/api/v1/tanques") if t["activo"]]
    manguera_a_tanque = {m["id"]: m["tanqueId"] for isla in cliente.get("/api/v1/islas")
                         for s in isla["surtidores"] for m in s["mangueras"]}
    despachos = [d for dia in per.dias for d in cliente.get("/api/v1/despachos", fecha=dia.isoformat())]
    lecturas = cliente.get("/api/v1/mediciones", desde=desde, hasta=hasta)
    recepciones = cliente.get("/api/v1/recepciones", desde=desde, hasta=hasta)

    resultados = []
    for t in lista_tanques:
        unidad = t.get("unidad")
        res = clasificar(
            [Lectura(_fecha(m["fechaHora"]), m["volumenGal"]) for m in lecturas if m["tanqueId"] == t["id"]],
            [Movimiento(_fecha(r["fechaHora"]), r["volumenGal"]) for r in recepciones if r["tanqueId"] == t["id"]],
            [Movimiento(_fecha(d["fechaHora"]), d["galones"],
                        manguera=f"manguera {d['mangueraNumero']} del surtidor {d['surtidor']}",
                        operador=d.get("trabajador") or "")
             for d in despachos if manguera_a_tanque.get(d["mangueraId"]) == t["id"]])
        hecho = {"tanque": t["codigo"], "combustible": t["productoNombre"], "nivel": formato.NIVELES[res.nivel],
                 "motivo": res.motivo, "despachado": formato.cantidad(res.despachado, unidad),
                 "merma": formato.cantidad(res.perdida, unidad), "merma_porcentaje": formato.porcentaje(res.porcentaje)}
        if res.intervalos_en_reposo:
            hecho["perdida_sin_ventas"] = {"cantidad": formato.cantidad(res.perdida_en_reposo, unidad),
                                           "desde": formato.hora(res.reposo_desde), "hasta": formato.hora(res.reposo_hasta)}
        if res.sospechosos:
            hecho["sospechosos"] = [{"tipo": s.tipo, "nombre": s.nombre, "merma": formato.porcentaje(s.porcentaje),
                                     "veces": s.veces} for s in res.sospechosos]
        resultados.append((res.nivel, hecho))

    resultados.sort(key=lambda r: {"FUGA": 0, "OPERATIVA": 1, "TOLERABLE": 2, "SIN_DATOS": 3}[r[0]])
    hechos = {"periodo": per.etiqueta, "limite_tolerable": "0.50 %", "tanques": [h for _, h in resultados]}
    lineas = []
    for _, h in resultados:
        linea = f"{h['combustible']} (tanque {h['tanque']}): {h['nivel']}"
        if h["merma_porcentaje"]:
            linea += f", merma {h['merma']} ({h['merma_porcentaje']}) sobre {h['despachado']} despachados"
        if "perdida_sin_ventas" in h:
            p = h["perdida_sin_ventas"]
            linea += f"; perdió {p['cantidad']} sin ventas entre {p['desde']} y {p['hasta']}"
        if "sospechosos" in h:
            linea += "; revisar " + ", ".join(f"{s['nombre']} ({s['merma']} en {s['veces']} intervalos)"
                                              for s in h["sospechosos"])
        lineas.append(linea)
    plantilla = f"Merma de {per.etiqueta}: " + ("; ".join(lineas) if lineas else "no hay tanques activos") + "."
    return Resultado("merma", hechos, plantilla)


def _fecha(texto: str) -> datetime:
    return datetime.fromisoformat(texto)


# ---------- personal: solo el administrador (4.14) ----------

def _rango(per: Periodo) -> dict:
    return {"desde": per.dias[0].isoformat(), "hasta": (per.hasta or per.dias[-1]).isoformat()}


def _sin_tildes(texto: str) -> str:
    return "".join(c for c in unicodedata.normalize("NFD", texto.lower()) if unicodedata.category(c) != "Mn")


def _de(lista: list[dict], nombre: str | None, campo: str = "nombre") -> list[dict]:
    """Las filas de la persona nombrada en la pregunta (todas sus palabras en el nombre); sin nombre, todas."""
    if not nombre:
        return lista
    palabras = _sin_tildes(nombre).split()
    return [f for f in lista if all(p in _sin_tildes(f.get(campo) or "") for p in palabras)]


def _nadie(herramienta: str, nombre: str) -> Resultado:
    """Nunca se responde de otra persona: si el nombre no coincide con nadie, se dice."""
    return Resultado(herramienta, {"trabajador_buscado": nombre},
                     f"No encontré a {nombre} entre el personal con horario.", solo_plantilla=True)


def asistencia(cliente: ClienteGrifo, per: Periodo, trabajador: str | None = None) -> Resultado:
    filas = _de(cliente.get("/api/v1/personal/resumen", **_rango(per)), trabajador)
    if trabajador and not filas:
        return _nadie("asistencia", trabajador)
    lista = [{"nombre": f["nombre"], "dias_programados": f["diasProgramados"], "dias_trabajados": f["diasTrabajados"],
              "faltas": f["diasFaltados"], "horas_trabajadas": formato.duracion(f["minutosTrabajados"]),
              "horas_programadas": formato.duracion(f["minutosProgramados"]),
              "horas_extra": formato.duracion(f["minutosExtra"]), "horas_en_falta": formato.duracion(f["minutosFalta"]),
              "tardanza": formato.duracion(f["minutosTardanza"]), "tardanzas": f["tardanzas"],
              "promedio_por_dia": formato.duracion(f["promedioMinutosPorDia"]),
              "calificacion": formato.CALIFICACIONES.get(f["calificacion"], f["calificacion"])} for f in filas]
    hechos = {"periodo": per.etiqueta, "trabajadores": lista}
    if not lista:
        return Resultado("asistencia", hechos, f"No hay personal con horario en {per.etiqueta}.")
    lineas = [f"{t['nombre']}: {t['dias_trabajados']} de {t['dias_programados']} días, {t['faltas']} faltas, "
              f"{t['horas_trabajadas']} trabajadas, {t['horas_extra']} extra, {t['horas_en_falta']} en falta, "
              f"{t['tardanzas']} tardanzas ({t['tardanza']}); {t['calificacion']}" for t in lista]
    return Resultado("asistencia", hechos, f"Asistencia de {per.etiqueta}: " + "; ".join(lineas) + ".",
                     solo_plantilla=len(lista) > 1)


def horario(cliente: ClienteGrifo, per: Periodo, trabajador: str | None = None) -> Resultado:
    desde = per.dias[0]
    hasta = per.hasta or desde + timedelta(days=6)  # un día suelto: su semana desde ese día
    filas = _de(cliente.get("/api/v1/programacion", desde=desde.isoformat(), hasta=hasta.isoformat()), trabajador)
    if trabajador and not filas:
        return _nadie("horario", trabajador)
    lista = [{"nombre": f["nombre"], "dias": [{"fecha": formato.fecha(d["fecha"]), "turno": d["turno"] or "descanso"}
                                              for d in f["dias"]]} for f in filas]
    hechos = {"desde": formato.fecha(desde.isoformat()), "hasta": formato.fecha(hasta.isoformat()), "horarios": lista}
    if not lista:
        return Resultado("horario", hechos, "No hay personal con horario.")
    lineas = [f"{h['nombre']}: " + ", ".join(f"{d['fecha']} {d['turno']}" for d in h["dias"]) for h in lista]
    return Resultado("horario", hechos, f"Horario del {hechos['desde']} al {hechos['hasta']}: " + "; ".join(lineas) + ".",
                     solo_plantilla=len(lista) > 1)


def anomalias(cliente: ClienteGrifo, per: Periodo, trabajador: str | None = None) -> Resultado:
    filas = _de(cliente.get("/api/v1/personal/anomalias", **_rango(per)), trabajador, "trabajador")
    if trabajador and not filas:
        # Sin anomalías de esa persona también es una respuesta válida.
        return Resultado("anomalias", {"periodo": per.etiqueta, "anomalias": []},
                         f"No hay anomalías de {trabajador} en {per.etiqueta}.", solo_plantilla=True)
    lista = [{"fecha": formato.fecha(a["fecha"]), "trabajador": a["trabajador"],
              "tipo": formato.ANOMALIAS.get(a["tipo"], a["tipo"]), "detalle": a["detalle"]} for a in filas]
    hechos = {"periodo": per.etiqueta, "anomalias": lista}
    if not lista:
        return Resultado("anomalias", hechos, f"No hay anomalías del personal en {per.etiqueta}.")
    lineas = [f"{a['fecha']} {a['trabajador']}: {a['tipo']} ({a['detalle']})" for a in lista]
    return Resultado("anomalias", hechos, f"Anomalías de {per.etiqueta}: " + "; ".join(lineas) + ".",
                     solo_plantilla=len({a["trabajador"] for a in lista}) > 1)


# ---------- ventas de un operador: solo el administrador ----------

# Sin ventas en el periodo, la última venta se busca hasta esta cantidad de días hacia atrás.
DIAS_HACIA_ATRAS = 31
MEDIOS = {"EFECTIVO": "efectivo", "TARJETA": "tarjeta", "BILLETERA": "billetera digital", "CREDITO": "crédito"}


def _ventas_del_dia(cliente: ClienteGrifo, dia: date, operador: str) -> list[dict]:
    return _de(cliente.get("/api/v1/ventas", fecha=dia.isoformat()), operador, "operadorNombre")


def _detalle_de_venta(v: dict) -> dict:
    comprobante = v.get("comprobante")
    return {"fecha_hora": f"{formato.fecha(v['fechaHora'])} {v['fechaHora'][11:16]}",
            "terminal": v["terminalCodigo"],
            "despachos": [{"combustible": i["producto"], "cantidad": formato.cantidad(i["galones"], i.get("unidad")),
                           "importe": formato.soles(i["importe"])} for i in v["items"]],
            "total": formato.soles(v["total"]),
            "pago": ", ".join(f"{MEDIOS.get(p['medio'], p['medio'].lower())} {formato.soles(p['monto'])}"
                              for p in v["pagos"]),
            "comprobante": f"{comprobante['tipoDescripcion']} {comprobante['numeroCompleto']}" if comprobante
            else "sin comprobante",
            "anulada": v["estado"] == "ANULADA"}


def ventas_operador(cliente: ClienteGrifo, per: Periodo, trabajador: str | None = None) -> Resultado:
    """Las ventas de un operador en el periodo y su última venta, con el detalle de GET /ventas."""
    if not trabajador:
        return Resultado("ventas_operador", {}, "¿De qué operador? Por ejemplo: ¿cuál fue la última venta de "
                                                "Rosa Quispe?", solo_plantilla=True)
    del_periodo = [v for dia in per.dias for v in _ventas_del_dia(cliente, dia, trabajador)]
    nombres = {v["operadorNombre"] for v in del_periodo}
    ultima = max(del_periodo, key=lambda v: v["fechaHora"], default=None)
    dia, limite = per.dias[0] - timedelta(days=1), per.dias[-1] - timedelta(days=DIAS_HACIA_ATRAS)
    while ultima is None and dia > limite:
        encontradas = _ventas_del_dia(cliente, dia, trabajador)
        nombres |= {v["operadorNombre"] for v in encontradas}
        ultima = max(encontradas, key=lambda v: v["fechaHora"], default=None)
        dia -= timedelta(days=1)
    if len(nombres) > 1:
        return Resultado("ventas_operador", {"operadores": sorted(nombres)},
                         f"Hay más de un operador que coincide con «{trabajador}»: {', '.join(sorted(nombres))}. "
                         "¿De cuál?", solo_plantilla=True)
    if ultima is None:
        return Resultado("ventas_operador", {"trabajador_buscado": trabajador},
                         f"No encontré ventas de {trabajador} entre el {limite + timedelta(days=1):%d/%m/%Y} "
                         f"y el {per.dias[-1]:%d/%m/%Y}.", solo_plantilla=True)

    nombre = ultima["operadorNombre"]
    validas = [v for v in del_periodo if v["estado"] != "ANULADA"]
    volumen: dict[str, Decimal] = {}
    medios: dict[str, Decimal] = {}
    for v in validas:
        for i in v["items"]:
            volumen[i.get("unidad") or "GAL"] = volumen.get(i.get("unidad") or "GAL", Decimal(0)) + Decimal(i["galones"])
        for p in v["pagos"]:
            medios[p["medio"]] = medios.get(p["medio"], Decimal(0)) + Decimal(p["monto"])
    hechos = {"operador": nombre, "periodo": per.etiqueta, "ventas_del_periodo": len(validas),
              "total_del_periodo": formato.soles(sum((Decimal(v["total"]) for v in validas), Decimal(0))),
              "volumen_del_periodo": formato.volumenes([{"unidad": u, "cantidad": c} for u, c in volumen.items()]),
              "por_medio_de_pago": {MEDIOS.get(m, m.lower()): formato.soles(x) for m, x in medios.items()},
              "anuladas_del_periodo": len(del_periodo) - len(validas),
              "ultima_venta": _detalle_de_venta(ultima)}

    u = hechos["ultima_venta"]
    despachos = "; ".join(f"{d['combustible']} {d['cantidad']} ({d['importe']})" for d in u["despachos"])
    partes = [f"La última venta de {nombre} fue el {u['fecha_hora']} en la terminal {u['terminal']}: {despachos}; "
              f"total {u['total']}, pagado con {u['pago']}, {u['comprobante']}" + (" (anulada)." if u["anulada"] else ".")]
    if validas:
        partes.append(f"Ventas de {per.etiqueta}: {len(validas)} por {hechos['total_del_periodo']} "
                      f"({hechos['volumen_del_periodo']}); por medio de pago: "
                      + ", ".join(f"{m} {x}" for m, x in hechos["por_medio_de_pago"].items()) + ".")
    else:
        partes.append(f"No hubo ventas suyas {per.etiqueta}.")
    if hechos["anuladas_del_periodo"]:
        partes.append(f"Anuladas en el periodo: {hechos['anuladas_del_periodo']}.")
    return Resultado("ventas_operador", hechos, " ".join(partes))


# ---------- sesiones de un operador: solo el administrador ----------

APROBACIONES = {"PENDIENTE": "esperando la aprobación del administrador", "APROBADA": "aprobado",
                "RECHAZADA": "rechazado por el administrador"}
FINES = {"SALIDA": "salió de la terminal", "REEMPLAZADA": "la reemplazó otro ingreso",
         "CERRADA_ADMIN": "la cerró el administrador", "RECHAZADA": "se rechazó el ingreso",
         "VENCIDA": "venció sin salir"}


def _sesiones_del_dia(cliente: ClienteGrifo, dia: date, operador: str) -> list[dict]:
    # La API da las sesiones que se cruzan con el día: una abierta desde ayer también sale hoy.
    return _de(cliente.get("/api/v1/terminales/sesiones", fecha=dia.isoformat()), operador)


def _fecha_hora(texto: str) -> str:
    return f"{formato.fecha(texto)} {texto[11:16]}"


def _terminal(s: dict) -> str:
    return f"terminal {s['terminalCodigo']}" + (f" (isla {s['islaCodigo']})" if s.get("islaCodigo") else "")


def _detalle_de_sesion(s: dict) -> dict:
    detalle = {"inicio": _fecha_hora(s["inicio"]), "terminal": _terminal(s), "estacion": s.get("estacionCodigo"),
               "ingreso": APROBACIONES.get(s["estado"], s["estado"].lower()), "abierta": s["fin"] is None}
    if s.get("motivoRechazo"):
        detalle["motivo_del_rechazo"] = s["motivoRechazo"]
    if s["fin"] is None:
        detalle["vigente"] = s["vigente"]
    else:
        detalle["fin"] = _fecha_hora(s["fin"])
        detalle["como_termino"] = FINES.get(s["motivoFin"], (s["motivoFin"] or "").lower())
    return detalle


def sesiones_operador(cliente: ClienteGrifo, per: Periodo, trabajador: str | None = None) -> Resultado:
    """El último inicio de sesión de un operador y sus sesiones del periodo, de GET /terminales/sesiones."""
    if not trabajador:
        return Resultado("sesiones_operador", {}, "¿De qué operador? Por ejemplo: ¿cuál fue el último inicio de "
                                                  "sesión de Rosa Quispe?", solo_plantilla=True)
    del_periodo = list({s["id"]: s for dia in per.dias for s in _sesiones_del_dia(cliente, dia, trabajador)}.values())
    # Solo las que empezaron en el periodo: una que viene de antes no es un inicio de sesión de este periodo.
    del_periodo = [s for s in del_periodo if s["inicio"][:10] >= per.dias[0].isoformat()]
    nombres = {s["nombre"] for s in del_periodo}
    ultima = max(del_periodo, key=lambda s: s["inicio"], default=None)
    dia, limite = per.dias[0] - timedelta(days=1), per.dias[-1] - timedelta(days=DIAS_HACIA_ATRAS)
    while ultima is None and dia > limite:
        encontradas = _sesiones_del_dia(cliente, dia, trabajador)
        nombres |= {s["nombre"] for s in encontradas}
        ultima = max(encontradas, key=lambda s: s["inicio"], default=None)
        dia -= timedelta(days=1)
    if len(nombres) > 1:
        return Resultado("sesiones_operador", {"operadores": sorted(nombres)},
                         f"Hay más de un operador que coincide con «{trabajador}»: {', '.join(sorted(nombres))}. "
                         "¿De cuál?", solo_plantilla=True)
    if ultima is None:
        return Resultado("sesiones_operador", {"trabajador_buscado": trabajador},
                         f"No encontré inicios de sesión de {trabajador} entre el "
                         f"{limite + timedelta(days=1):%d/%m/%Y} y el {per.dias[-1]:%d/%m/%Y}.", solo_plantilla=True)

    nombre = ultima["nombre"]
    terminales = sorted({_terminal(s) for s in del_periodo})
    hechos = {"operador": nombre, "periodo": per.etiqueta, "sesiones_del_periodo": len(del_periodo),
              "terminales_del_periodo": terminales, "ultimo_inicio_de_sesion": _detalle_de_sesion(ultima)}

    u = hechos["ultimo_inicio_de_sesion"]
    partes = [f"El último inicio de sesión de {nombre} fue el {u['inicio']} en la {u['terminal']}; "
              f"ingreso {u['ingreso']}" + (f" («{u['motivo_del_rechazo']}»)" if "motivo_del_rechazo" in u else "")
              + "."]
    if u["abierta"] and ultima["estado"] == "APROBADA":
        partes.append("Sigue abierta." if u["vigente"] else "Sigue abierta, pero su acceso ya venció.")
    elif not u["abierta"]:
        partes.append(f"Terminó el {u['fin']}: {u['como_termino']}.")
    if del_periodo:
        partes.append(f"Inicios de sesión de {per.etiqueta}: {len(del_periodo)} ({', '.join(terminales)}).")
    else:
        partes.append(f"No inició sesión {per.etiqueta}.")
    return Resultado("sesiones_operador", hechos, " ".join(partes))


# ---------- envíos de comprobantes a SUNAT: dueño y administrador ----------

ESTADOS = {"PENDIENTE": "en cola", "ENVIADO": "enviado, esperando respuesta", "ACEPTADO": "aceptado",
           "OBSERVADO": "aceptado con observaciones", "RECHAZADO": "rechazado", "ANULADO": "anulado"}


def _fecha_hora(texto: str | None) -> str | None:
    return f"{formato.fecha(texto)} {texto[11:16]}" if texto else None


def envios_sunat(cliente: ClienteGrifo, per: Periodo, comprobante: str | None = None) -> Resultado:
    """Cola, dudas, plazos por vencer y rechazos de los envíos a SUNAT, o el estado de un comprobante."""
    if comprobante:
        encontrados = cliente.get("/api/v1/comprobantes", numero=comprobante)
        if not encontrados:
            return Resultado("envios_sunat", {"comprobante_buscado": comprobante},
                             f"No encontré el comprobante {comprobante}.", solo_plantilla=True)
        c = encontrados[0]
        hechos = {"comprobante": c["numeroCompleto"], "tipo": c["tipoDescripcion"].replace("_", " ").lower(),
                  "emision": _fecha_hora(c["fechaEmision"]), "estado": ESTADOS.get(c["estado"], c["estado"].lower()),
                  "codigo_sunat": c.get("codigoRespuesta"), "mensaje_sunat": c.get("mensajeRespuesta")}
        plantilla = f"El comprobante {hechos['comprobante']} ({hechos['emision']}) está {hechos['estado']}"
        if hechos["mensaje_sunat"]:
            codigo = f" {hechos['codigo_sunat']}" if hechos["codigo_sunat"] else ""
            plantilla += f"; SUNAT respondió{codigo}: {hechos['mensaje_sunat']}"
        return Resultado("envios_sunat", hechos, plantilla + ".")

    e = cliente.get("/api/v1/comprobantes/envios")
    hechos = {"en_cola": e["enCola"], "cola_desde": _fecha_hora(e.get("colaDesde")), "en_duda": e["enDuda"],
              "sin_firmar": e["sinFirmar"],
              "vencen_pronto": [{"comprobante": v["numeroCompleto"], "vence": _fecha_hora(v["venceEn"])}
                                for v in e["vencenPronto"]],
              "vencidos": [{"comprobante": v["numeroCompleto"], "vencio": _fecha_hora(v["venceEn"])}
                           for v in e.get("vencidos", [])],
              "rechazados_recientes": [{"comprobante": r["numeroCompleto"], "codigo": r.get("codigo"),
                                        "mensaje": r.get("mensaje")} for r in e["rechazadosRecientes"]],
              "rechazados_sin_resolver": e.get("rechazadosSinResolver", 0),
              "faltan_datos_empresa": e.get("faltanDatosEmpresa", False),
              "certificado_vence": _fecha_hora(e.get("certificadoVence")),
              "falta_certificado": e["faltaCertificado"]}
    partes = []
    if hechos["en_cola"]:
        partes.append(f"Hay {hechos['en_cola']} comprobante(s) sin confirmar por SUNAT desde el {hechos['cola_desde']}"
                      + (f", {hechos['en_duda']} en duda" if hechos["en_duda"] else "") + ".")
    if hechos["vencidos"]:
        partes.append("Ya vencieron su plazo de envío: " + "; ".join(
            f"{v['comprobante']} (venció el {v['vencio']})" for v in hechos["vencidos"]) + ".")
    if hechos["vencen_pronto"]:
        partes.append("Vencen su plazo de envío pronto: " + "; ".join(
            f"{v['comprobante']} (vence el {v['vence']})" for v in hechos["vencen_pronto"]) + ".")
    if hechos["rechazados_recientes"]:
        partes.append("Rechazados en los últimos 7 días: " + "; ".join(
            f"{r['comprobante']} ({r['codigo']}: {r['mensaje']})" for r in hechos["rechazados_recientes"]) + ".")
    if hechos["rechazados_sin_resolver"]:
        partes.append(f"En total hay {hechos['rechazados_sin_resolver']} rechazado(s) por SUNAT sin resolver.")
    if hechos["faltan_datos_empresa"]:
        partes.append("Faltan los datos de la empresa emisora: no se pueden emitir comprobantes.")
    if hechos["sin_firmar"]:
        partes.append(f"{hechos['sin_firmar']} comprobante(s) sin firmar.")
    if hechos["falta_certificado"]:
        partes.append("No hay certificado digital válido: los comprobantes no se pueden firmar.")
    certificado = (f" El certificado digital vence el {hechos['certificado_vence'][:10]}."
                   if hechos["certificado_vence"] and not hechos["falta_certificado"] else "")
    if not partes:
        return Resultado("envios_sunat", hechos, "Todos los comprobantes están enviados a SUNAT." + certificado)
    return Resultado("envios_sunat", hechos, " ".join(partes) + certificado)


HERRAMIENTAS: dict[str, Callable[[ClienteGrifo, Periodo], Resultado]] = {
    "ventas": ventas, "tanques": tanques, "merma": merma}
# Consultas del personal: solo el administrador. Reciben además el nombre de la persona, si se dijo.
HERRAMIENTAS_ADMIN: dict[str, Callable[..., Resultado]] = {
    "horario": horario, "asistencia": asistencia, "anomalias": anomalias, "ventas_operador": ventas_operador,
    "sesiones_operador": sesiones_operador}


# Dueño y administrador. Reciben además el número del comprobante, si se dijo.
HERRAMIENTAS_COMPROBANTE: dict[str, Callable[..., Resultado]] = {"envios_sunat": envios_sunat}


def herramientas_de(rol: str) -> dict[str, Callable[..., Resultado]]:
    return (HERRAMIENTAS | HERRAMIENTAS_COMPROBANTE | HERRAMIENTAS_ADMIN if rol == "ADMIN"
            else HERRAMIENTAS | HERRAMIENTAS_COMPROBANTE)
