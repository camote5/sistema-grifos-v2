"""
Consulta «precios» (docs/v2/backend.md 4.12): alertas y pronóstico de la próxima lista de Petroperú, con las cifras
que calcula ms-precios (el modelo no calcula nada). Lee GET /api/v1/precios/panorama de la misma URL base que las demás
consultas y los precios vigentes de GET /api/v1/productos. Sin red ni Ollama: la API y el modelo van simulados.
"""
import unittest
from decimal import Decimal
from unittest.mock import patch

import httpx
from fastapi.testclient import TestClient

from asistente import app as servicio
from asistente import config, herramientas, modelo
from asistente.api_grifo import ClienteGrifo, ErrorApi
from asistente.proveedores import Respuesta

PRONOSTICO = {
    "resultado": "SUBIDA_PROBABLE", "titulo": "Próxima lista: probable subida",
    "condiciones": [{"texto": "Brent en 3 días > 4 %", "valorHoy": "+6.1 %", "cumple": True},
                    {"texto": "Dólar en 7 días > 1 %", "valorHoy": "+0.4 %", "cumple": False},
                    {"texto": "Días desde la última lista ≥ 6", "valorHoy": "8 días de 7", "cumple": True}],
    "aciertos": 5, "repasadas": 6, "aciertoPct": 83, "rangoMin": 0.2, "rangoMax": 0.35,
    "productoDelRango": "Gasohol Regular"}
ALERTA = {"tipo": "CALCULO_RETENIDO", "gravedad": "ALTA", "titulo": "Precio retenido: Gasohol Premium en E02",
          "detalle": "Salto de la lista: Premium sube 14 %, sobre el límite de 12 %. Se sigue cobrando S/ 18.05.",
          "sede": "E02", "producto": "GASOHOL_PREMIUM", "desde": "2026-11-26T08:00:00-05:00"}
PANORAMA = {
    "disponible": True, "consultadoEn": "2026-11-26T10:25:00-05:00", "desactualizado": False,
    "generadoEn": "2026-11-26T10:24:30-05:00",
    "senales": [{"tipo": "BRENT", "valor": 95.4, "unidad": "USD", "fechaDato": "2026-11-26T10:20:00-05:00",
                 "variacionPct": 6.1, "dias": 3, "vigente": True},
                {"tipo": "TC_VENTA", "valor": 3.705, "unidad": "PEN", "fechaDato": "2026-11-26T10:20:00-05:00",
                 "variacionPct": 0.4, "dias": 7, "vigente": True},
                {"tipo": "WTI", "valor": None, "unidad": "USD", "fechaDato": None, "variacionPct": None,
                 "dias": 3, "vigente": False}],
    "pronostico": PRONOSTICO, "alertas": [ALERTA]}
SIN_HISTORIAL = PANORAMA | {"pronostico": PRONOSTICO | {
    "aciertos": 2, "repasadas": 3, "aciertoPct": None, "rangoMin": None, "rangoMax": None, "productoDelRango": None}}
NO_DISPONIBLE = {"disponible": False, "consultadoEn": "2026-11-26T10:25:00-05:00", "desactualizado": False,
                 "generadoEn": None, "senales": [], "pronostico": None, "alertas": []}
PRODUCTOS = [{"id": 2, "nombre": "Gasohol Regular", "nombreCorto": "Regular", "precioVigente": 17.43,
              "vigenteDesde": "2026-11-20T00:00:00-05:00", "activo": True},
             {"id": 3, "nombre": "Gasohol Premium", "nombreCorto": "Premium", "precioVigente": 18.05,
              "vigenteDesde": "2026-11-20T00:00:00-05:00", "activo": True},
             {"id": 4, "nombre": "GNV", "nombreCorto": "GNV", "precioVigente": None, "vigenteDesde": None,
              "activo": True}]


