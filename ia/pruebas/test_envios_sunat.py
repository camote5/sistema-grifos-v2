"""
Envíos de comprobantes a SUNAT (docs/v2/backend.md 4.12): para el dueño y el administrador. Lee
GET /comprobantes/envios y, con un número, GET /comprobantes?numero=. Solo datos de la API.
"""
import unittest
from unittest.mock import patch

import httpx
from fastapi.testclient import TestClient

from asistente import app as servicio
from asistente import herramientas, modelo
from asistente.api_grifo import ClienteGrifo

VACIO = {"enCola": 0, "colaDesde": None, "enDuda": 0, "sinFirmar": 0, "vencenPronto": [],
         "rechazadosRecientes": [], "certificadoVence": None, "faltaCertificado": False}
CON_PENDIENTES = VACIO | {
    "enCola": 3, "colaDesde": "2026-11-01T10:15:00-05:00", "enDuda": 1,
    "vencenPronto": [{"id": 9, "numeroCompleto": "F001-00000312", "tipoDescripcion": "FACTURA",
                      "fechaEmision": "2026-10-31T10:15:00-05:00", "venceEn": "2026-11-04T00:00:00-05:00",
                      "estado": "PENDIENTE"}],
    "rechazadosRecientes": [{"id": 7, "numeroCompleto": "F001-00000310", "fechaEmision": "2026-11-02T09:00:00-05:00",
                             "codigo": "2017", "mensaje": "El numero de RUC del receptor no es valido"}]}
UNO = {"id": 9, "numeroCompleto": "F001-00000312", "tipoDescripcion": "FACTURA",
       "fechaEmision": "2026-10-31T10:15:00-05:00", "estado": "RECHAZADO", "codigoRespuesta": "2017",
       "mensajeRespuesta": "El numero de RUC del receptor no es valido", "total": "1850.00"}


def cliente_con(envios: dict, por_numero: list | None = None, llamadas: list | None = None) -> ClienteGrifo:
    def responder(peticion: httpx.Request) -> httpx.Response:
        if llamadas is not None:
            llamadas.append((peticion.url.path, dict(peticion.url.params)))
        if peticion.url.path == "/api/v1/auth/yo":
            return httpx.Response(200, json={"rol": "DUENO"})
        if peticion.url.path == "/api/v1/comprobantes/envios":
            return httpx.Response(200, json=envios)
        if peticion.url.path == "/api/v1/comprobantes":
            return httpx.Response(200, json=por_numero or [])
        return httpx.Response(404, json={"detail": "no simulado"})
    return ClienteGrifo("t", "http://api", httpx.MockTransport(responder))


class EnviosSunatTests(unittest.TestCase):

    def test_resumen_con_pendientes(self):
        r = herramientas.envios_sunat(cliente_con(CON_PENDIENTES), herramientas.periodo("hoy"))
        self.assertIn("3", r.plantilla)
        self.assertIn("1 en duda", r.plantilla)
        self.assertIn("F001-00000312", r.plantilla)
        self.assertEqual(r.hechos["rechazados_recientes"][0]["codigo"], "2017")

    def test_todo_enviado(self):
        r = herramientas.envios_sunat(cliente_con(VACIO), herramientas.periodo("hoy"))
        self.assertEqual(r.plantilla, "Todos los comprobantes están enviados a SUNAT.")

    def test_por_numero(self):
        llamadas = []
        r = herramientas.envios_sunat(cliente_con(VACIO, [UNO], llamadas), herramientas.periodo("hoy"), "F001-312")
        self.assertIn(("/api/v1/comprobantes", {"numero": "F001-312"}), llamadas)
        self.assertIn("rechazado", r.plantilla)
        self.assertIn("El numero de RUC del receptor no es valido", r.plantilla)

    def test_por_numero_que_no_existe(self):
        r = herramientas.envios_sunat(cliente_con(VACIO, []), herramientas.periodo("hoy"), "F001-312")
        self.assertEqual(r.plantilla, "No encontré el comprobante F001-312.")
        self.assertTrue(r.solo_plantilla)


class EleccionTests(unittest.TestCase):

    def test_palabras_toman_el_numero(self):
        e = modelo.elegir_por_palabras("¿por qué rechazaron la f001-00000312?", "DUENO")
        self.assertEqual((e["herramienta"], e["comprobante"]), ("envios_sunat", "F001-312"))
        self.assertEqual(modelo.elegir_por_palabras("¿hay comprobantes sin enviar a sunat?", "ADMIN")["herramienta"],
                         "envios_sunat")

    def test_lo_demas_sigue_igual(self):
        self.assertEqual(modelo.elegir_por_palabras("ingresos rechazados por sesión doble", "ADMIN")["herramienta"],
                         "anomalias")
        self.assertEqual(modelo.elegir_por_palabras("¿cuánto se vendió hoy?", "DUENO")["herramienta"], "ventas")

    def test_ambos_roles_la_tienen(self):
        for rol in ("DUENO", "ADMIN"):
            self.assertIn("envios_sunat", modelo.esquema_de_eleccion(rol)["properties"]["herramienta"]["enum"])
            self.assertIn("comprobante", modelo.esquema_de_eleccion(rol)["properties"])


class ServicioTests(unittest.TestCase):

    def setUp(self):
        original = ClienteGrifo.__init__

        def responder(peticion: httpx.Request) -> httpx.Response:
            if peticion.url.path == "/api/v1/auth/yo":
                return httpx.Response(200, json={"rol": "DUENO"})
            return httpx.Response(200, json=CON_PENDIENTES)
        parche = patch.object(ClienteGrifo, "__init__", lambda s, token, base=None, t=None:
                              original(s, token, "http://api", httpx.MockTransport(responder)))
        parche.start()
        self.addCleanup(parche.stop)

    @patch.object(modelo, "redactar", return_value="Hay 5 en cola.")
    @patch.object(modelo, "elegir", return_value={"herramienta": "envios_sunat", "periodo": "hoy", "fecha": None,
                                                  "comprobante": None, "por": "modelo"})
    def test_servicio_verifica_cifras(self, *_):
        r = TestClient(servicio.app).post("/api/v1/asistente/preguntar", json={"pregunta": "¿hay pendientes?"},
                                          headers={"Authorization": "Bearer t"}).json()
        self.assertEqual((r["herramienta"], r["origen"]), ("envios_sunat", "plantilla"))


if __name__ == "__main__":
    unittest.main()
