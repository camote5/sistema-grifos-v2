"""
Lo que encontró la revisión del plan A: la verificación de «equipamiento» no acepta conteos respaldados por los dígitos
de un código, una elección mal formada no rompe el servicio, las palabras clave no desvían preguntas de ventas, merma,
tanques o personal, varias estaciones no se mezclan, la nube caída no se reintenta en cada llamada y un tanque se
encuentra por su combustible.
"""
import json
import unittest
from unittest.mock import patch

import httpx
from fastapi.testclient import TestClient

from asistente import app as servicio
from asistente import conocimiento, config, herramientas, modelo, proveedores
from asistente.api_grifo import ClienteGrifo
from asistente.proveedores import Respuesta
from asistente.verificacion import piezas_no_respaldadas

from . import sede_simulada
from .test_proveedores import CLAVE, NUBE, Red, de_nube


def hechos_de(elemento) -> dict:
    cliente = ClienteGrifo("t", "http://api", sede_simulada.api())
    return herramientas.equipamiento(cliente, herramientas.periodo("hoy"), elemento).hechos


class VerificacionDePiezasTests(unittest.TestCase):

    def test_un_conteo_no_se_respalda_con_los_digitos_de_un_codigo_ni_de_una_regla(self):
        hechos = hechos_de("S2-I1")  # tiene 1 manguera, la M-7-1
        for inventada in ("El surtidor S2-I1 tiene 7 mangueras.", "El surtidor S2-I1 tiene 2 mangueras.",
                          "El surtidor S2-I1 tiene 6 mangueras y 12 ramales."):
            self.assertTrue(piezas_no_respaldadas(inventada, hechos), inventada)
        tanque = hechos_de("T-REG")  # 3 ramales, 1 libre
        for inventada in ("El tanque T-REG tiene 12 ramales.", "El tanque T-REG tiene 2 ramales libres."):
            self.assertTrue(piezas_no_respaldadas(inventada, tanque), inventada)

    def test_un_codigo_que_no_esta_en_los_datos_se_descarta(self):
        self.assertEqual(piezas_no_respaldadas("Tiene la manguera M-1-7.", hechos_de("S2-I1")), {"M-1-7"})
        self.assertEqual(piezas_no_respaldadas("Sale del tanque T-PRE.", hechos_de("M-7-1")), {"T-PRE"})

    def test_lo_que_si_esta_en_los_datos_pasa(self):
        buenas = {"S2-I1": "El surtidor S2-I1 está en la isla I-01 y tiene 1 manguera, la M-7-1, que vende Gasohol "
                           "Regular por el ramal R-R-2 del tanque T-REG.",
                  "T-REG": "El tanque T-REG tiene 1,180.25 gal de 6,000.00 gal (19.70 %), nivel bajo, y 3 ramales, de "
                           "los cuales 1 está libre: el R-R-3.",
                  "M-7-1": "La manguera M-7-1 sale del tanque T-REG por el ramal R-R-2.",
                  None: "La estación E01 tiene 2 islas, 3 surtidores, 3 mangueras y 2 tanques."}
        for elemento, texto in buenas.items():
            self.assertEqual(piezas_no_respaldadas(texto, hechos_de(elemento)), set(), texto)

    def test_una_regla_citada_entera_pasa_y_su_numero_suelto_no(self):
        hechos = hechos_de("S2-I1")
        self.assertEqual(piezas_no_respaldadas("Tiene 1 manguera. Admite hasta 6 mangueras.", hechos), set())
        self.assertEqual(piezas_no_respaldadas(
            "Tiene 1 manguera. Sus mangueras toman los números 7 a 12 de la isla.", hechos), set())
        self.assertTrue(piezas_no_respaldadas("Le caben 6 más.", hechos))

    def test_el_servicio_descarta_el_conteo_inventado(self):
        cliente = TestClient(servicio.app)
        original = ClienteGrifo.__init__
        transporte = sede_simulada.api()
        eleccion = {"herramienta": "equipamiento", "periodo": "hoy", "fecha": None, "comprobante": None,
                    "elemento": "S2-I1", "por": "modelo"}
        with patch.object(ClienteGrifo, "__init__", lambda s, token, base=None, transporte_=None:
                          original(s, token, "http://api", transporte)), \
                patch.object(modelo, "elegir", return_value=eleccion), \
                patch.object(modelo, "redactar", return_value=Respuesta("El surtidor S2-I1 tiene 7 mangueras.", "x")):
            r = cliente.post("/api/v1/asistente/preguntar", json={"pregunta": "¿qué tiene el S2-I1?"},
                             headers={"Authorization": "Bearer t"}).json()
        self.assertEqual((r["origen"], r["modelo"]), ("plantilla", None))


