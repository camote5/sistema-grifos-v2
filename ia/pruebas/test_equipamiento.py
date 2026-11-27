"""
La consulta «equipamiento»: el asistente ubica una pieza de la playa (de qué tanque sale una manguera, qué tiene una
isla, qué ramales le quedan libres a un tanque) con el árbol de conocimiento. Una pieza que no existe se dice, no se
inventa.
"""
import unittest
from unittest.mock import patch

from fastapi.testclient import TestClient

from asistente import app as servicio
from asistente import config, herramientas, modelo
from asistente.api_grifo import ClienteGrifo
from asistente.proveedores import Respuesta
from asistente.verificacion import no_respaldados

from . import sede_simulada

PERIODO = herramientas.periodo("hoy")


def eleccion(elemento, rol="DUENO") -> dict:
    base = {"herramienta": "equipamiento", "periodo": "hoy", "fecha": None, "comprobante": None, "elemento": elemento,
            "por": "modelo"}
    return base | {"trabajador": None} if rol == "ADMIN" else base


class HerramientaTests(unittest.TestCase):

    def consultar(self, elemento, **kw) -> herramientas.Resultado:
        return herramientas.equipamiento(ClienteGrifo("t", "http://api", sede_simulada.api(**kw)), PERIODO, elemento)

    def test_responde_de_que_tanque_sale_una_manguera(self):
        r = self.consultar("M-7-1")
        self.assertEqual(r.herramienta, "equipamiento")
        self.assertEqual(r.plantilla, "Manguera M-7-1: combustible Gasohol Regular, ramal R-R-2, tanque T-REG, en "
                                      "servicio. Camino: Isla I-01 → Surtidor S2-I1 → Manguera M-7-1 → Ramal R-R-2 → "
                                      "Tanque T-REG → Gasohol Regular.")
        self.assertEqual(r.hechos["camino"][-1], "Gasohol Regular")
        self.assertFalse(r.solo_plantilla)

    def test_la_plantilla_solo_trae_cifras_de_los_hechos(self):
        for elemento in (None, "M-7-1", "S1-I1", "T-REG", "R-R-3", "isla 1"):
            r = self.consultar(elemento)
            self.assertEqual(no_respaldados(r.plantilla, r.hechos), set(), elemento)

    def test_sin_elemento_resume_la_sede(self):
        r = self.consultar(None)
        self.assertIn("Estación E01: 2 islas, 3 surtidores, 3 mangueras y 2 tanques.", r.plantilla)
        self.assertIn("Isla I-02: 1 surtidor, 0 mangueras", r.plantilla)

    def test_un_tanque_dice_su_stock_y_sus_ramales(self):
        r = self.consultar("el tanque T-REG")
        self.assertIn("stock 1,180.25 gal de 6,000.00 gal (19.70 %), nivel bajo", r.plantilla)
        self.assertIn("Ramal R-R-3: libre", r.plantilla)

    def test_un_elemento_que_no_existe_lo_dice(self):
        r = self.consultar("M-9-9")
        self.assertEqual(r.plantilla, "No encuentro «M-9-9» en esta sede. Dime el código de la manguera, el surtidor, "
                                      "la isla, el ramal o el tanque, por ejemplo M-1-1 o «isla 2».")
        self.assertTrue(r.solo_plantilla)
        self.assertEqual(r.hechos, {"elemento": "M-9-9", "encontrado": False})

    def test_una_sede_sin_equipamiento_no_falla(self):
        r = self.consultar(None, islas=[], tanques=[], stock=[])
        self.assertIn("0 islas, 0 surtidores, 0 mangueras y 0 tanques", r.plantilla)


