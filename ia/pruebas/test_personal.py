"""
Asistente del administrador (docs/v2/backend.md 4.14): horarios, asistencia y anomalías del personal,
con cifras del resumen de la API. El dueño no puede elegir estas consultas; una cifra inventada se
descarta y responde la plantilla.
"""
import unittest
from datetime import date
from unittest.mock import patch

import httpx
from fastapi.testclient import TestClient

from asistente import app as servicio
from asistente import herramientas, modelo
from asistente.api_grifo import ClienteGrifo
from asistente.proveedores import Respuesta

RESUMEN = [{"trabajadorId": 4, "nombre": "Rosa Quispe", "dni": "70000001", "usuario": "rosa.quispe",
            "diasProgramados": 10, "diasTrabajados": 9, "diasFaltados": 1, "minutosProgramados": 4800,
            "minutosTrabajados": 4350, "minutosExtra": 95, "minutosFalta": 480, "minutosTardanza": 20,
            "tardanzas": 1, "promedioMinutosPorDia": 483, "calificacion": "CON_OBSERVACIONES"},
           {"trabajadorId": 5, "nombre": "Luis Pari", "dni": "70000002", "usuario": "luis.pari",
            "diasProgramados": 10, "diasTrabajados": 10, "diasFaltados": 0, "minutosProgramados": 4800,
            "minutosTrabajados": 4810, "minutosExtra": 10, "minutosFalta": 0, "minutosTardanza": 0,
            "tardanzas": 0, "promedioMinutosPorDia": 481, "calificacion": "DESTACADO"}]
PROGRAMACION = [{"trabajadorId": 4, "nombre": "Rosa Quispe", "dias": [
    {"fecha": "2026-11-02", "turnoId": 1, "turno": "Mañana", "trabajada": False},
    {"fecha": "2026-11-03", "turnoId": None, "turno": None, "trabajada": False}]}]
ANOMALIAS = [{"tipo": "SIN_CIERRE", "trabajadorId": 4, "trabajador": "Rosa Quispe", "fecha": "2026-10-20",
              "detalle": "La jornada se cerró sola: no se usó «Cerrar turno»"}]


def api_simulada(rol: str, llamadas: list) -> httpx.MockTransport:
    def responder(peticion: httpx.Request) -> httpx.Response:
        llamadas.append((peticion.url.path, dict(peticion.url.params)))
        rutas = {"/api/v1/auth/yo": {"rol": rol}, "/api/v1/personal/resumen": RESUMEN,
                 "/api/v1/programacion": PROGRAMACION, "/api/v1/personal/anomalias": ANOMALIAS}
        if peticion.url.path in rutas:
            return httpx.Response(200, json=rutas[peticion.url.path])
        return httpx.Response(404, json={"detail": "no simulado"})
    return httpx.MockTransport(responder)


def eleccion(herramienta: str, periodo: str = "quincena", trabajador: str | None = None) -> dict:
    return {"herramienta": herramienta, "periodo": periodo, "fecha": None, "trabajador": trabajador, "por": "modelo"}


