"""
En el centro el dueño nombra la sede como la conoce («sede norte»), no por su código (docs/v2/backend.md 4.22). Los
nombres salen de GET /api/v1/sedes del centro; si el centro no responde, quedan los códigos.
"""
import unittest
from unittest.mock import patch

import httpx
from fastapi.testclient import TestClient

from asistente import app as servicio
from asistente import config, modelo, sedes
from asistente.api_grifo import ClienteGrifo

NOMBRES = {"E01": "Estación principal", "E02": "Sede Norte", "E03": "Sede Sur"}
PANORAMA = {"senales": [], "pronostico": None, "alertas": []}


class NombradasTests(unittest.TestCase):

    def nombradas(self, pregunta: str) -> list[str]:
        return sedes.nombradas(pregunta, NOMBRES)

    def test_por_su_nombre_completo_sin_tildes_ni_mayusculas(self):
        for pregunta in ("precios de hoy en la sede norte", "¿Cuánto vendió la SEDE NORTE?", "ventas de Sede Norté"):
            self.assertEqual(self.nombradas(pregunta), ["E02"], pregunta)
        self.assertEqual(self.nombradas("¿cómo va la estacion principal?"), ["E01"])

    def test_por_su_codigo(self):
        self.assertEqual(self.nombradas("¿cuánto se vendió hoy en e02?"), ["E02"])

    def test_por_la_palabra_que_la_distingue_despues_de_una_preposicion(self):
        self.assertEqual(self.nombradas("¿y en norte?"), ["E02"])
        self.assertEqual(self.nombradas("ventas de la principal"), ["E01"])
        self.assertEqual(self.nombradas("el grifo del sur vendió poco"), ["E03"])

    def test_una_palabra_parecida_no_nombra_una_sede(self):
        for pregunta in ("¿qué surtidor vende más?", "¿cuál es el principal problema de hoy?",
                         "el viento norte no importa", "¿está todo bien?"):
            self.assertEqual(self.nombradas(pregunta), [], pregunta)

    def test_dos_sedes_nombradas_se_devuelven_las_dos(self):
        self.assertEqual(self.nombradas("compara la sede norte con la sede sur"), ["E02", "E03"])

    def test_sin_nombres_solo_valen_los_codigos(self):
        self.assertEqual(sedes.nombradas("ventas en la sede norte", {"E02": "E02"}), [])
        self.assertEqual(sedes.nombradas("ventas en E02", {"E02": "E02"}), ["E02"])

    def test_toda_la_empresa(self):
        for pregunta in ("¿y en todas las sedes?", "precios de toda la empresa", "en todos los grifos"):
            self.assertTrue(sedes.de_toda_la_empresa(pregunta), pregunta)
        self.assertFalse(sedes.de_toda_la_empresa("¿cuánto vendió toda la semana la sede norte?"))


