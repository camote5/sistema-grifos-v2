"""
Filtros para las fechas que llegan de la API como texto ISO ("2026-10-20" o
"2026-10-20T10:42:08-05:00"), ya en hora de Perú. El filtro date de Django no las lee.
"""
from django import template

register = template.Library()


@register.filter
def fecha(valor) -> str:
    """"2026-10-20..." → "20/10/2026"."""
    if not valor:
        return ""
    texto = str(valor)
    return f"{texto[8:10]}/{texto[5:7]}/{texto[0:4]}" if len(texto) >= 10 else texto


@register.filter
def fecha_hora(valor, segundos=False) -> str:
    """"2026-10-20T10:42:08-05:00" → "20/10/2026 10:42" ("20/10/2026 10:42:08" con segundos)."""
    texto = str(valor or "")
    if len(texto) < 16:
        return ""
    return f"{fecha(texto)} {texto[11:19] if segundos and len(texto) >= 19 else texto[11:16]}"


@register.filter
def hora(valor) -> str:
    """"2026-10-20T10:42:08-05:00" → "10:42"."""
    texto = str(valor or "")
    return texto[11:16] if len(texto) >= 16 else ""


SIMBOLOS = {"GAL": "gal", "L": "L", "M3": "m³", "UND": "und"}


@register.filter
def unidad(codigo) -> str:
    """Código de la API → símbolo: "GAL" → "gal", "L" → "L", "M3" → "m³". Sin código, galón."""
    return SIMBOLOS.get(codigo or "GAL", codigo)


@register.filter
def volumenes(lista, galones=None) -> str:
    """
    Totales por unidad de la API → "1,024.80 gal · 35.20 m³" (galones y m³ no se suman). Si la API
    no trae el desglose, muestra los galones como antes: {{ x.volumenes|volumenes:x.galones }}.
    """
    from django.template.defaultfilters import floatformat
    if lista is None:
        return f"{floatformat(galones or 0, '2g')} gal"
    if not lista:
        return "0.00 gal"
    return " · ".join(f"{floatformat(v['cantidad'], '2g')} {unidad(v['unidad'])}" for v in lista)
