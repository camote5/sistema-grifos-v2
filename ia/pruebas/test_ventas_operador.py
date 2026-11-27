"""
Ventas de un operador (docs/v2/backend.md 4.14), solo para el administrador: su última venta con el
detalle de GET /ventas y sus ventas del periodo. Nunca responde de otra persona.
"""
import unittest
from datetime import date, datetime, timedelta
from unittest.mock import patch

import httpx
from fastapi.testclient import TestClient

from asistente import app as servicio
from asistente import herramientas, modelo
from asistente.api_grifo import ClienteGrifo
from asistente.proveedores import Respuesta

HOY = date(2026, 10, 30)


def venta(dia: date, hora: str, operador: str, total: str, medio: str = "EFECTIVO", estado: str = "EMITIDA",
          numero: str = "B001-00000004") -> dict:
    return {"id": 1, "fechaHora": f"{dia.isoformat()}T{hora}:00-05:00", "terminalCodigo": "12",
            "operadorNombre": operador, "total": total, "estado": estado,
            "items": [{"producto": "Regular", "galones": "3.250", "importe": total, "unidad": "GAL"}],
            "pagos": [{"medio": medio, "monto": total, "referencia": None}],
            "comprobante": {"tipoDescripcion": "Boleta de venta", "numeroCompleto": numero}}


def cliente_con(ventas_por_dia: dict, llamadas: list | None = None) -> ClienteGrifo:
    def responder(peticion: httpx.Request) -> httpx.Response:
        if llamadas is not None:
            llamadas.append((peticion.url.path, dict(peticion.url.params)))
        if peticion.url.path == "/api/v1/auth/yo":
            return httpx.Response(200, json={"rol": "ADMIN"})
        if peticion.url.path == "/api/v1/ventas":
            return httpx.Response(200, json=ventas_por_dia.get(peticion.url.params["fecha"], []))
        return httpx.Response(404, json={"detail": "no simulado"})
    return ClienteGrifo("t", "http://api", httpx.MockTransport(responder))


class VentasDeUnOperadorTests(unittest.TestCase):

    def test_la_ultima_venta_del_dia_con_su_detalle(self):
        cliente = cliente_con({HOY.isoformat(): [
            venta(HOY, "08:10", "Rosa Quispe Mamani", "20.00"),
            venta(HOY, "09:35", "Rosa Quispe Mamani", "50.00", "TARJETA", numero="B001-00000009"),
            venta(HOY, "09:50", "Luis Pari Condori", "781.00")]})
        r = herramientas.ventas_operador(cliente, herramientas.periodo("hoy", hoy=HOY), "rosa quispe mamani")
        u = r.hechos["ultima_venta"]
        self.assertEqual((u["fecha_hora"], u["terminal"], u["total"]), ("30/10/2026 09:35", "12", "S/ 50.00"))
        self.assertEqual(u["pago"], "tarjeta S/ 50.00")
        self.assertEqual(u["comprobante"], "Boleta de venta B001-00000009")
        self.assertEqual(u["despachos"], [{"combustible": "Regular", "cantidad": "3.25 gal", "importe": "S/ 50.00"}])
        self.assertEqual((r.hechos["ventas_del_periodo"], r.hechos["total_del_periodo"]), (2, "S/ 70.00"))
        self.assertEqual(r.hechos["por_medio_de_pago"], {"efectivo": "S/ 20.00", "tarjeta": "S/ 50.00"})
        self.assertIn("La última venta de Rosa Quispe Mamani fue el 30/10/2026 09:35", r.plantilla)
        self.assertNotIn("781", r.plantilla)

    def test_sin_ventas_en_el_periodo_busca_la_ultima_hacia_atras(self):
        hace_tres = HOY - timedelta(days=3)
        cliente = cliente_con({hace_tres.isoformat(): [venta(hace_tres, "21:05", "Rosa Quispe", "35.50")]})
        r = herramientas.ventas_operador(cliente, herramientas.periodo("hoy", hoy=HOY), "Rosa")
        self.assertEqual(r.hechos["ultima_venta"]["fecha_hora"], "27/10/2026 21:05")
        self.assertEqual(r.hechos["ventas_del_periodo"], 0)
        self.assertIn("No hubo ventas suyas hoy.", r.plantilla)

    def test_las_anuladas_no_suman_pero_se_informan(self):
        cliente = cliente_con({HOY.isoformat(): [venta(HOY, "10:00", "Rosa Quispe", "40.00", estado="ANULADA"),
                                                 venta(HOY, "09:00", "Rosa Quispe", "15.00")]})
        r = herramientas.ventas_operador(cliente, herramientas.periodo("hoy", hoy=HOY), "Rosa")
        self.assertTrue(r.hechos["ultima_venta"]["anulada"])
        self.assertEqual((r.hechos["total_del_periodo"], r.hechos["anuladas_del_periodo"]), ("S/ 15.00", 1))
        self.assertIn("(anulada)", r.plantilla)

    def test_un_nombre_de_dos_operadores_pide_precisar(self):
        cliente = cliente_con({HOY.isoformat(): [venta(HOY, "08:00", "Rosa Quispe", "10.00"),
                                                 venta(HOY, "08:30", "Rosa Mendoza", "12.00")]})
        r = herramientas.ventas_operador(cliente, herramientas.periodo("hoy", hoy=HOY), "Rosa")
        self.assertTrue(r.solo_plantilla)
        self.assertIn("Rosa Mendoza, Rosa Quispe", r.plantilla)
        self.assertNotIn("S/", r.plantilla)

    def test_sin_ventas_en_31_dias_lo_dice_sin_datos_de_otro(self):
        llamadas = []
        cliente = cliente_con({HOY.isoformat(): [venta(HOY, "08:00", "Luis Pari", "10.00")]}, llamadas)
        r = herramientas.ventas_operador(cliente, herramientas.periodo("hoy", hoy=HOY), "Pedro")
        self.assertEqual(r.plantilla, "No encontré ventas de Pedro entre el 30/09/2026 y el 30/10/2026.")
        self.assertTrue(r.solo_plantilla)
        self.assertEqual(len(llamadas), herramientas.DIAS_HACIA_ATRAS)  # del 30/09 al 30/10

    def test_sin_nombre_pregunta_de_quien(self):
        r = herramientas.ventas_operador(cliente_con({}), herramientas.periodo("hoy", hoy=HOY), None)
        self.assertTrue(r.plantilla.startswith("¿De qué operador?"))


