"""
Las consultas que puede responder el asistente. Cada una pide los números a la API y devuelve los
hechos (textos ya formateados) y una respuesta de plantilla armada en código, sin el modelo, que se
usa si el modelo no está disponible o si su redacción no pasa la verificación.
"""
import calendar
import re
import unicodedata
from collections.abc import Callable
from dataclasses import dataclass, field
from datetime import date, datetime, timedelta
from decimal import Decimal
from zoneinfo import ZoneInfo

import httpx

from . import conocimiento, config, formato
from .api_grifo import ClienteGrifo, ErrorApi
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
    # La misma respuesta con estructura (docs/v2/backend.md 4.12): un título y renglones cortos, agrupados. La arma el
    # código con los hechos; quien la pinta es el panel o la app. Vacío: «bloques_de» da la plantilla como un bloque.
    bloques: list[dict] = field(default_factory=list)
    # La sección del panel donde se atiende lo que dice la respuesta (el botón «Ir a …» del chat); None, ninguna.
    destino: str | None = None


def bloque(titulo: str, renglones=None, grupos=None, nota: str | None = None) -> dict:
    """Un bloque: título, renglones sueltos, grupos (título, renglones) y una nota al pie. Lo vacío no entra."""
    juntos = ([{"titulo": None, "renglones": [str(r) for r in renglones if r]}] if renglones else []) \
        + [{"titulo": t, "renglones": [str(r) for r in rs if r]} for t, rs in (grupos or [])]
    return {"titulo": titulo, "grupos": [g for g in juntos if g["renglones"]], "nota": nota or None}


def bloques_de(resultado: "Resultado") -> list[dict]:
    """Los bloques de una respuesta; si la consulta no armó ninguno (un aviso de una línea), la plantilla sola."""
    return resultado.bloques or [bloque(resultado.plantilla)]


def texto_de(bloques: list[dict]) -> str:
    """Los bloques en texto, un renglón por línea. Lo usan las pruebas para comparar la estructura con los hechos."""
    lineas = []
    for b in bloques:
        lineas.append(b["titulo"])
        for g in b["grupos"]:
            if g["titulo"]:
                lineas.append(f"{g['titulo']}:")
            lineas += [f"- {r}" for r in g["renglones"]]
        if b.get("nota"):
            lineas.append(b["nota"])
    return "\n".join(lineas)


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
    etiqueta = ("hoy" if dia == hoy else "ayer" if dia == hoy - timedelta(days=1)
                else "mañana" if dia == hoy + timedelta(days=1) else f"el {dia:%d/%m/%Y}")
    return Periodo("diario", etiqueta, [dia], {"fecha": dia.isoformat()})


def _del(etiqueta: str) -> str:
    """«de hoy», «de la semana…», pero «del 03/11/2026»: la etiqueta de un día cualquiera empieza con «el»."""
    return f"del {etiqueta[3:]}" if etiqueta.startswith("el ") else f"de {etiqueta}"


def _frente_al_anterior(comparacion: dict) -> dict:
    """
    Cómo le fue al periodo frente al anterior, en palabras: con qué se compara, cuánto vendió ese y si subió o bajó.
    Los tres datos vienen del reporte (`comparacion`): aquí no se calcula ninguna cifra, solo se les pone el signo en
    palabras. Vacío si el reporte no trae variación (no hubo ventas antes).
    """
    variacion = comparacion.get("variacionTotal")
    if variacion is None:
        return {}
    valor = Decimal(str(variacion))
    palabras = "igual" if valor == 0 else f"{'subió' if valor > 0 else 'bajó'} {formato.porcentaje(abs(valor))}"
    anterior = comparacion.get("periodoAnterior") or ""
    # un día viene como 2026-11-02; una semana (2026-W44) o un mes (2026-10) se nombran «el periodo anterior»
    contra = f"al {formato.fecha(anterior)}" if re.fullmatch(r"\d{4}-\d{2}-\d{2}", anterior) else "al periodo anterior"
    total = comparacion.get("totalAnterior")
    return {"contra": contra, "variacion_en_palabras": palabras,
            "total_del_periodo_anterior": formato.soles(total) if total is not None else None}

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
    frente = _frente_al_anterior(c)
    comparado = None
    if frente:
        hechos |= {"total_del_periodo_anterior": frente["total_del_periodo_anterior"],
                   "variacion_en_palabras": frente["variacion_en_palabras"]}
        vendio = f" ({frente['total_del_periodo_anterior']})" if frente["total_del_periodo_anterior"] else ""
        comparado = f"Frente {frente['contra']}{vendio}: {frente['variacion_en_palabras']}"
    if not v["cantidad"]:
        plantilla = f"No hubo ventas {per.etiqueta}."
    else:
        partes = [f"Ventas {_del(per.etiqueta)}: {hechos['total_vendido']} en {v['cantidad']} ventas "
                  f"({hechos['volumen']})."]
        if combustibles:
            partes.append("Por combustible: " + "; ".join(f"{x['combustible']} {x['cantidad']} ({x['importe']})"
                                                         for x in combustibles) + ".")
        if hechos["operador_con_mas_ventas"]:
            o = hechos["operador_con_mas_ventas"]
            partes.append(f"Quien más vendió: {o['nombre']} con {o['total']}.")
        if comparado:
            partes.append(comparado + ".")
        if v["anuladas"]:
            partes.append(f"Anuladas: {v['anuladas']}.")
        plantilla = " ".join(partes)
    if not v["cantidad"]:
        return Resultado("ventas", hechos, plantilla)
    o = hechos["operador_con_mas_ventas"]
    estructura = bloque(
        f"Ventas {_del(per.etiqueta)}",
        [f"Total vendido: {hechos['total_vendido']} en {v['cantidad']} ventas", f"Volumen: {hechos['volumen']}",
         f"Quien más vendió: {o['nombre']} con {o['total']}" if o else None,
         comparado,
         f"Anuladas: {v['anuladas']}" if v["anuladas"] else None],
        [("Por combustible", [f"{x['combustible']}: {x['cantidad']} ({x['importe']})" for x in combustibles]),
         ("Por medio de pago", [f"{m.capitalize()}: {x}" for m, x in hechos["por_medio_de_pago"].items()])])
    return Resultado("ventas", hechos, plantilla, bloques=[estructura])


# ---------- cajas: los cierres del período y quién descuadra (4.28) ----------

TOLERANCIA_DE_CAJA = Decimal("1.00")   # la misma de los hallazgos (4.27): hasta aquí el cierre cuenta como cuadrado


def cajas(cliente: ClienteGrifo, per: Periodo) -> Resultado:
    """Los cierres de caja del período: cuántos descuadran, cuánto falta o sobra y de quién es cada descuadre."""
    r = cliente.get(f"/api/v1/reportes/{per.tipo}", **per.parametro)
    seccion = r.get("cajas") or {}
    cierres = seccion.get("cierres") or []
    nombres = {o["operador"]: o["nombre"] for o in r.get("operadores") or [] if o.get("operador")}
    por_operador: dict[str, dict] = {}
    descuadres = []
    for c in cierres:
        diferencia = Decimal(str(c.get("diferencia") or 0))
        nombre = nombres.get(c["operador"], c["operador"])
        suyo = por_operador.setdefault(nombre, {"cierres": 0, "descuadrados": 0, "faltante": Decimal(0),
                                                "sobrante": Decimal(0)})
        suyo["cierres"] += 1
        if abs(diferencia) > TOLERANCIA_DE_CAJA:
            suyo["descuadrados"] += 1
            suyo["faltante" if diferencia < 0 else "sobrante"] += abs(diferencia)
            descuadres.append({"fecha": formato.fecha(str(c["fecha"])), "turno": c.get("turno"), "operador": nombre,
                               "diferencia": formato.soles(diferencia)})
    operadores = [{"operador": n, "cierres": v["cierres"], "descuadrados": v["descuadrados"],
                   "faltante": formato.soles(v["faltante"]), "sobrante": formato.soles(v["sobrante"])}
                  for n, v in sorted(por_operador.items(), key=lambda par: (-par[1]["descuadrados"], par[0]))]
    hechos = {"periodo": per.etiqueta, "cajas_cerradas": len(cierres), "cajas_abiertas": seccion.get("abiertas", 0),
              "cajas_descuadradas": len(descuadres), "diferencia_total": formato.soles(seccion.get("diferenciaTotal") or 0),
              "por_operador": operadores, "descuadres": descuadres}
    if not cierres:
        return Resultado("cajas", hechos, f"No se cerró ninguna caja {per.etiqueta}.", solo_plantilla=True)
    if not descuadres:
        return Resultado("cajas", hechos, f"Las {len(cierres)} cajas cerradas {per.etiqueta} cuadraron.",
                         solo_plantilla=True)
    con = [o for o in operadores if o["descuadrados"]]
    plantilla = (f"Cajas {_del(per.etiqueta)}: {len(descuadres)} de {len(cierres)} cierres descuadraron (diferencia total "
                 f"{hechos['diferencia_total']}). " + "; ".join(
                     f"{o['operador']}: {o['descuadrados']} de {o['cierres']}, faltante {o['faltante']}"
                     + (f", sobrante {o['sobrante']}" if o["sobrante"] != formato.soles(0) else "") for o in con) + ".")
    grupos = [(o["operador"], [f"Cierres descuadrados: {o['descuadrados']} de {o['cierres']}",
                               f"Faltante: {o['faltante']} · Sobrante: {o['sobrante']}",
                               *[f"{d['fecha']} ({d['turno']}): {d['diferencia']}" for d in descuadres
                                 if d["operador"] == o["operador"]]]) for o in con]
    # Con cifras de varias personas la verificación no sabe de quién es cada número: no se redacta.
    return Resultado("cajas", hechos, plantilla, solo_plantilla=len(con) > 1,
                     bloques=[bloque(f"Cajas {_del(per.etiqueta)}", grupos=grupos)])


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
    return Resultado("tanques", hechos, "Niveles de combustible: " + "; ".join(lineas) + ".",
                     bloques=[bloque("Niveles de combustible", lineas)])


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
    plantilla = f"Merma {_del(per.etiqueta)}: " + ("; ".join(lineas) if lineas else "no hay tanques activos") + "."
    grupos = []
    for _, h in resultados:
        p, renglones = h.get("perdida_sin_ventas"), [f"Nivel: {h['nivel']}"]
        if h["merma_porcentaje"]:
            renglones.append(f"Merma: {h['merma']} ({h['merma_porcentaje']}) sobre {h['despachado']} despachados")
        if p:
            renglones.append(f"Sin ventas perdió {p['cantidad']} entre {p['desde']} y {p['hasta']}")
        renglones += [f"Revisar {x['nombre']}: {x['merma']} en {x['veces']} intervalos" for x in h.get("sospechosos", [])]
        grupos.append((f"{h['combustible']} (tanque {h['tanque']})", renglones))
    return Resultado("merma", hechos, plantilla, bloques=[bloque(f"Merma {_del(per.etiqueta)}", grupos=grupos)] if grupos else [])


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
    grupos = [(t["nombre"], [f"Días trabajados: {t['dias_trabajados']} de {t['dias_programados']}",
                             f"Faltas: {t['faltas']}",
                             f"Horas: {t['horas_trabajadas']} trabajadas, {t['horas_extra']} extra, "
                             f"{t['horas_en_falta']} en falta",
                             f"Tardanzas: {t['tardanzas']} ({t['tardanza']})",
                             f"Calificación: {t['calificacion']}"]) for t in lista]
    return Resultado("asistencia", hechos, f"Asistencia {_del(per.etiqueta)}: " + "; ".join(lineas) + ".",
                     solo_plantilla=len(lista) > 1, bloques=[bloque(f"Asistencia {_del(per.etiqueta)}", grupos=grupos)])


