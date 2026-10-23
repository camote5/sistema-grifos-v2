"""Cifras tal como se muestran al dueño. El modelo recibe estos textos y debe copiarlos sin cambiarlos."""
from decimal import Decimal

SIMBOLOS = {"GAL": "gal", "L": "L", "M3": "m³", "UND": "und"}
NIVELES = {"TOLERABLE": "pérdida tolerable (verde)", "OPERATIVA": "anomalía operativa (alerta amarilla)",
           "FUGA": "posible fuga o hurto (alerta roja)", "SIN_DATOS": "sin lecturas suficientes del ATG"}


def soles(monto) -> str:
    return f"S/ {Decimal(monto):,.2f}"


def cantidad(valor, unidad: str | None) -> str:
    return f"{Decimal(valor):,.2f} {SIMBOLOS.get(unidad or 'GAL', unidad)}"


def porcentaje(valor) -> str | None:
    return None if valor is None else f"{Decimal(valor):.2f} %"


def volumenes(lista: list[dict] | None) -> str:
    """[{unidad, cantidad}] → "1,024.80 gal · 35.20 m³": galones y m³ no se suman."""
    if not lista:
        return cantidad(0, "GAL")
    return " · ".join(cantidad(v["cantidad"], v["unidad"]) for v in lista)


def hora(fecha) -> str:
    return fecha.strftime("%H:%M") if fecha else ""
