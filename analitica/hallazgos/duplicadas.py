"""
Hallazgo de posible venta duplicada (docs/v2/backend.md 4.27): dos ventas iguales de la misma caja registradas con
120 segundos o menos de diferencia (una venta cobrada y facturada dos veces). Es estadística sobre ventas ya hechas:
aquí no se decide si se avisa ni qué hacer; eso es del asistente y de quien administra.

«Iguales»: la misma lista de (manguera, importe) y la misma lista de (medio de pago, monto). Cada venta se compara con
la anterior IGUAL a ella de su caja: tres iguales seguidas son dos pares. Como en la API, una venta anulada (o con su
comprobante ANULADO) no se empareja; se cuenta como «corregida» si era igual a otra de su caja con 120 s o menos.
Un par cuya segunda venta el operador confirmó en la terminal, sin respaldo de caja, cuenta pero no es «sospechoso».
"""
from collections import defaultdict
from dataclasses import dataclass
from datetime import date, datetime, timedelta
from decimal import Decimal
from zoneinfo import ZoneInfo

from .calculo import CERO, _hallazgo

LIMA = ZoneInfo("America/Lima")
EFECTIVO = "EFECTIVO"
EN_COLA = ("PENDIENTE", "ENVIADO")


@dataclass(frozen=True)
class Umbrales:
    dias: int = 7
    segundos: int = 120                         # entre dos ventas iguales para que sean un par
    tolerancia: Decimal = Decimal("1.00")       # soles de margen entre el faltante de caja y el efectivo repetido
    maximo_pares: int = 5                       # pares que se detallan en el hallazgo


@dataclass(frozen=True)
class VentaVista:
    venta_id: int
    estacion_id: int
    estacion: str
    caja_id: int
    operador_id: int
    operador: str
    fecha_hora: datetime
    anulada: bool
    comprobante: str | None                     # SERIE-NÚMERO (8 dígitos) del comprobante de la venta (tipo 01 o 03)
    comprobante_estado: str | None
    confirmo_parecida: bool
    lineas: tuple                               # ((manguera_id, importe), ...)
    pagos: tuple                                # ((medio, monto), ...)
    caja_estado: str
    caja_diferencia: Decimal | None
    total: Decimal | None = None                # total de la venta; sin él, la suma de sus líneas
    manguera_codigo: str | None = None          # surtidor y número de la manguera de la primera línea
    fecha_caja: date | None = None              # la fecha de la caja; sin ella, el día de Lima de la venta

    @property
    def fecha(self) -> date:
        return self.fecha_caja or self.fecha_hora.astimezone(LIMA).date()

    @property
    def importe(self) -> Decimal:
        return self.total if self.total is not None else sum((i for _, i in self.lineas), CERO)

    @property
    def efectivo(self) -> Decimal:
        return sum((m for medio, m in self.pagos if medio == EFECTIVO), CERO)

    @property
    def huella(self) -> tuple:
        """Lo que hace «iguales» a dos ventas, sin importar el orden de las líneas ni de los pagos."""
        return (tuple(sorted(self.lineas, key=lambda x: (x[0] is None, x[0] or 0, x[1]))),
                tuple(sorted(self.pagos)))

    @property
    def corregida(self) -> bool:
        return self.anulada or self.comprobante_estado == "ANULADO"


@dataclass(frozen=True)
class Par:
    primera: VentaVista
    segunda: VentaVista

    @property
    def segundos(self) -> int:
        return int((self.segunda.fecha_hora - self.primera.fecha_hora).total_seconds())


def _pares(ventas: list[VentaVista], u: Umbrales) -> list[Par]:
    """
    Los pares de una caja: cada venta no anulada con la anterior no anulada igual a ella, si está dentro de la ventana
    de segundos.
    """
    pares: list[Par] = []
    ultima: dict[tuple, VentaVista] = {}
    for v in sorted(ventas, key=lambda x: (x.fecha_hora, x.venta_id)):
        if v.corregida:
            continue
        anterior = ultima.get(v.huella)
        if anterior is not None and (v.fecha_hora - anterior.fecha_hora).total_seconds() <= u.segundos:
            pares.append(Par(anterior, v))
        ultima[v.huella] = v
    return pares


def _corregidas(ventas: list[VentaVista], u: Umbrales) -> list[VentaVista]:
    """Las ventas anuladas (o con su comprobante ANULADO) que eran iguales a otra de su caja con u.segundos o menos."""
    return [v for v in ventas if v.corregida and any(
        w is not v and w.huella == v.huella and abs((w.fecha_hora - v.fecha_hora).total_seconds()) <= u.segundos
        for w in ventas)]