ORDEN_DE_TURNOS = {"manana": 0, "tarde": 1, "noche": 2}


def horario(cliente: ClienteGrifo, per: Periodo, trabajador: str | None = None) -> Resultado:
    desde = per.dias[0]
    # Un día suelto: de una persona, su semana desde ese día; de todo el personal, solo ese día («¿quién trabaja mañana?»).
    un_dia = per.tipo == "diario" and not trabajador
    hasta = desde if un_dia else per.hasta or desde + timedelta(days=6)
    filas = _de(cliente.get("/api/v1/programacion", desde=desde.isoformat(), hasta=hasta.isoformat()), trabajador)
    if trabajador and not filas:
        return _nadie("horario", trabajador)
    lista = [{"nombre": f["nombre"], "dias": [{"fecha": formato.fecha(d["fecha"]), "turno": d["turno"] or "descanso"}
                                              for d in f["dias"]]} for f in filas]
    hechos = {"desde": formato.fecha(desde.isoformat()), "hasta": formato.fecha(hasta.isoformat()), "horarios": lista}
    if not lista:
        return Resultado("horario", hechos, "No hay personal con horario.")
    if un_dia:
        por_turno: dict[str, list[str]] = {}
        for h in lista:
            for d in h["dias"]:
                por_turno.setdefault(d["turno"], []).append(h["nombre"])
        descansan = por_turno.pop("descanso", [])
        # Mañana, tarde y noche en ese orden; un turno con otro nombre, después.
        en_orden = sorted(por_turno, key=lambda t: ORDEN_DE_TURNOS.get(_sin_tildes(t), len(ORDEN_DE_TURNOS)))
        titulo = (f"Horario del {per.etiqueta[3:]}" if per.etiqueta.startswith("el ")
                  else f"Horario {_del(per.etiqueta)} ({hechos['desde']})")
        if not por_turno:
            # Sin ningún turno ese día no es que todos descansen: no se programó.
            aviso = f"Nadie tiene turno programado {per.etiqueta}"
            return Resultado("horario", hechos, f"{titulo}: {aviso[0].lower()}{aviso[1:]}.", solo_plantilla=True,
                             bloques=[bloque(titulo, [aviso])])
        renglones = [f"{turno}: {', '.join(por_turno[turno])}" for turno in en_orden] \
            + ([f"Descansan: {', '.join(descansan)}"] if descansan else [])
        return Resultado("horario", hechos, f"{titulo}: " + "; ".join(renglones) + ".", solo_plantilla=len(lista) > 1,
                         bloques=[bloque(titulo, renglones, nota="Para ver más días, pide el horario de la semana.")])
    lineas = [f"{h['nombre']}: " + ", ".join(f"{d['fecha']} {d['turno']}" for d in h["dias"]) for h in lista]
    titulo = f"Horario del {hechos['desde']} al {hechos['hasta']}"
    return Resultado("horario", hechos, f"{titulo}: " + "; ".join(lineas) + ".", solo_plantilla=len(lista) > 1,
                     bloques=[bloque(titulo, grupos=[(h["nombre"], [f"{d['fecha']}: {d['turno']}" for d in h["dias"]])
                                                     for h in lista])])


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
    por_persona: dict[str, list[str]] = {}
    for a in lista:
        por_persona.setdefault(a["trabajador"], []).append(f"{a['fecha']}: {a['tipo']} ({a['detalle']})")
    return Resultado("anomalias", hechos, f"Anomalías {_del(per.etiqueta)}: " + "; ".join(lineas) + ".",
                     solo_plantilla=len(por_persona) > 1,
                     bloques=[bloque(f"Anomalías {_del(per.etiqueta)}", grupos=list(por_persona.items()))])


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
        partes.append(f"Ventas {_del(per.etiqueta)}: {len(validas)} por {hechos['total_del_periodo']} "
                      f"({hechos['volumen_del_periodo']}); por medio de pago: "
                      + ", ".join(f"{m} {x}" for m, x in hechos["por_medio_de_pago"].items()) + ".")
    else:
        partes.append(f"No hubo ventas suyas {per.etiqueta}.")
    if hechos["anuladas_del_periodo"]:
        partes.append(f"Anuladas en el periodo: {hechos['anuladas_del_periodo']}.")
    del_periodo_ = ([f"Cantidad: {len(validas)} por {hechos['total_del_periodo']}", f"Volumen: {hechos['volumen_del_periodo']}"]
                    + [f"{m.capitalize()}: {x}" for m, x in hechos["por_medio_de_pago"].items()]) if validas \
        else [f"No hubo ventas suyas {per.etiqueta}"]
    if hechos["anuladas_del_periodo"]:
        del_periodo_.append(f"Anuladas: {hechos['anuladas_del_periodo']}")
    estructura = bloque(f"Ventas de {nombre}", grupos=[
        ("Última venta", [f"Cuándo: {u['fecha_hora']}", f"Terminal: {u['terminal']}"]
         + [f"{d['combustible']}: {d['cantidad']} ({d['importe']})" for d in u["despachos"]]
         + [f"Total: {u['total']}", f"Pago: {u['pago']}", f"Comprobante: {u['comprobante']}" + (" (anulada)" if u["anulada"] else "")]),
        (f"Ventas {_del(per.etiqueta)}", del_periodo_)])
    return Resultado("ventas_operador", hechos, " ".join(partes), bloques=[estructura])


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
        partes.append(f"Inicios de sesión {_del(per.etiqueta)}: {len(del_periodo)} ({', '.join(terminales)}).")
    else:
        partes.append(f"No inició sesión {per.etiqueta}.")
    ultimo = [f"Cuándo: {u['inicio']}", f"Dónde: {u['terminal']}",
              f"Ingreso: {u['ingreso']}" + (f" («{u['motivo_del_rechazo']}»)" if "motivo_del_rechazo" in u else "")]
    if u["abierta"] and ultima["estado"] == "APROBADA":
        ultimo.append("Sigue abierta" if u["vigente"] else "Sigue abierta, pero su acceso ya venció")
    elif not u["abierta"]:
        ultimo.append(f"Terminó el {u['fin']}: {u['como_termino']}")
    estructura = bloque(f"Sesiones de {nombre}", grupos=[
        ("Último inicio de sesión", ultimo),
        (f"Inicios de sesión {_del(per.etiqueta)}", [f"Cantidad: {len(del_periodo)}"] + terminales if del_periodo
         else [f"No inició sesión {per.etiqueta}"])])
    return Resultado("sesiones_operador", hechos, " ".join(partes), bloques=[estructura])


# ---------- terminales ahora: solo el administrador ----------

def _cuantas(n: int, una: str, varias: str) -> str:
    return f"{n} {una if n == 1 else varias}"