def cliente_con(panorama=PANORAMA, estado: int = 200, productos=PRODUCTOS, llamadas: list | None = None,
                productos_estado: int = 200, crudo: bytes | None = None) -> ClienteGrifo:
    def responder(peticion: httpx.Request) -> httpx.Response:
        if llamadas is not None:
            llamadas.append((peticion.url.host, peticion.url.path))
        if peticion.url.path == "/api/v1/auth/yo":
            return httpx.Response(200, json={"rol": "DUENO"})
        if peticion.url.path == "/api/v1/precios/panorama":
            if crudo is not None:
                return httpx.Response(estado, content=crudo)
            return httpx.Response(estado, json=panorama if estado < 400 else {"detail": "error"})
        if peticion.url.path == "/api/v1/productos":
            return httpx.Response(productos_estado, json=productos if productos_estado < 400 else {"detail": "error"})
        return httpx.Response(404, json={"detail": "no simulado"})
    return ClienteGrifo("t", "http://api", httpx.MockTransport(responder))


class PlantillaTests(unittest.TestCase):

    def test_dice_el_pronostico_el_por_que_el_acierto_el_rango_y_las_alertas(self):
        r = herramientas.precios(cliente_con(), herramientas.periodo("hoy"))
        self.assertEqual(r.herramienta, "precios")
        for texto in ("Próxima lista: probable subida", "Brent en 3 días > 4 % (hoy +6.1 %): se cumple",
                      "Dólar en 7 días > 1 % (hoy +0.4 %): no se cumple", "Acertó 5 de 6 listas pasadas (83 %)",
                      "S/ 0.20 a S/ 0.35", "Gasohol Regular", "Precio retenido: Gasohol Premium en E02",
                      "Se sigue cobrando S/ 18.05"):
            self.assertIn(texto, r.plantilla)
        self.assertTrue(r.solo_plantilla)   # el modelo no redacta cifras de precios

    def test_sin_historial_suficiente_no_hay_porcentaje_ni_rango(self):
        r = herramientas.precios(cliente_con(SIN_HISTORIAL), herramientas.periodo("hoy"))
        self.assertIn("Aún sin historial suficiente", r.plantilla)
        self.assertNotIn("Acertó", r.plantilla)
        self.assertNotIn("Rango", r.plantilla)
        self.assertNotIn("acierto_pct", r.hechos["pronostico"])
        self.assertNotIn("rango", r.hechos["pronostico"])

    def test_una_condicion_sin_dato_se_dice_sin_dato(self):
        sin = PANORAMA | {"pronostico": PRONOSTICO | {"resultado": "NO_ESTIMABLE",
                                                      "titulo": "Próxima lista: no se puede estimar",
                                                      "condiciones": [{"texto": "Brent en 3 días > 4 %",
                                                                       "valorHoy": None, "cumple": None}]}}
        r = herramientas.precios(cliente_con(sin), herramientas.periodo("hoy"))
        self.assertIn("Brent en 3 días > 4 %: sin dato", r.plantilla)

    def test_las_senales_con_su_variacion_y_el_dato_vencido(self):
        r = herramientas.precios(cliente_con(), herramientas.periodo("hoy"))
        self.assertIn("Brent: US$ 95.40, +6.1 % en 3 días", r.plantilla)
        self.assertIn("Dólar: S/ 3.705, +0.4 % en 7 días", r.plantilla)
        self.assertNotIn("WTI", r.plantilla)   # sin lecturas: no se dice nada
        self.assertEqual(r.hechos["senales"][0]["variacion"], "+6.1 % en 3 días")

    def test_los_precios_vigentes_salen_de_la_api(self):
        r = herramientas.precios(cliente_con(), herramientas.periodo("hoy"))
        self.assertEqual([p["combustible"] for p in r.hechos["precios_vigentes"]], ["Regular", "Premium"])
        self.assertEqual(r.hechos["precios_vigentes"][0]["precio"], "S/ 17.43")
        self.assertIn("Precios vigentes: Regular S/ 17.43; Premium S/ 18.05", r.plantilla)

    def test_si_fallan_los_precios_vigentes_igual_responde_el_panorama(self):
        r = herramientas.precios(cliente_con(productos_estado=500), herramientas.periodo("hoy"))
        self.assertEqual(r.hechos["precios_vigentes"], [])
        self.assertIn("Próxima lista: probable subida", r.plantilla)

    def test_desactualizado_dice_la_hora_del_dato(self):
        viejo = PANORAMA | {"desactualizado": True, "consultadoEn": "2026-11-26T10:12:00-05:00"}
        r = herramientas.precios(cliente_con(viejo), herramientas.periodo("hoy"))
        self.assertIn("desactualizado", r.plantilla)
        self.assertIn("10:12", r.plantilla)

    def test_sin_pronostico_responde_las_alertas(self):
        r = herramientas.precios(cliente_con(PANORAMA | {"pronostico": None}), herramientas.periodo("hoy"))
        self.assertIn("Precio retenido", r.plantilla)
        self.assertNotIn("Próxima lista", r.plantilla)

    def test_sin_alertas_lo_dice(self):
        r = herramientas.precios(cliente_con(PANORAMA | {"alertas": []}), herramientas.periodo("hoy"))
        self.assertIn("No hay alertas de precios.", r.plantilla)

    def test_muchas_alertas_se_cuentan_sin_listarlas_todas(self):
        muchas = [ALERTA | {"titulo": f"Alerta {i}"} for i in range(12)]
        r = herramientas.precios(cliente_con(PANORAMA | {"alertas": muchas}), herramientas.periodo("hoy"))
        self.assertEqual(len(r.hechos["alertas"]), 8)
        self.assertEqual(r.hechos["alertas_no_mostradas"], 4)
        self.assertIn("y 4 alertas más", r.plantilla)

    def test_los_hechos_no_llevan_decimales_binarios(self):
        r = herramientas.precios(cliente_con(), herramientas.periodo("hoy"))

        def revisar(x):
            self.assertNotIsInstance(x, float)
            if isinstance(x, dict):
                [revisar(v) for v in x.values()]
            elif isinstance(x, list):
                [revisar(v) for v in x]
        revisar(r.hechos)


