"""
La consulta «quiebre_de_stock»: cuándo llegará cada tanque a su nivel mínimo. El stock y el mínimo los da la API
(Spring); el consumo esperado, la analítica. La fecha se calcula en código, con Decimal, y nunca la inventa el modelo.
"""
import unittest
from datetime import date, datetime, timedelta
from decimal import Decimal
from unittest.mock import patch

import httpx
from fastapi.testclient import TestClient

from asistente import app as servicio
from asistente import config, herramientas, modelo
from asistente.api_grifo import ClienteGrifo
from asistente.proveedores import Respuesta
from asistente.verificacion import no_respaldados

LIMA = herramientas.LIMA
HOY = datetime.now(LIMA).date()
PERIODO = herramientas.periodo("hoy")


def tanque(id_, codigo, producto, stock, minimo, unidad="GAL", activo=True) -> tuple[dict, dict]:
    return ({"id": id_, "codigo": codigo, "productoNombre": producto, "nivelMinimoGal": minimo, "nivelCriticoGal": 1,
             "capacidadGal": 6000, "activo": activo, "unidad": unidad, "ramales": []},
            {"tanqueId": id_, "tanque": codigo, "producto": producto, "activo": activo, "capacidadGal": 6000,
             "stockGal": stock, "porcentaje": 10, "nivel": "NORMAL", "unidad": unidad})


def pronostico(id_, codigo, diario, *, metodo="arbol", dias=30, error=(7.226, 1.58), hoy=0) -> dict:
    """Como responde la analítica: números JSON (el cliente los lee como Decimal)."""
    diario = float(diario)
    consumo = [] if metodo is None else [{"fecha": (HOY + timedelta(days=i)).isoformat(), "cantidad": diario}
                                         for i in range(dias)]
    return {"tanqueId": id_, "estacionId": 1, "tanque": codigo, "unidad": "GAL", "diasDeHistoria": 0 if metodo is None
            else 180, "metodo": metodo, "promedioDiario": None if metodo is None else diario, "consumo": consumo,
            "consumoDeHoy": hoy,
            "error": None if metodo != "arbol" else {"diasEvaluados": 28, "errorMedio": error[0],
                                                     "errorMedioDelArbol": error[0], "errorMedioDelPromedio": 30,
                                                     "errorPorcentual": error[1]}}


def api(tanques: list[tuple[dict, dict]], pronosticos: list[dict] | Exception | int, rol="DUENO") -> httpx.MockTransport:
    def responder(peticion: httpx.Request) -> httpx.Response:
        ruta = peticion.url.path
        if ruta == "/api/v1/auth/yo":
            return httpx.Response(200, json={"rol": rol})
        if ruta == "/api/v1/tanques":
            return httpx.Response(200, json=[t for t, _ in tanques])
        if ruta == "/api/v1/tanques/stock":
            return httpx.Response(200, json=[s for _, s in tanques])
        if ruta == "/analitica/v1/pronostico/consumo":
            assert peticion.url.host == "analitica.prueba", peticion.url
            assert peticion.url.params.get("dias") == "30"
            if isinstance(pronosticos, Exception):
                raise pronosticos
            if isinstance(pronosticos, int):
                return httpx.Response(pronosticos, json={"detail": "no"})
            return httpx.Response(200, json=pronosticos)
        return httpx.Response(404, json={"detail": "no simulado"})
    return httpx.MockTransport(responder)


REGULAR = tanque(1, "T-REG", "Gasohol Regular", 2500, 1500)
PREMIUM = tanque(2, "T-PRE", "Gasohol Premium", 1000, 1200)    # ya bajo el mínimo
DIESEL = tanque(3, "T-DIE", "Diésel B5 S-50", 7000, 1000)        # le dura más de 30 días
GLP = tanque(4, "T-GLP", "GLP vehicular", 3000, 500)             # sin historia suficiente


