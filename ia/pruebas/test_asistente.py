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
from asistente.proveedores import Respuesta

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

    @patch.object(modelo, "redactar", return_value=Respuesta("Hoy se vendió S/ 1,250.50 en 12 ventas, 8.40 % más que el 2026-10-22.", "prueba"))
    @patch.object(modelo, "elegir", return_value={"herramienta": "ventas", "periodo": "hoy", "fecha": None, "por": "modelo"})
    def test_una_redaccion_con_cifras_reales_se_entrega(self, *_):
        r = self.preguntar("¿cuánto vendí hoy?").json()
        self.assertEqual(r["origen"], "modelo")
        self.assertIn("S/ 1,250.50", r["respuesta"])

    @patch.object(modelo, "redactar", return_value=Respuesta("Hoy se vendió S/ 1,900.00, un récord.", "prueba"))
    @patch.object(modelo, "elegir", return_value={"herramienta": "ventas", "periodo": "hoy", "fecha": None, "por": "modelo"})
    def test_una_cifra_inventada_se_descarta_y_se_usa_la_plantilla(self, *_):
        r = self.preguntar("¿cuánto vendí hoy?").json()
        self.assertEqual(r["origen"], "plantilla")
        self.assertNotIn("1,900", r["respuesta"])
        self.assertIn("S/ 1,250.50 en 12 ventas", r["respuesta"])

    @patch.object(modelo, "redactar", return_value=Respuesta("Hoy se vendió S/ 1,250.50 en 12 ventas.", "gpt-prueba"))
    @patch.object(modelo, "elegir", return_value={"herramienta": "ventas", "periodo": "hoy", "fecha": None, "por": "modelo"})
    def test_la_respuesta_dice_que_modelo_la_redacto(self, *_):
        r = self.preguntar("¿cuánto vendí hoy?").json()
        self.assertEqual((r["origen"], r["modelo"]), ("modelo", "gpt-prueba"))

    @patch.object(modelo, "redactar", return_value=Respuesta("Hoy se vendió S/ 1,900.00, un récord.", "gpt-prueba"))
    @patch.object(modelo, "elegir", return_value={"herramienta": "ventas", "periodo": "hoy", "fecha": None, "por": "modelo"})
    def test_una_plantilla_no_nombra_modelo(self, *_):
        r = self.preguntar("¿cuánto vendí hoy?").json()
        self.assertEqual((r["origen"], r["modelo"]), ("plantilla", None))

    @patch.object(modelo, "elegir", return_value={"herramienta": "fuera_de_alcance", "periodo": "hoy", "fecha": None, "por": "modelo"})
    def test_fuera_de_alcance_tampoco_nombra_modelo(self, *_):
        self.assertIsNone(self.preguntar("¿va a llover?").json()["modelo"])

    def test_salud_informa_principal_y_respaldo(self):
        with patch.object(servicio.proveedores, "descripcion", return_value={"principal": "grande", "respaldo": "local"}):
            r = self.cliente.get("/api/v1/asistente/salud").json()
        self.assertEqual(r, {"estado": "OK", "modelo": "grande", "respaldo": "local"})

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


class EnElCentroTests(unittest.TestCase):
    """En el centro (IA_SEDES) el dueño dice de qué sede pregunta y el asistente consulta la API de esa sede."""

    def setUp(self):
        self.cliente = TestClient(servicio.app)
        self.bases = []
        original = ClienteGrifo.__init__
        transporte = api_simulada()

        def crear(s, token, base=None, transporte_=None):
            self.bases.append(base)
            original(s, token, base or "http://api", transporte)

        for parche in (patch.object(ClienteGrifo, "__init__", crear),
                       patch.object(servicio.config, "SEDES", {"E01": "http://api-demo:8081", "E02": "http://api-e02:8081"}),
                       patch.object(modelo, "_chat", side_effect=modelo.ModeloNoDisponible("apagado"))):
            parche.start()
            self.addCleanup(parche.stop)

    def preguntar(self, cuerpo: dict):
        return self.cliente.post("/api/v1/asistente/preguntar", json=cuerpo, headers={"Authorization": "Bearer t"})

    def test_la_pregunta_va_a_la_api_de_la_sede_elegida(self):
        r = self.preguntar({"pregunta": "¿cuánto se vendió hoy?", "sede": "e02"})
        self.assertEqual(r.status_code, 200)
        self.assertEqual(self.bases, ["http://api-e02:8081"])
        self.assertEqual(r.json()["sede"], "E02")

    def test_una_sede_que_no_existe_se_rechaza(self):
        r = self.preguntar({"pregunta": "¿cuánto se vendió hoy?", "sede": "E09"})
        self.assertEqual(r.status_code, 422)
        self.assertNotIn("E01", r.json()["detail"])   # antes de validar el token no se listan las sedes
        self.assertEqual(self.bases, [])

    def test_la_sede_tambien_se_puede_decir_dentro_de_la_pregunta(self):
        # la app del dueño no tiene (todavía) un selector de sede: basta con nombrarla
        r = self.preguntar({"pregunta": "¿cuánto se vendió hoy en e02?"})
        self.assertEqual(r.status_code, 200)
        self.assertEqual(self.bases, ["http://api-e02:8081"])
        self.assertEqual(r.json()["sede"], "E02")

    def test_una_palabra_con_tilde_no_se_parte_en_un_codigo_de_sede(self):
        # «está» contiene EST y «galón», GAL: no son la sede
        with patch.object(servicio.config, "SEDES", {"EST": "http://api-est:8081", "GAL": "http://api-gal:8081"}):
            r = self.preguntar({"pregunta": "¿cómo está el galón hoy?"})
        self.assertEqual(r.json()["eleccion"], "sede")
        self.assertEqual(self.bases, [])

    def test_sin_decir_la_sede_o_nombrando_dos_responde_pidiendo_una_sin_consultar_nada(self):
        for pregunta in ("¿cuánto se vendió hoy?", "compara E01 con E02", "¿y en la sede E010?"):
            r = self.preguntar({"pregunta": pregunta})
            self.assertEqual(r.status_code, 200, pregunta)
            self.assertEqual((r.json()["origen"], r.json()["datos"]), ("plantilla", None))
            self.assertIn("sede", r.json()["respuesta"])
            self.assertNotIn("E02", r.json()["respuesta"].replace(pregunta, ""))
        self.assertEqual(self.bases, [])

    def test_el_asistente_del_centro_es_solo_del_dueno(self):
        with patch.object(ClienteGrifo, "get", return_value={"rol": "ADMIN"}):
            self.assertEqual(self.preguntar({"pregunta": "¿cuánto se vendió hoy?", "sede": "E01"}).status_code, 403)

    def test_en_una_sede_el_campo_sede_no_cambia_a_donde_se_pregunta(self):
        with patch.object(servicio.config, "SEDES", {}):
            r = self.preguntar({"pregunta": "¿cuánto se vendió hoy?", "sede": "E02"})
        self.assertEqual(r.status_code, 200)
        self.assertEqual(self.bases, [None])
        self.assertNotIn("sede", r.json())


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