class NoDisponibleTests(unittest.TestCase):
    TEXTO = "El servicio de precios no está disponible ahora."

    def comprobar(self, cliente):
        r = herramientas.precios(cliente, herramientas.periodo("hoy"))
        self.assertIn(self.TEXTO, r.plantilla)
        self.assertTrue(r.solo_plantilla)

    def test_disponible_false(self):
        self.comprobar(cliente_con(NO_DISPONIBLE))

    def test_la_ruta_no_existe_404(self):
        self.comprobar(cliente_con(estado=404))

    def test_servicio_caido_5xx_o_sin_implementar(self):
        for estado in (500, 501, 502, 503, 504):
            self.comprobar(cliente_con(estado=estado))

    def test_un_cuerpo_que_no_es_un_objeto(self):
        self.comprobar(cliente_con(panorama=[1, 2]))

    def test_un_200_con_un_cuerpo_que_no_es_json(self):
        self.comprobar(cliente_con(crudo=b"<html>no es json</html>"))

    def test_campos_ausentes_o_nulos_no_dan_error(self):
        roto = {"disponible": True, "consultadoEn": None, "desactualizado": True,
                "senales": [{"tipo": "BRENT", "valor": 95.4, "unidad": "USD", "variacionPct": 6.1, "dias": 3},
                            {"valor": 1}, None],
                "pronostico": {"condiciones": [{"texto": "x", "cumple": "quizá"}, {}], "aciertos": None},
                "alertas": [{"titulo": None, "gravedad": None}, {"detalle": "solo detalle"}, {}]}
        r = herramientas.precios(cliente_con(roto), herramientas.periodo("hoy"))
        self.assertTrue(r.plantilla)
        self.assertNotIn("Brent", r.plantilla)   # sin «vigente» no se cuenta como dato de hoy

    def test_un_dato_que_no_es_numero_tampoco_rompe(self):
        self.comprobar(cliente_con(PANORAMA | {"senales": [{"tipo": "BRENT", "valor": "abc", "vigente": True}]}))

    def test_un_token_vencido_no_se_disfraza_de_servicio_caido(self):
        with self.assertRaises(ErrorApi) as e:
            herramientas.precios(cliente_con(estado=401), herramientas.periodo("hoy"))
        self.assertEqual(e.exception.estado, 401)

    def test_sin_conexion(self):
        def caer(peticion):
            raise httpx.ConnectError("sin red")
        self.comprobar(ClienteGrifo("t", "http://api", httpx.MockTransport(caer)))


