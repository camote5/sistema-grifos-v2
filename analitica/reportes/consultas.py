"""
Las consultas de los reportes, portadas de reporte/ReporteService.java de Spring sobre las vistas del
esquema analitica. Todo sale de SQL sobre los datos base; no se guarda ningún total. Las ventas cuentan
por su fecha; las cajas, por su cierre; los comprobantes, por su fecha de emisión. El inventario (stock y
merma) no está: es un cálculo del negocio y lo sigue haciendo Spring.
"""
from collections import OrderedDict
from decimal import ROUND_HALF_UP, Decimal

from django.conf import settings
from django.db import connection

from nucleo.errores import NoEncontrado, ReglaDeNegocio

from .periodo import Periodo

CERO = Decimal("0.00")
FILTRO_VENTA = " v.fecha_hora >= %s AND v.fecha_hora < %s AND (%s::smallint IS NULL OR c.estacion_id = %s)"
ORDEN_UNIDADES = ["GAL", "L", "M3", "UND"]
ESTADOS = ["PENDIENTE", "ENVIADO", "ACEPTADO", "OBSERVADO", "RECHAZADO", "ANULADO"]


def _filas(sql: str, parametros) -> list[dict]:
    with connection.cursor() as cursor:
        cursor.execute(sql, parametros)
        columnas = [c.name for c in cursor.description]
        return [dict(zip(columnas, fila)) for fila in cursor.fetchall()]


def _volumenes(pares) -> list[dict]:
    """Suma por unidad, en el orden gal, L, m³ (comun/Volumen.java)."""
    suma: dict[str, Decimal] = {}
    for unidad, cantidad in pares:
        suma[unidad] = suma.get(unidad, Decimal(0)) + cantidad
    orden = sorted(suma, key=lambda u: ORDEN_UNIDADES.index(u) if u in ORDEN_UNIDADES else len(ORDEN_UNIDADES))
    return [{"unidad": u, "cantidad": suma[u]} for u in orden]


def _variacion(actual: Decimal, anterior: Decimal):
    if anterior == 0:
        return None
    return ((actual - anterior) * 100 / anterior).quantize(Decimal("0.1"), rounding=ROUND_HALF_UP)


def estacion(estacion_id: int | None) -> str | None:
    if estacion_id is None:
        return None
    filas = _filas("SELECT codigo, activo FROM analitica.estacion WHERE id = %s", [estacion_id])
    if not filas:
        raise NoEncontrado(f"No existe la estación {estacion_id}")
    # En el centro la estación es la sede, y una sede dada de baja conserva su historia: el dueño la puede consultar.
    if not filas[0]["activo"] and settings.GRIFO_JWT_EMISOR != settings.EMISOR_DEL_CENTRO:
        raise ReglaDeNegocio(f"La estación {filas[0]['codigo']} está inactiva")
    return filas[0]["codigo"]


def estaciones() -> list[dict]:
    return _filas("SELECT id, codigo, nombre, activo FROM analitica.estacion ORDER BY codigo", [])


def generar(periodo: Periodo, estacion_id: int | None) -> dict:
    codigo = estacion(estacion_id)
    filtro = [periodo.desde, periodo.hasta, estacion_id, estacion_id]
    ventas = _ventas(filtro)
    combustible = _combustible(filtro)
    return OrderedDict([
        ("periodo", {"tipo": periodo.tipo, "clave": periodo.clave, "desde": periodo.primer_dia.isoformat(),
                     "hasta": periodo.ultimo_dia.isoformat(), "estacionId": estacion_id, "estacionCodigo": codigo}),
        ("ventas", ventas),
        ("comparacion", _comparacion(periodo.anterior(), estacion_id, ventas, combustible)),
        ("combustible", combustible),
        ("operadores", _operadores(filtro)),
        ("cajas", _cajas(periodo, estacion_id)),
        ("comprobantes", _comprobantes(filtro)),
    ])


