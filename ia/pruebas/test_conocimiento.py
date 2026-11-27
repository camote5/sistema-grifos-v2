"""
El árbol de conocimiento del equipamiento: se arma desde la API, encuentra una pieza por su código o por cómo se la
nombra, y devuelve solo esa pieza con su vecindad y sus reglas. Nunca devuelve una pieza distinta de la pedida.
"""
import unittest

from asistente import conocimiento
from asistente.api_grifo import ClienteGrifo

from . import sede_simulada


def arbol(**kw) -> conocimiento.Nodo:
    return conocimiento.armar(ClienteGrifo("t", "http://api", sede_simulada.api(**kw)))


class ArmarTests(unittest.TestCase):

    def test_arma_las_dos_ramas(self):
        raiz = arbol()
        self.assertEqual((raiz.tipo, raiz.codigo), ("estacion", "E01"))
        self.assertEqual([h.codigo for h in raiz.hijos if h.tipo == "isla"], ["I-01", "I-02"])
        self.assertEqual([h.codigo for h in raiz.hijos if h.tipo == "tanque"], ["T-REG", "T-PRE"])
        self.assertEqual([m.codigo for m in conocimiento.buscar(raiz, "S1-I1").hijos], ["M-1-1", "M-2-1"])
        self.assertEqual([r.codigo for r in conocimiento.buscar(raiz, "T-REG").hijos], ["R-R-1", "R-R-2", "R-R-3"])

    def test_cada_nodo_conoce_a_su_padre(self):
        manguera = conocimiento.buscar(arbol(), "M-7-1")
        self.assertEqual((manguera.padre.codigo, manguera.padre.padre.codigo), ("S2-I1", "I-01"))

    def test_una_sede_sin_tanques_ni_surtidores_no_falla(self):
        isla_vacia = [sede_simulada.ISLAS[1] | {"surtidores": []}]
        raiz = arbol(islas=isla_vacia, tanques=[], stock=[])
        self.assertEqual([h.tipo for h in raiz.hijos], ["isla"])
        self.assertEqual(conocimiento.vecindad(raiz)["datos"]["tanques"], 0)

    def test_una_sede_sin_nada_tampoco_falla(self):
        raiz = arbol(islas=[], tanques=[], stock=[])
        self.assertEqual(raiz.hijos, [])
        self.assertEqual(conocimiento.vecindad(raiz)["datos"]["islas"], 0)

    def test_un_tanque_sin_stock_calculado_se_arma_igual(self):
        tanque = conocimiento.buscar(arbol(stock=[]), "T-REG")
        self.assertNotIn("stock", conocimiento.vecindad(tanque)["datos"])


class BuscarTests(unittest.TestCase):

    def setUp(self):
        self.raiz = arbol()

    def codigo(self, elemento):
        nodo = conocimiento.buscar(self.raiz, elemento)
        return nodo and nodo.codigo

    def test_sin_elemento_es_la_sede(self):
        for vacio in (None, "", "   "):
            self.assertEqual(self.codigo(vacio), "E01")

    def test_busca_por_codigo_sin_importar_mayusculas_ni_espacios(self):
        for escrito in ("M-7-1", "m-7-1", " M-7-1 ", "M 7 1", "m 7-1"):
            self.assertEqual(self.codigo(escrito), "M-7-1", escrito)
        for escrito in ("s2-i1", "S2 I1", "r-r-2", "t-reg", "T REG", "I-01", "i-1", "I 02"):
            self.assertIsNotNone(self.codigo(escrito), escrito)

    def test_busca_un_codigo_dentro_de_una_frase(self):
        self.assertEqual(self.codigo("la manguera M-7-1"), "M-7-1")
        self.assertEqual(self.codigo("¿de qué tanque sale la m-2-1?"), "M-2-1")
        self.assertEqual(self.codigo("el tanque T-REG"), "T-REG")
        self.assertEqual(self.codigo("ramal p-r-1"), "P-R-1")

    def test_busca_por_descripcion(self):
        self.assertEqual(self.codigo("manguera 7 de la isla 1"), "M-7-1")
        self.assertEqual(self.codigo("la manguera 2 isla 1"), "M-2-1")
        self.assertEqual(self.codigo("surtidor 2 de la isla 1"), "S2-I1")
        self.assertEqual(self.codigo("isla 2"), "I-02")
        self.assertEqual(self.codigo("la isla 1"), "I-01")

    def test_un_codigo_que_no_existe_no_devuelve_otro(self):
        for inexistente in ("M-9-9", "isla 7", "M-1-11", "M-11-1", "S3-I1", "manguera 7 de la isla 2", "X-R-1",
                            "T-DIE", "surtidor 2 de la isla 2", "el camión"):
            self.assertIsNone(self.codigo(inexistente), inexistente)

    def test_m_1_11_y_m_11_1_no_se_confunden(self):
        islas = [sede_simulada.ISLAS[0] | {"numero": 11, "codigo": "I-11", "surtidores": [
            {"id": 9, "codigo": "S1-I11", "activo": True, "numero": 1,
             "mangueras": [sede_simulada.manguera(9, 1, 11, "T-REG", "Gasohol Regular", "R-R-1")]}]}]
        raiz = arbol(islas=islas)
        self.assertEqual(conocimiento.buscar(raiz, "M-1-11").codigo, "M-1-11")
        self.assertIsNone(conocimiento.buscar(raiz, "M-11-1"))