class EleccionTests(unittest.TestCase):

    def test_sin_modelo_las_palabras_toman_el_nombre_del_operador(self):
        e = modelo.elegir_por_palabras("cual fuea la ultima venta de rosa quispe mamani ?", "ADMIN")
        self.assertEqual((e["herramienta"], e["trabajador"]), ("ventas_operador", "Rosa Quispe Mamani"))
        e = modelo.elegir_por_palabras("¿qué vendió Luis ayer?", "ADMIN")
        self.assertEqual((e["herramienta"], e["trabajador"], e["periodo"]), ("ventas_operador", "Luis", "ayer"))

    def test_ayer_dentro_de_otra_palabra_no_es_el_periodo(self):
        self.assertEqual(modelo.elegir_por_palabras("última venta de Juan Demo Playero", "ADMIN")["periodo"], "hoy")
        self.assertEqual(modelo.elegir_por_palabras("ventas de Juan Demo Playero en la semana", "ADMIN")["periodo"],
                         "semana")

    def test_las_ventas_sin_nombre_siguen_siendo_el_reporte(self):
        for texto in ("¿cuánto se vendió ayer?", "ventas de la semana", "ventas por operador", "ventas de hoy"):
            self.assertEqual(modelo.elegir_por_palabras(texto, "ADMIN")["herramienta"], "ventas", texto)

    def test_el_dueno_no_tiene_ventas_por_operador(self):
        self.assertEqual(modelo.elegir_por_palabras("última venta de Rosa", "DUENO")["herramienta"], "ventas")
        self.assertNotIn("ventas_operador", modelo.esquema_de_eleccion("DUENO")["properties"]["herramienta"]["enum"])
        self.assertIn("ventas_operador", modelo.esquema_de_eleccion("ADMIN")["properties"]["herramienta"]["enum"])


class ServicioTests(unittest.TestCase):

    def usar(self, rol: str, ventas_por_dia: dict) -> None:
        def responder(peticion: httpx.Request) -> httpx.Response:
            if peticion.url.path == "/api/v1/auth/yo":
                return httpx.Response(200, json={"rol": rol})
            return httpx.Response(200, json=ventas_por_dia.get(peticion.url.params.get("fecha"), []))
        original = ClienteGrifo.__init__
        parche = patch.object(ClienteGrifo, "__init__", lambda s, token, base=None, transporte=None:
                              original(s, token, "http://api", httpx.MockTransport(responder)))
        parche.start()
        self.addCleanup(parche.stop)

    def preguntar(self, texto: str) -> dict:
        return TestClient(servicio.app).post("/api/v1/asistente/preguntar", json={"pregunta": texto},
                                             headers={"Authorization": "Bearer t"}).json()

    @patch.object(modelo, "redactar", return_value=Respuesta("La última venta de Rosa Quispe fue de S/ 99.00.", "prueba"))
    @patch.object(modelo, "elegir", return_value={"herramienta": "ventas_operador", "periodo": "hoy", "fecha": None,
                                                  "trabajador": "Rosa", "por": "modelo"})
    def test_el_administrador_recibe_cifras_verificadas(self, *_):
        hoy = datetime.now(herramientas.LIMA).date()
        self.usar("ADMIN", {hoy.isoformat(): [venta(hoy, "09:35", "Rosa Quispe", "50.00")]})
        r = self.preguntar("¿cuál fue la última venta de Rosa?")
        self.assertEqual((r["herramienta"], r["origen"]), ("ventas_operador", "plantilla"))  # 99.00 no está en los datos
        self.assertIn("S/ 50.00", r["respuesta"])

    @patch.object(modelo, "elegir", return_value={"herramienta": "ventas_operador", "periodo": "hoy", "fecha": None,
                                                  "trabajador": "Rosa", "por": "modelo"})
    def test_el_dueno_no_puede_usarla(self, *_):
        self.usar("DUENO", {})
        self.assertEqual(self.preguntar("¿cuál fue la última venta de Rosa?")["herramienta"], "fuera_de_alcance")


if __name__ == "__main__":
    unittest.main()