def _ventas(filtro) -> dict:
    fila = _filas("""
        SELECT count(*) FILTER (WHERE v.estado = 'EMITIDA') AS cantidad,
               count(*) FILTER (WHERE v.estado = 'ANULADA') AS anuladas,
               COALESCE(sum(v.total) FILTER (WHERE v.estado = 'EMITIDA'), 0) AS total,
               COALESCE(sum(v.subtotal) FILTER (WHERE v.estado = 'EMITIDA'), 0) AS gravada,
               COALESCE(sum(v.igv) FILTER (WHERE v.estado = 'EMITIDA'), 0) AS igv
        FROM analitica.venta v JOIN analitica.turno_caja c ON c.id = v.turno_caja_id WHERE""" + FILTRO_VENTA, filtro)[0]
    por_medio = OrderedDict((m, CERO) for m in ("EFECTIVO", "TARJETA", "BILLETERA", "CREDITO"))
    for f in _filas("""
            SELECT p.medio_pago AS clave, sum(p.monto) AS monto
            FROM analitica.pago_venta p JOIN analitica.venta v ON v.id = p.venta_id
            JOIN analitica.turno_caja c ON c.id = v.turno_caja_id
            WHERE v.estado = 'EMITIDA' AND""" + FILTRO_VENTA + " GROUP BY p.medio_pago", filtro):
        por_medio[f["clave"]] = f["monto"]
    por_comprobante = OrderedDict((t, CERO) for t in ("BOLETA", "FACTURA"))
    for f in _filas("""
            SELECT CASE k.tipo WHEN '01' THEN 'FACTURA' ELSE 'BOLETA' END AS clave, sum(k.total) AS monto
            FROM analitica.comprobante k JOIN analitica.venta v ON v.id = k.venta_id
            JOIN analitica.turno_caja c ON c.id = v.turno_caja_id
            WHERE v.estado = 'EMITIDA' AND k.tipo IN ('01', '03') AND k.estado <> 'RECHAZADO' AND""" + FILTRO_VENTA
                    + " GROUP BY k.tipo", filtro):
        por_comprobante[f["clave"]] = f["monto"]
    # Como la API de la sede (Reporte.Ventas.ticketPromedio): total entre cantidad, a 2 decimales; None sin ventas.
    ticket = (Decimal(fila["total"]) / fila["cantidad"]).quantize(CERO, rounding=ROUND_HALF_UP) if fila["cantidad"] else None
    return OrderedDict([("cantidad", fila["cantidad"]), ("anuladas", fila["anuladas"]), ("total", fila["total"]),
                        ("gravada", fila["gravada"]), ("igv", fila["igv"]), ("porMedioDePago", por_medio),
                        ("porComprobante", por_comprobante), ("ticketPromedio", ticket)])


def _comparacion(anterior: Periodo, estacion_id, ventas, combustible) -> dict:
    fila = _filas("""
        SELECT count(*) AS cantidad, COALESCE(sum(v.total), 0) AS total, COALESCE(sum(g.galones), 0) AS galones
        FROM analitica.venta v JOIN analitica.turno_caja c ON c.id = v.turno_caja_id
        LEFT JOIN (SELECT venta_id, sum(cantidad) AS galones FROM analitica.venta_detalle GROUP BY venta_id) g
               ON g.venta_id = v.id
        WHERE v.estado = 'EMITIDA' AND""" + FILTRO_VENTA, [anterior.desde, anterior.hasta, estacion_id, estacion_id])[0]
    return OrderedDict([("periodoAnterior", anterior.clave), ("ventasAnterior", fila["cantidad"]),
                        ("totalAnterior", fila["total"]), ("galonesAnterior", fila["galones"]),
                        ("variacionTotal", _variacion(ventas["total"], fila["total"])),
                        ("variacionGalones", _variacion(combustible["galones"], fila["galones"]))])


BASE_COMBUSTIBLE = """
    FROM analitica.venta_detalle d JOIN analitica.venta v ON v.id = d.venta_id
    JOIN analitica.turno_caja c ON c.id = v.turno_caja_id JOIN analitica.producto p ON p.id = d.producto_id {extra}
    WHERE v.estado = 'EMITIDA' AND""" + FILTRO_VENTA


def _combustible(filtro) -> dict:
    por_producto = [OrderedDict([("codigo", f["codigo"]), ("nombre", f["nombre"]), ("galones", f["galones"]),
                                 ("importe", f["importe"]), ("unidad", f["unidad"])])
                    for f in _filas("SELECT p.codigo, p.nombre, p.unidad, sum(d.cantidad) AS galones, "
                                    "sum(d.importe) AS importe" + BASE_COMBUSTIBLE.format(extra="")
                                    + " GROUP BY p.codigo, p.nombre, p.unidad ORDER BY p.codigo", filtro)]
    mangueras = """JOIN analitica.despacho de ON de.id = d.despacho_id JOIN analitica.manguera m ON m.id = de.manguera_id
        JOIN analitica.surtidor s ON s.id = m.surtidor_id JOIN analitica.isla i ON i.id = s.isla_id
        JOIN analitica.estacion e ON e.id = i.estacion_id"""
    por_manguera = [OrderedDict([("mangueraId", f["id"]), ("estacion", f["estacion"]), ("isla", f["isla"]),
                                 ("surtidor", f["surtidor"]), ("numero", f["numero"]), ("producto", f["nombre"]),
                                 ("galones", f["galones"]), ("importe", f["importe"]), ("unidad", f["unidad"])])
                    for f in _filas("SELECT m.id, e.codigo AS estacion, i.codigo AS isla, s.codigo AS surtidor, m.numero, "
                                    "p.nombre, p.unidad, sum(d.cantidad) AS galones, sum(d.importe) AS importe"
                                    + BASE_COMBUSTIBLE.format(extra=mangueras)
                                    + " GROUP BY m.id, e.codigo, i.codigo, s.codigo, m.numero, p.nombre, p.unidad "
                                      "ORDER BY e.codigo, i.codigo, s.codigo, m.numero", filtro)]
    galones = sum((p["galones"] for p in por_producto), Decimal("0.000"))
    return OrderedDict([("galones", galones), ("porProducto", por_producto), ("porManguera", por_manguera),
                        ("volumenes", _volumenes((p["unidad"], p["galones"]) for p in por_producto))])


