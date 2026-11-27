#!/usr/bin/env python3
"""
Historial SIMULADO de una sede, para entrenar y demostrar el pronóstico de consumo (docs/v2/backend.md 4.16). La sede
real no tiene meses de ventas; esto los fabrica con el patrón de un grifo y lo dice: cada caja lleva la observación
«Historial simulado» y el archivo empieza con un aviso.

Qué genera, día por día y en orden, respetando las reglas del sistema:
  - Precios propios de la sede por tramos de unas cuatro semanas, que terminan justo donde empieza el precio vigente.
  - Una caja por turno (mañana, tarde y noche), rotando entre los operadores; cerrada, sin diferencia.
  - Ventas al contado con boleta: despacho, venta, detalle, pago y comprobante ACEPTADO con correlativo continuo.
    Más ventas de 6 a 9 y de 17 a 20, el viernes y el sábado, y en quincena. Galones a 3 decimales, importe a 2.
  - Recepciones de cisterna cuando un tanque baja de su mínimo (lo llenan al 90 %): ningún tanque queda negativo.
  - Una medición por tanque y día (telemetría), con una merma pequeña.
Todo con una semilla: la misma semilla da el mismo SQL.

Se niega a correr en una sede con ventas: el historial va antes de todo lo demás y no puede mezclarse con ventas reales.
Las ventas generan sus eventos para el centro (V31) como cualquier venta.

Uso (solo biblioteca estándar; lee el equipamiento de la base con psql):
  python3 datos/semillas/historial_simulado.py --psql "psql postgresql://grifo:...@localhost:5434/grifo_v2" \\
      --dias 180 --salida historial.sql
  psql ... -v ON_ERROR_STOP=1 -f historial.sql
"""
import argparse
import math
import random
import shlex
import subprocess
import sys
import uuid
from collections import defaultdict
from dataclasses import dataclass, field
from datetime import date, datetime, time, timedelta
from decimal import ROUND_HALF_UP, Decimal
from zoneinfo import ZoneInfo

LIMA = ZoneInfo("America/Lima")
CENTIMO, MILESIMA = Decimal("0.01"), Decimal("0.001")
IGV = Decimal("1.18")
OBSERVACION = "Historial simulado"
# Ventas esperadas por hora (0 a 23) en un día normal; se multiplican por el día de la semana y la quincena.
POR_HORA = [1.2, 0.8, 0.6, 0.6, 0.9, 2.0, 7.0, 10.0, 9.0, 6.0, 5.5, 6.0,
            7.0, 6.5, 5.0, 4.5, 5.0, 8.0, 9.5, 8.0, 5.0, 4.0, 3.0, 2.0]
POR_DIA = [0.95, 0.88, 0.95, 1.0, 1.25, 1.32, 1.05]   # lunes a domingo
QUINCENA = {1, 14, 15, 16, 29, 30, 31}
MEDIOS = [("EFECTIVO", 0.55), ("TARJETA", 0.30), ("BILLETERA", 0.15)]
LIMITE_BOLETA = Decimal("700")  # desde aquí una boleta exige identificar al cliente


@dataclass(frozen=True)
class Operador:
    usuario_id: int
    trabajador_id: int


@dataclass(frozen=True)
class Turno:
    id: int
    inicio: int  # hora
    fin: int     # hora; si es menor que el inicio, el turno cruza la medianoche


@dataclass(frozen=True)
class Serie:
    id: int
    serie: str
    ultimo_numero: int


@dataclass(frozen=True)
class Tanque:
    id: int
    codigo: str
    producto_id: int
    capacidad: Decimal
    minimo: Decimal
    stock_inicial: Decimal


@dataclass(frozen=True)
class Manguera:
    id: int
    tanque_id: int
    terminal_id: int  # la terminal de su isla


@dataclass(frozen=True)
class PrecioExistente:
    """Una fila de precio_producto que ya existe: de la sede o de toda la empresa, vigente (hasta None) o cerrada."""
    precio: Decimal
    desde: datetime
    hasta: datetime | None
    de_la_sede: bool


@dataclass
class Equipo:
    estacion_id: int
    admin_id: int
    siguiente_caja_id: int
    operadores: list[Operador]
    turnos: list[Turno]
    serie: Serie
    tanques: list[Tanque]
    mangueras: list[Manguera]
    precios: dict[int, list[PrecioExistente]]  # por producto con precio vigente: todas sus filas, de la más antigua
    escala: float = 1.0                        # más o menos ventas que un grifo típico


