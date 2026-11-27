"""
A qué modelo se le habla: sin nube configurada, Ollama como siempre; con nube, la nube primero y Ollama de respaldo.
Todo con transporte simulado: ninguna prueba sale a la red.
"""
import json
import unittest
from unittest.mock import patch

import httpx

from asistente import config, proveedores

NUBE = "https://nube.prueba/openai/v1"
CLAVE = "clave-secreta-de-prueba-123"
ESQUEMA = {"type": "object", "properties": {"herramienta": {"type": "string"}}, "required": ["herramienta"]}


def de_ollama(texto: str = "hola local") -> httpx.Response:
    return httpx.Response(200, json={"message": {"content": texto}})


def de_nube(texto: str = "hola nube") -> httpx.Response:
    return httpx.Response(200, json={"choices": [{"message": {"content": texto}}]})


class Red:
    """Transporte simulado: anota cada petición y responde según el host."""

    def __init__(self, nube=None, ollama=None):
        self.nube = nube if nube is not None else de_nube()
        self.ollama = ollama if ollama is not None else de_ollama()
        self.peticiones: list[httpx.Request] = []

    def __call__(self, peticion: httpx.Request) -> httpx.Response:
        self.peticiones.append(peticion)
        respuesta = self.nube if peticion.url.host == "nube.prueba" else self.ollama
        if isinstance(respuesta, list):
            respuesta = respuesta.pop(0)
        if isinstance(respuesta, Exception):
            raise respuesta
        return respuesta

    def a(self, host: str) -> list[httpx.Request]:
        return [p for p in self.peticiones if p.url.host == host]