def _operadores(filtro) -> list[dict]:
    volumenes: dict[int, list] = {}
    for f in _filas("SELECT c.operador_id, p.unidad, sum(d.cantidad) AS cantidad" + BASE_COMBUSTIBLE.format(extra="")
                    + " GROUP BY c.operador_id, p.unidad", filtro):
        volumenes.setdefault(f["operador_id"], []).append((f["unidad"], f["cantidad"]))
    return [OrderedDict([("operadorId", f["id"]), ("operador", f["username"]), ("nombre", f["nombre"]),
                         ("ventas", f["ventas"]), ("total", f["total"]), ("galones", f["galones"]),
                         ("terminales", f["terminales"].split(",")),
                         ("volumenes", _volumenes(volumenes.get(f["id"], [])))])
            for f in _filas("""
                SELECT o.id, o.username, o.nombre, count(*) AS ventas, sum(v.total) AS total,
                       COALESCE(sum(g.galones), 0) AS galones,
                       string_agg(DISTINCT t.codigo, ',' ORDER BY t.codigo) AS terminales
                FROM analitica.venta v JOIN analitica.turno_caja c ON c.id = v.turno_caja_id
                JOIN analitica.operador o ON o.id = c.operador_id JOIN analitica.terminal t ON t.id = v.terminal_id
                LEFT JOIN (SELECT venta_id, sum(cantidad) AS galones FROM analitica.venta_detalle GROUP BY venta_id) g
                       ON g.venta_id = v.id
                WHERE v.estado = 'EMITIDA' AND""" + FILTRO_VENTA + """
                GROUP BY o.id, o.username, o.nombre ORDER BY o.username""", filtro)]


def _cajas(periodo: Periodo, estacion_id) -> dict:
    cierres = [OrderedDict([("cajaId", f["id"]), ("operador", f["username"]), ("fecha", f["fecha"].isoformat()),
                            ("turno", f["turno"]), ("esperado", f["efectivo_esperado"]),
                            ("contado", f["efectivo_contado"]), ("diferencia", f["diferencia"])])
               for f in _filas("""
                   SELECT c.id, o.username, c.fecha, t.nombre AS turno, c.efectivo_esperado, c.efectivo_contado,
                          c.diferencia
                   FROM analitica.turno_caja c JOIN analitica.operador o ON o.id = c.operador_id
                   JOIN analitica.turno t ON t.id = c.turno_id
                   WHERE c.estado = 'CERRADO' AND c.cerrado_en >= %s AND c.cerrado_en < %s
                     AND (%s::smallint IS NULL OR c.estacion_id = %s)
                   ORDER BY c.cerrado_en""", [periodo.desde, periodo.hasta, estacion_id, estacion_id])]
    abiertas = _filas("""
        SELECT count(*) AS n FROM analitica.turno_caja c WHERE c.estado = 'ABIERTO' AND c.abierto_en < %s
          AND (%s::smallint IS NULL OR c.estacion_id = %s)""", [periodo.hasta, estacion_id, estacion_id])[0]["n"]
    diferencia = sum((c["diferencia"] for c in cierres), CERO)
    return OrderedDict([("cerradas", len(cierres)), ("abiertas", abiertas), ("diferenciaTotal", diferencia),
                        ("cierres", cierres)])


def _comprobantes(filtro) -> dict:
    desde = """
        FROM analitica.comprobante k JOIN analitica.serie_comprobante s ON s.id = k.serie_id
        WHERE k.fecha_emision >= %s AND k.fecha_emision < %s AND (%s::smallint IS NULL OR s.estacion_id = %s)"""
    por_estado = OrderedDict((e, 0) for e in ESTADOS)
    for f in _filas("SELECT k.estado, count(*) AS cantidad" + desde + " AND k.tipo IN ('01', '03') GROUP BY k.estado",
                    filtro):
        por_estado[f["estado"]] = f["cantidad"]
    notas = _filas("SELECT count(*) AS cantidad, COALESCE(sum(k.total), 0) AS total" + desde
                   + " AND k.tipo = '07' AND k.estado <> 'RECHAZADO'", filtro)[0]
    rechazados = [OrderedDict([("numero", f"{f['serie']}-{f['numero']:08d}"), ("tipo", f["tipo"]),
                               ("total", f["total"]), ("mensaje", f["mensaje_respuesta"])])
                  for f in _filas("SELECT k.serie, k.numero, k.tipo, k.total, k.mensaje_respuesta" + desde
                                  + " AND k.estado = 'RECHAZADO' ORDER BY k.fecha_emision", filtro)]
    return OrderedDict([("porEstado", por_estado), ("notasDeCredito", notas["cantidad"]),
                        ("totalAnulado", notas["total"]), ("rechazados", rechazados)])
