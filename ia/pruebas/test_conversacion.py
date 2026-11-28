"""
La conversación (docs/v2/backend.md 4.12): el asistente saluda por el nombre y conversa, pero una respuesta de
conversación nunca lleva una cifra ni afirma nada del grifo, porque en ese turno no se consultó ningún dato.
"""
import unittest
from datetime import datetime
from unittest.mock import patch

import httpx
from fastapi.testclient import TestClient

from asistente import app as servicio
from asistente import conversacion, modelo
from asistente.api_grifo import ClienteGrifo
from asistente.proveedores import ModeloNoDisponible, Respuesta

MANANA = datetime(2026, 11, 27, 9, 30)
NOCHE = datetime(2026, 11, 27, 21, 0)


class NombreTests(unittest.TestCase):

    def test_toma_el_primer_nombre(self):
        self.assertEqual(conversacion.primer_nombre({"nombre": "manuel vega", "username": "mvega"}), "Manuel")

    def test_sin_nombre_no_hay_nombre(self):
        for yo in ({}, {"nombre": None}, {"nombre": "  "}):
            self.assertIsNone(conversacion.primer_nombre(yo))

    def test_el_usuario_no_es_un_nombre(self):
        self.assertIsNone(conversacion.primer_nombre({"nombre": "testmanuel", "username": "testmanuel"}))
        self.assertIsNone(conversacion.primer_nombre({"nombre": "carga.01", "username": "otro"}))


class TipoTests(unittest.TestCase):

    def test_reconoce_cada_tipo(self):
        casos = {"hola": "saludo", "Buenos días": "saludo", "hola, ¿cómo estás?": "saludo", "¡Gracias!": "gracias",
                 "muchas gracias por la ayuda": "gracias", "chau": "despedida", "hasta mañana": "despedida",
                 "¿qué puedes hacer?": "ayuda", "¿en qué me puedes ayudar?": "ayuda", "¿quién eres?": "ayuda"}
        for texto, tipo in casos.items():
            self.assertEqual(conversacion.tipo_de(texto), tipo, texto)

    def test_lo_demas_no_es_conversacion(self):
        for texto in ("¿va a llover?", "cuéntame un chiste", "mi vuelo es el i-94"):
            self.assertIsNone(conversacion.tipo_de(texto), texto)


class PlantillaTests(unittest.TestCase):

    def test_saluda_por_el_nombre_y_segun_la_hora(self):
        texto = conversacion.plantilla("saludo", "Manuel", "ADMIN", MANANA)
        self.assertIn("Manuel", texto)
        self.assertIn("buenos días", texto.lower())
        self.assertIn("personal", texto)
        self.assertIn("buenas noches", conversacion.plantilla("saludo", None, "DUENO", NOCHE).lower())

    def test_al_dueno_no_le_ofrece_el_personal(self):
        self.assertNotIn("personal", conversacion.plantilla("ayuda", "Ana", "DUENO", MANANA))

    def test_ninguna_plantilla_lleva_cifras(self):
        for tipo in ("saludo", "gracias", "despedida", "ayuda", None):
            for nombre in ("Manuel", None):
                for rol in ("DUENO", "ADMIN"):
                    self.assertTrue(conversacion.sin_cifras(conversacion.plantilla(tipo, nombre, rol, MANANA)))
                    self.assertTrue(conversacion.sin_cifras(conversacion.fuera_de_alcance(nombre, rol)))

    def test_fuera_de_alcance_nombra_a_la_persona(self):
        self.assertIn("Manuel", conversacion.fuera_de_alcance("Manuel", "ADMIN"))


class SinCifrasTests(unittest.TestCase):

    def test_un_saludo_pasa(self):
        self.assertTrue(conversacion.sin_cifras("Hola, Manuel, qué gusto saludarte. ¿En qué te ayudo? Es un placer."))

    def test_una_cifra_no_pasa(self):
        for texto in ("Hola, llevas 12 ventas hoy.", "Hola, llevas doce ventas.", "Ya vendiste S/ 1,250.50",
                      "Vas por el veinte por ciento", "Hay tres tanques bajos", "Subió 8 %", "Son las 9:30"):
            self.assertFalse(conversacion.sin_cifras(texto), texto)

    def test_una_afirmacion_sobre_el_grifo_no_pasa(self):
        for texto in ("Hola, Manuel. Todo está en orden en la estación.", "Las ventas van muy bien hoy.",
                      "Los tanques están llenos, tranquilo."):
            self.assertFalse(conversacion.sin_afirmaciones(texto), texto)
        self.assertTrue(conversacion.sin_afirmaciones("Hola, Manuel, ¿cómo estás? ¿En qué te ayudo hoy?"))