def terminales(cliente: ClienteGrifo, per: Periodo, trabajador: str | None = None) -> Resultado:
    """
    Qué terminales tienen a alguien trabajando ahora y cuáles esperan una aprobación, de GET /terminales; y lo que
    vendió hoy cada uno, ya calculado en «operadores» del reporte diario. El periodo no aplica: es «ahora».
    """
    lista = cliente.get("/api/v1/terminales")
    if not lista:
        return Resultado("terminales", {"terminales": 0}, "No hay terminales registradas.", solo_plantilla=True)
    # Lo vendido hoy por cada operador, por su usuario. El reporte ya trae sus ventas y su total: aquí no se suma.
    # Solo trae a quien vendió: quien no está en la lista no tiene ventas hoy.
    vendio = {o["operador"]: o for o in cliente.get("/api/v1/reportes/diario", **periodo("hoy").parametro)["operadores"]}
    varias_estaciones = len({t["estacionCodigo"] for t in lista}) > 1

    def nombre(t: dict) -> str:
        return (f"terminal {t['codigo']}" + (f" (isla {t['islaCodigo']})" if t.get("islaCodigo") else "")
                + (f" de la estación {t['estacionCodigo']}" if varias_estaciones else ""))

    trabajando, por_aprobar, libres, sin_equipo, desactivadas = [], [], [], [], []
    for t in lista:
        ocupante = t.get("ocupante")
        if not t["activo"]:
            desactivadas.append(nombre(t))
        elif ocupante and ocupante["pendiente"]:
            por_aprobar.append({"terminal": nombre(t), "operador": ocupante["nombre"],
                                "espera_desde": _fecha_hora(ocupante["desde"])})
        elif ocupante:
            fila = {"terminal": nombre(t), "operador": ocupante["nombre"], "desde": _fecha_hora(ocupante["desde"])}
            suyo = vendio.get(ocupante["username"])
            fila["vendio_hoy"] = {"ventas": suyo["ventas"], "total": formato.soles(suyo["total"])} if suyo \
                else "sin ventas hoy"
            trabajando.append(fila)
        elif not t["activada"]:
            sin_equipo.append(nombre(t))
        else:
            libres.append(nombre(t))
    activas = len(lista) - len(desactivadas)
    hechos = {"momento": "ahora", "terminales_activas": activas,
              "con_un_operador_trabajando": len(trabajando), "trabajando": trabajando,
              "con_un_ingreso_por_aprobar": len(por_aprobar), "por_aprobar": por_aprobar,
              "libres": len(libres), "terminales_libres": libres,
              "sin_equipo_activado": len(sin_equipo), "terminales_sin_equipo_activado": sin_equipo,
              "desactivadas": len(desactivadas), "terminales_desactivadas": desactivadas}

    def de_hoy(f: dict) -> str:
        v = f["vendio_hoy"]
        return v if isinstance(v, str) else f"hoy lleva {_cuantas(v['ventas'], 'venta', 'ventas')} por {v['total']}"

    lineas_trabajando = [f"{f['operador']} en la {f['terminal']} desde el {f['desde']}, {de_hoy(f)}" for f in trabajando]
    lineas_por_aprobar = [f"{f['operador']} en la {f['terminal']}, espera desde el {f['espera_desde']}" for f in por_aprobar]
    estado = [f"Activas: {activas}", f"Con un operador trabajando: {len(trabajando)}",
              f"Con un ingreso por aprobar: {len(por_aprobar)}", f"Libres: {len(libres)}",
              f"Sin equipo activado: {len(sin_equipo)}", f"Desactivadas: {len(desactivadas)}"]

    if trabajando:
        partes = [f"Ahora hay {_cuantas(len(trabajando), 'terminal', 'terminales')} con un operador trabajando: "
                  + "; ".join(lineas_trabajando) + "."]
    else:
        partes = ["Ahora no hay ninguna terminal con un operador trabajando."]
    if por_aprobar:
        partes.append(f"{_cuantas(len(por_aprobar), 'ingreso espera', 'ingresos esperan')} tu aprobación: "
                      + "; ".join(lineas_por_aprobar) + ".")
    partes.append(f"De {_cuantas(activas, 'terminal activa', 'terminales activas')}, "
                  f"{_cuantas(len(libres), 'está libre', 'están libres')} y {len(sin_equipo)} sin equipo activado. "
                  f"Desactivadas: {len(desactivadas)}.")
    estructura = bloque("Terminales ahora",
                        None if trabajando else ["Ninguna terminal tiene un operador trabajando ahora"],
                        [("Con un operador trabajando", lineas_trabajando),
                         ("Ingresos que esperan aprobación", lineas_por_aprobar),
                         ("Estado de las terminales", estado),
                         ("Libres", libres), ("Sin equipo activado", sin_equipo), ("Desactivadas", desactivadas)])
    # Los códigos de terminal y las horas respaldarían cualquier conteo pequeño que el modelo escribiera: no se redacta.
    return Resultado("terminales", hechos, " ".join(partes), solo_plantilla=True, bloques=[estructura])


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
        return Resultado("envios_sunat", hechos, plantilla + ".", bloques=[bloque(
            f"Comprobante {hechos['comprobante']}",
            [f"Emisión: {hechos['emision']}", f"Estado: {hechos['estado']}",
             f"SUNAT respondió{' ' + str(hechos['codigo_sunat']) if hechos['codigo_sunat'] else ''}: {hechos['mensaje_sunat']}"
             if hechos["mensaje_sunat"] else None])])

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
    sueltos = []
    if hechos["en_cola"]:
        sueltos.append(f"Sin confirmar por SUNAT: {hechos['en_cola']}, desde el {hechos['cola_desde']}"
                       + (f" ({hechos['en_duda']} en duda)" if hechos["en_duda"] else ""))
    if hechos["rechazados_sin_resolver"]:
        sueltos.append(f"Rechazados sin resolver: {hechos['rechazados_sin_resolver']}")
    if hechos["faltan_datos_empresa"]:
        sueltos.append("Faltan los datos de la empresa emisora: no se pueden emitir comprobantes")
    if hechos["sin_firmar"]:
        sueltos.append(f"Sin firmar: {hechos['sin_firmar']}")
    if hechos["falta_certificado"]:
        sueltos.append("No hay certificado digital válido: los comprobantes no se pueden firmar")
    estructura = bloque(
        "Envíos a SUNAT" if partes else "Todos los comprobantes están enviados a SUNAT", sueltos,
        [("Ya vencieron su plazo de envío", [f"{v['comprobante']}: venció el {v['vencio']}" for v in hechos["vencidos"]]),
         ("Vencen su plazo de envío pronto", [f"{v['comprobante']}: vence el {v['vence']}"
                                              for v in hechos["vencen_pronto"]]),
         ("Rechazados en los últimos 7 días", [f"{r['comprobante']}: {r['codigo']}: {r['mensaje']}"
                                               for r in hechos["rechazados_recientes"]])],
        nota=certificado.strip())
    if not partes:
        return Resultado("envios_sunat", hechos, "Todos los comprobantes están enviados a SUNAT." + certificado,
                         bloques=[estructura])
    return Resultado("envios_sunat", hechos, " ".join(partes) + certificado, bloques=[estructura])


# ---------- precios: alertas y pronóstico de la próxima lista de Petroperú (dueño y administrador) ----------

NO_DISPONIBLE_PRECIOS = "El servicio de precios no está disponible ahora."
MAXIMO_DE_ALERTAS = 8
SIMBOLO_DE_MONEDA = {"USD": "US$ ", "PEN": "S/ "}
NOMBRE_DE_SENAL = {"BRENT": "Brent", "WTI": "WTI", "TC_VENTA": "Dólar"}
# Sin esta ruta (una API que no la tiene) o con ms-precios fuera de servicio, el servicio de precios «no está disponible».
SIN_SERVICIO = lambda estado: estado == 404 or estado >= 500  # noqa: E731
CUMPLE = {True: "se cumple", False: "no se cumple", None: "sin dato"}


def _no_disponible() -> Resultado:
    return Resultado("precios", {"disponible": False}, NO_DISPONIBLE_PRECIOS, solo_plantilla=True)


def _panorama(cliente: ClienteGrifo) -> dict | None:
    """El panorama que calcula ms-precios (por la puerta del dueño), o None si el servicio no está disponible."""
    lector = cliente.con_base(config.CENTRO_URL) if config.CENTRO_URL else cliente
    try:
        panorama = lector.get("/api/v1/precios/panorama")
    except ErrorApi as error:
        if SIN_SERVICIO(error.estado):
            return None
        raise  # un 401 o 403 no es «servicio caído»
    except ValueError:
        return None  # un 200 con un cuerpo que no es JSON
    finally:
        if lector is not cliente:
            lector.cerrar()
    if not isinstance(panorama, dict) or not panorama.get("disponible"):
        return None
    return panorama


def _senal(s) -> dict | None:
    if not isinstance(s, dict) or s.get("valor") is None or not s.get("vigente") or not s.get("tipo"):
        return None  # sin lecturas, vencida o ausente («vigente» ausente = no vigente): no cuenta como dato de hoy
    moneda = SIMBOLO_DE_MONEDA.get(s.get("unidad"), "")
    valor = f"{moneda}{Decimal(s['valor']):.2f}" if s["tipo"] != "TC_VENTA" else f"{moneda}{Decimal(s['valor'])}"
    senal = {"senal": NOMBRE_DE_SENAL.get(s["tipo"], s["tipo"]), "valor": valor}
    if s.get("variacionPct") is not None and s.get("dias") is not None:
        senal["variacion"] = f"{Decimal(s['variacionPct']):+.1f} % en {s['dias']} días"
    return senal


def _pronostico(p: dict) -> dict:
    hechos = {"resultado": p.get("titulo") or "Próxima lista: sin estimación",
              "condiciones": [{"condicion": c.get("texto") or "Condición", "hoy": c.get("valorHoy"),
                               "estado": CUMPLE.get(c.get("cumple"), "sin dato")}
                              for c in p.get("condiciones") or [] if isinstance(c, dict)],
              "listas_repasadas": p.get("repasadas") or 0, "listas_acertadas": p.get("aciertos") or 0}
    # El porcentaje solo si ms-precios lo calculó (5 listas repasadas o más): nunca se inventa.
    if p.get("aciertoPct") is not None:
        hechos["acierto_pct"] = f"{Decimal(p['aciertoPct']):.0f} %"
    if p.get("rangoMin") is not None and p.get("rangoMax") is not None:
        hechos["rango"] = {"desde": formato.soles(p["rangoMin"]), "hasta": formato.soles(p["rangoMax"]),
                           "combustible": p.get("productoDelRango")}
    return hechos


def _alerta(a) -> dict | None:
    if not isinstance(a, dict) or not (a.get("titulo") or a.get("detalle")):
        return None
    alerta = {"gravedad": (a.get("gravedad") or "media").lower(), "titulo": a.get("titulo") or "Alerta de precios",
              "detalle": a.get("detalle")}
    if a.get("sede"):
        alerta["sede"] = a["sede"]
    if a.get("desde"):
        alerta["desde"] = _fecha_hora(a["desde"])
    return alerta