@dataclass(frozen=True)
class Tramo:
    producto_id: int
    precio: Decimal
    desde: datetime
    hasta: datetime


@dataclass
class Caja:
    id: int
    operador_id: int
    turno_id: int
    fecha: date
    abierto_en: datetime
    cerrado_en: datetime
    monto_inicial: Decimal = Decimal("100.00")
    efectivo_esperado: Decimal = Decimal("100.00")


@dataclass(frozen=True)
class Venta:
    uuid: uuid.UUID
    despacho_uuid: uuid.UUID
    fecha_hora: datetime
    caja_id: int
    operador_id: int
    trabajador_id: int
    terminal_id: int
    manguera_id: int
    tanque_id: int
    producto_id: int
    galones: Decimal
    precio: Decimal
    importe: Decimal
    total: Decimal
    gravada: Decimal
    igv: Decimal
    medio_pago: str
    referencia: str | None
    numero: int


@dataclass(frozen=True)
class Recepcion:
    tanque_id: int
    guia: str
    volumen: Decimal
    fecha_hora: datetime


@dataclass(frozen=True)
class Medicion:
    tanque_id: int
    volumen: Decimal
    fecha_hora: datetime


@dataclass(frozen=True)
class Programado:
    trabajador_id: int
    fecha: date
    turno_id: int


@dataclass(frozen=True)
class Jornada:
    """Un turno trabajado (tabla asistencia), con los minutos que calcula CalculoDeJornada (docs/v2/backend.md 4.14)."""
    trabajador_id: int
    fecha: date
    turno_id: int
    entrada: datetime
    salida: datetime
    programada: bool
    programado_inicio: datetime | None
    programado_fin: datetime | None
    minutos_trabajados: int
    minutos_extra: int
    minutos_falta: int
    minutos_tardanza: int


TOLERANCIA_MINUTOS = 15
PROBABILIDAD_DE_FALTA = 0.035
PROBABILIDAD_DE_TARDANZA = 0.07


@dataclass
class Historia:
    precios: list[Tramo] = field(default_factory=list)
    programacion: list[Programado] = field(default_factory=list)
    jornadas: list[Jornada] = field(default_factory=list)
    cajas: list[Caja] = field(default_factory=list)
    ventas: list[Venta] = field(default_factory=list)
    recepciones: list[Recepcion] = field(default_factory=list)
    mediciones: list[Medicion] = field(default_factory=list)


# ---------- simular ----------

def _poisson(rng: random.Random, media: float) -> int:
    limite, k, p = math.exp(-media), 0, 1.0
    while True:
        p *= rng.random()
        if p <= limite:
            return k
        k += 1


def _tramos(rng: random.Random, producto: int, base: Decimal, hasta: datetime, inicio: datetime) -> list[Tramo]:
    """
    Precios de unas 4 semanas cada uno, del inicio del historial hasta donde empieza el primer precio que ya existe:
    nunca pisan un precio real (la venta tomaría uno u otro según el orden de las filas).
    """
    if hasta <= inicio:
        return []
    cortes, actual = [hasta], hasta
    while actual > inicio:
        actual -= timedelta(days=rng.randint(26, 34))
        cortes.append(max(actual, inicio))
    cortes.reverse()
    return [Tramo(producto, (base * Decimal(str(1 + rng.uniform(-0.05, 0.03)))).quantize(CENTIMO), desde, fin)
            for desde, fin in zip(cortes, cortes[1:])]


def _turno_de(turnos: list[Turno], hora: int) -> Turno:
    for t in turnos:
        if (t.inicio <= hora < t.fin) if t.inicio < t.fin else (hora >= t.inicio or hora < t.fin):
            return t
    raise ValueError(f"Los turnos no cubren las {hora}:00: el historial vende las 24 horas y cada venta va en la caja "
                     "de su turno")