class CalculoTests(unittest.TestCase):

    def setUp(self):
        parche = patch.object(config, "ANALITICA_URL", "http://analitica.prueba")
        parche.start()
        self.addCleanup(parche.stop)

    def consultar(self, tanques, pronosticos) -> herramientas.Resultado:
        return herramientas.quiebre_de_stock(ClienteGrifo("t", "http://api", api(tanques, pronosticos)), PERIODO)

    def test_la_fecha_de_quiebre_es_el_primer_dia_en_que_toca_el_minimo(self):
        # 2500 − 1500 = 1000 de margen; a 120.250 por día: tras 8 días quedan 1538, tras 9 quedan 1417.75 → el día 9
        r = self.consultar([REGULAR], [pronostico(1, "T-REG", "120.250")])
        fila = r.hechos["tanques"][0]
        self.assertEqual(fila["estado"], "llega al mínimo")
        self.assertEqual(fila["dias"], 8)
        self.assertEqual(fila["fecha"], (HOY + timedelta(days=8)).strftime("%d/%m"))
        self.assertIn(f"llega a su nivel mínimo en 8 días, el {fila['fecha']}", r.plantilla)
        self.assertEqual(fila["consumo diario"], "120.25 gal")

    def test_si_lo_toca_hoy_o_manana_lo_dice_asi(self):
        hoy = self.consultar([tanque(1, "T-REG", "Gasohol Regular", 1600, 1500)], [pronostico(1, "T-REG", "150")])
        self.assertIn("llega a su nivel mínimo hoy", hoy.plantilla)
        manana = self.consultar([tanque(1, "T-REG", "Gasohol Regular", 1700, 1500)], [pronostico(1, "T-REG", "150")])
        self.assertIn("llega a su nivel mínimo mañana", manana.plantilla)

    def test_un_tanque_ya_bajo_el_minimo(self):
        r = self.consultar([PREMIUM], [pronostico(2, "T-PRE", "50")])
        self.assertEqual(r.hechos["tanques"][0]["estado"], "ya bajo el mínimo")
        self.assertIn("T-PRE (Gasohol Premium) ya está bajo su nivel mínimo: 1,000.00 gal de un mínimo de "
                      "1,200.00 gal", r.plantilla)

    def test_mas_de_30_dias(self):
        r = self.consultar([DIESEL], [pronostico(3, "T-DIE", "100")])
        self.assertEqual(r.hechos["tanques"][0]["estado"], "más de 30 días")
        self.assertIn("no llega a su nivel mínimo en los próximos 30 días", r.plantilla)

    def test_sin_historia_no_hay_numero(self):
        r = self.consultar([GLP], [pronostico(4, "T-GLP", "0", metodo=None)])
        self.assertEqual(r.hechos["tanques"][0]["estado"], "sin datos suficientes")
        self.assertIn("aún no tiene historia suficiente para pronosticar", r.plantilla)
        self.assertNotIn("dias", r.hechos["tanques"][0])

    def test_un_tanque_sin_fila_de_pronostico_tampoco(self):
        r = self.consultar([GLP], [])
        self.assertEqual(r.hechos["tanques"][0]["estado"], "sin datos suficientes")

    def test_dice_el_metodo_y_su_error(self):
        arbol = self.consultar([REGULAR], [pronostico(1, "T-REG", "120.250")]).plantilla
        self.assertIn("árboles de decisión; en los últimos 28 días se equivocó en 7.23 gal por día (1.58 %)", arbol)
        promedio = self.consultar([REGULAR], [pronostico(1, "T-REG", "120.250", metodo="promedio")]).plantilla
        self.assertIn("promedio de los mismos días de la semana; aún sin error medido", promedio)

    def test_ordena_por_urgencia(self):
        r = self.consultar([DIESEL, GLP, REGULAR, PREMIUM],
                           [pronostico(3, "T-DIE", "100"), pronostico(4, "T-GLP", "0", metodo=None),
                            pronostico(1, "T-REG", "120.250"), pronostico(2, "T-PRE", "50")])
        self.assertEqual([t["tanque"] for t in r.hechos["tanques"]], ["T-PRE", "T-REG", "T-DIE", "T-GLP"])

    def test_nunca_redacta_el_modelo(self):
        # Ni con un tanque: «en 5 días» pasaría la verificación por el 5 de la fecha 05/12.
        for tanques, pronosticos in (([REGULAR, DIESEL], [pronostico(1, "T-REG", "120.250"), pronostico(3, "T-DIE", "100")]),
                                     ([REGULAR], [pronostico(1, "T-REG", "120.250")])):
            self.assertTrue(self.consultar(tanques, pronosticos).solo_plantilla)

    def test_lo_ya_vendido_hoy_no_se_descuenta_dos_veces(self):
        # Stock 1600 (ya descontó los 140 vendidos hoy), mínimo 1500, 150 por día: hoy faltan 10 → toca el mínimo mañana.
        r = self.consultar([tanque(1, "T-REG", "Gasohol Regular", 1600, 1500)], [pronostico(1, "T-REG", "150", hoy=140)])
        self.assertIn("llega a su nivel mínimo mañana", r.plantilla)
        sin_ventas_hoy = self.consultar([tanque(1, "T-REG", "Gasohol Regular", 1600, 1500)],
                                        [pronostico(1, "T-REG", "150", hoy=0)])
        self.assertIn("llega a su nivel mínimo hoy", sin_ventas_hoy.plantilla)
        mas_de_lo_pronosticado = self.consultar([tanque(1, "T-REG", "Gasohol Regular", 1600, 1500)],
                                                [pronostico(1, "T-REG", "150", hoy=400)])
        self.assertIn("llega a su nivel mínimo mañana", mas_de_lo_pronosticado.plantilla)

    def test_un_consumo_pronosticado_en_cero(self):
        r = self.consultar([REGULAR], [pronostico(1, "T-REG", "0", metodo="promedio")])
        self.assertEqual(r.hechos["tanques"][0]["estado"], "más de 30 días")

    def test_un_stock_igual_al_minimo_ya_esta_bajo(self):
        r = self.consultar([tanque(1, "T-REG", "Gasohol Regular", 1500, 1500)], [pronostico(1, "T-REG", "10")])
        self.assertEqual(r.hechos["tanques"][0]["estado"], "ya bajo el mínimo")

    def test_un_pronostico_mas_corto_no_se_anuncia_como_30_dias(self):
        r = self.consultar([DIESEL], [pronostico(3, "T-DIE", "100", dias=5)])
        self.assertEqual(r.hechos["tanques"][0]["estado"], "más de 5 días")
        self.assertIn("no llega a su nivel mínimo en los próximos 5 días", r.plantilla)

    def test_un_tanque_inactivo_no_aparece(self):
        r = self.consultar([REGULAR, tanque(9, "T-VIEJO", "Gasohol Regular", 0, 100, activo=False)],
                           [pronostico(1, "T-REG", "120.250")])
        self.assertEqual([t["tanque"] for t in r.hechos["tanques"]], ["T-REG"])

    def test_la_plantilla_solo_trae_cifras_de_los_hechos(self):
        r = self.consultar([DIESEL, GLP, REGULAR, PREMIUM],
                           [pronostico(3, "T-DIE", "100"), pronostico(4, "T-GLP", "0", metodo=None),
                            pronostico(1, "T-REG", "120.250"), pronostico(2, "T-PRE", "50")])
        self.assertEqual(no_respaldados(r.plantilla, r.hechos), set())

    def test_es_una_estimacion_y_lo_dice(self):
        r = self.consultar([REGULAR], [pronostico(1, "T-REG", "120.250")])
        self.assertTrue(r.plantilla.startswith("Pronóstico (una estimación, no una certeza):"))

    def test_sin_analitica_configurada_no_disponible(self):
        with patch.object(config, "ANALITICA_URL", ""):
            r = self.consultar([REGULAR], [pronostico(1, "T-REG", "120.250")])
        self.assertEqual((r.plantilla, r.solo_plantilla), ("El pronóstico no está disponible ahora.", True))

    def test_con_la_analitica_caida_no_disponible(self):
        for falla in (httpx.ConnectError("sin red"), 500, 503, 404):
            r = self.consultar([REGULAR], falla)
            self.assertEqual(r.plantilla, "El pronóstico no está disponible ahora.", falla)

    def test_un_403_de_la_analitica_no_es_servicio_caido(self):
        from asistente.api_grifo import ErrorApi
        with self.assertRaises(ErrorApi):
            self.consultar([REGULAR], 403)


