"""
Terminales ahora (docs/v2/backend.md 4.12), solo para el administrador: quién trabaja en cada terminal y desde cuándo,
qué ingresos esperan aprobación y cuántas están libres, sin equipo o desactivadas, de GET /terminales; lo que vendió
hoy cada operador que trabaja, ya calculado, de «operadores» del reporte diario.
"""
import unittest
from unittest.mock import patch

import httpx
from fastapi.testclient import TestClient

from asistente import app as servicio
from asistente import herramientas, modelo, seguimiento, tutorial
from asistente.api_grifo import ClienteGrifo
from asistente.verificacion import no_respaldados
from pruebas import test_asistente

DIA = "2026-12-03"
HOY = herramientas.periodo("hoy")


def terminal(codigo: str, isla: str, ocupante: dict | None = None, activo: bool = True, activada: bool = True,
             estacion: str = "E01") -> dict:
    return {"id": int(codigo), "estacionId": 1, "estacionCodigo": estacion, "islaId": 1, "islaCodigo": isla,
            "codigo": codigo, "nombre": f"Terminal {codigo}", "activada": activada,
            "activadaEn": f"{DIA}T05:00:00-05:00" if activada else None, "activo": activo, "ocupante": ocupante,
            "numero": int(codigo)}


def ocupante(username: str, nombre: str, hora: str, pendiente: bool = False, dia: str = DIA) -> dict:
    return {"sesionId": 9, "usuarioId": 7, "username": username, "nombre": nombre,
            "desde": f"{dia}T{hora}:00-05:00", "pendiente": pendiente}


def vendio(username: str, nombre: str, ventas: int, total: float) -> dict:
    """Una fila de «operadores» del reporte diario: lo que la API ya calculó para ese operador."""
    return {"operadorId": 7, "operador": username, "nombre": nombre, "ventas": ventas, "total": total,
            "galones": 75.8, "terminales": ["01"], "volumenes": [{"unidad": "GAL", "cantidad": 75.8}]}


ROSA = ocupante("rquispe", "Rosa Quispe Mamani", "06:02")
LUIS = ocupante("lpari", "Luis Pari Condori", "21:48", dia="2026-12-02")
WALTER = ocupante("whuaman", "Walter Huamán", "09:40", pendiente=True)
# Seis terminales: dos con operador, una con un ingreso por aprobar, una libre, una sin equipo y una desactivada.
TERMINALES = [terminal("01", "I-01", ROSA), terminal("02", "I-01", WALTER), terminal("03", "I-02", LUIS),
              terminal("04", "I-02"), terminal("05", "I-03", activada=False), terminal("06", "I-03", activo=False)]
# Luis trabaja y todavía no vende; Carmen vendió en la mañana y ya salió de su terminal.
VENDIDO = [vendio("rquispe", "Rosa Quispe Mamani", 14, 1250.5), vendio("cflores", "Carmen Flores", 9, 610.0)]
SIN_NADIE = [terminal("01", "I-01"), terminal("02", "I-01"), terminal("03", "I-02", activo=False)]


def api(terminales: list, vendido: list | None = None, rol: str = "ADMIN", llamadas: list | None = None) -> httpx.MockTransport:
    def responder(peticion: httpx.Request) -> httpx.Response:
        if llamadas is not None:
            llamadas.append((peticion.url.path, dict(peticion.url.params)))
        if peticion.url.path == "/api/v1/auth/yo":
            return httpx.Response(200, json={"rol": rol})
        if peticion.url.path == "/api/v1/terminales":
            return httpx.Response(200, json=terminales)
        if peticion.url.path.startswith("/api/v1/reportes/"):
            return httpx.Response(200, json=test_asistente.REPORTE | {"operadores": vendido or []})
        return httpx.Response(404, json={"detail": "no simulado"})
    return httpx.MockTransport(responder)


def cliente_con(terminales: list, vendido: list | None = None) -> ClienteGrifo:
    return ClienteGrifo("t", "http://api", api(terminales, vendido))