class EleccionMalFormadaTests(unittest.TestCase):

    def elegir_con(self, contenido: str, pregunta="¿cuánto se vendió hoy?", rol="DUENO") -> dict:
        with patch.object(modelo, "_chat", return_value=Respuesta(contenido, "nube")):
            return modelo.elegir(pregunta, rol)

    def test_un_json_que_no_es_un_objeto_se_decide_por_palabras(self):
        for contenido in ("[]", '"ventas"', "null", "42", "true"):
            e = self.elegir_con(contenido)
            self.assertEqual((e["herramienta"], e["por"]), ("ventas", "palabras"), contenido)

    def test_un_campo_con_otro_tipo_se_decide_por_palabras(self):
        base = {"herramienta": "equipamiento", "periodo": "hoy", "fecha": None, "comprobante": None, "elemento": None}
        for campo, valor in (("elemento", 7), ("elemento", {"codigo": "M-7-1"}), ("elemento", ["M-7-1"]),
                             ("fecha", 20261127), ("comprobante", 312)):
            e = self.elegir_con(json.dumps(base | {campo: valor}), "¿de qué tanque sale la M-7-1?")
            self.assertEqual(e["por"], "palabras", (campo, valor))
        admin = base | {"herramienta": "asistencia", "trabajador": 5}
        self.assertEqual(self.elegir_con(json.dumps(admin), "¿quién faltó?", "ADMIN")["por"], "palabras")

    def test_una_eleccion_bien_formada_sigue_valiendo(self):
        e = self.elegir_con(json.dumps({"herramienta": "equipamiento", "periodo": "hoy", "fecha": None,
                                        "comprobante": None, "elemento": "M-7-1"}))
        self.assertEqual((e["herramienta"], e["elemento"], e["por"]), ("equipamiento", "M-7-1", "modelo"))

    def test_si_la_nube_elige_mal_se_le_pregunta_al_local_antes_de_las_palabras(self):
        buena = json.dumps({"herramienta": "merma", "periodo": "hoy", "fecha": None, "comprobante": None,
                            "elemento": None})
        llamadas = []

        def conversar(sistema, usuario, formato=None, *, solo_local=False, transporte=None):
            llamadas.append(solo_local)
            return Respuesta(buena, "local") if solo_local else Respuesta('{"herramienta": "inventada"}', "nube")
        with patch.object(proveedores, "conversar", conversar), patch.object(config, "nube_activa", lambda: True):
            e = modelo.elegir("¿algo raro?")
        self.assertEqual((e["herramienta"], e["por"]), ("merma", "modelo"))
        self.assertEqual(llamadas, [False, True])