class AsistenteDelAdministradorTests(unittest.TestCase):

    def usar(self, rol: str) -> list:
        llamadas = []
        original = ClienteGrifo.__init__
        transporte = api_simulada(rol, llamadas)
        parche = patch.object(ClienteGrifo, "__init__", lambda s, token, base=None, transporte_=None:
                              original(s, token, "http://api", transporte))
        parche.start()
        self.addCleanup(parche.stop)
        return llamadas

    def preguntar(self, texto: str):
        return TestClient(servicio.app).post("/api/v1/asistente/preguntar", json={"pregunta": texto},
                                             headers={"Authorization": "Bearer t"})

    @patch.object(modelo, "redactar",
                  return_value=Respuesta("Rosa Quispe tiene 1 h 35 min de horas extra en la quincena y 1 falta.", "prueba"))
    @patch.object(modelo, "elegir", return_value=eleccion("asistencia", trabajador="Rosa"))
    def test_el_administrador_obtiene_la_asistencia_con_cifras_del_resumen(self, *_):
        llamadas = self.usar("ADMIN")
        r = self.preguntar("¿cuántas horas extra tiene Rosa en esta quincena?").json()
        self.assertEqual((r["herramienta"], r["origen"]), ("asistencia", "modelo"))
        self.assertEqual([t["nombre"] for t in r["datos"]["trabajadores"]], ["Rosa Quispe"])
        self.assertEqual(r["datos"]["trabajadores"][0]["horas_extra"], "1 h 35 min")
        resumen = next(p for ruta, p in llamadas if ruta == "/api/v1/personal/resumen")
        self.assertEqual(set(resumen), {"desde", "hasta"})

    @patch.object(modelo, "redactar", return_value=Respuesta("Rosa Quispe tiene 3 h 10 min de horas extra.", "prueba"))
    @patch.object(modelo, "elegir", return_value=eleccion("asistencia", trabajador="rosa quispe"))
    def test_una_cifra_inventada_se_descarta_y_responde_la_plantilla(self, *_):
        self.usar("ADMIN")
        r = self.preguntar("¿cuántas horas extra tiene Rosa?").json()
        self.assertEqual(r["origen"], "plantilla")
        self.assertNotIn("3 h 10 min", r["respuesta"])
        self.assertIn("1 h 35 min extra", r["respuesta"])

    @patch.object(modelo, "redactar", side_effect=modelo.ModeloNoDisponible("apagado"))
    @patch.object(modelo, "elegir", return_value=eleccion("horario", periodo="semana", trabajador="Rosa"))
    def test_el_horario_de_un_trabajador(self, *_):
        self.usar("ADMIN")
        r = self.preguntar("¿qué horario tiene Rosa esta semana?").json()
        self.assertEqual(r["herramienta"], "horario")
        self.assertIn("02/11/2026 Mañana", r["respuesta"])
        self.assertIn("03/11/2026 descanso", r["respuesta"])

    @patch.object(modelo, "redactar", side_effect=modelo.ModeloNoDisponible("apagado"))
    @patch.object(modelo, "elegir", return_value=eleccion("anomalias"))
    def test_las_anomalias_del_personal(self, *_):
        self.usar("ADMIN")
        r = self.preguntar("¿hubo anomalías del personal en la quincena?").json()
        self.assertEqual(r["herramienta"], "anomalias")
        self.assertIn("Rosa Quispe", r["respuesta"])
        self.assertIn("cerró sola", r["respuesta"])

    @patch.object(modelo, "redactar", return_value=Respuesta("Pedro tiene 1 falta y 1 h 35 min de horas extra.", "prueba"))
    @patch.object(modelo, "elegir", return_value=eleccion("asistencia", trabajador="Pedro"))
    def test_si_no_hay_nadie_con_ese_nombre_no_se_le_atribuyen_cifras_de_otro(self, redactar, _):
        self.usar("ADMIN")
        r = self.preguntar("¿cuántas faltas tiene Pedro?").json()
        self.assertEqual(r["origen"], "plantilla")
        self.assertIn("No encontré a Pedro", r["respuesta"])
        self.assertNotIn("1 h 35 min", r["respuesta"])

    @patch.object(modelo, "redactar", return_value=Respuesta("Rosa Quispe tiene 1 falta y Luis Pari 0 h 10 min extra.", "prueba"))
    @patch.object(modelo, "elegir", return_value=eleccion("asistencia"))
    def test_con_varias_personas_responde_la_plantilla_sin_el_modelo(self, elegir, redactar):
        self.usar("ADMIN")
        r = self.preguntar("¿cómo va la asistencia de la quincena?").json()
        self.assertEqual(r["origen"], "plantilla")
        self.assertIn("Rosa Quispe: 9 de 10 días", r["respuesta"])
        self.assertIn("Luis Pari: 10 de 10 días", r["respuesta"])
        redactar.assert_not_called()

    @patch.object(modelo, "elegir", return_value=eleccion("asistencia"))
    def test_el_dueno_no_puede_elegir_las_consultas_del_personal(self, *_):
        llamadas = self.usar("DUENO")
        r = self.preguntar("¿cuántas faltas tiene Rosa?").json()
        self.assertEqual(r["herramienta"], "fuera_de_alcance")
        self.assertNotIn("/api/v1/personal/resumen", [ruta for ruta, _ in llamadas])

    def test_el_esquema_de_eleccion_depende_del_rol(self):
        del_dueno = modelo.esquema_de_eleccion("DUENO")["properties"]["herramienta"]["enum"]
        del_admin = modelo.esquema_de_eleccion("ADMIN")["properties"]["herramienta"]["enum"]
        self.assertEqual(set(del_dueno), {"ventas", "tanques", "merma", "precios", "envios_sunat", "equipamiento", "quiebre_de_stock",
                                         "cajas", "que_hago", "conversacion", "fuera_de_alcance"})
        self.assertTrue({"horario", "asistencia", "anomalias"} <= set(del_admin))
        self.assertNotIn("quincena", modelo.esquema_de_eleccion("DUENO")["properties"]["periodo"]["enum"])

    def test_sin_modelo_las_palabras_eligen_asistencia_solo_para_el_administrador(self):
        texto = "¿cuántas horas extra tiene Rosa en esta quincena?"
        self.assertEqual(modelo.elegir_por_palabras(texto, "ADMIN")["herramienta"], "asistencia")
        self.assertEqual(modelo.elegir_por_palabras(texto, "ADMIN")["periodo"], "quincena")
        self.assertEqual(modelo.elegir_por_palabras(texto, "DUENO")["herramienta"], "fuera_de_alcance")


class PeriodoTests(unittest.TestCase):

    def test_la_quincena_va_del_1_al_15_o_del_16_al_fin_de_mes(self):
        primera = herramientas.periodo("quincena", hoy=date(2026, 10, 10))
        segunda = herramientas.periodo("quincena", hoy=date(2026, 10, 30))
        self.assertEqual((primera.dias[0], primera.hasta), (date(2026, 10, 1), date(2026, 10, 15)))
        self.assertEqual((segunda.dias[0], segunda.hasta), (date(2026, 10, 16), date(2026, 10, 31)))


if __name__ == "__main__":
    unittest.main()