def _precios_vigentes(cliente: ClienteGrifo) -> list[dict]:
    try:
        productos = cliente.get("/api/v1/productos", tipo="COMBUSTIBLE", soloActivos="true")
    except ErrorApi:
        return []  # los precios vigentes son un complemento: el panorama se responde igual
    return [{"combustible": p.get("nombreCorto") or p["nombre"], "precio": formato.soles(p["precioVigente"])}
            for p in productos if isinstance(p, dict) and p.get("precioVigente") is not None]


def _texto_de_pronostico(p: dict) -> list[str]:
    partes = [p["resultado"] + "."]
    if p["condiciones"]:
        partes.append("Por qué: " + "; ".join(f"{c['condicion']} (hoy {c['hoy']}): {c['estado']}" if c["hoy"]
                                              else f"{c['condicion']}: {c['estado']}" for c in p["condiciones"]) + ".")
    if "acierto_pct" in p:
        partes.append(f"Acertó {p['listas_acertadas']} de {p['listas_repasadas']} listas pasadas ({p['acierto_pct']}).")
    else:
        partes.append("Aún sin historial suficiente para dar un porcentaje de acierto.")
    if "rango" in p:
        r = p["rango"]
        partes.append(f"Rango esperado en {r['combustible']}: {r['desde']} a {r['hasta']} por galón.")
    return partes


def precios(cliente: ClienteGrifo, per: Periodo, con_vigentes: bool = True) -> Resultado:
    """
    Pronóstico de la próxima lista de Petroperú y alertas de precios; todas las cifras las calcula ms-precios. Siempre
    responde con la plantilla (el modelo no redacta cifras de precios: la verificación compara números sueltos y una
    redacción como «subió 6 %» o «el dólar subió 6.1 %» pasaría con datos de otra cosa). Los precios vigentes se agregan
    solo con una sede (con {@code con_vigentes}); sin sede, el panorama es el de la empresa.
    """
    panorama = _panorama(cliente)
    if panorama is None:
        return _no_disponible()
    try:
        return _de_panorama(cliente, panorama, con_vigentes)
    except (KeyError, TypeError, ValueError, ArithmeticError, AttributeError):
        return _no_disponible()  # un panorama con forma inesperada no rompe la respuesta


def _de_panorama(cliente: ClienteGrifo, panorama: dict, con_vigentes: bool) -> Resultado:
    senales = [s for s in (_senal(x) for x in panorama.get("senales") or []) if s]
    alertas = [a for a in (_alerta(x) for x in panorama.get("alertas") or []) if a]
    vigentes = _precios_vigentes(cliente) if con_vigentes else []
    hechos = {"senales": senales, "alertas": alertas[:MAXIMO_DE_ALERTAS]}
    if con_vigentes:
        hechos["precios_vigentes"] = vigentes
    if len(alertas) > MAXIMO_DE_ALERTAS:
        hechos["alertas_no_mostradas"] = len(alertas) - MAXIMO_DE_ALERTAS
    partes = []
    if isinstance(panorama.get("pronostico"), dict):
        hechos = {"pronostico": _pronostico(panorama["pronostico"])} | hechos
        partes += _texto_de_pronostico(hechos["pronostico"])
    if panorama.get("desactualizado"):
        consultado = panorama.get("consultadoEn")
        hechos["dato_desactualizado_de"] = consultado[11:16] if isinstance(consultado, str) and len(consultado) >= 16 else None
        partes.append("Ojo: ms-precios no respondió y estos datos están desactualizados"
                      + (f" (son de las {hechos['dato_desactualizado_de']})." if hechos["dato_desactualizado_de"] else "."))
    if senales:
        partes.append("Mercado: " + "; ".join(f"{s['senal']}: {s['valor']}" + (f", {s['variacion']}"
                                                                           if "variacion" in s else "") for s in senales) + ".")
    if hechos["alertas"]:
        partes.append("Alertas de precios: " + "; ".join(
            f"{a['titulo']}" + (f" ({a['detalle']})" if a["detalle"] else "") for a in hechos["alertas"])
            + (f"; y {len(alertas) - MAXIMO_DE_ALERTAS} alertas más" if len(alertas) > MAXIMO_DE_ALERTAS else "") + ".")
    else:
        partes.append("No hay alertas de precios.")
    if vigentes:
        partes.append("Precios vigentes: " + "; ".join(f"{v['combustible']} {v['precio']}" for v in vigentes) + ".")
    grupos, aviso = [], None
    if "pronostico" in hechos:
        p = hechos["pronostico"]
        r = p.get("rango")
        grupos.append(("Próxima lista de Petroperú", [
            p["resultado"],
            f"Acertó {p['listas_acertadas']} de {p['listas_repasadas']} listas pasadas ({p['acierto_pct']})"
            if "acierto_pct" in p else "Aún sin historial suficiente para dar un porcentaje de acierto",
            f"Rango esperado en {r['combustible']}: {r['desde']} a {r['hasta']} por galón" if r else None]))
        grupos.append(("Por qué", [f"{c['condicion']} (hoy {c['hoy']}): {c['estado']}" if c["hoy"]
                                   else f"{c['condicion']}: {c['estado']}" for c in p["condiciones"]]))
    if panorama.get("desactualizado"):   # va arriba: cambia cómo se lee todo lo demás
        aviso = "Ojo: ms-precios no respondió y estos datos están desactualizados" \
            + (f" (son de las {hechos['dato_desactualizado_de']})" if hechos["dato_desactualizado_de"] else "")
    grupos.append(("Mercado", [f"{x['senal']}: {x['valor']}" + (f", {x['variacion']}" if "variacion" in x else "")
                               for x in senales]))
    grupos.append(("Alertas de precios", [a["titulo"] + (f" ({a['detalle']})" if a["detalle"] else "")
                                          for a in hechos["alertas"]]
                   + ([f"Y {len(alertas) - MAXIMO_DE_ALERTAS} alertas más"] if len(alertas) > MAXIMO_DE_ALERTAS else [])
                   if hechos["alertas"] else ["No hay alertas de precios"]))
    grupos.append(("Precios vigentes", [f"{x['combustible']}: {x['precio']}" for x in vigentes]))
    return Resultado("precios", hechos, " ".join(partes), solo_plantilla=True,
                     bloques=[bloque("Precios", [aviso] if aviso else None, grupos)])


# ---------- quiebre de stock: cuándo llega cada tanque a su nivel mínimo ----------

HORIZONTE = 30  # días que se pronostican
NO_DISPONIBLE_PRONOSTICO = "El pronóstico no está disponible ahora."
TITULO_DE_QUIEBRE = "Cuándo llega cada tanque a su nivel mínimo (una estimación, no una certeza)"
METODOS = {"arbol": "árboles de decisión", "promedio": "promedio de los mismos días de la semana"}
URGENCIA = {"ya bajo el mínimo": 0, "llega al mínimo": 1, "más": 2, "sin datos suficientes": 3,
            "sin stock en el centro": 3}


def _pronostico_de_consumo(cliente: ClienteGrifo) -> dict | None:
    """El consumo esperado por tanque que calcula la analítica, o None si no está disponible."""
    if not config.ANALITICA_URL:
        return None
    lector = cliente.con_base(config.ANALITICA_URL, config.TIEMPO_PRONOSTICO)
    try:
        filas = lector.get("/analitica/v1/pronostico/consumo", dias=HORIZONTE)
    except ErrorApi as error:
        if SIN_SERVICIO(error.estado):
            return None
        raise  # un 401 o 403 no es «servicio caído»
    except ValueError:
        return None
    finally:
        lector.cerrar()
    return {f["tanqueId"]: f for f in filas} if isinstance(filas, list) else None


def _metodo(fila: dict) -> str:
    texto = METODOS.get(fila["metodo"], fila["metodo"])
    error = fila.get("error")
    if not error:
        return f"{texto}; aún sin error medido"
    medida = f"{texto}; en los últimos {error['diasEvaluados']} días se equivocó en " \
             f"{formato.cantidad(error['errorMedio'], fila.get('unidad'))} por día"
    porcentual = formato.porcentaje(error.get("errorPorcentual"))
    return medida + (f" ({porcentual})" if porcentual else "")


def _cuando(dias: int) -> str:
    return "hoy" if dias == 0 else "mañana" if dias == 1 else f"en {dias} días"


def _fila_de_quiebre(tanque: str, combustible: str, unidad: str | None, stock: Decimal | None, minimo: Decimal,
                      p: dict | None) -> dict:
    """Un tanque con su estado: ya bajo el mínimo, cuándo lo toca, que no lo toca en el horizonte, o sin datos."""
    fila = {"tanque": tanque, "combustible": combustible}
    if stock is None or minimo is None:
        return fila | {"estado": "sin stock en el centro"}
    fila |= {"stock": formato.cantidad(stock, unidad), "nivel mínimo": formato.cantidad(minimo, unidad)}
    if stock <= minimo:
        fila["estado"] = "ya bajo el mínimo"
    elif not _pronostico_util(p):
        fila["estado"] = "sin datos suficientes"
    else:
        fila |= {"consumo diario": formato.cantidad(p["promedioDiario"], unidad), "método": _metodo(p)}
        queda = stock
        vendido_hoy = Decimal(str(p.get("consumoDeHoy") or 0))
        for dias, dia in enumerate(p["consumo"]):
            esperado = Decimal(dia["cantidad"])
            # El stock ya descontó lo vendido hoy: de hoy solo se resta lo que falta vender según el pronóstico.
            queda -= max(esperado - vendido_hoy, Decimal(0)) if dias == 0 else esperado
            if queda <= minimo:
                fila |= {"estado": "llega al mínimo", "dias": dias,
                         "fecha": date.fromisoformat(dia["fecha"]).strftime("%d/%m")}
                break
        else:
            fila["estado"] = f"más de {len(p['consumo'])} días"
            fila["horizonte"] = len(p["consumo"])
    return fila


