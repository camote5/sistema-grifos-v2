"""
Catálogo de combustibles (docs/v2/backend.md 4.18): sin modelo, el asistente separa el operador de la pregunta
(«ventas de Rosa») y las palabras de combustible no deben tomarse por un nombre de persona. Los nombres
oficiales del catálogo siguen sin confundirse con un operador.
"""
import unittest

from asistente import modelo

OFICIALES = ["Gasohol Regular", "Gasohol Premium", "Diésel B5 S-50", "Diésel B5 S-50 aditivado", "GLP vehicular",
             "GNV", "Gasolina Regular", "Gasolina Premium"]
PALABRAS = ["regular", "premium", "diésel", "glp", "gnv"]


class NombresOficialesTests(unittest.TestCase):
    def test_las_palabras_de_combustible_no_son_un_operador(self):
        for palabra in PALABRAS:
            with self.subTest(palabra=palabra):
                self.assertIsNone(modelo._operador_nombrado(f"ventas de {palabra}"))

    def test_los_nombres_oficiales_no_son_un_operador(self):
        for nombre in OFICIALES:
            with self.subTest(nombre=nombre):
                self.assertIsNone(modelo._operador_nombrado(f"ventas de {nombre.lower()} hoy"))
                eleccion = modelo.elegir_por_palabras(f"¿cuánto vendí de {nombre} hoy?", "ADMIN")
                self.assertNotEqual(eleccion["herramienta"], "ventas_operador")

    def test_un_operador_sigue_reconociendose(self):
        self.assertEqual(modelo._operador_nombrado("ventas de rosa quispe"), "Rosa Quispe")


if __name__ == "__main__":
    unittest.main()
