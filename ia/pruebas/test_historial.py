"""
El historial del asistente (docs/v2/backend.md 4.12): cada pregunta y su respuesta quedan guardadas en un archivo de la
máquina del asistente, por persona. Se leen al abrir el asistente, sobreviven a un reinicio y cada quien ve solo lo suyo.
"""
import os
import tempfile
import unittest
from unittest.mock import patch

import httpx
from fastapi.testclient import TestClient

from asistente import app as servicio
from asistente import config, historial, modelo
from asistente.api_grifo import ClienteGrifo

RESPUESTA = {"respuesta": "No hubo ventas hoy.", "herramienta": "ventas", "origen": "plantilla",
             "bloques": [{"titulo": "No hubo ventas hoy.", "grupos": [], "nota": None}], "resumen": None,
             "generadoEn": "2026-11-27T21:32:00-05:00", "contexto": {"herramienta": "ventas", "periodo": "hoy"},
             "datos": {"mucho": "detalle"}}


class ConArchivo(unittest.TestCase):

    def setUp(self):
        carpeta = tempfile.TemporaryDirectory()
        self.addCleanup(carpeta.cleanup)
        self.ruta = os.path.join(carpeta.name, "historial.db")
        parche = patch.object(config, "HISTORIAL", self.ruta)
        parche.start()
        self.addCleanup(parche.stop)


class ArchivoTests(ConArchivo):

    def test_guarda_y_devuelve_en_orden_solo_lo_de_esa_persona(self):
        historial.guardar("ADMIN:manuel", "¿ventas de hoy?", RESPUESTA)
        historial.guardar("DUENO:ana", "¿y los tanques?", RESPUESTA)
        historial.guardar("ADMIN:manuel", "¿y ayer?", RESPUESTA, inicio=True)
        pagina = historial.leer("ADMIN:manuel")
        self.assertEqual([t["pregunta"] for t in pagina["turnos"]], ["¿ventas de hoy?", "¿y ayer?"])
        self.assertEqual([t["inicio"] for t in pagina["turnos"]], [False, True])
        self.assertFalse(pagina["hayMas"])
        turno = pagina["turnos"][0]
        self.assertEqual(turno["respuesta"]["bloques"], RESPUESTA["bloques"])
        self.assertEqual(turno["respuesta"]["contexto"], RESPUESTA["contexto"])
        self.assertNotIn("datos", turno["respuesta"])   # el detalle crudo no se guarda: solo lo que se pinta
        self.assertRegex(turno["cuando"], r"^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}[-+]\d{2}:\d{2}$")

    def test_sobrevive_a_un_reinicio(self):
        historial.guardar("ADMIN:manuel", "¿ventas de hoy?", RESPUESTA)
        self.assertTrue(os.path.exists(self.ruta))
        self.assertEqual(len(historial.leer("ADMIN:manuel")["turnos"]), 1)   # cada lectura abre el archivo de nuevo

    def test_se_lee_por_paginas_de_la_mas_reciente_hacia_atras(self):
        for i in range(7):
            historial.guardar("ADMIN:manuel", f"pregunta {i}", RESPUESTA)
        ultima = historial.leer("ADMIN:manuel", limite=3)
        self.assertEqual([t["pregunta"] for t in ultima["turnos"]], ["pregunta 4", "pregunta 5", "pregunta 6"])
        self.assertTrue(ultima["hayMas"])
        anterior = historial.leer("ADMIN:manuel", antes=ultima["turnos"][0]["id"], limite=3)
        self.assertEqual([t["pregunta"] for t in anterior["turnos"]], ["pregunta 1", "pregunta 2", "pregunta 3"])
        primera = historial.leer("ADMIN:manuel", antes=anterior["turnos"][0]["id"], limite=3)
        self.assertEqual(([t["pregunta"] for t in primera["turnos"]], primera["hayMas"]), (["pregunta 0"], False))

    def test_solo_se_conservan_los_ultimos_turnos_de_cada_persona(self):
        with patch.object(historial, "MAXIMO", 3):
            for i in range(5):
                historial.guardar("ADMIN:manuel", f"pregunta {i}", RESPUESTA)
            historial.guardar("DUENO:ana", "la de ana", RESPUESTA)
        self.assertEqual([t["pregunta"] for t in historial.leer("ADMIN:manuel")["turnos"]],
                         ["pregunta 2", "pregunta 3", "pregunta 4"])
        self.assertEqual(len(historial.leer("DUENO:ana")["turnos"]), 1)

    def test_borrar_quita_solo_lo_de_esa_persona(self):
        historial.guardar("ADMIN:manuel", "a", RESPUESTA)
        historial.guardar("DUENO:ana", "b", RESPUESTA)
        self.assertEqual(historial.borrar("ADMIN:manuel"), 1)
        self.assertEqual(historial.leer("ADMIN:manuel")["turnos"], [])
        self.assertEqual(len(historial.leer("DUENO:ana")["turnos"]), 1)

    def test_sin_archivo_configurado_no_guarda_ni_falla(self):
        with patch.object(config, "HISTORIAL", ""):
            self.assertFalse(historial.guardar("ADMIN:manuel", "a", RESPUESTA))
            self.assertEqual(historial.leer("ADMIN:manuel"), {"turnos": [], "hayMas": False})
            self.assertEqual(historial.borrar("ADMIN:manuel"), 0)

    def test_si_el_archivo_no_se_puede_escribir_no_lanza(self):
        with patch.object(config, "HISTORIAL", "/carpeta/que/no/existe/historial.db"):
            self.assertFalse(historial.guardar("ADMIN:manuel", "a", RESPUESTA))
            self.assertEqual(historial.leer("ADMIN:manuel"), {"turnos": [], "hayMas": False})

    def test_la_copia_para_el_respaldo_es_un_archivo_que_se_puede_abrir(self):
        import io
        import sqlite3
        salida = io.BytesIO()
        self.assertFalse(historial.copiar(salida))   # aún no hay archivo
        historial.guardar("ADMIN:manuel", "a", RESPUESTA)
        self.assertTrue(historial.copiar(salida))
        copia = self.ruta + ".copia"
        with open(copia, "wb") as archivo:
            archivo.write(salida.getvalue())
        with sqlite3.connect(copia) as conexion:
            self.assertEqual(conexion.execute("SELECT quien, pregunta FROM turno").fetchall(), [("ADMIN:manuel", "a")])

    def test_la_identidad_sale_del_rol_y_el_usuario_y_sin_usuario_no_hay(self):
        self.assertEqual(historial.quien({"rol": "ADMIN", "username": " Manuel "}), "ADMIN:manuel")
        self.assertIsNone(historial.quien({"rol": "ADMIN"}))
        self.assertIsNone(historial.quien({"rol": "ADMIN", "username": "  "}))