class EleccionPorPalabrasTests(unittest.TestCase):

    def test_un_saludo_solo_es_conversacion(self):
        for rol in ("DUENO", "ADMIN"):
            self.assertEqual(modelo.elegir_por_palabras("hola", rol)["herramienta"], "conversacion")
            self.assertEqual(modelo.elegir_por_palabras("muchas gracias", rol)["herramienta"], "conversacion")

    def test_un_saludo_con_pregunta_es_la_consulta(self):
        self.assertEqual(modelo.elegir_por_palabras("hola, ¿cuánto se vendió hoy?")["herramienta"], "ventas")
        self.assertEqual(modelo.elegir_por_palabras("buenos días, ¿cómo va el stock?")["herramienta"], "tanques")

    def test_lo_ajeno_sigue_fuera_de_alcance(self):
        self.assertEqual(modelo.elegir_por_palabras("¿va a llover?")["herramienta"], "fuera_de_alcance")

    def test_el_esquema_admite_la_conversacion(self):
        for rol in ("DUENO", "ADMIN"):
            self.assertIn("conversacion", modelo.esquema_de_eleccion(rol)["properties"]["herramienta"]["enum"])


def api(yo: dict) -> httpx.MockTransport:
    def responder(peticion: httpx.Request) -> httpx.Response:
        if peticion.url.path == "/api/v1/auth/yo":
            return httpx.Response(200, json=yo)
        return httpx.Response(404, json={"detail": "no simulado"})
    return httpx.MockTransport(responder)


CONVERSA = {"herramienta": "conversacion", "periodo": "hoy", "fecha": None, "por": "modelo"}