class CentroTests(unittest.TestCase):

    def setUp(self):
        self.rutas = []
        self.centro_caido = False
        original = ClienteGrifo.__init__

        def responder(peticion: httpx.Request) -> httpx.Response:
            self.rutas.append((peticion.url.host, peticion.url.path))
            if peticion.url.path == "/api/v1/auth/yo":
                return httpx.Response(200, json={"rol": "DUENO", "nombre": "Ana Torres", "username": "ana"})
            if peticion.url.path == "/api/v1/sedes":
                if self.centro_caido:
                    return httpx.Response(503, json={"detail": "caído"})
                return httpx.Response(200, json=[{"codigo": c, "nombre": n} for c, n in NOMBRES.items()])
            if peticion.url.path == "/api/v1/precios/panorama":
                return httpx.Response(200, json=PANORAMA)
            if peticion.url.path == "/api/v1/productos":
                return httpx.Response(200, json=[])
            if peticion.url.path == "/api/v1/monitoreo/resumen":
                return httpx.Response(200, json={"detalle": []})
            return httpx.Response(404, json={"detail": "no simulado"})

        def crear(s, token, base=None, transporte=None):
            original(s, token, base, httpx.MockTransport(responder))
        sedes.olvidar()
        for parche in (patch.object(ClienteGrifo, "__init__", crear),
                       patch.object(config, "SEDES", {c: f"http://api-{c.lower()}:8081" for c in NOMBRES}),
                       patch.object(config, "CENTRO_URL", "http://centro:8083"),
                       patch.object(modelo, "_chat", side_effect=modelo.ModeloNoDisponible("sin modelo"))):
            parche.start()
            self.addCleanup(parche.stop)
        self.addCleanup(sedes.olvidar)

    def preguntar(self, texto, **extra) -> dict:
        r = TestClient(servicio.app).post("/api/v1/asistente/preguntar", json={"pregunta": texto} | extra,
                                          headers={"Authorization": "Bearer t"})
        self.assertEqual(r.status_code, 200, r.text)
        return r.json()

    def test_los_precios_de_una_sede_nombrada_van_a_esa_sede(self):
        cuerpo = self.preguntar("Dame los precios referenciales para el día de hoy en la sede norte")
        self.assertEqual((cuerpo["herramienta"], cuerpo["sede"], cuerpo["sedeNombre"]), ("precios", "E02", "Sede Norte"))
        self.assertTrue(cuerpo["respuesta"].startswith("Sede Norte (E02)"), cuerpo["respuesta"])
        self.assertIn(("api-e02", "/api/v1/auth/yo"), self.rutas)
        self.assertNotIn("api-e01", {host for host, _ in self.rutas})
        self.assertEqual(cuerpo["contexto"]["sede"], "E02")

    def test_sin_sede_pide_elegir_diciendo_los_nombres(self):
        cuerpo = self.preguntar("¿cuánto se vendió hoy?")
        self.assertEqual(cuerpo["eleccion"], "sede")
        for nombre in ("Estación principal", "Sede Norte", "Sede Sur", "E02"):
            self.assertIn(nombre, cuerpo["respuesta"])

    def test_dos_sedes_nombradas_piden_elegir_una(self):
        cuerpo = self.preguntar("compara las ventas de la sede norte con la sede sur")
        self.assertEqual(cuerpo["eleccion"], "sede")
        self.assertEqual({host for host, _ in self.rutas} - {"centro"}, set())

    def test_un_seguimiento_sin_sede_usa_la_del_turno_anterior(self):
        turno = {"pregunta": "precios en la sede norte", "herramienta": "precios", "periodo": "hoy", "sede": "E02"}
        cuerpo = self.preguntar("¿y la próxima lista?", historial=[turno])
        self.assertEqual(cuerpo["sede"], "E02")

    def test_toda_la_empresa_suelta_la_sede_del_turno_anterior(self):
        turno = {"pregunta": "precios en la sede norte", "herramienta": "precios", "periodo": "hoy", "sede": "E02"}
        cuerpo = self.preguntar("¿y la próxima lista en toda la empresa?", historial=[turno])
        self.assertNotIn("sede", cuerpo)
        self.assertEqual(cuerpo["herramienta"], "precios")

    def test_la_sede_de_la_pregunta_gana_a_la_del_turno_anterior(self):
        turno = {"pregunta": "precios en la sede norte", "herramienta": "precios", "periodo": "hoy", "sede": "E02"}
        self.assertEqual(self.preguntar("¿y los precios de la sede sur?", historial=[turno])["sede"], "E03")

    def test_con_el_centro_caido_siguen_valiendo_los_codigos(self):
        self.centro_caido = True
        self.assertEqual(self.preguntar("¿próxima lista de precios en E02?", sede=None)["sede"], "E02")

    def test_un_saludo_en_el_centro_no_pide_sede(self):
        cuerpo = self.preguntar("hola")
        self.assertEqual(cuerpo["herramienta"], "conversacion")
        self.assertIn("Ana", cuerpo["respuesta"])
        self.assertNotIn("sede", cuerpo)

    def test_los_nombres_se_piden_una_vez_y_se_recuerdan(self):
        self.preguntar("hola")
        self.preguntar("hola")
        self.assertEqual([ruta for _, ruta in self.rutas].count("/api/v1/sedes"), 1)


class EnUnaSedeTests(unittest.TestCase):

    def test_en_una_sede_no_se_buscan_nombres_ni_se_antepone_nada(self):
        rutas = []
        original = ClienteGrifo.__init__

        def responder(peticion: httpx.Request) -> httpx.Response:
            rutas.append(peticion.url.path)
            if peticion.url.path == "/api/v1/auth/yo":
                return httpx.Response(200, json={"rol": "DUENO"})
            return httpx.Response(404, json={"detail": "no simulado"})
        with (patch.object(ClienteGrifo, "__init__", lambda s, token, base=None, transporte=None:
                           original(s, token, "http://api", httpx.MockTransport(responder))),
              patch.object(config, "SEDES", {}),
              patch.object(modelo, "_chat", side_effect=modelo.ModeloNoDisponible("sin modelo"))):
            r = TestClient(servicio.app).post("/api/v1/asistente/preguntar", json={"pregunta": "hola"},
                                              headers={"Authorization": "Bearer t"}).json()
        self.assertNotIn("/api/v1/sedes", rutas)
        self.assertNotIn("sedeNombre", r)


