"""
Totales por unidad (gal, L, m³): galones y metros cúbicos no se suman.
1. El filtro volumenes muestra un total por unidad, y si la API no trae el desglose, los galones.
2. El resumen suma stock y capacidad de los tanques por unidad.
"""
from django.test import SimpleTestCase

from .templatetags.formato import unidad, volumenes
from .views import _niveles_por_unidad


class TotalesPorUnidadTests(SimpleTestCase):

    def test_volumenes_separa_galones_de_metros_cubicos(self):
        lista = [{"unidad": "GAL", "cantidad": "1024.800"}, {"unidad": "M3", "cantidad": "35.2"}]
        self.assertEqual(volumenes(lista), "1,024.80 gal · 35.20 m³")

    def test_sin_desglose_muestra_los_galones_como_antes(self):
        self.assertEqual(volumenes(None, "300.000"), "300.00 gal")
        self.assertEqual(volumenes([]), "0.00 gal")

    def test_el_simbolo_de_cada_unidad(self):
        self.assertEqual([unidad(u) for u in ("GAL", "L", "M3", "UND", None)], ["gal", "L", "m³", "und", "gal"])

    def test_los_niveles_del_resumen_se_suman_por_unidad(self):
        tanques = [{"unidad": "GAL", "stockGal": 4000, "capacidadGal": 10000},
                   {"unidad": "GAL", "stockGal": -5, "capacidadGal": 6000},
                   {"unidad": "M3", "stockGal": 1200, "capacidadGal": 3000}]
        self.assertEqual(_niveles_por_unidad(tanques), [{"unidad": "GAL", "stock": 4000, "capacidad": 16000},
                                                        {"unidad": "M3", "stock": 1200, "capacidad": 3000}])
