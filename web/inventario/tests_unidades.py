"""
Unidades de medida de los combustibles (gal, L, m³) en tanques y combustibles:
1. El tanque mide capacidad y niveles en la unidad de su combustible, y la pantalla la muestra.
2. No se puede registrar un tanque con un combustible que se vende en otra unidad.
3. En pantalla se ve el símbolo (m³), nunca el código de la API (M3).
"""
from unittest.mock import patch

from django.test import SimpleTestCase

from acceso.simulacion import ApiSimulada, con_sesion, respuesta_api

API = "acceso.cliente_api.requests.request"
COMBUSTIBLES = [{"id": 3, "codigo": "G90", "nombre": "Gasohol 90", "tipo": "COMBUSTIBLE", "unidad": "GAL", "activo": True,
                 "precioVigente": "16.50"},
                {"id": 4, "codigo": "GNV", "nombre": "GNV", "tipo": "COMBUSTIBLE", "unidad": "M3", "activo": True,
                 "precioVigente": "1.65"}]
TANQUE_GNV = {"id": 5, "estacionId": 1, "estacionCodigo": "E01", "codigo": "TQ-GNV", "productoId": 4,
              "productoCodigo": "GNV", "productoNombre": "GNV", "capacidadGal": 3000, "nivelMinimoGal": 600,
              "nivelCriticoGal": 200, "activo": True, "creadoEn": "2026-01-01T08:00:00-05:00", "unidad": "M3"}


class UnidadesTests(SimpleTestCase):

    def setUp(self):
        con_sesion(self.client, "ADMIN")

    def test_el_tanque_nuevo_ofrece_las_unidades_de_los_combustibles(self):
        with patch(API, ApiSimulada({("GET", "/api/v1/productos"): respuesta_api(200, COMBUSTIBLES)})):
            respuesta = self.client.get("/inventario/tanques/nuevo/")
        for texto in ("Unidad de medida", "Galón (gal)", "Litro (L)", "Metro cúbico (m³)", "unidades-combustibles"):
            self.assertContains(respuesta, texto)

    def test_un_tanque_en_m3_muestra_m3_en_capacidad_y_niveles(self):
        api = ApiSimulada({("GET", "/api/v1/tanques/5"): respuesta_api(200, TANQUE_GNV)})
        with patch(API, api):
            respuesta = self.client.get("/inventario/tanques/5/")
        self.assertContains(respuesta, "capacidad 3,000 m³")
        self.assertContains(respuesta, "Nivel mínimo (m³)")
        self.assertNotContains(respuesta, "(gal)")

    def test_no_se_registra_un_tanque_con_un_combustible_de_otra_unidad(self):
        api = ApiSimulada({("GET", "/api/v1/productos"): respuesta_api(200, COMBUSTIBLES)})
        with patch(API, api):
            respuesta = self.client.post("/inventario/tanques/nuevo/", {
                "codigo": "TQ-9", "unidad": "GAL", "producto": "4", "capacidad": "3000", "nivel_minimo": "600",
                "nivel_critico": "200", "ramales": "1"})
        self.assertContains(respuesta, "Ese combustible no se vende en gal.", status_code=400)
        self.assertEqual(api.enviado("POST", "/api/v1/tanques"), "no se llamó")

    def test_un_tanque_de_gnv_se_registra_en_m3(self):
        api = ApiSimulada({("GET", "/api/v1/productos"): respuesta_api(200, COMBUSTIBLES),
                           ("POST", "/api/v1/tanques"): respuesta_api(201, TANQUE_GNV)})
        with patch(API, api):
            respuesta = self.client.post("/inventario/tanques/nuevo/", {
                "codigo": "TQ-GNV", "unidad": "M3", "producto": "4", "capacidad": "3000", "nivel_minimo": "600",
                "nivel_critico": "200", "ramales": "1"})
        self.assertRedirects(respuesta, "/inventario/tanques/", fetch_redirect_response=False)
        self.assertEqual(api.enviado("POST", "/api/v1/tanques")["productoId"], 4)

    def test_la_lista_de_tanques_y_de_combustibles_usan_el_simbolo(self):
        with patch(API, ApiSimulada({("GET", "/api/v1/tanques"): respuesta_api(200, [TANQUE_GNV])})):
            tanques = self.client.get("/inventario/tanques/")
        with patch(API, ApiSimulada({("GET", "/api/v1/productos"): respuesta_api(200, COMBUSTIBLES)})):
            combustibles = self.client.get("/inventario/productos/")
        self.assertContains(tanques, "3,000 m³")
        self.assertContains(combustibles, "m³")
        self.assertNotContains(combustibles, "<td>M3</td>", html=False)
