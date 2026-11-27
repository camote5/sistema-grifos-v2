"""
Sesiones de un operador (docs/v2/backend.md 4.14), solo para el administrador: su último inicio de
sesión con el detalle de GET /terminales/sesiones y sus sesiones del periodo. Nunca responde de otra persona.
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


def sesion(id: int, dia: date, hora: str, nombre: str, terminal: str = "12", isla: str | None = "1",
           fin: str | None = None, motivo_fin: str | None = None, vigente: bool = True, estado: str = "APROBADA",
           motivo_rechazo: str | None = None) -> dict:
    return {"id": id, "usuarioId": 7, "username": "rquispe", "nombre": nombre, "terminalId": 3,
            "terminalCodigo": terminal, "terminalNombre": f"Terminal {terminal}", "estacionId": 1,
            "estacionCodigo": "E01", "islaCodigo": isla, "inicio": f"{dia.isoformat()}T{hora}:00-05:00",
            "fin": f"{dia.isoformat()}T{fin}:00-05:00" if fin else None, "motivoFin": motivo_fin,
            "vigente": vigente and fin is None, "estado": estado, "motivoRechazo": motivo_rechazo}


def cliente_con(sesiones_por_dia: dict, llamadas: list | None = None) -> ClienteGrifo:
    def responder(peticion: httpx.Request) -> httpx.Response:
        if llamadas is not None:
            llamadas.append((peticion.url.path, dict(peticion.url.params)))
        if peticion.url.path == "/api/v1/auth/yo":
            return httpx.Response(200, json={"rol": "ADMIN"})
        if peticion.url.path == "/api/v1/terminales/sesiones":
            return httpx.Response(200, json=sesiones_por_dia.get(peticion.url.params["fecha"], []))
        return httpx.Response(404, json={"detail": "no simulado"})
    return ClienteGrifo("t", "http://api", httpx.MockTransport(responder))


class SesionesDeUnOperadorTests(unittest.TestCase):

    def test_el_ultimo_inicio_de_sesion_del_dia_con_su_detalle(self):
        cliente = cliente_con({HOY.isoformat(): [
            sesion(3, HOY, "13:05", "Luis Pari Condori", terminal="11"),
            sesion(2, HOY, "09:12", "Rosa Quispe Mamani"),
            sesion(1, HOY, "06:02", "Rosa Quispe Mamani", terminal="11", isla="2", fin="09:00", motivo_fin="SALIDA")]})
        r = herramientas.sesiones_operador(cliente, herramientas.periodo("hoy", hoy=HOY), "rosa quispe")
        u = r.hechos["ultimo_inicio_de_sesion"]
        self.assertEqual((u["inicio"], u["terminal"], u["ingreso"]), ("30/10/2026 09:12", "terminal 12 (isla 1)", "aprobado"))
        self.assertTrue(u["abierta"] and u["vigente"])
        self.assertEqual(r.hechos["sesiones_del_periodo"], 2)
        self.assertEqual(r.hechos["terminales_del_periodo"], ["terminal 11 (isla 2)", "terminal 12 (isla 1)"])
        self.assertIn("El último inicio de sesión de Rosa Quispe Mamani fue el 30/10/2026 09:12", r.plantilla)
        self.assertIn("Sigue abierta.", r.plantilla)
        self.assertNotIn("13:05", r.plantilla)

    def test_una_sesion_cerrada_dice_cuando_y_como_termino(self):
        cliente = cliente_con({HOY.isoformat(): [
            sesion(1, HOY, "06:02", "Rosa Quispe", fin="14:10", motivo_fin="CERRADA_ADMIN")]})
        r = herramientas.sesiones_operador(cliente, herramientas.periodo("hoy", hoy=HOY), "Rosa")
        self.assertEqual(r.hechos["ultimo_inicio_de_sesion"]["como_termino"], "la cerró el administrador")
        self.assertIn("Terminó el 30/10/2026 14:10: la cerró el administrador.", r.plantilla)

    def test_un_ingreso_rechazado_da_el_motivo(self):
        cliente = cliente_con({HOY.isoformat(): [
            sesion(1, HOY, "07:40", "Rosa Quispe", fin="07:41", motivo_fin="RECHAZADA", estado="RECHAZADA",
                   motivo_rechazo="No le toca turno")]})
        r = herramientas.sesiones_operador(cliente, herramientas.periodo("hoy", hoy=HOY), "Rosa")
        self.assertIn("ingreso rechazado por el administrador («No le toca turno»)", r.plantilla)

    def test_la_sesion_abierta_desde_ayer_no_es_un_inicio_de_hoy(self):
        ayer = HOY - timedelta(days=1)
        abierta = sesion(5, ayer, "22:00", "Rosa Quispe")
        cliente = cliente_con({HOY.isoformat(): [abierta], ayer.isoformat(): [abierta]})
        r = herramientas.sesiones_operador(cliente, herramientas.periodo("hoy", hoy=HOY), "Rosa")
        self.assertEqual(r.hechos["ultimo_inicio_de_sesion"]["inicio"], "29/10/2026 22:00")
        self.assertEqual(r.hechos["sesiones_del_periodo"], 0)
        self.assertIn("No inició sesión hoy.", r.plantilla)

    def test_en_la_semana_una_sesion_de_dos_dias_cuenta_una_vez(self):
        lunes = date(2026, 10, 26)
        larga = sesion(9, lunes, "22:00", "Rosa Quispe", fin="06:00", motivo_fin="SALIDA")
        cliente = cliente_con({lunes.isoformat(): [larga], (lunes + timedelta(days=1)).isoformat(): [larga]})
        r = herramientas.sesiones_operador(cliente, herramientas.periodo("semana", hoy=HOY), "Rosa")
        self.assertEqual(r.hechos["sesiones_del_periodo"], 1)

    def test_un_nombre_de_dos_operadores_pide_precisar(self):
        cliente = cliente_con({HOY.isoformat(): [sesion(1, HOY, "06:00", "Rosa Quispe"),
                                                 sesion(2, HOY, "06:05", "Rosa Mendoza")]})
        r = herramientas.sesiones_operador(cliente, herramientas.periodo("hoy", hoy=HOY), "Rosa")
        self.assertTrue(r.solo_plantilla)
        self.assertIn("Rosa Mendoza, Rosa Quispe", r.plantilla)

    def test_sin_sesiones_en_31_dias_lo_dice_sin_datos_de_otro(self):
        llamadas = []
        cliente = cliente_con({HOY.isoformat(): [sesion(1, HOY, "06:00", "Luis Pari")]}, llamadas)
        r = herramientas.sesiones_operador(cliente, herramientas.periodo("hoy", hoy=HOY), "Pedro")
        self.assertEqual(r.plantilla, "No encontré inicios de sesión de Pedro entre el 30/09/2026 y el 30/10/2026.")
        self.assertEqual(len(llamadas), herramientas.DIAS_HACIA_ATRAS)

    def test_sin_nombre_pregunta_de_quien(self):
        r = herramientas.sesiones_operador(cliente_con({}), herramientas.periodo("hoy", hoy=HOY), None)
        self.assertTrue(r.plantilla.startswith("¿De qué operador?"))


class EleccionTests(unittest.TestCase):

    def test_sin_modelo_las_palabras_toman_el_nombre(self):
        casos = {"cual fue el ultio inicio de sesion de rosa quispe ?": ("Rosa Quispe", "hoy"),
                 "¿a qué hora entró hoy Luis?": ("Luis", "hoy"),
                 "¿cuándo ingresó Rosa ayer?": ("Rosa", "ayer"),
                 "sesiones de Rosa Quispe en la semana": ("Rosa Quispe", "semana"),
                 "¿se conectó Pedro?": ("Pedro", "hoy")}
        for texto, (nombre, periodo) in casos.items():
            e = modelo.elegir_por_palabras(texto, "ADMIN")
            self.assertEqual((e["herramienta"], e["trabajador"], e["periodo"]), ("sesiones_operador", nombre, periodo),
                             texto)

    def test_lo_demas_sigue_igual(self):
        casos = {"ingresos rechazados por sesión doble": "anomalias", "¿cuánto se vendió ayer?": "ventas",
                 "ingreso de hoy": "ventas", "última venta de Rosa": "ventas_operador",
                 "¿quién llegó tarde esta quincena?": "asistencia", "¿a qué hora entró a trabajar Rosa?": "asistencia"}
        for texto, herramienta in casos.items():
            self.assertEqual(modelo.elegir_por_palabras(texto, "ADMIN")["herramienta"], herramienta, texto)

    def test_el_dueno_no_tiene_sesiones_por_operador(self):
        self.assertNotEqual(modelo.elegir_por_palabras("inicio de sesión de Rosa", "DUENO")["herramienta"],
                            "sesiones_operador")
        self.assertNotIn("sesiones_operador", modelo.esquema_de_eleccion("DUENO")["properties"]["herramienta"]["enum"])


class ServicioTests(unittest.TestCase):

    def usar(self, rol: str, sesiones_por_dia: dict) -> None:
        def responder(peticion: httpx.Request) -> httpx.Response:
            if peticion.url.path == "/api/v1/auth/yo":
                return httpx.Response(200, json={"rol": rol})
            return httpx.Response(200, json=sesiones_por_dia.get(peticion.url.params.get("fecha"), []))
        original = ClienteGrifo.__init__
        parche = patch.object(ClienteGrifo, "__init__", lambda s, token, base=None, transporte=None:
                              original(s, token, "http://api", httpx.MockTransport(responder)))
        parche.start()
        self.addCleanup(parche.stop)

    def preguntar(self, texto: str) -> dict:
        return TestClient(servicio.app).post("/api/v1/asistente/preguntar", json={"pregunta": texto},
                                             headers={"Authorization": "Bearer t"}).json()

    @patch.object(modelo, "redactar", return_value=Respuesta("Rosa Quispe inició sesión a las 07:15.", "prueba"))
    @patch.object(modelo, "elegir", return_value={"herramienta": "sesiones_operador", "periodo": "hoy", "fecha": None,
                                                  "trabajador": "Rosa", "por": "modelo"})
    def test_el_administrador_recibe_la_hora_verificada(self, *_):
        hoy = datetime.now(herramientas.LIMA).date()
        self.usar("ADMIN", {hoy.isoformat(): [sesion(1, hoy, "06:02", "Rosa Quispe")]})
        r = self.preguntar("¿cuál fue el último inicio de sesión de Rosa?")
        self.assertEqual((r["herramienta"], r["origen"]), ("sesiones_operador", "plantilla"))  # 07:15 no está
        self.assertIn("06:02", r["respuesta"])

    @patch.object(modelo, "elegir", return_value={"herramienta": "sesiones_operador", "periodo": "hoy", "fecha": None,
                                                  "trabajador": "Rosa", "por": "modelo"})
    def test_el_dueno_no_puede_usarla(self, *_):
        self.usar("DUENO", {})
        self.assertEqual(self.preguntar("¿cuál fue el último inicio de sesión de Rosa?")["herramienta"],
                         "fuera_de_alcance")


if __name__ == "__main__":
    unittest.main()