if __name__ == "__main__":
    unittest.main()


class NombradasTrasLaRevisionTests(unittest.TestCase):

    def test_una_palabra_comun_no_nombra_una_sede_si_le_sigue_un_sustantivo(self):
        for pregunta in ("ventas de hoy del principal combustible", "¿quién es el operador de la principal isla?",
                         "precios en el sur del país", "ventas de sur a norte"):
            self.assertEqual(sedes.nombradas(pregunta, NOMBRES), [], pregunta)
        self.assertEqual(sedes.nombradas("¿cuánto se vendió en norte ayer?", NOMBRES), ["E02"])

    def test_en_un_seguimiento_vale_la_palabra_suelta(self):
        for pregunta in ("¿y la norte?", "¿y norte?", "norte"):
            self.assertEqual(sedes.nombradas(pregunta, NOMBRES, suelto=True), ["E02"], pregunta)
        self.assertEqual(sedes.nombradas("¿y la norte?", NOMBRES), [])

    def test_si_un_nombre_contiene_a_otro_gana_el_mas_largo(self):
        de = {"E03": "Grifo San Juan", "E04": "Grifo San Juan de Lurigancho", "E05": "Sede Lima Norte", "E02": "Sede Norte"}
        self.assertEqual(sedes.nombradas("ventas en san juan de lurigancho", de), ["E04"])
        self.assertEqual(sedes.nombradas("ventas en san juan", de), ["E03"])
        self.assertEqual(sedes.nombradas("¿cuánto vendió la sede lima norte?", de), ["E05"])
        self.assertEqual(sedes.nombradas("¿cuánto vendió la sede norte?", de), ["E02"])

    def test_la_pregunta_habla_de_sedes(self):
        for pregunta in ("¿y en la otra sede?", "¿y en las demás sedes?", "¿y en total?", "¿y en la sede Chiclayo?",
                         "¿cuánto vendió Sede Nrote?", "¿y en ambas?"):
            self.assertTrue(sedes.habla_de_sedes(pregunta, NOMBRES), pregunta)
        for pregunta in ("¿y ayer?", "¿y la próxima lista?", "gracias"):
            self.assertFalse(sedes.habla_de_sedes(pregunta, NOMBRES), pregunta)


class CentroTrasLaRevisionTests(CentroTests):

    TURNO_SUR = {"pregunta": "precios en la sede sur", "herramienta": "precios", "periodo": "hoy", "sede": "E03"}

    def test_no_hereda_la_sede_si_la_pregunta_nombra_otra_que_no_se_reconoce(self):
        for pregunta in ("¿y los precios en la sede Chiclayo?", "¿y los precios en la otra sede?",
                         "¿y los precios de Sede Nrote?", "¿y los precios en total?"):
            cuerpo = self.preguntar(pregunta, historial=[self.TURNO_SUR])
            self.assertNotEqual(cuerpo.get("sede"), "E03", pregunta)

    def test_en_un_seguimiento_la_palabra_suelta_cambia_de_sede(self):
        self.assertEqual(self.preguntar("¿y la norte?", historial=[self.TURNO_SUR])["sede"], "E02")

    def test_contestar_al_aviso_con_el_nombre_de_la_sede_responde_la_pregunta_pendiente(self):
        aviso = self.preguntar("¿cuánto stock queda en los tanques?")
        self.assertEqual(aviso["eleccion"], "sede")
        self.assertEqual((aviso["contexto"]["herramienta"], aviso["contexto"]["sede"]), ("tanques", None))
        turno = {"pregunta": "¿cuánto stock queda en los tanques?"} | aviso["contexto"]
        for contestacion in ("Sede Norte", "E02", "la norte"):
            cuerpo = self.preguntar(contestacion, historial=[turno])
            self.assertEqual((cuerpo["herramienta"], cuerpo["sede"]), ("tanques", "E02"), contestacion)

    def test_un_fallo_del_centro_no_se_reintenta_en_cada_pregunta(self):
        self.centro_caido = True
        self.preguntar("precios en E02")
        self.preguntar("precios en E02")
        self.assertEqual([ruta for _, ruta in self.rutas].count("/api/v1/sedes"), 1)