class VecindadTests(unittest.TestCase):

    def setUp(self):
        self.raiz = arbol()

    def de(self, elemento) -> dict:
        return conocimiento.vecindad(conocimiento.buscar(self.raiz, elemento))

    def test_la_vecindad_de_una_manguera_trae_su_camino_completo(self):
        v = self.de("M-7-1")
        self.assertEqual((v["elemento"], v["tipo"]), ("Manguera M-7-1", "manguera"))
        self.assertEqual(v["camino"], ["Isla I-01", "Surtidor S2-I1", "Manguera M-7-1", "Ramal R-R-2", "Tanque T-REG",
                                       "Gasohol Regular"])
        self.assertEqual(v["datos"], {"combustible": "Gasohol Regular", "ramal": "R-R-2", "tanque": "T-REG",
                                      "estado": "en servicio"})
        self.assertEqual(v["contiene"], [])

    def test_una_manguera_desactivada_lo_dice(self):
        islas = [sede_simulada.ISLAS[0] | {"surtidores": [
            {"id": 1, "codigo": "S1-I1", "activo": True, "numero": 1,
             "mangueras": [sede_simulada.manguera(1, 1, 1, "T-REG", "Gasohol Regular", "R-R-1", activo=False)]}]}]
        v = conocimiento.vecindad(conocimiento.buscar(arbol(islas=islas), "M-1-1"))
        self.assertEqual(v["datos"]["estado"], "fuera de servicio")

    def test_la_vecindad_de_un_surtidor_lista_sus_mangueras(self):
        v = self.de("S1-I1")
        self.assertEqual(v["camino"], ["Isla I-01", "Surtidor S1-I1"])
        self.assertEqual(v["contiene"], ["Manguera M-1-1: Gasohol Regular, ramal R-R-1, tanque T-REG",
                                         "Manguera M-2-1: Gasohol Premium, ramal P-R-1, tanque T-PRE"])
        self.assertEqual(v["datos"], {"mangueras": 2, "estado": "en servicio"})

    def test_la_vecindad_de_un_tanque_lista_sus_ramales_y_su_stock(self):
        v = self.de("T-REG")
        self.assertEqual(v["contiene"], ["Ramal R-R-1: alimenta la manguera M-1-1",
                                         "Ramal R-R-2: alimenta la manguera M-7-1", "Ramal R-R-3: libre"])
        self.assertEqual(v["datos"], {"combustible": "Gasohol Regular", "stock": "1,180.25 gal",
                                      "capacidad": "6,000.00 gal", "porcentaje": "19.70 %", "nivel": "bajo",
                                      "nivel mínimo": "1,500.00 gal", "nivel crítico": "600.00 gal",
                                      "ramales": 3, "ramales libres": 1, "estado": "en servicio"})

    def test_la_vecindad_de_un_ramal_dice_a_quien_alimenta(self):
        self.assertEqual(self.de("R-R-2")["datos"], {"combustible": "Gasohol Regular", "tanque": "T-REG",
                                                     "manguera": "M-7-1", "estado": "en uso"})
        self.assertEqual(self.de("R-R-3")["datos"]["manguera"], "ninguna")
        self.assertEqual(self.de("R-R-3")["datos"]["estado"], "libre")
        self.assertEqual(self.de("R-R-2")["camino"], ["Tanque T-REG", "Ramal R-R-2", "Manguera M-7-1"])

    def test_la_vecindad_de_una_isla(self):
        v = self.de("isla 1")
        self.assertEqual(v["datos"], {"surtidores": 2, "mangueras": 3, "estado": "en servicio"})
        self.assertEqual(v["contiene"], ["Surtidor S1-I1: 2 mangueras", "Surtidor S2-I1: 1 manguera"])

    def test_la_vecindad_de_la_sede_la_resume(self):
        v = self.de(None)
        self.assertEqual(v["elemento"], "Estación E01")
        self.assertEqual(v["datos"], {"islas": 2, "surtidores": 3, "mangueras": 3, "tanques": 2})
        self.assertEqual(v["contiene"], ["Isla I-01: 2 surtidores, 3 mangueras", "Isla I-02: 1 surtidor, 0 mangueras",
                                         "Tanque T-REG: Gasohol Regular, 3 ramales",
                                         "Tanque T-PRE: Gasohol Premium, 1 ramal"])

    def test_las_reglas_son_las_de_su_tipo(self):
        reglas = self.de("S2-I1")["reglas"]
        self.assertIn("Sus mangueras toman los números 7 a 12 de la isla.", reglas)
        self.assertIn("Admite hasta 6 mangueras.", reglas)
        self.assertIn("Sus mangueras toman los números 1 a 6 de la isla.", self.de("S1-I1")["reglas"])
        self.assertTrue(any("una sola manguera activa" in r for r in self.de("R-R-1")["reglas"]))
        self.assertTrue(any("recibido menos lo despachado" in r for r in self.de("T-REG")["reglas"]))