class ServicioTests(unittest.TestCase):

    def setUp(self):
        self.cliente = TestClient(servicio.app)
        original = ClienteGrifo.__init__
        transporte = sede_simulada.api()
        parche = patch.object(ClienteGrifo, "__init__", lambda s, token, base=None, transporte_=None:
                              original(s, token, "http://api", transporte))
        parche.start()
        self.addCleanup(parche.stop)

    def preguntar(self, texto: str, **cuerpo):
        return self.cliente.post("/api/v1/asistente/preguntar", json={"pregunta": texto} | cuerpo,
                                 headers={"Authorization": "Bearer t"})

    @patch.object(modelo, "redactar", return_value=Respuesta("El surtidor S2-I1 tiene 1 manguera: la M-7-1.", "prueba"))
    @patch.object(modelo, "elegir", return_value=eleccion("S2-I1"))
    def test_el_servicio_elige_equipamiento_y_pasa_el_elemento(self, *_):
        r = self.preguntar("¿qué mangueras tiene el surtidor S2-I1?").json()
        self.assertEqual((r["herramienta"], r["origen"]), ("equipamiento", "modelo"))
        self.assertEqual(r["datos"]["elemento"], "Surtidor S2-I1")

    @patch.object(modelo, "redactar", return_value=Respuesta("El surtidor S2-I1 tiene 4 mangueras.", "prueba"))
    @patch.object(modelo, "elegir", return_value=eleccion("S2-I1"))
    def test_una_cantidad_inventada_se_descarta(self, *_):
        r = self.preguntar("¿qué mangueras tiene el surtidor S2-I1?").json()
        self.assertEqual(r["origen"], "plantilla")
        self.assertIn("Manguera M-7-1", r["respuesta"])

    @patch.object(modelo, "redactar", side_effect=AssertionError("no debe redactar"))
    @patch.object(modelo, "elegir", return_value=eleccion("M-9-9"))
    def test_lo_que_no_existe_responde_la_plantilla_sin_el_modelo(self, *_):
        r = self.preguntar("¿de qué tanque sale la M-9-9?").json()
        self.assertEqual(r["origen"], "plantilla")
        self.assertIn("No encuentro «M-9-9»", r["respuesta"])

    def test_sin_modelo_un_codigo_en_la_pregunta_basta(self):
        with patch.object(modelo, "_chat", side_effect=modelo.ModeloNoDisponible("apagado")):
            r = self.preguntar("¿de qué tanque sale la M-7-1?").json()
        self.assertEqual((r["herramienta"], r["eleccion"], r["origen"]), ("equipamiento", "palabras", "plantilla"))
        self.assertIn("Tanque T-REG", r["respuesta"])

    def test_en_el_centro_sin_sede_pide_elegirla(self):
        with patch.object(config, "SEDES", {"E01": "http://e01", "E02": "http://e02"}), \
                patch.object(config, "CENTRO_URL", "http://centro"), \
                patch.object(modelo, "elegir", return_value=eleccion("M-7-1")):
            r = self.preguntar("¿de qué tanque sale la M-7-1?").json()
        self.assertEqual(r["eleccion"], "sede")


class ElegirTests(unittest.TestCase):

    def por_palabras(self, pregunta, rol="DUENO") -> tuple:
        e = modelo.elegir_por_palabras(pregunta, rol)
        return e["herramienta"], e.get("elemento")

    def test_por_palabras_un_codigo_elige_equipamiento(self):
        casos = {"¿de qué tanque sale la M-8-6?": "M-8-6", "que combustible vende la m-2-1": "M-2-1",
                 "¿Qué mangueras tiene el surtidor S2-I6?": "S2-I6", "¿A quién alimenta el ramal P-R-2?": "P-R-2",
                 "¿qué mangueras tiene la isla 2?": "isla 2", "¿Qué hay en la isla I-03?": "I-03",
                 "manguera 7 de la isla 1": "manguera 7 de la isla 1",
                 "¿qué tiene el surtidor 2 de la isla 1?": "surtidor 2 de la isla 1"}
        for pregunta, elemento in casos.items():
            for rol in ("DUENO", "ADMIN"):
                self.assertEqual(self.por_palabras(pregunta, rol), ("equipamiento", elemento), pregunta)

    def test_por_palabras_el_resumen_del_equipamiento(self):
        for pregunta in ("¿cuántas mangueras tiene la sede?", "¿Cuántos surtidores hay?", "resumen del equipamiento",
                         "¿cuántos ramales libres hay?"):
            self.assertEqual(self.por_palabras(pregunta), ("equipamiento", None), pregunta)

    def test_lo_que_ya_tenia_consulta_no_cambia(self):
        self.assertEqual(self.por_palabras("¿cuánto queda en los tanques?")[0], "tanques")
        self.assertEqual(self.por_palabras("¿cuánto se vendió hoy?")[0], "ventas")
        self.assertEqual(self.por_palabras("¿alguna manguera está descalibrada?")[0], "merma")
        self.assertEqual(self.por_palabras("¿por qué rechazaron la F001-312?")[0], "envios_sunat")
        self.assertEqual(self.por_palabras("¿cuánto vendió Rosa hoy?", "ADMIN")[0], "ventas_operador")
        self.assertEqual(self.por_palabras("¿cuántos galones vendió la isla 2 hoy?")[0], "ventas")

    def test_el_esquema_pide_el_elemento_en_los_dos_roles(self):
        for rol in ("DUENO", "ADMIN"):
            esquema = modelo.esquema_de_eleccion(rol)
            self.assertIn("equipamiento", esquema["properties"]["herramienta"]["enum"])
            self.assertEqual(esquema["properties"]["elemento"], {"type": ["string", "null"]})
            self.assertIn("elemento", esquema["required"])

    def test_las_instrucciones_describen_la_consulta(self):
        texto = (modelo.PROMPTS / "elegir.md").read_text(encoding="utf-8")
        self.assertIn('"equipamiento"', texto)
        self.assertIn('"elemento"', texto)