class TerminalesTests(unittest.TestCase):

    def test_dice_quien_trabaja_en_cada_terminal_desde_cuando_y_lo_que_vendio_hoy(self):
        r = herramientas.terminales(cliente_con(TERMINALES, VENDIDO), HOY)
        self.assertEqual(r.hechos["trabajando"], [
            {"terminal": "terminal 01 (isla I-01)", "operador": "Rosa Quispe Mamani", "desde": "03/12/2026 06:02",
             "vendio_hoy": {"ventas": 14, "total": "S/ 1,250.50"}},
            {"terminal": "terminal 03 (isla I-02)", "operador": "Luis Pari Condori", "desde": "02/12/2026 21:48",
             "vendio_hoy": "sin ventas hoy"}])
        self.assertIn("Ahora hay 2 terminales con un operador trabajando: Rosa Quispe Mamani en la terminal 01 "
                      "(isla I-01) desde el 03/12/2026 06:02, hoy lleva 14 ventas por S/ 1,250.50; Luis Pari Condori "
                      "en la terminal 03 (isla I-02) desde el 02/12/2026 21:48, sin ventas hoy.", r.plantilla)
        self.assertEqual(r.bloques[0]["titulo"], "Terminales ahora")
        self.assertEqual(r.bloques[0]["grupos"][0]["titulo"], "Con un operador trabajando")
        self.assertTrue(r.solo_plantilla)   # las horas y los códigos respaldarían un conteo inventado: no se redacta

    def test_un_ingreso_pendiente_no_cuenta_como_trabajando(self):
        r = herramientas.terminales(cliente_con(TERMINALES, VENDIDO), HOY)
        self.assertEqual(r.hechos["por_aprobar"], [{"terminal": "terminal 02 (isla I-01)", "operador": "Walter Huamán",
                                                    "espera_desde": "03/12/2026 09:40"}])
        self.assertNotIn("Walter Huamán", [f["operador"] for f in r.hechos["trabajando"]])
        self.assertIn("1 ingreso espera tu aprobación: Walter Huamán en la terminal 02 (isla I-01), espera desde el "
                      "03/12/2026 09:40.", r.plantilla)

    def test_cada_terminal_cae_en_un_solo_estado(self):
        h = herramientas.terminales(cliente_con(TERMINALES, VENDIDO), HOY).hechos
        self.assertEqual((h["terminales_activas"], h["con_un_operador_trabajando"], h["con_un_ingreso_por_aprobar"],
                          h["libres"], h["sin_equipo_activado"], h["desactivadas"]), (5, 2, 1, 1, 1, 1))
        self.assertEqual((h["terminales_libres"], h["terminales_sin_equipo_activado"], h["terminales_desactivadas"]),
                         (["terminal 04 (isla I-02)"], ["terminal 05 (isla I-03)"], ["terminal 06 (isla I-03)"]))

    def test_sin_nadie_trabajando_lo_dice_y_cuenta_las_activas(self):
        r = herramientas.terminales(cliente_con(SIN_NADIE), HOY)
        self.assertEqual(r.plantilla, "Ahora no hay ninguna terminal con un operador trabajando. De 2 terminales "
                                      "activas, 2 están libres y 0 sin equipo activado. Desactivadas: 1.")
        self.assertEqual(r.bloques[0]["grupos"][0],
                         {"titulo": None, "renglones": ["Ninguna terminal tiene un operador trabajando ahora"]})
        self.assertEqual(r.hechos["trabajando"], [])

    def test_las_cifras_de_dinero_vienen_del_reporte_y_no_se_suman(self):
        # Quien vendió hoy y ya no está en una terminal no aparece, y su total no se le suma a nadie.
        r = herramientas.terminales(cliente_con(TERMINALES, VENDIDO), HOY)
        self.assertNotIn("Carmen", r.plantilla)
        self.assertNotIn("610", r.plantilla)
        self.assertEqual(r.plantilla.count("S/"), 1)
        r = herramientas.terminales(cliente_con(SIN_NADIE, VENDIDO), HOY)
        self.assertNotIn("S/", r.plantilla)
        # Una sola venta se dice en singular.
        r = herramientas.terminales(cliente_con(TERMINALES, [vendio("lpari", "Luis Pari Condori", 1, 35)]), HOY)
        self.assertIn("hoy lleva 1 venta por S/ 35.00", r.plantilla)

    def test_toda_cifra_de_la_plantilla_y_de_los_bloques_esta_en_los_hechos(self):
        for r in (herramientas.terminales(cliente_con(TERMINALES, VENDIDO), HOY),
                  herramientas.terminales(cliente_con(SIN_NADIE), HOY)):
            self.assertEqual(no_respaldados(r.plantilla, r.hechos), set(), r.plantilla)
            self.assertEqual(no_respaldados(herramientas.texto_de(r.bloques), r.hechos), set())

    def test_sin_terminales_registradas(self):
        r = herramientas.terminales(cliente_con([]), HOY)
        self.assertEqual((r.plantilla, r.solo_plantilla), ("No hay terminales registradas.", True))

    def test_pide_las_terminales_y_el_reporte_de_hoy_aunque_se_elija_otro_periodo(self):
        llamadas = []
        herramientas.terminales(ClienteGrifo("t", "http://api", api(TERMINALES, VENDIDO, llamadas=llamadas)),
                                herramientas.periodo("mes"))
        hoy = herramientas.datetime.now(herramientas.LIMA).date().isoformat()
        self.assertEqual(llamadas, [("/api/v1/terminales", {}), ("/api/v1/reportes/diario", {"fecha": hoy})])