class PalabrasSinRegresionTests(unittest.TestCase):

    def test_ventas_merma_y_tanques_siguen_yendo_a_su_consulta(self):
        casos = {"cuántos tanques están en nivel crítico": "tanques", "cuántos tanques tienen stock bajo": "tanques",
                 "cuánto stock queda en la isla 2": "tanques", "qué capacidad tiene el tanque de la isla 2": "tanques",
                 "robo en la isla 2": "merma", "hubo hurto en la isla 3 ayer": "merma", "faltante en la isla 2": "merma",
                 "merma de la manguera M-1-1": "merma", "hay fuga en el ramal R-R-2": "merma",
                 "cuánto cobró la isla 2 hoy": "ventas", "medio de pago más usado en la isla 2": "ventas",
                 "qué operario despachó en la isla 2": "ventas", "cuánto vendió la manguera M-1-1 hoy": "ventas",
                 "cuánto vendió la manguera 3 de la isla 2 esta semana": "ventas",
                 "ventas de la isla 2": "ventas"}
        for pregunta, esperada in casos.items():
            self.assertEqual(modelo.elegir_por_palabras(pregunta)["herramienta"], esperada, pregunta)

    def test_las_consultas_del_personal_van_antes_que_un_codigo(self):
        casos = {"ventas de Rosa en la isla I-02": "ventas_operador",
                 "cuánto vendió Rosa por la manguera M-1-1": "ventas_operador",
                 "quién trabajó en la isla I-02 ayer": "asistencia",
                 "sesiones de Rosa en la terminal de la isla I-01": "sesiones_operador"}
        for pregunta, esperada in casos.items():
            self.assertEqual(modelo.elegir_por_palabras(pregunta, "ADMIN")["herramienta"], esperada, pregunta)

    def test_lo_que_no_es_del_grifo_sigue_fuera_de_alcance(self):
        self.assertEqual(modelo.elegir_por_palabras("mi vuelo es el i-94")["herramienta"], "fuera_de_alcance")

    def test_el_equipamiento_se_sigue_eligiendo(self):
        for pregunta in ("¿de qué tanque sale la M-8-6?", "que combustible vende la m-2-1",
                         "¿Qué mangueras tiene la isla 2?", "¿Qué combustible vende la manguera 7 de la isla 1?",
                         "que tiene conectado el surtidor s2-i1", "¿cuántos ramales libres hay?",
                         "¿Cómo está armada la isla 3?"):
            for rol in ("DUENO", "ADMIN"):
                self.assertEqual(modelo.elegir_por_palabras(pregunta, rol)["herramienta"], "equipamiento", pregunta)


def dos_estaciones() -> httpx.MockTransport:
    e02 = json.loads(json.dumps(sede_simulada.ISLAS[:1]).replace("E01", "E02").replace("Gasohol Regular", "Diésel B5")
                     .replace("T-REG", "T-DIE").replace("R-R-", "D-R-"))
    e02[0]["estacionId"] = 2
    tanque = json.loads(json.dumps(sede_simulada.TANQUES[:1]).replace("E01", "E02").replace("Gasohol Regular", "Diésel B5")
                        .replace("T-REG", "T-DIE").replace("R-R-", "D-R-"))
    tanque[0] |= {"id": 9, "estacionId": 2}
    return sede_simulada.api(islas=sede_simulada.ISLAS + e02, tanques=sede_simulada.TANQUES + tanque)


class VariasEstacionesTests(unittest.TestCase):

    def consultar(self, elemento) -> herramientas.Resultado:
        return herramientas.equipamiento(ClienteGrifo("t", "http://api", dos_estaciones()), herramientas.periodo("hoy"),
                                         elemento)

    def test_cada_estacion_tiene_su_arbol(self):
        raices = conocimiento.armar_todas(ClienteGrifo("t", "http://api", dos_estaciones()))
        self.assertEqual([r.codigo for r in raices], ["E01", "E02"])
        self.assertEqual([h.codigo for h in raices[1].hijos], ["I-01", "T-DIE"])

    def test_una_pieza_que_esta_en_dos_estaciones_no_se_adivina(self):
        r = self.consultar("M-1-1")
        self.assertTrue(r.solo_plantilla)
        self.assertEqual(r.plantilla, "«M-1-1» existe en varias estaciones: E01 y E02. Respondo de una a la vez: pregunta "
                                      "desde la sede que quieras ver.")

    def test_una_pieza_que_esta_en_una_sola_estacion_se_responde_nombrandola(self):
        r = self.consultar("T-DIE")
        self.assertIn("Tanque T-DIE", r.plantilla)
        self.assertEqual(r.hechos["estacion"], "E02")
        self.assertIn("(estación E02)", r.plantilla)

    def test_el_resumen_es_por_estacion(self):
        r = self.consultar(None)
        self.assertTrue(r.solo_plantilla)
        self.assertIn("Estación E01: 2 islas, 3 surtidores, 3 mangueras y 2 tanques.", r.plantilla)
        self.assertIn("Estación E02: 1 isla, 2 surtidores, 3 mangueras y 1 tanque.", r.plantilla)