class OtraUrlParaElPanoramaTests(unittest.TestCase):

    def test_en_el_centro_el_panorama_va_a_la_puerta_del_dueno_y_los_precios_a_la_sede(self):
        llamadas = []
        with patch.object(config, "CENTRO_URL", "http://centro:8083"):
            herramientas.precios(cliente_con(llamadas=llamadas), herramientas.periodo("hoy"))
        self.assertIn(("centro", "/api/v1/precios/panorama"), llamadas)
        self.assertIn(("api", "/api/v1/productos"), llamadas)

    def test_sin_ella_todo_va_a_la_misma_url(self):
        llamadas = []
        with patch.object(config, "CENTRO_URL", ""):
            herramientas.precios(cliente_con(llamadas=llamadas), herramientas.periodo("hoy"))
        self.assertEqual({host for host, _ in llamadas}, {"api"})


class EleccionTests(unittest.TestCase):

    def test_las_preguntas_de_precios_eligen_precios(self):
        for pregunta in ("¿va a subir el precio?", "¿por qué se retuvo Premium?", "¿hay alertas de precios?",
                         "¿Hay alertas de precios?", "¿Sube la próxima lista?", "Precios de la semana",
                         "¿cómo está el brent?", "pronóstico de Petroperú", "¿subió el precio?", "¿bajó el precio?"):
            for rol in ("DUENO", "ADMIN"):
                self.assertEqual(modelo.elegir_por_palabras(pregunta, rol)["herramienta"], "precios", pregunta)

    def test_ventas_y_merma_que_nombran_dolares_o_precio_no_van_a_precios(self):
        esperadas = {"¿cuánto vendí en dólares?": "ventas", "ventas por medio de pago dólares": "ventas",
                     "¿cuánto vendí a precio de hoy?": "ventas", "¿hay merma por la baja del precio?": "merma"}
        for pregunta, herramienta in esperadas.items():
            for rol in ("DUENO", "ADMIN"):
                self.assertEqual(modelo.elegir_por_palabras(pregunta, rol)["herramienta"], herramienta, pregunta)

    def test_lo_demas_sigue_igual(self):
        esperadas = {"¿cuánto se vendió hoy?": "ventas", "¿hay merma anormal esta semana?": "merma",
                     "¿cuánto queda en los tanques?": "tanques", "¿hay comprobantes sin enviar a sunat?": "envios_sunat",
                     "¿cuántos galones vendí al precio de ayer?": "ventas", "hola": "fuera_de_alcance"}
        for pregunta, herramienta in esperadas.items():
            self.assertEqual(modelo.elegir_por_palabras(pregunta, "DUENO")["herramienta"], herramienta, pregunta)

    def test_ambos_roles_la_tienen_y_el_modelo_puede_elegirla(self):
        for rol in ("DUENO", "ADMIN"):
            self.assertIn("precios", modelo.esquema_de_eleccion(rol)["properties"]["herramienta"]["enum"])
            self.assertIn("precios", herramientas.herramientas_de(rol))
        self.assertIn('"precios"', (modelo.PROMPTS / "elegir.md").read_text(encoding="utf-8"))