class ProveedoresTests(unittest.TestCase):

    def configurar(self, con_nube: bool):
        valores = {"NUBE_URL": NUBE if con_nube else "", "NUBE_CLAVE": CLAVE if con_nube else "",
                   "NUBE_MODELO": "modelo-grande" if con_nube else "", "NUBE_TIEMPO": 5.0,
                   "NUBE_PAUSA": 60.0, "OLLAMA_URL": "http://ollama.prueba:11434", "MODELO": "qwen3.5:9b"}
        proveedores.olvidar_caida()  # la pausa tras un fallo no debe pasar de una prueba a otra
        self.addCleanup(proveedores.olvidar_caida)
        for nombre, valor in valores.items():
            parche = patch.object(config, nombre, valor)
            parche.start()
            self.addCleanup(parche.stop)

    def conversar(self, red: Red, formato=None) -> proveedores.Respuesta:
        return proveedores.conversar("eres un asistente", "¿cuánto vendí?", formato, transporte=httpx.MockTransport(red))

    def test_sin_nube_configurada_responde_ollama(self):
        self.configurar(con_nube=False)
        red = Red()
        self.assertEqual(self.conversar(red), proveedores.Respuesta("hola local", "qwen3.5:9b"))
        self.assertEqual(red.a("nube.prueba"), [])
        cuerpo = json.loads(red.a("ollama.prueba")[0].content)
        self.assertEqual(cuerpo["options"], {"temperature": 0, "num_ctx": 8192})
        self.assertIs(cuerpo["think"], False)

    def test_con_la_nube_a_medio_configurar_responde_ollama(self):
        self.configurar(con_nube=True)
        with patch.object(config, "NUBE_CLAVE", ""):
            red = Red()
            self.assertEqual(self.conversar(red).modelo, "qwen3.5:9b")
            self.assertEqual(red.a("nube.prueba"), [])

    def test_con_nube_configurada_responde_la_nube(self):
        self.configurar(con_nube=True)
        red = Red()
        self.assertEqual(self.conversar(red), proveedores.Respuesta("hola nube", "modelo-grande"))
        peticion = red.a("nube.prueba")[0]
        self.assertEqual(str(peticion.url), NUBE + "/chat/completions")
        self.assertEqual(peticion.headers["Authorization"], "Bearer " + CLAVE)
        cuerpo = json.loads(peticion.content)
        self.assertEqual(cuerpo["model"], "modelo-grande")
        self.assertEqual(cuerpo["temperature"], 0)
        self.assertEqual(cuerpo["messages"], [{"role": "system", "content": "eres un asistente"},
                                              {"role": "user", "content": "¿cuánto vendí?"}])
        self.assertNotIn("response_format", cuerpo)
        self.assertEqual(red.a("ollama.prueba"), [])

    def test_la_eleccion_pide_json_con_su_esquema(self):
        self.configurar(con_nube=True)
        red = Red(nube=de_nube('{"herramienta": "ventas"}'))
        self.conversar(red, ESQUEMA)
        cuerpo = json.loads(red.a("nube.prueba")[0].content)
        self.assertEqual(cuerpo["response_format"],
                         {"type": "json_schema", "json_schema": {"name": "eleccion", "schema": ESQUEMA}})

    def test_si_la_nube_no_admite_el_esquema_reintenta_pidiendo_json_simple(self):
        self.configurar(con_nube=True)
        red = Red(nube=[httpx.Response(400, json={"error": {"message": "json_schema not supported"}}),
                        de_nube('{"herramienta": "ventas"}')])
        self.assertEqual(self.conversar(red, ESQUEMA).modelo, "modelo-grande")
        segundo = json.loads(red.a("nube.prueba")[1].content)
        self.assertEqual(segundo["response_format"], {"type": "json_object"})
        self.assertIn("JSON", segundo["messages"][0]["content"])
        self.assertIn('"herramienta"', segundo["messages"][0]["content"])
        self.assertEqual(red.a("ollama.prueba"), [])

    def test_tras_un_rechazo_del_esquema_la_siguiente_vez_pide_json_simple_de_entrada(self):
        """DeepSeek responde 400 a json_schema: no se repite esa llamada fallida en cada pregunta."""
        self.configurar(con_nube=True)
        red = Red(nube=[httpx.Response(400, json={"error": {"message": "This response_format type is unavailable now"}}),
                        de_nube('{"herramienta": "ventas"}'), de_nube('{"herramienta": "tanques"}')])
        self.conversar(red, ESQUEMA)
        self.conversar(red, ESQUEMA)
        self.assertEqual(len(red.a("nube.prueba")), 3)  # rechazo, reintento y una sola llamada la segunda vez
        tercero = json.loads(red.a("nube.prueba")[2].content)
        self.assertEqual(tercero["response_format"], {"type": "json_object"})
        self.assertIn('"herramienta"', tercero["messages"][0]["content"])

    def test_un_400_que_el_json_simple_no_arregla_no_cambia_el_formato(self):
        self.configurar(con_nube=True)
        red = Red(nube=[httpx.Response(400), httpx.Response(400), de_nube('{"herramienta": "ventas"}')])
        self.conversar(red, ESQUEMA)          # falla dos veces y responde el local
        proveedores.olvidar_caida()           # se acabó la pausa
        self.conversar(red, ESQUEMA)
        tercero = json.loads(red.a("nube.prueba")[2].content)
        self.assertEqual(tercero["response_format"]["type"], "json_schema")

    def test_la_nube_caida_cae_a_ollama(self):
        self.configurar(con_nube=True)
        fallas = {"sin conexión": httpx.ConnectError("sin red"), "tiempo agotado": httpx.ReadTimeout("lento"),
                  "429": httpx.Response(429, json={"error": {"message": "rate limit"}}),
                  "500": httpx.Response(500, text="error"),
                  "401": httpx.Response(401, json={"error": {"message": "invalid api key"}}),
                  "400 sin esquema": httpx.Response(400, json={"error": {"message": "bad request"}}),
                  "sin choices": httpx.Response(200, json={"id": "x"}),
                  "contenido vacío": de_nube("   "),
                  "contenido nulo": httpx.Response(200, json={"choices": [{"message": {"content": None}}]}),
                  "no es json": httpx.Response(200, text="<html>mantenimiento</html>")}
        for nombre, falla in fallas.items():
            with self.subTest(nombre), self.assertLogs("asistente", "WARNING"):
                proveedores.olvidar_caida()
                red = Red(nube=falla)
                self.assertEqual(self.conversar(red), proveedores.Respuesta("hola local", "qwen3.5:9b"))

    def test_si_fallan_los_dos_no_hay_modelo(self):
        self.configurar(con_nube=True)
        red = Red(nube=httpx.Response(503, text="x"), ollama=httpx.ConnectError("apagado"))
        with self.assertLogs("asistente", "WARNING"), self.assertRaises(proveedores.ModeloNoDisponible):
            self.conversar(red)

    def test_ollama_con_respuesta_vacia_no_es_un_modelo_disponible(self):
        self.configurar(con_nube=False)
        with self.assertRaises(proveedores.ModeloNoDisponible):
            self.conversar(Red(ollama=httpx.Response(200, json={"message": {}})))

    def test_la_clave_y_la_pregunta_no_aparecen_en_el_error_ni_en_el_registro(self):
        self.configurar(con_nube=True)
        red = Red(nube=httpx.Response(401, json={"error": {"message": f"invalid key {CLAVE}"}}),
                  ollama=httpx.ConnectError("apagado"))
        with self.assertLogs("asistente", "WARNING") as registro, self.assertRaises(proveedores.ModeloNoDisponible) as e:
            self.conversar(red)
        todo = " ".join(registro.output) + str(e.exception)
        self.assertNotIn(CLAVE, todo)
        self.assertNotIn("cuánto vendí", todo)
        self.assertIn("401", " ".join(registro.output))

    def test_la_descripcion_dice_principal_y_respaldo(self):
        self.configurar(con_nube=True)
        self.assertEqual(proveedores.descripcion(), {"principal": "modelo-grande", "respaldo": "qwen3.5:9b"})
        self.configurar(con_nube=False)
        self.assertEqual(proveedores.descripcion(), {"principal": "qwen3.5:9b", "respaldo": None})