class NubeCaidaTests(unittest.TestCase):

    def setUp(self):
        valores = {"NUBE_URL": NUBE, "NUBE_CLAVE": CLAVE, "NUBE_MODELO": "grande", "NUBE_TIEMPO": 5.0,
                   "NUBE_PAUSA": 60.0, "OLLAMA_URL": "http://ollama.prueba:11434", "MODELO": "local"}
        for nombre, valor in valores.items():
            parche = patch.object(config, nombre, valor)
            parche.start()
            self.addCleanup(parche.stop)
        proveedores.olvidar_caida()
        self.addCleanup(proveedores.olvidar_caida)

    def test_tras_fallar_la_nube_no_se_la_vuelve_a_llamar_durante_la_pausa(self):
        red = Red(nube=httpx.Response(503, text="x"))
        with self.assertLogs("asistente", "WARNING"), patch.object(proveedores, "_ahora", return_value=1000.0):
            proveedores.conversar("s", "u", transporte=httpx.MockTransport(red))
            segunda = proveedores.conversar("s", "u", transporte=httpx.MockTransport(red))
        self.assertEqual(segunda.modelo, "local")
        self.assertEqual(len(red.a("nube.prueba")), 1)

    def test_pasada_la_pausa_se_vuelve_a_intentar(self):
        red = Red(nube=[httpx.Response(503, text="x"), de_nube("ya volví")])
        with self.assertLogs("asistente", "WARNING"), patch.object(proveedores, "_ahora", return_value=1000.0):
            proveedores.conversar("s", "u", transporte=httpx.MockTransport(red))
        with patch.object(proveedores, "_ahora", return_value=1061.0):
            self.assertEqual(proveedores.conversar("s", "u", transporte=httpx.MockTransport(red)).modelo, "grande")

    def test_solo_local_no_toca_la_nube(self):
        red = Red()
        r = proveedores.conversar("s", "u", solo_local=True, transporte=httpx.MockTransport(red))
        self.assertEqual((r.modelo, red.a("nube.prueba")), ("local", []))

    def test_un_400_sin_formato_no_reintenta(self):
        red = Red(nube=httpx.Response(400, json={"error": {"message": "model not found"}}))
        with self.assertLogs("asistente", "WARNING"):
            proveedores.conversar("s", "u", transporte=httpx.MockTransport(red))
        self.assertEqual(len(red.a("nube.prueba")), 1)