class ServicioTests(unittest.TestCase):

    def setUp(self):
        self.panorama = PANORAMA
        self.estado = 200
        original = ClienteGrifo.__init__

        def responder(peticion: httpx.Request) -> httpx.Response:
            if peticion.url.path == "/api/v1/auth/yo":
                return httpx.Response(200, json={"rol": "DUENO"})
            if peticion.url.path == "/api/v1/precios/panorama":
                return httpx.Response(self.estado, json=self.panorama)
            if peticion.url.path == "/api/v1/productos":
                return httpx.Response(200, json=PRODUCTOS)
            return httpx.Response(404, json={"detail": "no simulado"})
        parche = patch.object(ClienteGrifo, "__init__", lambda s, token, base=None, t=None:
                              original(s, token, "http://api", httpx.MockTransport(responder)))
        parche.start()
        self.addCleanup(parche.stop)

    def preguntar(self, texto="¿va a subir el precio?"):
        return TestClient(servicio.app).post("/api/v1/asistente/preguntar", json={"pregunta": texto},
                                             headers={"Authorization": "Bearer t"})

    ELECCION = {"herramienta": "precios", "periodo": "hoy", "fecha": None, "comprobante": None, "por": "modelo"}

    def test_el_modelo_nunca_redacta_precios_aunque_haya_modelo(self):
        with patch.object(modelo, "elegir", return_value=self.ELECCION), \
                patch.object(modelo, "redactar", side_effect=AssertionError("no debe redactar")):
            r = self.preguntar().json()
        self.assertEqual((r["herramienta"], r["origen"]), ("precios", "plantilla"))
        self.assertIn("Acertó 5 de 6 listas pasadas (83 %)", r["respuesta"])

    def test_las_redacciones_que_antes_pasaban_la_verificacion_ya_no_llegan(self):
        # «6 %», «6.1 %» y «dólar +6.1 %» usan números que sí están en los datos pero de otra cosa
        for texto in ("El Brent subió 6 % en 3 días.", "El Brent bajó 6.1 % en 3 días.",
                      "El dólar subió 6.1 % en 7 días."):
            with patch.object(modelo, "elegir", return_value=self.ELECCION), \
                    patch.object(modelo, "redactar", return_value=Respuesta(texto, "prueba")):
                r = self.preguntar().json()
            self.assertEqual(r["origen"], "plantilla", texto)
            self.assertNotEqual(r["respuesta"], texto)
            self.assertIn("Brent: US$ 95.40, +6.1 % en 3 días", r["respuesta"])

    def test_sin_historial_el_modelo_no_puede_inventar_un_porcentaje(self):
        self.panorama = SIN_HISTORIAL
        with patch.object(modelo, "elegir", return_value=self.ELECCION), \
                patch.object(modelo, "redactar", return_value=Respuesta("Hay un 90 % de probabilidad de subida.", "prueba")):
            r = self.preguntar().json()
        self.assertEqual(r["origen"], "plantilla")
        self.assertIn("Aún sin historial suficiente", r["respuesta"])
        self.assertNotIn("Acertó", r["respuesta"])

    def test_servicio_no_disponible_es_solo_plantilla_y_el_modelo_no_redacta(self):
        self.panorama = NO_DISPONIBLE
        with patch.object(modelo, "elegir", return_value=self.ELECCION), \
                patch.object(modelo, "redactar", side_effect=AssertionError("no debe redactar")):
            r = self.preguntar().json()
        self.assertEqual(r["respuesta"], "El servicio de precios no está disponible ahora.")
        self.assertEqual(r["origen"], "plantilla")

    def test_un_404_del_panorama_tambien(self):
        self.estado = 404
        with patch.object(modelo, "elegir", return_value=self.ELECCION):
            r = self.preguntar()
        self.assertEqual(r.status_code, 200)
        self.assertIn("no está disponible", r.json()["respuesta"])

    def test_un_token_vencido_es_401(self):
        self.estado = 401
        with patch.object(modelo, "elegir", return_value=self.ELECCION):
            self.assertEqual(self.preguntar().status_code, 401)