def _pronostico_util(p) -> bool:
    """Un pronóstico con su método, su promedio y una cantidad y una fecha por día: con menos no se calcula nada."""
    try:
        return bool(isinstance(p, dict) and p.get("metodo") and p.get("consumo")
                    and Decimal(str(p["promedioDiario"])).is_finite()
                    and all(Decimal(str(d["cantidad"])).is_finite() and date.fromisoformat(d["fecha"])
                            for d in p["consumo"]))
    except (ArithmeticError, KeyError, TypeError, ValueError):
        return False


def _numero(valor) -> Decimal | None:
    """Un número de la copia del centro, o None si falta o no es un número."""
    try:
        numero = Decimal(str(valor))
    except ArithmeticError:
        return None
    return numero if valor is not None and numero.is_finite() else None


def _urgencia(fila: dict) -> tuple[int, int]:
    return URGENCIA[fila["estado"].split()[0] if fila["estado"].startswith("más") else fila["estado"]], fila.get("dias", 0)


def _linea_de_quiebre(f: dict) -> str:
    quien = f"{f['tanque']} ({f['combustible']})"
    if f["estado"] == "ya bajo el mínimo":
        return f"{quien} ya está bajo su nivel mínimo: {f['stock']} de un mínimo de {f['nivel mínimo']}"
    if f["estado"] == "sin datos suficientes":
        return f"{quien} aún no tiene historia suficiente para pronosticar"
    if f["estado"] == "sin stock en el centro":
        return f"{quien}: su stock o su nivel mínimo aún no llegó al centro"
    if f["estado"] == "llega al mínimo":
        return (f"{quien} llega a su nivel mínimo {_cuando(f['dias'])}, el {f['fecha']} (consume unos "
                f"{f['consumo diario']} por día; {f['método']})")
    return (f"{quien} no llega a su nivel mínimo en los próximos {f['horizonte']} días (consume unos "
            f"{f['consumo diario']} por día; {f['método']})")


def _grupo_de_quiebre(f: dict) -> tuple[str, list[str]]:
    """Un tanque como grupo: su estado en el primer renglón y, debajo, el stock, el consumo y el método."""
    quien = f"{f['tanque']} ({f['combustible']})"
    if f["estado"] == "sin stock en el centro":
        return quien, ["Su stock o su nivel mínimo aún no llegó al centro"]
    if f["estado"] == "ya bajo el mínimo":
        return quien, ["Ya está bajo su nivel mínimo", f"Stock: {f['stock']} de un mínimo de {f['nivel mínimo']}"]
    stock = f"Stock: {f['stock']} (mínimo {f['nivel mínimo']})"
    if f["estado"] == "sin datos suficientes":
        return quien, ["Aún no tiene historia suficiente para pronosticar", stock]
    estado = (f"Llega a su nivel mínimo {_cuando(f['dias'])}, el {f['fecha']}" if f["estado"] == "llega al mínimo"
              else f"No llega a su nivel mínimo en los próximos {f['horizonte']} días")
    metodo, _, error = f["método"].partition("; ")
    return quien, [estado, stock, f"Consumo: unos {f['consumo diario']} por día", f"Método: {metodo}",
                   None if not error else error[0].upper() + error[1:] if error.startswith("aún") else f"Error medido: {error}"]


def quiebre_de_stock(cliente: ClienteGrifo, per: Periodo) -> Resultado:
    """
    Cuándo llega cada tanque a su nivel mínimo. El stock y el mínimo los calcula la API; el consumo esperado de cada día,
    la analítica. Aquí solo se resta, con Decimal: el primer día en que lo que queda toca el mínimo es la fecha.
    """
    pronosticos = _pronostico_de_consumo(cliente)
    if pronosticos is None:
        return Resultado("quiebre_de_stock", {"disponible": False}, NO_DISPONIBLE_PRONOSTICO, solo_plantilla=True)
    minimos = {t["id"]: t for t in cliente.get("/api/v1/tanques")}
    lista = []
    for s in cliente.get("/api/v1/tanques/stock"):
        tanque = minimos.get(s["tanqueId"])
        if not s.get("activo", True) or tanque is None:
            continue
        lista.append(_fila_de_quiebre(s["tanque"], s["producto"], s.get("unidad"), Decimal(s["stockGal"]),
                                      Decimal(tanque["nivelMinimoGal"]), pronosticos.get(s["tanqueId"])))
    lista.sort(key=_urgencia)
    hechos = {"horizonte": f"{HORIZONTE} días", "tanques": lista}
    if not lista:
        return Resultado("quiebre_de_stock", hechos, "No hay tanques activos para pronosticar.", solo_plantilla=True)
    plantilla = "Pronóstico (una estimación, no una certeza): " + ". ".join(_linea_de_quiebre(f) for f in lista) + "."
    # Nunca redacta el modelo: la verificación compara números sueltos, y «en 5 días» pasaría por el 5 de «05/12».
    # Una fecha de pedido equivocada que parece verificada es peor que una plantilla.
    return Resultado("quiebre_de_stock", hechos, plantilla, solo_plantilla=True,
                     bloques=[bloque(TITULO_DE_QUIEBRE, grupos=[_grupo_de_quiebre(f) for f in lista])])


# ---------- quiebre de stock en el centro: toda la empresa, o una sede, desde la copia del centro ----------

SEDE_CALLADA = timedelta(hours=1)  # sin comunicarse con el centro: sus datos ya no se dan por recientes
SIN_REGISTRO = "el centro no tiene registro de cuándo se comunicó"


def _de_la_copia(cliente: ClienteGrifo, ruta: str, **params) -> list | None:
    """Una lista de ms-central o de la analítica del centro; None si el servicio no está disponible."""
    try:
        filas = cliente.get(ruta, **params)
    except ErrorApi as error:
        if SIN_SERVICIO(error.estado):
            return None
        raise  # un 401 o 403 no es «servicio caído»
    except ValueError:
        return None
    return filas if isinstance(filas, list) else None


def _ultimo_contacto(sede: dict) -> datetime | None:
    try:
        cuando = datetime.fromisoformat(str(sede.get("ultimoLatido") or ""))
    except ValueError:
        return None
    return cuando if cuando.tzinfo else None


RELOJES = timedelta(minutes=5)  # lo que pueden diferir el reloj de ms-central y el de este servicio


def quiebre_de_la_empresa(cliente: ClienteGrifo, per: Periodo, sede: str | None, de: dict[str, str],
                          ahora: datetime | None = None) -> Resultado:
    """
    En el centro: cuándo llega a su mínimo cada tanque de toda la empresa («sede» None) o de una sede. Todo sale de la
    copia del centro: el stock y el mínimo que envió cada sede y el consumo esperado, de su analítica; las sedes y cuándo
    se comunicó cada una por última vez, de ms-central. Si una sede lleva más de una hora callada, sus datos pueden
    estar atrasados y la respuesta dice hasta cuándo llegan. «de»: código → nombre de las sedes de este asistente.
    """
    ahora = ahora or datetime.now(LIMA)
    no_disponible = Resultado("quiebre_de_stock", {"disponible": False}, NO_DISPONIBLE_PRONOSTICO, solo_plantilla=True)
    if not config.ANALITICA_URL or not config.CENTRO_URL:
        return no_disponible
    centro = cliente.con_base(config.CENTRO_URL)
    try:
        registradas = _de_la_copia(centro, "/api/v1/sedes")
    finally:
        centro.cerrar()
    if registradas is None:
        return no_disponible
    todas = {str(s.get("codigo") or "").upper(): s for s in registradas if isinstance(s, dict)}
    conocidas = {codigo: s for codigo, s in todas.items() if s.get("activa", True)}
    codigos = [c for c in ([sede] if sede else de) if c in conocidas]
    hechos = {"horizonte": f"{HORIZONTE} días", "sedes": []}
    if sede and not codigos:
        return Resultado("quiebre_de_stock", hechos, "Esta sede está dada de baja en el centro." if sede in todas
                         else "El centro no tiene registrada esta sede.", solo_plantilla=True)
    estacion = conocidas[sede].get("id") if sede else None
    lector = cliente.con_base(config.ANALITICA_URL, config.TIEMPO_PRONOSTICO)
    try:
        tanques = _de_la_copia(lector, "/analitica/v1/pronostico/tanques", estacionId=estacion)
        consumos = None if tanques is None else _de_la_copia(lector, "/analitica/v1/pronostico/consumo",
                                                              dias=HORIZONTE, estacionId=estacion)
    finally:
        lector.cerrar()
    if tanques is None or consumos is None:
        return no_disponible
    pronosticos = {f["tanqueId"]: f for f in consumos if isinstance(f, dict) and "tanqueId" in f}
    # Una fila sin código de tanque no se puede nombrar: no entra. Las demás sedes y tanques se responden igual.
    tanques = [t for t in tanques if isinstance(t, dict) and str(t.get("tanque") or "").strip()]
    for codigo in codigos:
        registro = conocidas[codigo]
        filas = [_fila_de_quiebre(str(t["tanque"]), str(t.get("combustible") or "sin combustible"), t.get("unidad"),
                                  _numero(t.get("stockGal")), _numero(t.get("nivelMinimoGal")),
                                  pronosticos.get(t.get("tanqueId")))
                 for t in tanques if str(t.get("estacion") or "").upper() == codigo]
        filas.sort(key=_urgencia)
        nombre = " ".join(str(registro.get("nombre") or "").split()) or de.get(codigo, codigo)
        de_la_sede = {"sede": codigo, "nombre": nombre}
        contacto = _ultimo_contacto(registro)
        if contacto is None or contacto - ahora > RELOJES:   # una hora del futuro no dice nada
            de_la_sede["datos hasta"] = SIN_REGISTRO
        elif ahora - contacto > SEDE_CALLADA:
            de_la_sede["datos hasta"] = contacto.astimezone(LIMA).strftime("%d/%m a las %H:%M")
        hechos["sedes"].append(de_la_sede | {"tanques": filas})
    # Primero la sede con el tanque más urgente; las que no tienen tanques en la copia, al final.
    hechos["sedes"].sort(key=lambda s: _urgencia(s["tanques"][0]) if s["tanques"] else (len(URGENCIA), 0))

    def lineas(s: dict) -> str:
        return ". ".join(_linea_de_quiebre(f) for f in s["tanques"]) + "." if s["tanques"] \
            else "el centro aún no tiene sus tanques."

    if sede:
        unica = hechos["sedes"][0]
        plantilla = ("Pronóstico (una estimación, no una certeza): " + lineas(unica)) if unica["tanques"] \
            else "El centro aún no tiene los tanques de esta sede."
        hasta = unica.get("datos hasta")
        if hasta:
            plantilla += (" El centro no tiene registro de cuándo se comunicó esta sede." if hasta == SIN_REGISTRO
                          else f" Los datos de esta sede llegan hasta el {hasta}.")
        nota = (None if not hasta else "El centro no tiene registro de cuándo se comunicó esta sede." if hasta == SIN_REGISTRO
                else f"Los datos de esta sede llegan hasta el {hasta}.")
        return Resultado("quiebre_de_stock", hechos, plantilla, solo_plantilla=True, bloques=[bloque(
            TITULO_DE_QUIEBRE, grupos=[_grupo_de_quiebre(f) for f in unica["tanques"]], nota=nota)]
            if unica["tanques"] else [])
    if not hechos["sedes"]:
        return Resultado("quiebre_de_stock", hechos, "El centro no tiene sedes activas para pronosticar.",
                         solo_plantilla=True)
    partes, cabeceras = [], []
    for s in hechos["sedes"]:
        hasta = s.get("datos hasta")
        dentro = ([] if s["nombre"] == s["sede"] else [s["sede"]]) \
            + ([hasta if hasta == SIN_REGISTRO else f"datos hasta el {hasta}"] if hasta else [])
        cabeceras.append(s["nombre"] + (f" ({'; '.join(dentro)})" if dentro else ""))
        partes.append(cabeceras[-1] + ": " + lineas(s))
    plantilla = "Pronóstico de toda la empresa (una estimación, no una certeza). " + " ".join(partes)
    # Un bloque de cabecera y uno por sede, con un grupo por tanque.
    por_sede = [bloque(cabecera, None if s["tanques"] else ["El centro aún no tiene sus tanques"],
                       [_grupo_de_quiebre(f) for f in s["tanques"]]) for cabecera, s in zip(cabeceras, hechos["sedes"])]
    return Resultado("quiebre_de_stock", hechos, plantilla, solo_plantilla=True,
                     bloques=[bloque(TITULO_DE_QUIEBRE.replace("cada tanque", "cada tanque de la empresa"))] + por_sede)