def simular(equipo: Equipo, dias: int, hasta: date, semilla: int) -> Historia:
    # La sede entra en la semilla: dos sedes con el mismo equipamiento no generan los mismos uuid.
    rng = random.Random(semilla * 100_003 + equipo.estacion_id)
    sin_turno = [str(hora) for hora in range(24) if not any(
        (t.inicio <= hora < t.fin) if t.inicio < t.fin else (hora >= t.inicio or hora < t.fin) for t in equipo.turnos)]
    if sin_turno:
        raise ValueError(f"Los turnos no cubren las horas {', '.join(sin_turno)}: el historial vende las 24 horas y "
                         "cada venta va en la caja de su turno")
    h = Historia()
    primero = hasta - timedelta(days=dias - 1)
    inicio = datetime.combine(primero, time(0, 0), LIMA)

    primer_precio = {p: min(f.desde for f in filas) for p, filas in equipo.precios.items()}
    for producto, filas in sorted(equipo.precios.items()):
        vigente = next(f for f in filas if f.hasta is None)
        h.precios.extend(_tramos(rng, producto, vigente.precio, primer_precio[producto], inicio - timedelta(days=1)))

    def precio_en(producto: int, instante: datetime) -> Decimal:
        """El que cobra la venta: desde el primer precio real, la regla del sistema (el de la sede, si no el de la
        empresa); antes, el tramo simulado."""
        if instante >= primer_precio[producto]:
            vigentes = [f for f in equipo.precios[producto] if f.desde <= instante and (f.hasta is None or instante < f.hasta)]
            if not vigentes:
                raise ValueError(f"El producto {producto} queda sin precio el {instante:%d/%m/%y %H:%M}: hay un hueco "
                                 "entre sus precios; el historial no lo rellena")
            return max(vigentes, key=lambda f: (f.de_la_sede, f.desde)).precio
        return next(t.precio for t in h.precios if t.producto_id == producto and t.desde <= instante < t.hasta)

    tanques = {t.id: t for t in equipo.tanques}
    por_producto = defaultdict(list)
    for m in equipo.mangueras:
        producto = tanques[m.tanque_id].producto_id
        if producto in equipo.precios:
            por_producto[producto].append(m)
    if not por_producto:
        raise ValueError("Ninguna manguera vende un combustible con precio vigente")
    productos = sorted(por_producto)
    peso = {p: rng.uniform(0.6, 1.4) for p in productos}       # unos combustibles se venden más que otros
    volumen = {p: rng.uniform(0.8, 1.6) for p in productos}    # y en cargas más grandes
    perdida = {t: rng.uniform(0.001, 0.004) for t in tanques}  # la merma de cada tanque
    stock = {t.id: t.stock_inicial for t in equipo.tanques}
    real = dict(stock)
    guias = defaultdict(int)
    numero = equipo.serie.ultimo_numero
    cajas: dict[tuple[date, int], Caja] = {}

    def recibir(tanque: Tanque, instante: datetime) -> None:
        cantidad = (tanque.capacidad * Decimal("0.9") - stock[tanque.id]).quantize(Decimal("1"))
        if cantidad <= 0:
            return
        guias[tanque.id] += 1
        h.recepciones.append(Recepcion(tanque.id, f"SIM-{tanque.codigo}-{guias[tanque.id]:05d}", cantidad, instante))
        stock[tanque.id] += cantidad
        real[tanque.id] += cantidad

    ocupados: dict[date, set[int]] = defaultdict(set)  # quién ya tiene turno (programado o cubriendo) esa fecha
    rotacion = 0

    def minutos(desde: datetime, hasta_: datetime) -> int:
        return int((hasta_ - desde).total_seconds() // 60)

    def caja_de(instante: datetime) -> Caja:
        nonlocal rotacion
        turno = _turno_de(equipo.turnos, instante.hour)
        fecha = instante.date() - timedelta(days=1) if turno.inicio > turno.fin and instante.hour < turno.fin \
            else instante.date()
        clave = (fecha, turno.id)
        if clave not in cajas:
            libres = [o for o in equipo.operadores if o.trabajador_id not in ocupados[fecha]]
            abierto = datetime.combine(fecha, time(turno.inicio), LIMA)
            cerrado = datetime.combine(fecha + timedelta(days=1) if turno.inicio > turno.fin else fecha,
                                       time(turno.fin), LIMA)
            salida = cerrado + timedelta(minutes=rng.randint(0, 12))
            if not libres:
                # Nadie libre ese día (pocos operadores y una falta): alguien dobla turno, sin programación; todo es extra.
                quien = equipo.operadores[rotacion % len(equipo.operadores)]
                rotacion += 1
                entrada = abierto + timedelta(minutes=rng.randint(0, 10))
                trabajados = minutos(entrada, salida)
                h.jornadas.append(Jornada(quien.trabajador_id, fecha, turno.id, entrada, salida, False, None, None,
                                          trabajados, trabajados, 0, 0))
                cajas[clave] = Caja(equipo.siguiente_caja_id + len(cajas), quien.usuario_id, turno.id, fecha, abierto,
                                    cerrado)
                h.cajas.append(cajas[clave])
                return cajas[clave]
            programado = libres[rotacion % len(libres)]
            rotacion += 1
            ocupados[fecha].add(programado.trabajador_id)
            h.programacion.append(Programado(programado.trabajador_id, fecha, turno.id))
            quien = programado
            otros = [o for o in libres if o.trabajador_id not in ocupados[fecha]]
            if otros and rng.random() < PROBABILIDAD_DE_FALTA:
                # Falta: el programado no vino y lo cubre alguien que descansaba; su jornada no es programada.
                quien = rng.choice(otros)
                ocupados[fecha].add(quien.trabajador_id)
                entrada = abierto + timedelta(minutes=rng.randint(5, 25))
                trabajados = minutos(entrada, salida)
                h.jornadas.append(Jornada(quien.trabajador_id, fecha, turno.id, entrada, salida, False, None, None,
                                          trabajados, trabajados, 0, 0))
            else:
                tarde = (rng.randint(TOLERANCIA_MINUTOS + 1, 45) if rng.random() < PROBABILIDAD_DE_TARDANZA
                         else rng.randint(0, 10))
                entrada = abierto + timedelta(minutes=tarde)
                fuera_de_tolerancia = tarde if tarde > TOLERANCIA_MINUTOS else 0
                h.jornadas.append(Jornada(quien.trabajador_id, fecha, turno.id, entrada, salida, True, abierto, cerrado,
                                          minutos(entrada, salida), max(minutos(cerrado, salida), 0),
                                          fuera_de_tolerancia, fuera_de_tolerancia))
            cajas[clave] = Caja(equipo.siguiente_caja_id + len(cajas), quien.usuario_id, turno.id, fecha, abierto,
                                cerrado)
            h.cajas.append(cajas[clave])
        return cajas[clave]

    for d in range(dias):
        dia = primero + timedelta(days=d)
        for tanque in equipo.tanques:  # la cisterna llega al empezar el día si el tanque está cerca de su mínimo
            if stock[tanque.id] <= tanque.minimo * Decimal("1.4"):
                recibir(tanque, datetime.combine(dia, time(0, 0), LIMA))
        factor = POR_DIA[dia.weekday()] * (1.2 if dia.day in QUINCENA else 1.0) * equipo.escala
        consumo_del_dia = defaultdict(Decimal)
        for hora in range(24):
            # Desde el segundo 1: a las 00:00:00 en punto solo llegan cisternas, antes que cualquier venta del día.
            instantes = sorted(datetime.combine(dia, time(hora, rng.randrange(60), rng.randrange(1, 60)), LIMA)
                               for _ in range(_poisson(rng, POR_HORA[hora] * factor)))
            for instante in instantes:
                producto = rng.choices(productos, weights=[peso[p] for p in productos])[0]
                manguera = rng.choice(por_producto[producto])
                tanque = tanques[manguera.tanque_id]
                precio = precio_en(producto, instante)
                galones = Decimal(str(rng.uniform(1.5, 14.0) * volumen[producto])).quantize(MILESIMA)
                while (galones * precio).quantize(CENTIMO, ROUND_HALF_UP) >= LIMITE_BOLETA:
                    galones = (galones / 2).quantize(MILESIMA)
                if stock[tanque.id] - galones < tanque.minimo * Decimal("0.5"):
                    recibir(tanque, instante - timedelta(seconds=1))  # una cisterna de urgencia antes de quedarse sin
                importe = (galones * precio).quantize(CENTIMO, ROUND_HALF_UP)
                gravada = (importe / IGV).quantize(CENTIMO, ROUND_HALF_UP)
                medio = rng.choices([m for m, _ in MEDIOS], weights=[w for _, w in MEDIOS])[0]
                referencia = None if medio == "EFECTIVO" else f"SIM-{rng.randrange(10 ** 6):06d}"
                caja = caja_de(instante)
                operador = next(o for o in equipo.operadores if o.usuario_id == caja.operador_id)
                numero += 1
                h.ventas.append(Venta(uuid.UUID(bytes=rng.randbytes(16), version=4),
                                      uuid.UUID(bytes=rng.randbytes(16), version=4), instante, caja.id,
                                      caja.operador_id, operador.trabajador_id, manguera.terminal_id, manguera.id,
                                      tanque.id, producto, galones, precio, importe, importe, gravada,
                                      importe - gravada, medio, referencia, numero))
                if medio == "EFECTIVO":
                    caja.efectivo_esperado += importe
                stock[tanque.id] -= galones
                real[tanque.id] -= galones * (1 + Decimal(str(perdida[tanque.id])))
                consumo_del_dia[tanque.id] += galones
        for tanque in equipo.tanques:  # la telemetría marca lo que hay de verdad al cerrar el día
            h.mediciones.append(Medicion(tanque.id, max(real[tanque.id], Decimal(0)).quantize(MILESIMA),
                                         datetime.combine(dia, time(23, 55), LIMA)))
    return h


# ---------- SQL ----------

def _t(instante: datetime) -> str:
    return f"'{instante.isoformat()}'"


def _texto(valor: str | None) -> str:
    return "NULL" if valor is None else "'" + valor.replace("'", "''") + "'"


def _filas(tabla: str, columnas: str, filas: list[str], tamano: int = 500):
    for i in range(0, len(filas), tamano):
        yield f"INSERT INTO {tabla} ({columnas}) VALUES\n" + ",\n".join(filas[i:i + tamano]) + ";"


def a_sql(h: Historia, e: Equipo):
    """El historial como un solo script: todo o nada. Al aplicarse vuelve a comprobar que la sede no opera todavía."""
    yield "BEGIN;"
    primera_caja = h.cajas[0].id if h.cajas else e.siguiente_caja_id
    yield (f"""DO $$ BEGIN
    IF EXISTS (SELECT 1 FROM turno_caja WHERE estacion_id = {e.estacion_id})
       OR EXISTS (SELECT 1 FROM turno_caja WHERE id >= {primera_caja})
       OR EXISTS (SELECT 1 FROM recepcion_cisterna r JOIN tanque t ON t.id = r.tanque_id WHERE t.estacion_id = {e.estacion_id})
       OR EXISTS (SELECT 1 FROM programacion_turno WHERE fecha BETWEEN '{min((p.fecha for p in h.programacion), default=date.today())}'
                  AND '{max((p.fecha for p in h.programacion), default=date.today())}'
                  AND trabajador_id IN ({", ".join(str(o.trabajador_id) for o in e.operadores) or "NULL"}))
       OR EXISTS (SELECT 1 FROM asistencia WHERE fecha BETWEEN '{min((p.fecha for p in h.programacion), default=date.today())}'
                  AND '{max((p.fecha for p in h.programacion), default=date.today())}'
                  AND trabajador_id IN ({", ".join(str(o.trabajador_id) for o in e.operadores) or "NULL"}))
       OR EXISTS (SELECT 1 FROM medicion_tanque m JOIN tanque t ON t.id = m.tanque_id
                  WHERE t.estacion_id = {e.estacion_id} AND m.fecha_hora < {_t(h.mediciones[-1].fecha_hora if h.mediciones else datetime.now(LIMA))})
    THEN
        RAISE EXCEPTION 'La sede ya tiene cajas, recepciones, mediciones, programación o jornadas en esas fechas: el historial simulado solo va en una sede sin operación';
    END IF;
END $$;""")
    yield (f"-- Historial SIMULADO: {len(h.ventas)} ventas, {len(h.cajas)} cajas, {len(h.jornadas)} jornadas, "
           f"{len(h.recepciones)} recepciones y {len(h.mediciones)} mediciones. No son ventas reales.")
    yield from _filas("programacion_turno", "trabajador_id, fecha, turno_id, registrado_por",
                      [f"({p.trabajador_id}, '{p.fecha}', {p.turno_id}, {e.admin_id})" for p in h.programacion])
    nulo = "NULL"
    yield from _filas(
        "asistencia", "trabajador_id, fecha, turno_id, hora_entrada, hora_salida, programada, programado_inicio, "
                      "programado_fin, estado, cierre, minutos_trabajados, minutos_extra, minutos_falta, minutos_tardanza",
        [f"({j.trabajador_id}, '{j.fecha}', {j.turno_id}, {_t(j.entrada)}, {_t(j.salida)}, {str(j.programada).lower()}, "
         f"{_t(j.programado_inicio) if j.programado_inicio else nulo}, "
         f"{_t(j.programado_fin) if j.programado_fin else nulo}, 'CERRADA', 'TRABAJADOR', {j.minutos_trabajados}, "
         f"{j.minutos_extra}, {j.minutos_falta}, {j.minutos_tardanza})" for j in h.jornadas])
    if h.jornadas:
        trabajadores = ", ".join(str(t) for t in sorted({j.trabajador_id for j in h.jornadas}
                                                        | {p.trabajador_id for p in h.programacion}))
        primero = min(p.fecha for p in h.programacion) if h.programacion else min(j.fecha for j in h.jornadas)
        yield (f"UPDATE trabajador SET fecha_ingreso = LEAST(fecha_ingreso, '{primero}') "
               f"WHERE id IN ({trabajadores});")
    yield from _filas("precio_producto", "producto_id, estacion_id, precio, vigente_desde, vigente_hasta, registrado_por",
                      [f"({t.producto_id}, {e.estacion_id}, {t.precio}, {_t(t.desde)}, {_t(t.hasta)}, {e.admin_id})"
                       for t in h.precios])
    yield from _filas(
        "turno_caja", "id, operador_id, turno_id, fecha, abierto_en, cerrado_en, monto_inicial, efectivo_esperado, "
                      "efectivo_contado, diferencia, estado, estacion_id, cerrado_por, observacion",
        [f"({c.id}, {c.operador_id}, {c.turno_id}, '{c.fecha.isoformat()}', {_t(c.abierto_en)}, {_t(c.cerrado_en)}, "
         f"{c.monto_inicial}, {c.efectivo_esperado}, {c.efectivo_esperado}, 0, 'CERRADO', {e.estacion_id}, "
         f"{e.admin_id}, '{OBSERVACION}')" for c in h.cajas])
    yield from _filas("recepcion_cisterna", "tanque_id, guia_remision, volumen_gal, fecha_hora, registrado_por",
                      [f"({r.tanque_id}, '{r.guia}', {r.volumen}, {_t(r.fecha_hora)}, {e.admin_id})"
                       for r in h.recepciones])
    for v in h.ventas:
        enviado = v.fecha_hora + timedelta(seconds=2)
        yield (
            "WITH d AS (INSERT INTO despacho (uuid_dispositivo, manguera_id, trabajador_id, fecha_hora, galones, "
            "precio_unitario, monto, sincronizado_en, tanque_id) VALUES "
            f"('{v.despacho_uuid}', {v.manguera_id}, {v.trabajador_id}, {_t(v.fecha_hora)}, {v.galones}, {v.precio}, "
            f"{v.importe}, {_t(v.fecha_hora)}, {v.tanque_id}) RETURNING id), "
            "x AS (INSERT INTO venta (turno_caja_id, fecha_hora, subtotal, igv, total, estado, uuid, terminal_id) VALUES "
            f"({v.caja_id}, {_t(v.fecha_hora)}, {v.gravada}, {v.igv}, {v.total}, 'EMITIDA', '{v.uuid}', "
            f"{v.terminal_id}) RETURNING id), "
            "l AS (INSERT INTO venta_detalle (venta_id, producto_id, despacho_id, cantidad, precio_unitario, importe) "
            f"SELECT x.id, {v.producto_id}, d.id, {v.galones}, {v.precio}, {v.importe} FROM x, d RETURNING 1), "
            "p AS (INSERT INTO pago_venta (venta_id, medio_pago, monto, referencia) "
            f"SELECT x.id, '{v.medio_pago}', {v.total}, {_texto(v.referencia)} FROM x RETURNING 1) "
            "INSERT INTO comprobante (venta_id, serie_id, tipo, serie, numero, fecha_emision, cliente_tipo_doc, gravada, "
            "igv, total, estado, creado_por, enviado_en, respondido_en, codigo_respuesta, mensaje_respuesta) "
            f"SELECT x.id, {e.serie.id}, '03', '{e.serie.serie}', {v.numero}, {_t(v.fecha_hora)}, '-', {v.gravada}, "
            f"{v.igv}, {v.total}, 'ACEPTADO', {v.operador_id}, {_t(enviado)}, {_t(enviado)}, '0', "
            f"'Aceptado ({OBSERVACION.lower()})' FROM x;")
    yield from _filas("medicion_tanque", "tanque_id, fecha_hora, volumen_gal, origen",
                      [f"({m.tanque_id}, {_t(m.fecha_hora)}, {m.volumen}, 'TELEMETRIA')" for m in h.mediciones])
    if h.ventas:
        yield f"UPDATE serie_comprobante SET ultimo_numero = {h.ventas[-1].numero} WHERE id = {e.serie.id};"
    yield "SELECT setval('turno_caja_id_seq', (SELECT max(id) FROM turno_caja));"
    yield "COMMIT;"


# ---------- leer el equipamiento de la base ----------

class Base:
    def __init__(self, psql: str):
        self.comando = shlex.split(psql)

    def filas(self, sql: str) -> list[list[str]]:
        salida = subprocess.run([*self.comando, "-X", "-At", "-F", "\t", "-v", "ON_ERROR_STOP=1", "-c", sql],
                                check=True, capture_output=True, text=True).stdout
        return [linea.split("\t") for linea in salida.splitlines() if linea]

    def uno(self, sql: str) -> str | None:
        filas = self.filas(sql)
        return filas[0][0] if filas else None


def leer_equipo(base: Base, sede: str, excluir: list[str] = (), centro_aceptado: bool = False,
                escala: float = 1.0) -> Equipo:
    estaciones = base.filas("SELECT id, codigo FROM estacion WHERE activo ORDER BY id")
    elegidas = [f for f in estaciones if not sede or f[1] == sede.upper()]
    if len(elegidas) != 1:
        raise SystemExit(f"Indica la sede con --sede (hay {len(estaciones)} estaciones activas)" if not sede
                         else f"No existe la sede {sede}")
    estacion = int(elegidas[0][0])
    operacion = base.filas(f"""
        SELECT (SELECT count(*) FROM turno_caja WHERE estacion_id = {estacion}),
               (SELECT count(*) FROM recepcion_cisterna r JOIN tanque t ON t.id = r.tanque_id WHERE t.estacion_id = {estacion}),
               (SELECT count(*) FROM medicion_tanque m JOIN tanque t ON t.id = m.tanque_id WHERE t.estacion_id = {estacion})""")[0]
    if any(int(n) for n in operacion):
        raise SystemExit(f"La sede ya tiene operación ({operacion[0]} cajas, {operacion[1]} recepciones, {operacion[2]} "
                         "mediciones): el historial simulado solo se carga en una sede sin operación. Vacíala antes "
                         "(datos/semillas/vaciar_operacion.sql).")
    con_centro = base.uno("SELECT activa FROM sincronizacion_central WHERE id = 1") == "t"
    if con_centro and not centro_aceptado:
        raise SystemExit("La sede envía su operación al centro: las ventas simuladas llegarían a los reportes del dueño. "
                         "Si es una sede de demostración, vuelve a correrlo con --con-centro.")
    admin = base.uno("SELECT u.id FROM usuario u JOIN rol r ON r.id = u.rol_id WHERE r.codigo = 'ADMIN' AND u.activo "
                     "ORDER BY u.id LIMIT 1")
    operadores = [Operador(int(u), int(t)) for u, t in base.filas(
        "SELECT u.id, u.trabajador_id FROM usuario u JOIN rol r ON r.id = u.rol_id JOIN trabajador t ON "
        "t.id = u.trabajador_id WHERE r.codigo = 'OPERADOR' AND u.activo AND t.activo ORDER BY u.id")
        if not any(nombre and base.uno(f"SELECT username FROM usuario WHERE id = {u}").startswith(nombre)
                   for nombre in excluir)]
    turnos = [Turno(int(i), int(a), int(b)) for i, a, b in base.filas(
        "SELECT id, extract(hour FROM hora_inicio)::int, extract(hour FROM hora_fin)::int FROM turno ORDER BY id")]
    serie = base.filas(f"SELECT id, serie, ultimo_numero FROM serie_comprobante WHERE estacion_id = {estacion} "
                       "AND tipo = '03' AND activa ORDER BY id LIMIT 1")
    tanques = [Tanque(int(i), c, int(p), Decimal(cap), Decimal(minimo), Decimal(s)) for i, c, p, cap, minimo, s in
               base.filas(f"""
        SELECT t.id, t.codigo, t.producto_id, t.capacidad_gal, t.nivel_minimo_gal,
               COALESCE((SELECT sum(volumen_gal) FROM recepcion_cisterna WHERE tanque_id = t.id), 0)
             - COALESCE((SELECT sum(galones) FROM despacho WHERE tanque_id = t.id), 0)
        FROM tanque t WHERE t.estacion_id = {estacion} AND t.activo ORDER BY t.id""")]
    mangueras = [Manguera(int(m), int(t), int(term)) for m, t, term in base.filas(f"""
        SELECT m.id, r.tanque_id, (SELECT min(x.id) FROM terminal x WHERE x.isla_id = s.isla_id AND x.activo)
        FROM manguera m JOIN ramal r ON r.id = m.ramal_id JOIN surtidor s ON s.id = m.surtidor_id
        JOIN isla i ON i.id = s.isla_id JOIN tanque t ON t.id = r.tanque_id
        WHERE i.estacion_id = {estacion} AND m.activo AND s.activo AND i.activo AND t.activo
          AND EXISTS (SELECT 1 FROM terminal x WHERE x.isla_id = s.isla_id AND x.activo) ORDER BY m.id""")]
    fecha = "to_char({} AT TIME ZONE 'America/Lima', 'YYYY-MM-DD\"T\"HH24:MI:SS.US') || '-05:00'"
    precios: dict[int, list[PrecioExistente]] = defaultdict(list)
    for p, precio, desde, hasta, de_la_sede in base.filas(f"""
        SELECT producto_id, precio, {fecha.format("vigente_desde")}, COALESCE({fecha.format("vigente_hasta")}, ''),
               (estacion_id IS NOT NULL)::text
        FROM precio_producto WHERE (estacion_id = {estacion} OR estacion_id IS NULL)
          AND producto_id IN (SELECT producto_id FROM precio_producto WHERE vigente_hasta IS NULL
                              AND (estacion_id = {estacion} OR estacion_id IS NULL))
        ORDER BY producto_id, vigente_desde"""):
        precios[int(p)].append(PrecioExistente(Decimal(precio), datetime.fromisoformat(desde),
                                               datetime.fromisoformat(hasta) if hasta else None, de_la_sede == "true"))
    faltan = [nombre for nombre, valor in (("un administrador", admin), ("operadores con trabajador", operadores),
                                           ("una serie de boletas", serie), ("tanques", tanques),
                                           ("mangueras con terminal en su isla", mangueras), ("precios", precios))
              if not valor]
    if faltan:
        raise SystemExit("A la sede le falta: " + ", ".join(faltan))
    siguiente = int(base.uno("SELECT COALESCE(max(id), 0) + 1 FROM turno_caja"))
    return Equipo(estacion, int(admin), siguiente, operadores, turnos,
                  Serie(int(serie[0][0]), serie[0][1], int(serie[0][2])), tanques, mangueras, dict(precios), escala)


def main() -> int:
    parser = argparse.ArgumentParser(description="Historial simulado de una sede sin ventas.")
    parser.add_argument("--psql", default="psql", help="Cómo llamar a psql (con su conexión)")
    parser.add_argument("--sede", default="", help="Código de la sede, si la base tiene varias")
    parser.add_argument("--dias", type=int, default=180)
    parser.add_argument("--hasta", type=date.fromisoformat, default=datetime.now(LIMA).date() - timedelta(days=1),
                        help="Último día del historial (por defecto, ayer)")
    parser.add_argument("--semilla", type=int, default=2711)
    parser.add_argument("--salida", required=True, help="Archivo .sql donde escribir el historial")
    parser.add_argument("--excluir", default="", help="Usuarios que no atienden en el historial, por prefijo (coma)")
    parser.add_argument("--escala", type=float, default=1.0, help="Más o menos ventas que un grifo típico")
    parser.add_argument("--con-centro", action="store_true",
                        help="La sede envía su operación al centro y se acepta que las ventas simuladas lleguen allí")
    args = parser.parse_args()
    equipo = leer_equipo(Base(args.psql), args.sede, [x.strip() for x in args.excluir.split(",") if x.strip()],
                         args.con_centro, args.escala)
    historia = simular(equipo, args.dias, args.hasta, args.semilla)
    with open(args.salida, "w", encoding="utf-8") as archivo:
        for sentencia in a_sql(historia, equipo):
            archivo.write(sentencia + "\n")
    print(f"Historial simulado: {len(historia.ventas)} ventas en {args.dias} días, {len(historia.cajas)} cajas, "
          f"{len(historia.recepciones)} recepciones y {len(historia.mediciones)} mediciones → {args.salida}",
          file=sys.stderr)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
