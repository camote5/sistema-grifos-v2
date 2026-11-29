"""Los cierres de caja que leen los hallazgos, desde las vistas del esquema analitica. Solo lee."""
from datetime import date

from django.db import connection

from .calculo import Cierre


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