class BuscarMejorTests(unittest.TestCase):

    def setUp(self):
        self.raiz = conocimiento.armar(ClienteGrifo("t", "http://api", sede_simulada.api()))

    def codigo(self, elemento):
        nodo = conocimiento.buscar(self.raiz, elemento)
        return nodo and nodo.codigo

    def test_un_tanque_se_encuentra_por_su_combustible(self):
        self.assertEqual(self.codigo("tanque de Premium"), "T-PRE")
        self.assertEqual(self.codigo("el tanque de regular"), "T-REG")
        self.assertEqual(self.codigo("tanque de gasohol premium"), "T-PRE")

    def test_un_combustible_con_dos_tanques_o_sin_tanque_no_se_adivina(self):
        self.assertIsNone(self.codigo("tanque de gasohol"))
        self.assertIsNone(self.codigo("tanque de diésel"))

    def test_la_sede_nombrada_es_la_raiz(self):
        for texto in ("la sede", "estación", "la playa", "toda la sede", "el grifo"):
            self.assertEqual(self.codigo(texto), "E01", texto)

    def test_un_codigo_con_mas_numeros_no_es_otro_codigo(self):
        self.assertIsNone(self.codigo("M-1-1-2"))
        self.assertIsNone(self.codigo("la M-7-1-3"))

    def test_un_tanque_con_nombre_de_palabra_comun_no_se_cuela(self):
        tanques = [sede_simulada.TANQUES[0] | {"codigo": "DE"}]
        raiz = conocimiento.armar(ClienteGrifo("t", "http://api", sede_simulada.api(tanques=tanques, stock=[])))
        self.assertIsNone(conocimiento.buscar(raiz, "de qué color es"))
        self.assertEqual(conocimiento.buscar(raiz, "tanque DE").codigo, "DE")
        self.assertEqual(conocimiento.buscar(raiz, "de").codigo, "DE")

    def test_los_ramales_retirados_no_se_cuentan_en_el_resumen(self):
        ramales = sede_simulada.TANQUES[0]["ramales"][:2] + [sede_simulada.ramal(3, "R-R-3", "T-REG", "Gasohol Regular",
                                                                               activo=False)]
        tanques = [sede_simulada.TANQUES[0] | {"ramales": ramales}, sede_simulada.TANQUES[1]]
        raiz = conocimiento.armar(ClienteGrifo("t", "http://api", sede_simulada.api(tanques=tanques)))
        self.assertIn("Tanque T-REG: Gasohol Regular, 2 ramales", conocimiento.vecindad(raiz)["contiene"])
        self.assertEqual(conocimiento.vecindad(conocimiento.buscar(raiz, "T-REG"))["datos"]["ramales"], 2)

    def test_una_manguera_sin_ramal_no_rompe(self):
        islas = json.loads(json.dumps(sede_simulada.ISLAS))
        del islas[0]["surtidores"][0]["mangueras"][0]["ramalCodigo"]
        raiz = conocimiento.armar(ClienteGrifo("t", "http://api", sede_simulada.api(islas=islas)))
        self.assertEqual(conocimiento.vecindad(conocimiento.buscar(raiz, "M-1-1"))["datos"]["ramal"], "sin ramal")


class TanquesDelMismoCombustibleTests(unittest.TestCase):

    def test_con_dos_tanques_del_mismo_combustible_los_nombra_y_pide_elegir(self):
        otro = sede_simulada.TANQUES[1] | {"id": 7, "codigo": "T-PRE-2", "ramales": []}
        cliente = ClienteGrifo("t", "http://api", sede_simulada.api(tanques=sede_simulada.TANQUES + [otro]))
        r = herramientas.equipamiento(cliente, herramientas.periodo("hoy"), "tanque de Premium")
        self.assertTrue(r.solo_plantilla)
        self.assertEqual(r.plantilla, "Hay 2 tanques de Gasohol Premium: T-PRE y T-PRE-2. Dime el código del que "
                                      "quieres ver.")
        self.assertEqual(r.hechos, {"elemento": "tanque de Premium", "tanques": ["T-PRE", "T-PRE-2"]})

    def test_las_instrucciones_de_redaccion_explican_el_camino(self):
        texto = (modelo.PROMPTS / "redactar.md").read_text(encoding="utf-8")
        self.assertIn("la manguera se conecta a un ramal y el ramal sale de un tanque", texto)


class NumerosEnPalabrasTests(unittest.TestCase):

    def test_un_conteo_escrito_en_palabras_tambien_se_verifica(self):
        hechos = hechos_de("S2-I1")  # 1 manguera; sus reglas hablan de 6, 7 y 12
        self.assertEqual(piezas_no_respaldadas("El surtidor S2-I1 tiene siete mangueras.", hechos), {7})
        self.assertTrue(piezas_no_respaldadas("Admite hasta seis unidades.", hechos))
        isla = hechos_de("isla 1")  # 2 surtidores, 3 mangueras
        self.assertEqual(piezas_no_respaldadas("La isla I-01 tiene dos surtidores y tres mangueras.", isla), set())
        self.assertTrue(piezas_no_respaldadas("La isla I-01 admite nueve surtidores más.", isla))

    def test_un_articulo_no_es_un_numero(self):
        self.assertEqual(piezas_no_respaldadas("Es una posición y tiene un surtidor.", hechos_de("isla 2")), set())