def _detalle(p: Par) -> dict:
    s = p.segunda
    return {"primera": p.primera.comprobante, "segunda": s.comprobante,
            "hora": s.fecha_hora.astimezone(LIMA).strftime("%H:%M"), "segundos": p.segundos, "manguera": p.primera.manguera_codigo, "importe": s.importe,
            "medios": [medio for medio, _ in s.pagos], "segundaEnCola": s.comprobante_estado in EN_COLA,
            "confirmada": s.confirmo_parecida}


def _hallazgo_del_dia(clave: tuple, cajas: dict[int, tuple[list[Par], int, VentaVista]], hasta: date,
                      u: Umbrales) -> dict:
    """«cajas»: por caja, sus pares vigentes, cuántas ventas corregidas tiene y una de sus ventas (para su estado)."""
    estacion_id, estacion, operador_id, operador, fecha = clave
    todos = [p for ps, _, _ in cajas.values() for p in ps]
    corregidos = sum(n for _, n, _ in cajas.values())

    con_pares = {c: (ps, caja) for c, (ps, _, caja) in cajas.items() if ps}
    revisadas = [caja for _, caja in con_pares.values()] or [caja for _, _, caja in cajas.values()]
    faltante, con_respaldo, sospechosos = CERO, 0, 0
    for ps, caja in con_pares.values():
        efectivo = sum((p.segunda.efectivo for p in ps), CERO)
        caida = -caja.caja_diferencia if caja.caja_diferencia is not None and caja.caja_diferencia < 0 else CERO
        faltante += caida
        if (caja.caja_estado != "ABIERTO" and caja.caja_diferencia is not None and efectivo > 0
                and caida >= efectivo - u.tolerancia):
            con_respaldo += len(ps)
            sospechosos += len(ps)          # con el dinero faltando en caja, confirmar en la terminal no basta
        else:
            sospechosos += sum(1 for p in ps if not p.segunda.confirmo_parecida)
    estados = [caja.caja_estado for caja in revisadas]
    pares = len(todos)
    gravedad = (3 if sospechosos >= 3 or con_respaldo >= 2 else 2 if sospechosos == 2 or con_respaldo == 1
                else 1 if pares else 0)
    recientes = sorted(todos, key=lambda p: (p.segunda.fecha_hora, p.segunda.venta_id), reverse=True)
    cifras = {"fecha": fecha.isoformat(), "pares": pares, "sospechosos": sospechosos, "corregidos": corregidos,
              "confirmadas": sum(1 for p in todos if p.segunda.confirmo_parecida),
              "montoRepetido": sum((p.segunda.importe for p in todos), CERO),
              "efectivoRepetido": sum((p.segunda.efectivo for p in todos), CERO),
              "cajaEstado": "ABIERTO" if "ABIERTO" in estados else estados[0], "faltanteDeCaja": faltante,
              "respaldoDeCaja": con_respaldo > 0, "detalle": [_detalle(p) for p in recientes[:u.maximo_pares]]}
    hallazgo = _hallazgo("venta_posible_duplicada", {"tipo": "operador", "id": operador_id, "nombre": operador},
                         (estacion_id, estacion), (hasta - timedelta(days=u.dias - 1), hasta), cifras, {},
                         "nuevo" if pares else "mejora", gravedad)
    hallazgo["clave"] = f"venta_posible_duplicada:{estacion_id}:{operador_id}:{fecha.isoformat()}"
    hallazgo["cuenta"] = pares
    return hallazgo


def de_ventas(ventas: list[VentaVista], hasta: date, u: Umbrales = Umbrales()) -> list[dict]:
    """
    Un hallazgo por operador y día de caja (la fecha de la caja) con pares, en la ventana de «u.dias» que termina en
    «hasta». «ventas» trae las de esas cajas, con las anuladas. Orden: lo más grave primero, luego lo más reciente.
    """
    desde = hasta - timedelta(days=u.dias - 1)
    por_caja: dict[int, list[VentaVista]] = defaultdict(list)
    for v in ventas:
        if desde <= v.fecha <= hasta:
            por_caja[v.caja_id].append(v)
    por_dia: dict[tuple, dict[int, tuple[list[Par], int, VentaVista]]] = defaultdict(dict)
    for caja, de_la_caja in por_caja.items():
        pares, corregidas = _pares(de_la_caja, u), _corregidas(de_la_caja, u)
        if pares or corregidas:
            v = pares[0].primera if pares else corregidas[0]
            por_dia[(v.estacion_id, v.estacion, v.operador_id, v.operador, v.fecha)][caja] = (pares, len(corregidas), v)
    return sorted((_hallazgo_del_dia(k, c, hasta, u) for k, c in por_dia.items()),
                  key=lambda h: (-h["gravedad"], h["clave"]))