def _etiqueta(codigo: str, de: dict[str, str]) -> str:
    """«Sede Norte (E02)», o solo el código si no se conoce su nombre."""
    nombre = de.get(codigo, codigo)
    return codigo if nombre == codigo else f"{nombre} ({codigo})"


# ---------- comparar las sedes por mes: solo el dueño, solo en el centro ----------

NOMBRES_DE_MES = ("enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto", "septiembre", "octubre",
                  "noviembre", "diciembre")
MAXIMO_DE_MESES = 24          # lo que acepta GET /reportes/meses del centro
MESES_POR_DEFECTO = 6  # sin otro periodo: los últimos 6 meses contando el actual, como «6 meses» en la app
NO_DISPONIBLE_COMPARACION = ("La comparación de las sedes por mes todavía no está disponible en el centro. "
                             "Mientras tanto puedo decirte las ventas de una sede: nómbrala en la pregunta.")
NUMERO_EN_PALABRAS = {"un": 1, "uno": 1, "dos": 2, "tres": 3, "cuatro": 4, "cinco": 5, "seis": 6, "siete": 7,
                      "ocho": 8, "nueve": 9, "diez": 10, "once": 11, "doce": 12, "dieciocho": 18, "veinticuatro": 24}
ULTIMOS_MESES = re.compile(r"\b[uú]ltimos?\s+(\d{1,2}|" + "|".join(NUMERO_EN_PALABRAS) + r")\s+mes(?:es)?\b")
ULTIMO_MES = re.compile(r"\b(?:[uú]ltimo\s+mes|mes\s+pasado|mes\s+anterior)\b")
ESTE_MES = re.compile(r"\beste\s+mes\b")
ANIO_PASADO = re.compile(r"\ba[ñn]o\s+(?:pasado|anterior)\b")
ESTE_ANIO = re.compile(r"\beste\s+a[ñn]o\b|\bva\s+del\s+a[ñn]o\b|\ben\s+el\s+a[ñn]o\b|\bdel\s+a[ñn]o\b")


def _mes_mas(primero: date, meses: int) -> date:
    anio, mes = divmod(primero.year * 12 + primero.month - 1 + meses, 12)
    return date(anio, mes + 1, 1)


def _nombre_de_mes(texto: str) -> str:
    """«2026-11» → «noviembre de 2026»."""
    return f"{NOMBRES_DE_MES[int(texto[5:7]) - 1]} de {texto[0:4]}"


def rango_de_meses(pregunta: str, hoy: date | None = None) -> tuple[date, date]:
    """
    (primer mes, último mes) que pide la pregunta, como el día 1 de cada uno. Lo decide el código, con palabras:
    «este año» es de enero al mes actual; «el año pasado», enero a diciembre de ese año; «los últimos N meses», N meses
    contando el actual (como «Últimos N meses» de la app); «el mes pasado», solo ese; «este mes», solo el actual. Sin
    nada de eso, los últimos 6 meses contando el actual. Nunca más de 24 meses.
    """
    hoy = hoy or datetime.now(LIMA).date()
    actual = hoy.replace(day=1)
    texto = pregunta.lower()
    if ultimos := ULTIMOS_MESES.search(texto):
        crudo = ultimos.group(1)
        n = int(crudo) if crudo.isdigit() else NUMERO_EN_PALABRAS[crudo]
        if n >= 1:
            # N meses contando el actual: los mismos que «Últimos N meses» de la app del dueño
            return _mes_mas(actual, -(min(n, MAXIMO_DE_MESES) - 1)), actual
    if ANIO_PASADO.search(texto):
        return date(actual.year - 1, 1, 1), date(actual.year - 1, 12, 1)
    if ULTIMO_MES.search(texto):
        return _mes_mas(actual, -1), _mes_mas(actual, -1)
    if ESTE_MES.search(texto):
        return actual, actual
    if ESTE_ANIO.search(texto):
        return actual.replace(month=1), actual
    return _mes_mas(actual, -(MESES_POR_DEFECTO - 1)), actual


def _cambio(antes: Decimal, despues: Decimal) -> dict:
    """Diferencia en soles y en % de «antes» a «despues», en palabras. Sin ventas antes no hay porcentaje."""
    diferencia = despues - antes
    if diferencia == 0:
        return {"en_palabras": "igual", "diferencia": formato.soles(0), "porcentaje": None}
    porcentaje = (abs(diferencia) * 100 / antes).quantize(Decimal("0.01")) if antes else None
    verbo = "subió" if diferencia > 0 else "bajó"
    palabras = (f"{verbo} {formato.soles(abs(diferencia))} ({formato.porcentaje(porcentaje)})" if porcentaje is not None
                else f"{verbo} {formato.soles(abs(diferencia))} (el mes anterior no tuvo ventas)")
    return {"en_palabras": palabras, "diferencia": formato.soles(abs(diferencia)),
            "porcentaje": formato.porcentaje(porcentaje)}


def comparar_sedes(cliente: ClienteGrifo, pregunta: str, nombradas: list[str] | None = None,
                   de: dict[str, str] | None = None, hoy: date | None = None) -> Resultado:
    """La comparación de las sedes; una respuesta del centro con otra forma no tumba al asistente (no es un 500)."""
    try:
        return _comparar_sedes(cliente, pregunta, nombradas, de, hoy)
    except (KeyError, TypeError, ValueError, ArithmeticError, AttributeError, IndexError):
        return Resultado("comparar_sedes", {"disponible": False}, NO_DISPONIBLE_COMPARACION, solo_plantilla=True)