class ServicioTests(unittest.TestCase):

    def con(self, yo: dict):
        original = ClienteGrifo.__init__
        transporte = api(yo)
        parche = patch.object(ClienteGrifo, "__init__", lambda s, token, base=None, transporte_=None:
                              original(s, token, "http://api", transporte))
        parche.start()
        self.addCleanup(parche.stop)
        return TestClient(servicio.app)

    def preguntar(self, cliente, texto: str) -> dict:
        r = cliente.post("/api/v1/asistente/preguntar", json={"pregunta": texto}, headers={"Authorization": "Bearer t"})
        self.assertEqual(r.status_code, 200, r.text)
        return r.json()

    @patch.object(modelo, "conversar", return_value=Respuesta("¡Hola, Manuel! Qué gusto. ¿En qué te ayudo hoy?", "prueba"))
    @patch.object(modelo, "elegir", return_value=CONVERSA)
    def test_un_saludo_lo_redacta_el_modelo(self, _, conversar):
        r = self.preguntar(self.con({"rol": "ADMIN", "nombre": "Manuel Vega", "username": "mvega"}), "hola")
        self.assertEqual((r["herramienta"], r["origen"], r["modelo"]), ("conversacion", "modelo", "prueba"))
        self.assertEqual(r["respuesta"], "¡Hola, Manuel! Qué gusto. ¿En qué te ayudo hoy?")
        self.assertIsNone(r["datos"])
        self.assertEqual(conversar.call_args.args[1], "Manuel")

    @patch.object(modelo, "conversar", return_value=Respuesta("Hola, Manuel. Hoy llevas 12 ventas, vas muy bien.", "prueba"))
    @patch.object(modelo, "elegir", return_value=CONVERSA)
    def test_un_saludo_con_una_cifra_se_descarta(self, *_):
        r = self.preguntar(self.con({"rol": "ADMIN", "nombre": "Manuel Vega", "username": "mvega"}), "hola")
        self.assertEqual(r["origen"], "plantilla")
        self.assertIsNone(r["modelo"])
        self.assertNotIn("12", r["respuesta"])
        self.assertIn("Manuel", r["respuesta"])

    @patch.object(modelo, "conversar", return_value=Respuesta("Hola, Manuel. Todo está en orden en la estación.", "prueba"))
    @patch.object(modelo, "elegir", return_value=CONVERSA)
    def test_un_saludo_que_afirma_algo_del_grifo_se_descarta(self, *_):
        r = self.preguntar(self.con({"rol": "ADMIN", "nombre": "Manuel Vega", "username": "mvega"}), "hola")
        self.assertEqual(r["origen"], "plantilla")
        self.assertNotIn("en orden", r["respuesta"])

    @patch.object(modelo, "conversar", side_effect=ModeloNoDisponible("sin modelo"))
    @patch.object(modelo, "elegir", return_value=CONVERSA)
    def test_sin_modelo_saluda_con_la_plantilla(self, *_):
        r = self.preguntar(self.con({"rol": "DUENO", "nombre": "Ana Torres", "username": "ana"}), "gracias")
        self.assertEqual(r["origen"], "plantilla")
        self.assertIn("Ana", r["respuesta"])

    @patch.object(modelo, "conversar", side_effect=ModeloNoDisponible("sin modelo"))
    @patch.object(modelo, "elegir", return_value=CONVERSA)
    def test_sin_nombre_saluda_igual(self, *_):
        r = self.preguntar(self.con({"rol": "ADMIN", "nombre": "testmanuel", "username": "testmanuel"}), "hola")
        self.assertNotIn("Testmanuel", r["respuesta"])
        self.assertNotIn("testmanuel", r["respuesta"])
        self.assertIn("¿", r["respuesta"])

    @patch.object(modelo, "elegir", return_value={"herramienta": "fuera_de_alcance", "periodo": "hoy", "fecha": None,
                                                  "por": "modelo"})
    def test_fuera_de_alcance_es_amable_y_por_el_nombre(self, _):
        r = self.preguntar(self.con({"rol": "ADMIN", "nombre": "Manuel Vega", "username": "mvega"}), "¿va a llover?")
        self.assertEqual((r["herramienta"], r["origen"]), ("fuera_de_alcance", "plantilla"))
        self.assertIn("Manuel", r["respuesta"])
        self.assertIn("personal", r["respuesta"])

    @patch.object(modelo, "conversar", side_effect=ModeloNoDisponible("sin modelo"))
    @patch.object(modelo, "elegir", return_value=CONVERSA)
    def test_el_operador_sigue_sin_entrar(self, *_):
        cliente = self.con({"rol": "OPERADOR", "nombre": "Rosa Quispe", "username": "rosa"})
        r = cliente.post("/api/v1/asistente/preguntar", json={"pregunta": "hola"}, headers={"Authorization": "Bearer t"})
        self.assertEqual(r.status_code, 403)


class RedaccionConNombreTests(unittest.TestCase):

    @patch.object(modelo, "_chat", return_value=Respuesta("texto", "prueba"))
    def test_el_nombre_viaja_a_la_redaccion_y_nada_mas(self, chat):
        modelo.redactar("¿cuánto vendí?", {"total": "S/ 10.00"}, "Manuel")
        usuario = chat.call_args.args[1]
        self.assertIn("NOMBRE: Manuel", usuario)
        self.assertIn("S/ 10.00", usuario)

    @patch.object(modelo, "_chat", return_value=Respuesta("texto", "prueba"))
    def test_sin_nombre_el_mensaje_es_el_de_siempre(self, chat):
        modelo.redactar("¿cuánto vendí?", {"total": "S/ 10.00"})
        self.assertTrue(chat.call_args.args[1].startswith("PREGUNTA: ¿cuánto vendí?"))

    @patch.object(modelo, "_chat", return_value=Respuesta("Hola", "prueba"))
    def test_conversar_no_envia_ningun_dato(self, chat):
        modelo.conversar("hola", "Manuel", "ADMIN", MANANA)
        sistema, usuario = chat.call_args.args[:2]
        self.assertIn("MENSAJE: hola", usuario)
        self.assertIn("NOMBRE: Manuel", usuario)
        self.assertNotIn("DATOS", usuario)
        self.assertIn("cifra", sistema)


if __name__ == "__main__":
    unittest.main()