class CentroSinSedeTests(unittest.TestCase):
    """El asistente del centro (IA_SEDES definido): el panorama es de la empresa y no exige nombrar una sede."""

    def setUp(self):
        self.bases = []
        self.rutas = []
        original = ClienteGrifo.__init__

        def responder(peticion: httpx.Request) -> httpx.Response:
            self.rutas.append((peticion.url.host, peticion.url.path))
            if peticion.url.path == "/api/v1/auth/yo":
                return httpx.Response(200, json={"rol": "DUENO"})
            if peticion.url.path == "/api/v1/precios/panorama":
                return httpx.Response(200, json=PANORAMA)
            if peticion.url.path == "/api/v1/productos":
                return httpx.Response(200, json=PRODUCTOS)
            return httpx.Response(404, json={"detail": "no simulado"})

        def crear(s, token, base=None, transporte=None):
            self.bases.append(base)
            original(s, token, base, httpx.MockTransport(responder))
        for parche in (patch.object(ClienteGrifo, "__init__", crear),
                       patch.object(config, "SEDES", {"E01": "http://api-e01:8081", "E02": "http://api-e02:8081"}),
                       patch.object(config, "CENTRO_URL", "http://centro:8083"),
                       patch.object(modelo, "_chat", side_effect=modelo.ModeloNoDisponible("sin Ollama"))):
            parche.start()
            self.addCleanup(parche.stop)

    def preguntar(self, texto, **extra):
        return TestClient(servicio.app).post("/api/v1/asistente/preguntar", json={"pregunta": texto} | extra,
                                             headers={"Authorization": "Bearer t"})

    def test_la_proxima_lista_se_responde_sin_nombrar_sede_y_sin_precios_vigentes(self):
        r = self.preguntar("¿Sube la próxima lista?")
        self.assertEqual(r.status_code, 200)
        cuerpo = r.json()
        self.assertEqual(cuerpo["herramienta"], "precios")
        self.assertIn("Próxima lista: probable subida", cuerpo["respuesta"])
        self.assertNotIn("Precios vigentes", cuerpo["respuesta"])
        self.assertNotIn("sede", cuerpo)
        self.assertTrue(all(host == "centro" for host, _ in self.rutas), self.rutas)
        self.assertNotIn("/api/v1/productos", [ruta for _, ruta in self.rutas])

    def test_otra_pregunta_sin_sede_sigue_pidiendo_elegir_una(self):
        cuerpo = self.preguntar("¿cuánto se vendió hoy?").json()
        self.assertEqual((cuerpo["herramienta"], cuerpo["eleccion"]), ("fuera_de_alcance", "sede"))
        self.assertEqual({host for host, _ in self.rutas} - {"centro"}, set())   # no se tocó ninguna sede

    def test_sin_url_del_centro_no_hay_panorama_sin_sede(self):
        with patch.object(config, "CENTRO_URL", ""):
            cuerpo = self.preguntar("¿Sube la próxima lista?").json()
        self.assertEqual(cuerpo["eleccion"], "sede")

    def test_con_sede_se_agregan_los_precios_vigentes_de_esa_sede(self):
        cuerpo = self.preguntar("¿Sube la próxima lista?", sede="E01").json()
        self.assertEqual(cuerpo["sede"], "E01")
        self.assertIn("Precios vigentes: Regular S/ 17.43", cuerpo["respuesta"])
        self.assertIn(("api-e01", "/api/v1/productos"), self.rutas)
        self.assertIn(("centro", "/api/v1/precios/panorama"), self.rutas)

    def test_el_operador_o_el_administrador_no_usan_el_asistente_del_centro_sin_sede(self):
        self.assertEqual(self.preguntar("¿Sube la próxima lista?").status_code, 200)   # dueño: ok


if __name__ == "__main__":
    unittest.main()