def _comparar_sedes(cliente: ClienteGrifo, pregunta: str, nombradas: list[str] | None,
                    de: dict[str, str] | None, hoy: date | None) -> Resultado:
    """
    En el centro: las ventas de todas las sedes (o de las nombradas) mes a mes, de GET /reportes/meses de ms-central.
    El total, las ventas y el ticket de cada sede en el rango los da la API (totalesPorSede): aquí no se suma dinero.
    Solo se resta y se saca el porcentaje entre dos cifras de la API (la sede que más y la que menos vendió; el último
    mes completo y el anterior), con Decimal, y todo queda en los hechos para que la verificación lo respalde.
    """
    de = de or {}
    hoy = hoy or datetime.now(LIMA).date()
    desde, hasta = rango_de_meses(pregunta, hoy)
    actual = hoy.replace(day=1)
    nombradas = [c.upper() for c in nombradas or []]
    centro = cliente.con_base(config.CENTRO_URL) if config.CENTRO_URL else cliente
    try:
        r = centro.get("/api/v1/reportes/meses", desde=f"{desde:%Y-%m}", hasta=f"{hasta:%Y-%m}",
                       sede=nombradas[0] if len(nombradas) == 1 else None)
    except ErrorApi as error:
        # La ruta es nueva en ms-central: mientras no exista, el centro responde 404 o, con su «denyAll», 403 (quien
        # pregunta ya se comprobó que es el dueño). Ni eso ni un centro caído es un error del dueño: se le dice claro.
        if error.estado == 401:
            raise
        return Resultado("comparar_sedes", {"disponible": False}, NO_DISPONIBLE_COMPARACION, solo_plantilla=True)
    finally:
        if centro is not cliente:
            centro.cerrar()
    sedes_api = {s["id"]: s for s in r["sedes"]}
    totales = [t for t in r["totalesPorSede"] if not nombradas or str(t["sedeCodigo"]).upper() in nombradas]
    meses = [m for m in r["meses"] if not nombradas or str(m["sedeCodigo"]).upper() in nombradas]

    def etiqueta(sede_id, codigo) -> str:
        codigo = str(codigo).upper()
        nombre = " ".join(str((sedes_api.get(sede_id) or {}).get("nombre") or de.get(codigo, codigo)).split())
        return codigo if nombre.upper() == codigo else f"{nombre} ({codigo})"

    desde_texto, hasta_texto = _nombre_de_mes(f"{desde:%Y-%m}"), _nombre_de_mes(f"{hasta:%Y-%m}")
    en_curso = _nombre_de_mes(f"{actual:%Y-%m}") if desde <= actual <= hasta else None
    cuantos = (hasta.year - desde.year) * 12 + hasta.month - desde.month + 1
    rango = (f"De {desde_texto} a {hasta_texto}" if desde != hasta else f"En {desde_texto}") \
        + (f": {cuantos} meses" if cuantos > 1 else "") + (f" ({en_curso} va en curso)" if en_curso else "")
    hechos = {"desde": desde_texto, "hasta": hasta_texto, "meses": cuantos, "mes_en_curso": en_curso, "ranking": []}
    if not totales:
        texto = "El centro no tiene ventas de esas sedes en ese periodo." if nombradas \
            else "El centro no tiene sedes con ventas que comparar."
        return Resultado("comparar_sedes", hechos, texto, solo_plantilla=True)

    # Ranking por el total del rango, que da la API. A igual total, por código: siempre el mismo orden.
    ordenados = sorted(totales, key=lambda t: (-Decimal(str(t["total"])), str(t["sedeCodigo"])))
    for puesto, t in enumerate(ordenados, 1):
        hechos["ranking"].append({"puesto": puesto, "sede": etiqueta(t["sedeId"], t["sedeCodigo"]),
                                  "total": formato.soles(t["total"]), "ventas": t["ventas"],
                                  "ticket_promedio": formato.soles(t["ticketPromedio"] or 0)})
    lineas_ranking = [f"{f['puesto']}. {f['sede']}: {f['total']} en {f['ventas']} ventas, ticket promedio "
                      f"{f['ticket_promedio']}" for f in hechos["ranking"]]
    lineas_extremos = []
    if len(ordenados) > 1:
        mas, menos = ordenados[0], ordenados[-1]
        cambio = _cambio(Decimal(str(menos["total"])), Decimal(str(mas["total"])))
        hechos["mas_vendio"], hechos["menos_vendio"] = hechos["ranking"][0]["sede"], hechos["ranking"][-1]["sede"]
        hechos["diferencia_entre_la_que_mas_y_la_que_menos"] = cambio["diferencia"]
        hechos["porcentaje_mas_que_la_que_menos"] = cambio["porcentaje"]
        lineas_extremos = [f"Más vendió: {hechos['mas_vendio']}", f"Menos vendió: {hechos['menos_vendio']}",
                           f"Diferencia: {cambio['diferencia']}"
                           + (f" ({cambio['porcentaje']} más)" if cambio["porcentaje"]
                              else " (la que menos vendió no tuvo ventas)" if cambio["en_palabras"] != "igual"
                              else " (vendieron lo mismo)")]

    # Por sede, el mejor y el peor mes: sin el mes en curso, que va a medias (salvo que sea el único del rango).
    por_sede, grupos_por_sede = [], []
    cerrados = [m for m in meses if m["mes"] != f"{actual:%Y-%m}"] or meses
    for t in ordenados:
        propios = sorted((m for m in cerrados if m["sedeId"] == t["sedeId"]), key=lambda m: m["mes"])
        nombre = etiqueta(t["sedeId"], t["sedeCodigo"])
        if not propios:
            continue
        mejor = max(propios, key=lambda m: Decimal(str(m["total"])))
        peor = min(propios, key=lambda m: Decimal(str(m["total"])))
        fila = {"sede": nombre, "mejor_mes": _nombre_de_mes(mejor["mes"]), "total_del_mejor_mes": formato.soles(mejor["total"]),
                "peor_mes": _nombre_de_mes(peor["mes"]), "total_del_peor_mes": formato.soles(peor["total"])}
        if all(Decimal(str(m["total"])) == 0 for m in propios):
            fila = {"sede": nombre, "sin_ventas": True}
            renglones = ["Sin ventas en esos meses"]
        elif len(propios) == 1:
            renglones = [f"Un solo mes: {fila['mejor_mes']} con {fila['total_del_mejor_mes']}"]
        else:
            renglones = [f"Mejor mes: {fila['mejor_mes']} con {fila['total_del_mejor_mes']}",
                         f"Peor mes: {fila['peor_mes']} con {fila['total_del_peor_mes']}"]
        por_sede.append(fila)
        grupos_por_sede.append((nombre, renglones))
    hechos["por_sede"] = por_sede

    # El último mes completo del rango frente al anterior, por sede.
    ultimo = _mes_mas(actual, -1) if hasta >= actual else hasta
    anterior = _mes_mas(ultimo, -1)
    lineas_ultimo, cabecera_ultimo = [], None
    if anterior >= desde:
        cabecera_ultimo = f"{_nombre_de_mes(f'{ultimo:%Y-%m}').capitalize()} frente a {_nombre_de_mes(f'{anterior:%Y-%m}')}"
        hechos["ultimo_mes_completo"] = _nombre_de_mes(f"{ultimo:%Y-%m}")
        hechos["mes_anterior"] = _nombre_de_mes(f"{anterior:%Y-%m}")
        hechos["ultimo_mes_frente_al_anterior"] = []
        for t in ordenados:
            fila_de = {m["mes"]: m for m in meses if m["sedeId"] == t["sedeId"]}
            este, previo = fila_de.get(f"{ultimo:%Y-%m}"), fila_de.get(f"{anterior:%Y-%m}")
            if este is None or previo is None:
                continue
            cambio = _cambio(Decimal(str(previo["total"])), Decimal(str(este["total"])))
            nombre = etiqueta(t["sedeId"], t["sedeCodigo"])
            hechos["ultimo_mes_frente_al_anterior"].append(
                {"sede": nombre, "ultimo_mes": formato.soles(este["total"]), "mes_anterior": formato.soles(previo["total"]),
                 "cambio": cambio["en_palabras"]})
            lineas_ultimo.append(f"{nombre}: {cambio['en_palabras']}, de {formato.soles(previo['total'])} a "
                                 f"{formato.soles(este['total'])}")

    nota_por_sede = f"Sin contar {en_curso}, que va en curso." if en_curso and cerrados is not meses else None
    partes = [f"Ventas por sede. {rango}.", "Ranking: " + "; ".join(lineas_ranking) + "."]
    if lineas_extremos:
        partes.append(". ".join(lineas_extremos) + ".")
    if grupos_por_sede:
        partes.append("Mejor y peor mes" + (f" (sin contar {en_curso}, que va en curso)" if nota_por_sede else "")
                      + ": " + "; ".join(f"{n}: {', '.join(r[0].lower() + r[1:] for r in rs)}"
                                         for n, rs in grupos_por_sede) + ".")
    if lineas_ultimo:
        partes.append(f"{cabecera_ultimo}: " + "; ".join(lineas_ultimo) + ".")
    bloques = [bloque("Ranking del periodo", [rango], [("Ranking", lineas_ranking), ("La que más y la que menos",
                                                                                     lineas_extremos)])]
    if grupos_por_sede:
        bloques.append(bloque("Por sede", grupos=grupos_por_sede, nota=nota_por_sede))
    if lineas_ultimo:
        bloques.append(bloque("Último mes frente al anterior", [cabecera_ultimo], [("Por sede", lineas_ultimo)]))
    # Siempre la plantilla: la verificación no sabe de qué sede es cada cifra y una redacción podría cruzar los totales.
    return Resultado("comparar_sedes", hechos, " ".join(partes), solo_plantilla=True, bloques=bloques)


# ---------- equipamiento: el árbol de conocimiento de la playa ----------

def equipamiento(cliente: ClienteGrifo, per: Periodo, elemento: str | None = None) -> Resultado:
    """Una pieza de la playa con su vecindad (o el resumen de la sede sin «elemento»). El periodo no aplica."""
    estaciones = conocimiento.armar_todas(cliente)
    pedido = (elemento or "").strip()
    encontrados = [n for n in (conocimiento.buscar(raiz, elemento) for raiz in estaciones) if n is not None]
    if len(estaciones) > 1 and len(encontrados) > 1:
        # Una API con varias estaciones repite los códigos: no se elige una por el usuario.
        if all(n.tipo == "estacion" for n in encontrados):
            resumenes = [equipamiento_de(n) for n in encontrados]
            return Resultado("equipamiento", {"estaciones": [r.hechos for r in resumenes]},
                             " ".join(r.plantilla for r in resumenes), solo_plantilla=True,
                             bloques=[b for r in resumenes for b in r.bloques])
        donde = " y ".join(raiz.codigo for raiz in estaciones if conocimiento.buscar(raiz, elemento) is not None)
        return Resultado("equipamiento", {"elemento": pedido, "estaciones": donde},
                         f"«{pedido}» existe en varias estaciones: {donde}. Respondo de una a la vez: pregunta desde "
                         "la sede que quieras ver.", solo_plantilla=True)
    nodo = encontrados[0] if encontrados else None
    if nodo is None and len(estaciones) == 1 and len(varios := conocimiento.tanques_de(estaciones[0], elemento)) > 1:
        codigos = [t.codigo for t in varios]
        return Resultado("equipamiento", {"elemento": pedido, "tanques": codigos},
                         f"Hay {len(codigos)} tanques de {varios[0].datos['combustible']}: "
                         f"{', '.join(codigos[:-1])} y {codigos[-1]}. Dime el código del que quieres ver.",
                         solo_plantilla=True)
    if nodo is None:
        return Resultado("equipamiento", {"elemento": pedido, "encontrado": False},
                         f"No encuentro «{pedido}» en esta sede. Dime el código de la manguera, el surtidor, la isla, "
                         "el ramal o el tanque, por ejemplo M-1-1 o «isla 2».", solo_plantilla=True)
    resultado = equipamiento_de(nodo)
    if len(estaciones) > 1 and nodo.tipo != "estacion":
        estacion = nodo
        while estacion.padre is not None:
            estacion = estacion.padre
        nombre = resultado.hechos["elemento"]
        return Resultado("equipamiento", resultado.hechos | {"estacion": estacion.codigo},
                         resultado.plantilla.replace(f"{nombre}:", f"{nombre} (estación {estacion.codigo}):", 1),
                         bloques=[b | {"titulo": f"{b['titulo']} (estación {estacion.codigo})"} for b in resultado.bloques])
    return resultado