class EleccionTests(unittest.TestCase):

    def test_sin_modelo_las_palabras_eligen_terminales(self):
        for texto in ("¿hay alguna terminal abierta?", "¿qué terminales están activas?", "¿Quién está trabajando ahora?",
                      "terminales ocupadas", "verifica qué terminales están activas ahora", "¿quién atiende ahora?",
                      "¿cuántas terminales hay libres?", "¿cómo están las terminales ahora?",
                      "¿quiénes están en la playa?", "terminales desactivadas", "¿qué terminales están ocupadas ahora?"):
            e = modelo.elegir_por_palabras(texto, "ADMIN")
            self.assertEqual((e["herramienta"], e["periodo"], e["trabajador"]), ("terminales", "hoy", None), texto)

    def test_lo_demas_sigue_igual(self):
        casos = {"ventas de hoy": "ventas", "¿cuánto se vendió hoy?": "ventas", "sesiones de Rosa": "sesiones_operador",
                 "sesiones de Rosa en la terminal de la isla I-01": "sesiones_operador",
                 "¿en qué terminal entró Manuel Vega ayer?": "sesiones_operador",
                 "¿cuánto vendió la terminal 11?": "ventas", "última venta de Rosa": "ventas_operador",
                 "¿quién trabaja mañana?": "asistencia",   # app.py la pasa al horario: el día aún no llega
                 "¿quién trabajó ayer?": "asistencia", "quien trabaja hoy": "asistencia",
                 "¿quién llegó tarde hoy?": "asistencia", "¿hay alguna caja abierta?": "fuera_de_alcance",
                 "¿qué turno le toca a Rosa?": "horario", "¿qué terminales estuvieron activas ayer?": "fuera_de_alcance"}
        for texto, herramienta in casos.items():
            self.assertEqual(modelo.elegir_por_palabras(texto, "ADMIN")["herramienta"], herramienta, texto)

    def test_como_sacar_a_un_operador_de_una_terminal_sigue_siendo_del_tutorial(self):
        self.assertEqual(tutorial.responder("¿cómo saco a un operador de una terminal?", "ADMIN")["guia"], "sacar_operador")
        for texto in ("¿hay alguna terminal abierta?", "verifica qué terminales están activas ahora y cuánto vendieron",
                      "¿quién está trabajando ahora?", "terminales ocupadas"):
            self.assertIsNone(tutorial.responder(texto, "ADMIN"), texto)

    def test_el_dueno_no_tiene_la_consulta(self):
        self.assertNotIn("terminales", herramientas.herramientas_de("DUENO"))
        self.assertIn("terminales", herramientas.herramientas_de("ADMIN"))
        self.assertNotIn("terminales", modelo.esquema_de_eleccion("DUENO")["properties"]["herramienta"]["enum"])
        self.assertIn("terminales", modelo.esquema_de_eleccion("ADMIN")["properties"]["herramienta"]["enum"])
        for texto in ("¿hay alguna terminal abierta?", "¿quién está trabajando ahora?", "terminales ocupadas"):
            self.assertNotEqual(modelo.elegir_por_palabras(texto, "DUENO")["herramienta"], "terminales", texto)
        self.assertFalse([s for consulta in herramientas.herramientas_de("DUENO")
                          for s in seguimiento.despues_de(consulta, "hoy", "DUENO") if "erminal" in s["pregunta"]])


