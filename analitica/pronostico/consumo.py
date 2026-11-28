"""
El consumo diario de cada tanque: la suma de lo despachado por día, en hora de Lima, desde las vistas del esquema
analitica. Solo suma y agrupa; el stock y los niveles los sigue calculando Spring.
"""
from datetime import date, timedelta
from decimal import Decimal
from zoneinfo import ZoneInfo

from django.db import connection

DIAS_DE_HISTORIA = 365
ZONA = "America/Lima"


def tanques(estacion_id: int | None) -> list[dict]:
    """Los tanques activos (de una estación, si se indica), con el código y la unidad de su combustible."""
    with connection.cursor() as cursor:
        cursor.execute("""
            SELECT t.id, t.estacion_id, t.codigo, p.unidad
            FROM analitica.tanque t JOIN analitica.producto p ON p.id = t.producto_id
            WHERE t.activo AND (%s::smallint IS NULL OR t.estacion_id = %s)
            ORDER BY t.estacion_id, t.codigo""", [estacion_id, estacion_id])
        return [{"id": f[0], "estacion_id": f[1], "codigo": f[2], "unidad": f[3]} for f in cursor.fetchall()]


def de_hoy(estacion_id: int | None, hoy: date) -> dict[int, Decimal]:
    """Lo despachado hoy por tanque: el stock de Spring ya lo descontó, y quien pronostica no debe restarlo dos veces."""
    with connection.cursor() as cursor:
        cursor.execute(f"""
            SELECT d.tanque_id, SUM(d.galones)
            FROM analitica.despacho_de_tanque d JOIN analitica.tanque t ON t.id = d.tanque_id
            WHERE t.activo AND (%s::smallint IS NULL OR t.estacion_id = %s)
              AND d.fecha_hora >= (%s::date)::timestamp AT TIME ZONE '{ZONA}'
              AND d.fecha_hora < (%s::date + 1)::timestamp AT TIME ZONE '{ZONA}'
            GROUP BY d.tanque_id""", [estacion_id, estacion_id, hoy, hoy])
        return dict(cursor.fetchall())


def diario(estacion_id: int | None, hasta: date) -> dict[int, list[tuple[date, Decimal]]]:
    """
    Por tanque activo, un valor por día desde su primer despacho (dentro del último año) hasta «hasta» inclusive. Un
    día sin ventas vale cero: saltarlo haría creer al pronóstico que se vende más de lo que se vende. El día en curso
    no se pide (va a medias): quien llama pasa ayer en «hasta». Un tanque sin despachos tiene la lista vacía.
    """
    desde = hasta - timedelta(days=DIAS_DE_HISTORIA - 1)
    historia: dict[int, list[tuple[date, Decimal]]] = {t["id"]: [] for t in tanques(estacion_id)}
    with connection.cursor() as cursor:
        cursor.execute(f"""
            SELECT d.tanque_id, (d.fecha_hora AT TIME ZONE '{ZONA}')::date AS dia, SUM(d.galones)
            FROM analitica.despacho_de_tanque d JOIN analitica.tanque t ON t.id = d.tanque_id
            WHERE t.activo AND (%s::smallint IS NULL OR t.estacion_id = %s)
              AND d.fecha_hora >= (%s::date)::timestamp AT TIME ZONE '{ZONA}'
              AND d.fecha_hora < (%s::date + 1)::timestamp AT TIME ZONE '{ZONA}'
            GROUP BY d.tanque_id, dia ORDER BY d.tanque_id, dia""", [estacion_id, estacion_id, desde, hasta])
        por_dia: dict[int, dict[date, Decimal]] = {}
        for tanque_id, dia, cantidad in cursor.fetchall():
            por_dia.setdefault(tanque_id, {})[dia] = cantidad
    for tanque_id, dias in por_dia.items():
        primero = min(dias)
        historia[tanque_id] = [(primero + timedelta(days=i), dias.get(primero + timedelta(days=i), Decimal("0")))
                               for i in range((hasta - primero).days + 1)]
    return historia


def stock_de_la_copia(estacion_id: int | None) -> list[dict]:
    """
    Solo en el centro (docs/v2/backend.md 4.22): el stock y el nivel mínimo de cada tanque activo tal como los envió su
    sede, con la hora en que la sede los calculó. En una sede esas columnas no existen: el stock lo da su API.
    """
    with connection.cursor() as cursor:
        cursor.execute("""
            SELECT t.id, t.estacion_id, e.codigo, e.nombre, t.codigo, p.nombre, p.unidad, t.stock_gal,
                   t.nivel_minimo_gal, t.stock_en
            FROM analitica.tanque t LEFT JOIN analitica.producto p ON p.id = t.producto_id
                 JOIN analitica.estacion e ON e.id = t.estacion_id
            WHERE t.activo AND (%s::smallint IS NULL OR t.estacion_id = %s)
            ORDER BY t.estacion_id, t.codigo""", [estacion_id, estacion_id])
        return [{"tanqueId": f[0], "estacionId": f[1], "estacion": f[2], "estacionNombre": f[3], "tanque": f[4],
                 "combustible": f[5], "unidad": f[6], "stockGal": f[7], "nivelMinimoGal": f[8],
                 "stockEn": None if f[9] is None else f[9].astimezone(ZoneInfo(ZONA)).isoformat(timespec="seconds")}
                for f in cursor.fetchall()]
