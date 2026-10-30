"""
El servicio completo con la API y el modelo simulados (sin red): una cifra que no está en los datos
nunca llega al dueño, el operador no usa el asistente y sin modelo igual se responde con datos.
"""
import json
import unittest
from decimal import Decimal
from unittest.mock import patch

import httpx
from fastapi.testclient import TestClient

from asistente import app as servicio
from asistente import modelo
from asistente.api_grifo import ClienteGrifo
from asistente.verificacion import no_respaldados

REPORTE = {"ventas": {"total": 1250.5, "cantidad": 12, "anuladas": 1, "porMedioDePago": {"EFECTIVO": 1000.5, "TARJETA": 250}},
           "comparacion": {"variacionTotal": 8.4, "periodoAnterior": "2026-10-22"},
           "combustible": {"volumenes": [{"unidad": "GAL", "cantidad": 75.8}],
                           "porProducto": [{"nombre": "Regular", "galones": 75.8, "importe": 1250.5, "unidad": "GAL"}]},
           "operadores": [{"nombre": "Rosa Quispe", "total": 1250.5}]}


def api_simulada(rol: str = "DUENO") -> httpx.MockTransport:
    def responder(peticion: httpx.Request) -> httpx.Response:
        if peticion.url.path == "/api/v1/auth/yo":
            return httpx.Response(200, json={"rol": rol})
        if peticion.url.path.startswith("/api/v1/reportes/"):
            return httpx.Response(200, json=REPORTE)
        return httpx.Response(404, json={"detail": "no simulado"})
    return httpx.MockTransport(responder)


class AsistenteTests(unittest.TestCase):

    def setUp(self):
        self.cliente = TestClient(servicio.app)
        original = ClienteGrifo.__init__
        transporte = self.transporte = api_simulada()
        self.parche = patch.object(ClienteGrifo, "__init__", lambda s, token, base=None, transporte_=None:
                                   original(s, token, "http://api", transporte))
        self.parche.start()
        self.addCleanup(self.parche.stop)

    def preguntar(self, texto: str):
        return self.cliente.post("/api/v1/asistente/preguntar", json={"pregunta": texto},
                                 headers={"Authorization": "Bearer t"})

    @patch.object(modelo, "redactar", return_value="Hoy se vendió S/ 1,250.50 en 12 ventas, 8.40 % más que el 2026-10-22.")
    @patch.object(modelo, "elegir", return_value={"herramienta": "ventas", "periodo": "hoy", "fecha": None, "por": "modelo"})
    def test_una_redaccion_con_cifras_reales_se_entrega(self, *_):
        r = self.preguntar("¿cuánto vendí hoy?").json()
        self.assertEqual(r["origen"], "modelo")
        self.assertIn("S/ 1,250.50", r["respuesta"])

    @patch.object(modelo, "redactar", return_value="Hoy se vendió S/ 1,900.00, un récord.")
    @patch.object(modelo, "elegir", return_value={"herramienta": "ventas", "periodo": "hoy", "fecha": None, "por": "modelo"})
    def test_una_cifra_inventada_se_descarta_y_se_usa_la_plantilla(self, *_):
        r = self.preguntar("¿cuánto vendí hoy?").json()
        self.assertEqual(r["origen"], "plantilla")
        self.assertNotIn("1,900", r["respuesta"])
        self.assertIn("S/ 1,250.50 en 12 ventas", r["respuesta"])

    @patch.object(modelo, "redactar", side_effect=modelo.ModeloNoDisponible("apagado"))
    @patch.object(modelo, "_chat", side_effect=modelo.ModeloNoDisponible("apagado"))
    def test_sin_modelo_se_responde_igual_con_los_datos(self, *_):
        r = self.preguntar("¿cuánto se vendió hoy?").json()
        self.assertEqual((r["origen"], r["herramienta"], r["eleccion"]), ("plantilla", "ventas", "palabras"))
        self.assertIn("Rosa Quispe", r["respuesta"])

    def test_el_operador_no_usa_el_asistente(self):
        self.transporte.handler = api_simulada("OPERADOR").handler
        self.assertEqual(self.preguntar("¿cuánto vendí?").status_code, 403)

    def test_sin_token_no_responde(self):
        self.assertEqual(self.cliente.post("/api/v1/asistente/preguntar", json={"pregunta": "hola"}).status_code, 401)


class VerificacionTests(unittest.TestCase):

    def test_detecta_solo_las_cifras_sin_respaldo(self):
        hechos = {"total": "S/ 1,250.50", "ventas": 12, "volumen": "75.80 gal"}
        self.assertEqual(no_respaldados("S/ 1,250.50 en 12 ventas y 75.8 gal", hechos), set())
        self.assertEqual(no_respaldados("S/ 1,300.00 en 12 ventas", hechos), {Decimal("1300")})
        self.assertEqual(no_respaldados("Las ventas del 23 de octubre", hechos, "¿y el 23?"), set())

    def test_una_duracion_se_verifica_entera(self):
        hechos = {"horas_extra": "1 h 35 min", "faltas": 3, "dias": 10}
        self.assertEqual(no_respaldados("Tiene 1 h 35 min de horas extra y 3 faltas", hechos), set())
        self.assertEqual(no_respaldados("Tiene 3 h 10 min de horas extra", hechos), {Decimal("190")})

    def test_una_duracion_en_palabras_tambien_se_verifica(self):
        hechos = {"horas_extra": "1 h 35 min", "trabajadas": "8 h 0 min", "faltas": 12, "dias": 8}
        self.assertEqual(no_respaldados("Trabajó 8 horas y tiene 1 hora y 35 minutos extra", hechos), set())
        self.assertEqual(no_respaldados("Trabajó 8 horas y 12 minutos", hechos), {Decimal("492")})
        self.assertEqual(no_respaldados("Llegó 12 minutos tarde", hechos), {Decimal("12")})
        self.assertEqual(no_respaldados("Tiene 95 minutos extra", hechos), set())

    def test_el_esquema_de_eleccion_es_json_valido(self):
        json.dumps(modelo.ESQUEMA_ELECCION)
        self.assertEqual(modelo.elegir_por_palabras("¿hubo robo de combustible ayer?")["herramienta"], "merma")
        self.assertEqual(modelo.elegir_por_palabras("¿cuánto queda en el tanque?")["herramienta"], "tanques")


if __name__ == "__main__":
    unittest.main()