class ServicioTests(unittest.TestCase):

    def usar(self, rol: str, terminales: list, vendido: list | None = None) -> None:
        original = ClienteGrifo.__init__
        transporte = api(terminales, vendido, rol)
        parche = patch.object(ClienteGrifo, "__init__", lambda s, token, base=None, transporte_=None:
                              original(s, token, "http://api", transporte))
        parche.start()
        self.addCleanup(parche.stop)

    def preguntar(self, texto: str) -> dict:
        return TestClient(servicio.app).post("/api/v1/asistente/preguntar", json={"pregunta": texto},
                                             headers={"Authorization": "Bearer t"}).json()

    @patch.object(modelo, "redactar")
    @patch.object(modelo, "_chat", side_effect=modelo.ModeloNoDisponible("sin modelo"))
    def test_la_pregunta_de_la_demo_ya_no_responde_que_no_hubo_ventas(self, _chat, redactar):
        self.usar("ADMIN", TERMINALES, VENDIDO)
        r = self.preguntar("¿hay alguna terminal abierta?")
        self.assertEqual((r["herramienta"], r["eleccion"], r["origen"], r["verificada"]),
                         ("terminales", "palabras", "plantilla", True))
        self.assertTrue(r["respuesta"].startswith("Ahora hay 2 terminales con un operador trabajando: Rosa Quispe Mamani"))
        self.assertEqual(r["bloques"][0]["titulo"], "Terminales ahora")
        self.assertEqual([s["texto"] for s in r["sugerencias"]], ["Ventas de hoy", "Cajas de hoy", "Tardanzas de hoy"])
        redactar.assert_not_called()   # siempre sale la plantilla

    @patch.object(modelo, "_chat", side_effect=modelo.ModeloNoDisponible("sin modelo"))
    def test_terminales_activas_y_cuanto_vendieron_responde_las_terminales_y_las_ventas(self, _chat):
        # La pregunta pide dos cosas: se parte (4.32) y cada parte responde con sus datos.
        self.assertEqual(seguimiento.partes("verifica qué terminales están activas ahora y cuánto vendieron"),
                         ["¿Verifica qué terminales están activas ahora?", "¿Cuánto vendieron?"])
        self.usar("ADMIN", TERMINALES, VENDIDO)
        r = self.preguntar("verifica qué terminales están activas ahora y cuánto vendieron")
        self.assertEqual(r["herramienta"], "compuesta")
        self.assertEqual(list(r["datos"]), ["terminales", "ventas"])
        self.assertTrue(r["respuesta"].startswith("Ahora hay 2 terminales con un operador trabajando"))

    @patch.object(modelo, "elegir", return_value={"herramienta": "terminales", "periodo": "hoy", "fecha": None,
                                                  "trabajador": None, "por": "modelo"})
    def test_sin_nadie_trabajando_por_el_servicio(self, _elegir):
        self.usar("ADMIN", SIN_NADIE)
        r = self.preguntar("¿quién está trabajando ahora?")
        self.assertTrue(r["respuesta"].startswith("Ahora no hay ninguna terminal con un operador trabajando."))
        self.assertIn("2 terminales activas", r["respuesta"])

    @patch.object(modelo, "elegir", return_value={"herramienta": "terminales", "periodo": "hoy", "fecha": None,
                                                  "por": "modelo"})
    def test_al_dueno_no_se_le_responde_aunque_el_modelo_la_elija(self, _elegir):
        self.usar("DUENO", TERMINALES, VENDIDO)
        r = self.preguntar("¿hay alguna terminal abierta?")
        self.assertEqual(r["herramienta"], "fuera_de_alcance")
        self.assertIsNone(r["datos"])
        self.assertNotIn("Rosa", r["respuesta"])


if __name__ == "__main__":
    unittest.main()
