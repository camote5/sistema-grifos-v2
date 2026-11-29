"""Los cierres de caja que leen los hallazgos, desde las vistas del esquema analitica. Solo lee."""
from datetime import date

from django.db import connection

from .calculo import Cierre
from .duplicadas import VentaVista


def cierres(estacion_id: int | None, desde: date, hasta: date) -> list[Cierre]:
    """Las cajas ya cerradas o entregadas con su diferencia, por la fecha de la caja (inclusive en los dos extremos)."""
    with connection.cursor() as cursor:
        cursor.execute("""
            SELECT c.estacion_id, e.codigo, c.operador_id, o.nombre, t.nombre, c.fecha, c.diferencia
            FROM analitica.turno_caja c JOIN analitica.estacion e ON e.id = c.estacion_id
            JOIN analitica.operador o ON o.id = c.operador_id JOIN analitica.turno t ON t.id = c.turno_id
            WHERE c.estado <> 'ABIERTO' AND c.diferencia IS NOT NULL AND c.fecha >= %s AND c.fecha <= %s
              AND (%s::smallint IS NULL OR c.estacion_id = %s)
            ORDER BY c.fecha, c.id""", [desde, hasta, estacion_id, estacion_id])
        return [Cierre(*fila) for fila in cursor.fetchall()]


def ventas_para_duplicadas(estacion_id: int | None, desde: date, hasta: date) -> list[VentaVista]:
    """
    Las ventas de las cajas de esos días (por la fecha de la caja, inclusive), anuladas incluidas, con sus líneas y
    pagos en una sola consulta. El comprobante de la venta es el de tipo 01 o 03 (no la nota de crédito).
    """
    with connection.cursor() as cursor:
        cursor.execute("""
            SELECT v.id, c.estacion_id, e.codigo, c.id, c.operador_id, o.nombre, v.fecha_hora, v.estado = 'ANULADA',
                   cp.serie || '-' || lpad(cp.numero::text, 8, '0'), cp.estado, v.confirmo_parecida,
                   l.mangueras, l.importes, p.medios, p.montos, c.estado, c.diferencia, v.total,
                   s.codigo || ' ' || m.numero::text, c.fecha
            FROM analitica.venta v
            JOIN analitica.turno_caja c ON c.id = v.turno_caja_id
            JOIN analitica.estacion e ON e.id = c.estacion_id
            JOIN analitica.operador o ON o.id = c.operador_id
            LEFT JOIN LATERAL (
                SELECT array_agg(d.manguera_id ORDER BY d.manguera_id NULLS LAST, vd.importe) AS mangueras,
                       array_agg(vd.importe ORDER BY d.manguera_id NULLS LAST, vd.importe) AS importes
                FROM analitica.venta_detalle vd LEFT JOIN analitica.despacho d ON d.id = vd.despacho_id
                WHERE vd.venta_id = v.id) l ON true
            LEFT JOIN LATERAL (
                SELECT array_agg(pv.medio_pago ORDER BY pv.medio_pago, pv.monto) AS medios,
                       array_agg(pv.monto ORDER BY pv.medio_pago, pv.monto) AS montos
                FROM analitica.pago_venta pv WHERE pv.venta_id = v.id) p ON true
            LEFT JOIN LATERAL (
                SELECT k.serie, k.numero, k.estado FROM analitica.comprobante k
                WHERE k.venta_id = v.id AND k.tipo IN ('01', '03') ORDER BY k.id DESC LIMIT 1) cp ON true
            LEFT JOIN analitica.manguera m ON m.id = l.mangueras[1]
            LEFT JOIN analitica.surtidor s ON s.id = m.surtidor_id
            WHERE c.fecha >= %s AND c.fecha <= %s AND (%s::smallint IS NULL OR c.estacion_id = %s)
            ORDER BY c.id, v.fecha_hora, v.id""", [desde, hasta, estacion_id, estacion_id])
        return [VentaVista(f[0], f[1], f[2], f[3], f[4], f[5], f[6], f[7], f[8], f[9], f[10],
                           tuple(zip(f[11] or [], f[12] or [])), tuple(zip(f[13] or [], f[14] or [])), f[15], f[16],
                           f[17], f[18], f[19]) for f in cursor.fetchall()]