class ServicioTests(unittest.TestCase):

    def setUp(self):
        self.cliente = TestClient(servicio.app)
        original = ClienteGrifo.__init__
        transporte = api([REGULAR], [pronostico(1, "T-REG", "120.250")])
        for parche in (patch.object(ClienteGrifo, "__init__", lambda s, token, base=None, transporte_=None:
                                    original(s, token, base if base and "analitica" in base else "http://api",
                                             transporte)),
                       patch.object(config, "ANALITICA_URL", "http://analitica.prueba")):
            parche.start()
            self.addCleanup(parche.stop)

    def preguntar(self, texto):
        return self.cliente.post("/api/v1/asistente/preguntar", json={"pregunta": texto},
                                 headers={"Authorization": "Bearer t"}).json()

    @patch.object(modelo, "elegir", return_value={"herramienta": "quiebre_de_stock", "periodo": "hoy", "fecha": None,
                                                  "comprobante": None, "elemento": None, "por": "modelo"})
    def test_el_servicio_responde_el_quiebre_sin_redactar(self, _):
        with patch.object(modelo, "redactar", side_effect=AssertionError("no debe redactar")):
            r = self.preguntar("¿cuándo se acaba el Regular?")
        self.assertEqual((r["herramienta"], r["origen"]), ("quiebre_de_stock", "plantilla"))

    @patch.object(modelo, "elegir", return_value={"herramienta": "quiebre_de_stock", "periodo": "hoy", "fecha": None,
                                                  "comprobante": None, "elemento": None, "por": "modelo"})
    def test_unos_dias_inventados_se_descartan(self, _):
        with patch.object(modelo, "redactar", return_value=Respuesta("Se acaba en 3 días.", "prueba")):
            r = self.preguntar("¿cuándo se acaba el Regular?")
        self.assertEqual(r["origen"], "plantilla")
        self.assertIn("en 8 días", r["respuesta"])