ELIGE_CHARLA = {"herramienta": "conversacion", "periodo": "hoy", "fecha": None, "por": "modelo"}


class ServicioTests(ConArchivo):

    def setUp(self):
        super().setUp()
        self.usuarios = {"t-manuel": {"rol": "ADMIN", "username": "manuel", "nombre": "Manuel Paz"},
                         "t-rosa": {"rol": "ADMIN", "username": "rosa", "nombre": "Rosa Díaz"},
                         "t-operador": {"rol": "OPERADOR", "username": "luis"}}
        self.bases = []

        def responder(peticion: httpx.Request) -> httpx.Response:
            self.bases.append(peticion.url.host)
            yo = self.usuarios.get(peticion.headers["Authorization"].removeprefix("Bearer "))
            if peticion.url.path == "/api/v1/auth/yo":
                return httpx.Response(200, json=yo) if yo else httpx.Response(401, json={"detail": "Sesión vencida"})
            return httpx.Response(404, json={"detail": "no simulado"})
        original, transporte = ClienteGrifo.__init__, httpx.MockTransport(responder)
        for parche in (patch.object(ClienteGrifo, "__init__", lambda s, token, base=None, transporte_=None:
                                    original(s, token, base or "http://api", transporte)),
                       patch.object(config, "SEDES", {}),
                       patch.object(modelo, "elegir", return_value=dict(ELIGE_CHARLA)),
                       patch.object(modelo, "conversar", side_effect=modelo.ModeloNoDisponible("sin modelo"))):
            parche.start()
            self.addCleanup(parche.stop)
        self.cliente = TestClient(servicio.app)

    def preguntar(self, texto, token="t-manuel", **mas):
        return self.cliente.post("/api/v1/asistente/preguntar", json={"pregunta": texto} | mas,
                                 headers={"Authorization": f"Bearer {token}"})

    def leer(self, token="t-manuel", **params):
        return self.cliente.get("/api/v1/asistente/historial", params=params, headers={"Authorization": f"Bearer {token}"})

    def test_cada_pregunta_respondida_queda_en_el_historial_de_quien_pregunta(self):
        respuesta = self.preguntar("hola").json()
        self.preguntar("gracias", nueva=True)
        self.preguntar("hola", token="t-rosa")
        pagina = self.leer().json()
        self.assertEqual([(t["pregunta"], t["inicio"]) for t in pagina["turnos"]], [("hola", False), ("gracias", True)])
        guardada = pagina["turnos"][0]["respuesta"]
        self.assertEqual((guardada["respuesta"], guardada["bloques"], guardada["herramienta"]),
                         (respuesta["respuesta"], respuesta["bloques"], "conversacion"))
        self.assertEqual([t["pregunta"] for t in self.leer("t-rosa").json()["turnos"]], ["hola"])

    def test_cada_respuesta_lleva_su_gesto_y_queda_guardado(self):
        self.assertEqual(self.preguntar("hola").json()["gesto"], "tranquilo")
        self.assertEqual(self.leer().json()["turnos"][0]["respuesta"]["gesto"], "tranquilo")

    def test_la_respuesta_dice_con_que_numero_quedo_guardada(self):
        self.assertEqual(self.preguntar("hola").json()["turnoId"], self.leer().json()["turnos"][0]["id"])

    def test_una_pregunta_que_falla_no_se_guarda(self):
        self.assertEqual(self.preguntar("hola", token="t-vencido").status_code, 401)
        self.assertEqual(self.preguntar("hola", token="t-operador").status_code, 403)
        self.assertEqual(historial.leer("OPERADOR:luis")["turnos"], [])

    def test_si_el_historial_falla_la_pregunta_se_responde_igual(self):
        with patch.object(historial, "guardar", side_effect=RuntimeError("disco lleno")):  # el servicio lo llama por el módulo
            r = self.preguntar("hola")
        self.assertEqual(r.status_code, 200)
        self.assertIsNone(r.json()["turnoId"])

    def test_sin_sesion_o_con_otro_rol_no_se_lee_ni_se_borra(self):
        self.preguntar("hola")
        self.assertEqual(self.cliente.get("/api/v1/asistente/historial").status_code, 401)
        self.assertEqual(self.leer("t-vencido").status_code, 401)
        self.assertEqual(self.leer("t-operador").status_code, 403)
        self.assertEqual(self.cliente.delete("/api/v1/asistente/historial",
                                             headers={"Authorization": "Bearer t-operador"}).status_code, 403)
        self.assertEqual(len(self.leer().json()["turnos"]), 1)

    def test_borrar_quita_lo_propio_y_dice_cuanto(self):
        self.preguntar("hola")
        self.preguntar("gracias")
        self.preguntar("hola", token="t-rosa")
        r = self.cliente.delete("/api/v1/asistente/historial", headers={"Authorization": "Bearer t-manuel"})
        self.assertEqual((r.status_code, r.json()), (200, {"borrados": 2}))
        self.assertEqual(self.leer().json()["turnos"], [])
        self.assertEqual(len(self.leer("t-rosa").json()["turnos"]), 1)

    def test_las_paginas_se_piden_con_antes_y_limite_acotados(self):
        for i in range(4):
            self.preguntar(f"hola {i}")
        pagina = self.leer(limite=2).json()
        self.assertEqual(([t["pregunta"] for t in pagina["turnos"]], pagina["hayMas"]), (["hola 2", "hola 3"], True))
        anterior = self.leer(limite=2, antes=pagina["turnos"][0]["id"]).json()
        self.assertEqual([t["pregunta"] for t in anterior["turnos"]], ["hola 0", "hola 1"])
        for malo in ({"limite": 0}, {"limite": 101}, {"antes": 0}, {"limite": "x"}):
            self.assertEqual(self.leer(**malo).status_code, 422, malo)

    def test_en_el_centro_la_identidad_sale_de_ms_central_y_solo_entra_el_dueno(self):
        self.usuarios["t-dueno"] = {"rol": "DUENO", "username": "ana", "nombre": "Ana Torres"}
        with patch.object(config, "SEDES", {"E01": "http://e01.prueba"}), \
                patch.object(config, "CENTRO_URL", "http://centro.prueba"):
            self.assertEqual(self.preguntar("hola", token="t-dueno").status_code, 200)
            self.bases.clear()
            pagina = self.leer("t-dueno")
            self.assertEqual(self.bases, ["centro.prueba"])
            self.assertEqual([t["pregunta"] for t in pagina.json()["turnos"]], ["hola"])
            self.assertEqual(self.leer("t-manuel").status_code, 403)


if __name__ == "__main__":
    unittest.main()