def equipamiento_de(nodo: conocimiento.Nodo) -> Resultado:
    """La ficha de una pieza: sus datos, su camino y lo que contiene, armada en código."""
    hechos = conocimiento.vecindad(nodo)
    d = hechos["datos"]
    if nodo.tipo == "estacion":
        cabeza = (f"{d['islas']} {'isla' if d['islas'] == 1 else 'islas'}, "
                  f"{d['surtidores']} {'surtidor' if d['surtidores'] == 1 else 'surtidores'}, "
                  f"{d['mangueras']} {'manguera' if d['mangueras'] == 1 else 'mangueras'} y "
                  f"{d['tanques']} {'tanque' if d['tanques'] == 1 else 'tanques'}")
    elif nodo.tipo == "isla":
        cabeza = (f"{d['surtidores']} {'surtidor' if d['surtidores'] == 1 else 'surtidores'}, "
                  f"{d['mangueras']} {'manguera' if d['mangueras'] == 1 else 'mangueras'}, {d['estado']}")
    elif nodo.tipo == "surtidor":
        cabeza = f"{d['mangueras']} {'manguera' if d['mangueras'] == 1 else 'mangueras'}, {d['estado']}"
    elif nodo.tipo == "manguera":
        cabeza = f"combustible {d['combustible']}, ramal {d['ramal']}, tanque {d['tanque']}, {d['estado']}"
    elif nodo.tipo == "ramal":
        cabeza = (f"combustible {d['combustible']}, tanque {d['tanque']}, "
                  + (f"alimenta la manguera {d['manguera']}" if d["estado"] == "en uso" else d["estado"]))
    else:
        nivel = (f"stock {d['stock']} de {d['capacidad']} ({d['porcentaje']}), nivel {d['nivel']}, "
                 if "stock" in d else "")
        cabeza = (f"combustible {d['combustible']}, {nivel}"
                  f"{d['ramales']} {'ramal' if d['ramales'] == 1 else 'ramales'} "
                  f"({d['ramales libres']} {'libre' if d['ramales libres'] == 1 else 'libres'}), {d['estado']}")
    partes = [f"{hechos['elemento']}: {cabeza}."]
    if len(hechos["camino"]) > 1:
        partes.append("Camino: " + " → ".join(hechos["camino"]) + ".")
    if hechos["contiene"]:
        partes.append("Contiene: " + "; ".join(hechos["contiene"]) + ".")
    return Resultado("equipamiento", hechos, " ".join(partes), bloques=[bloque(
        hechos["elemento"], [cabeza[0].upper() + cabeza[1:]],
        [("Camino", [" → ".join(hechos["camino"])] if len(hechos["camino"]) > 1 else []),
         ("Contiene", hechos["contiene"])])])


# ---------- qué hago ahora: los pendientes por prioridad (4.28) ----------

PRIMERO = "Qué atender primero"
NOMBRADOS_DESPUES = 5   # tras el primero se nombran hasta cinco; de los demás se dice cuántos son
NADA_PENDIENTE = ("No tienes nada pendiente: no hay problemas con SUNAT, estaciones bloqueadas, tanques sin stock, "
                  "solicitudes en espera ni cajas abiertas de días anteriores.")
NO_PUDE_REVISAR = "No pude revisar los pendientes ahora. Vuelve a preguntarme en un momento."


def _titulo_pendiente(p: dict) -> str:
    """El título; en el centro, con la sede delante («Sede Norte · Estación bloqueada»)."""
    return f"{p.get('sedeNombre') or p['sede']} · {p['titulo']}" if p.get("sede") else p["titulo"]


def _renglon_pendiente(p: dict) -> str:
    return f"{_titulo_pendiente(p)} — {p['detalle'].rstrip('.')}."


def armar_que_hago(lista: list[dict]) -> Resultado:
    """
    La respuesta a «¿qué hago ahora?» con los pendientes ya calculados y ordenados (pendientes.calcular). Plantilla
    siempre: cada cifra viene en el título o el detalle de un pendiente. Lleva el destino del primero, para el botón
    «Ir a …» del chat.
    """
    hechos = {"total": len(lista), "pendientes": lista}
    if not lista:
        return Resultado("que_hago", hechos, NADA_PENDIENTE, solo_plantilla=True)
    primero, resto = lista[0], lista[1:]
    nombrados, sobran = resto[:NOMBRADOS_DESPUES], len(resto) - NOMBRADOS_DESPUES
    mas = f"{sobran} {'pendiente' if sobran == 1 else 'pendientes'} más" if sobran > 0 else None
    plantilla = (f"Tienes {len(lista)} {'pendiente' if len(lista) == 1 else 'pendientes'}. "
                 f"Empieza por: {_renglon_pendiente(primero)}")
    bloques = [bloque(PRIMERO, [_renglon_pendiente(primero)])]
    if nombrados:
        plantilla += " Después: " + "; ".join([*map(_titulo_pendiente, nombrados), *([f"y {mas}"] if mas else [])]) + "."
        bloques.append(bloque("Después", [_renglon_pendiente(p) for p in nombrados], nota=f"Y {mas}." if mas else None))
    return Resultado("que_hago", hechos, plantilla, solo_plantilla=True, bloques=bloques, destino=primero.get("destino"))


def que_hago(cliente: ClienteGrifo, nombres: dict[str, str] | None = None, ahora: datetime | None = None) -> Resultado:
    """
    «¿Qué hago ahora?», «¿qué tengo pendiente?»: los pendientes de quien pregunta, de pendientes.calcular, la misma
    función que GET /asistente/pendientes (en el centro, de cada sede, con «nombres»: código → nombre). Las reglas no
    se repiten aquí. Si el cálculo falla, un mensaje corto y sin datos (hechos None): el chat no se rompe.
    """
    from . import pendientes   # pendientes usa LIMA de este módulo: se importa al usarse
    try:
        calculo = pendientes.calcular(cliente, nombres, ahora)
    except (ErrorApi, httpx.HTTPError):
        return Resultado("que_hago", None, NO_PUDE_REVISAR, solo_plantilla=True)
    return armar_que_hago(calculo["pendientes"])


HERRAMIENTAS: dict[str, Callable[[ClienteGrifo, Periodo], Resultado]] = {
    "ventas": ventas, "tanques": tanques, "merma": merma, "precios": precios, "quiebre_de_stock": quiebre_de_stock,
    "cajas": cajas}
# Consultas del personal: solo el administrador. Reciben además el nombre de la persona, si se dijo.
# «terminales» también es solo suya: dice quién trabaja ahora (el nombre no le aplica).
HERRAMIENTAS_ADMIN: dict[str, Callable[..., Resultado]] = {
    "horario": horario, "asistencia": asistencia, "anomalias": anomalias, "ventas_operador": ventas_operador,
    "sesiones_operador": sesiones_operador, "terminales": terminales}


# Dueño y administrador. Reciben además el número del comprobante, si se dijo.
HERRAMIENTAS_COMPROBANTE: dict[str, Callable[..., Resultado]] = {"envios_sunat": envios_sunat}


# Dueño y administrador. Reciben además la pieza de la playa por la que se pregunta, si se dijo.
HERRAMIENTAS_ELEMENTO: dict[str, Callable[..., Resultado]] = {"equipamiento": equipamiento}


# Solo el dueño y solo en el asistente del centro (IA_SEDES e IA_CENTRO_URL): comparan las sedes entre sí. En una sede
# no existen: un administrador solo ve la suya. Reciben la pregunta (el rango de meses sale de sus palabras) y las sedes
# que nombra.
HERRAMIENTAS_CENTRO: dict[str, Callable[..., Resultado]] = {"comparar_sedes": comparar_sedes}


# Dueño y administrador: lo que tienen pendiente, de pendientes.calcular (4.28). Reciben los nombres de las sedes.
HERRAMIENTAS_PENDIENTES: dict[str, Callable[..., Resultado]] = {"que_hago": que_hago}


def en_el_centro() -> bool:
    return bool(config.SEDES and config.CENTRO_URL)


def herramientas_de(rol: str, centro: bool | None = None) -> dict[str, Callable[..., Resultado]]:
    """
    Las consultas de un rol. «centro»: si es el asistente del centro; None, lo que diga la configuración. Los
    pendientes, como su ruta, no se ofrecen en un centro que no puede comprobar quién mira (IA_SEDES sin IA_CENTRO_URL).
    """
    comunes = HERRAMIENTAS | HERRAMIENTAS_COMPROBANTE | HERRAMIENTAS_ELEMENTO
    if not config.SEDES or config.CENTRO_URL:
        comunes |= HERRAMIENTAS_PENDIENTES
    if rol == "ADMIN":
        return comunes | HERRAMIENTAS_ADMIN
    return comunes | HERRAMIENTAS_CENTRO if (en_el_centro() if centro is None else centro) else comunes