class ElegirTests(unittest.TestCase):

    def test_por_palabras(self):
        for pregunta in ("¿Cuándo se acaba el Regular?", "¿cuando se va a acabar el diésel?",
                         "¿Cuándo debo pedir combustible?", "¿Cuántos días me dura el Premium?",
                         "¿Me voy a quedar sin GLP esta semana?", "pronóstico de consumo de los tanques",
                         "¿cuándo tengo que pedir una cisterna?", "¿hay riesgo de quiebre de stock?"):
            for rol in ("DUENO", "ADMIN"):
                self.assertEqual(modelo.elegir_por_palabras(pregunta, rol)["herramienta"], "quiebre_de_stock", pregunta)

    def test_sin_combustible_ni_tanque_no_es_un_quiebre(self):
        casos = {"¿Cuándo se acaba el certificado digital?": "envios_sunat",
                 "¿cuándo se acaba el plazo para enviar la B001-123 a SUNAT?": "envios_sunat",
                 "¿cuántos días le queda a la boleta B001-45 para enviarse?": "envios_sunat",
                 "¿cuándo acaba el turno de Pedro?": "fuera_de_alcance"}
        for pregunta, esperada in casos.items():
            self.assertEqual(modelo.elegir_por_palabras(pregunta)["herramienta"], esperada, pregunta)
        # «quedar» ya caía en «tanques» por «queda» antes de esta consulta; lo que importa es que no sea un pronóstico
        self.assertNotEqual(modelo.elegir_por_palabras("¿me voy a quedar sin cambio en caja?")["herramienta"],
                            "quiebre_de_stock")
        self.assertEqual(modelo.elegir_por_palabras("¿se va a acabar el horario de Ana hoy?", "ADMIN")["herramienta"],
                         "horario")
        self.assertEqual(modelo.elegir_por_palabras("¿cuándo se acaba la quincena?", "ADMIN")["herramienta"],
                         "asistencia")
        self.assertNotEqual(modelo.elegir_por_palabras("¿cuándo se acabó el Premium la última vez?")["herramienta"],
                            "quiebre_de_stock")

    def test_lo_de_antes_no_cambia(self):
        self.assertEqual(modelo.elegir_por_palabras("¿cuánto queda en los tanques?")["herramienta"], "tanques")
        self.assertEqual(modelo.elegir_por_palabras("¿cuál es el pronóstico de precios?")["herramienta"], "precios")
        self.assertEqual(modelo.elegir_por_palabras("¿va a subir la próxima lista de Petroperú?")["herramienta"],
                         "precios")

    def test_esta_en_el_esquema_y_en_las_instrucciones(self):
        for rol in ("DUENO", "ADMIN"):
            self.assertIn("quiebre_de_stock", modelo.esquema_de_eleccion(rol)["properties"]["herramienta"]["enum"])
        self.assertIn('"quiebre_de_stock"', (modelo.PROMPTS / "elegir.md").read_text(encoding="utf-8"))
