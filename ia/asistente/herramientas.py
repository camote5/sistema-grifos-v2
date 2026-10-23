"""
Las consultas que puede responder el asistente. Cada una pide los números a la API y devuelve los
hechos (textos ya formateados) y una respuesta de plantilla armada en código, sin el modelo, que se
usa si el modelo no está disponible o si su redacción no pasa la verificación.
"""
from collections.abc import Callable
from dataclasses import dataclass
from datetime import date, datetime, timedelta
from zoneinfo import ZoneInfo

from . import formato
from .api_grifo import ClienteGrifo
from .merma import Lectura, Movimiento, clasificar

LIMA = ZoneInfo("America/Lima")
PERIODOS = ("hoy", "ayer", "semana", "mes", "fecha")


@dataclass
class Periodo:
    tipo: str            # diario, semanal o mensual (los reportes de la API)
    etiqueta: str        # cómo se nombra en la respuesta
    dias: list[date]
    parametro: dict


@dataclass
class Resultado:
    herramienta: str
    hechos: dict
    plantilla: str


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
                       {"semana": f"{anio}-W{semana:02d}"})
    elif nombre == "mes":
        primero = hoy.replace(day=1)
        return Periodo("mensual", f"el mes de {hoy:%m/%Y}", [primero + timedelta(days=i) for i in range((hoy - primero).days + 1)],
                       {"mes": f"{hoy:%Y-%m}"})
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


HERRAMIENTAS: dict[str, Callable[[ClienteGrifo, Periodo], Resultado]] = {
    "ventas": ventas, "tanques": tanques, "merma": merma}
