"""
Pruebas de GRIFO-28: mantenimiento de tanques y productos desde el panel. Criterios de aceptación:
1. Puedo listar, crear y editar tanques y productos.
2. Los datos se guardan a través de la API.
3. Los errores de la API se muestran en pantalla.

La API se simula. Los decimales viajan como texto ("16.50") para no pasar por float.
"""
from decimal import Decimal
from unittest.mock import patch

from django.test import SimpleTestCase

from acceso.simulacion import ApiSimulada, con_sesion, respuesta_api

API = "acceso.cliente_api.requests.request"

G90 = {"id": 3, "codigo": "G90", "nombre": "Gasohol 90", "tipo": "COMBUSTIBLE", "unidad": "GAL", "activo": True,
       "precioVigente": Decimal("16.50"), "vigenteDesde": "2026-10-10T08:00:00-05:00"}
AGUA = {"id": 4, "codigo": "AGUA", "nombre": "Agua 625 ml", "tipo": "TIENDA", "unidad": "UND", "activo": False,
        "precioVigente": None, "vigenteDesde": None}
HISTORIAL = [
    {"precio": Decimal("16.50"), "vigenteDesde": "2026-10-10T08:00:00-05:00", "vigenteHasta": None, "vigente": True},
    {"precio": Decimal("15.90"), "vigenteDesde": "2026-10-01T08:00:00-05:00",
     "vigenteHasta": "2026-10-10T08:00:00-05:00", "vigente": False},
]
TQ1 = {"id": 7, "codigo": "TQ-01", "productoId": 3, "productoCodigo": "G90", "productoNombre": "Gasohol 90",
       "capacidadGal": Decimal("10000.000"), "nivelMinimoGal": Decimal("2000.000"),
       "nivelCriticoGal": Decimal("1000.000"), "activo": True}


def api_de_productos(extra: dict | None = None) -> ApiSimulada:
    return ApiSimulada({
        ("GET", "/api/v1/productos"): respuesta_api(200, [G90, AGUA]),
        ("GET", "/api/v1/productos/3"): respuesta_api(200, G90),
        ("GET", "/api/v1/productos/3/precios"): respuesta_api(200, HISTORIAL),
        **(extra or {}),
    })


def api_de_tanques(extra: dict | None = None) -> ApiSimulada:
    return ApiSimulada({
        ("GET", "/api/v1/tanques"): respuesta_api(200, [TQ1]),
        ("GET", "/api/v1/tanques/7"): respuesta_api(200, TQ1),
        ("GET", "/api/v1/productos"): respuesta_api(200, [G90]),
        **(extra or {}),
    })


class ListadoDeProductosTests(SimpleTestCase):

    def test_el_cajero_ve_los_productos_con_su_precio_vigente(self):
        con_sesion(self.client, "DUENO")
        with patch(API, api_de_productos()):
            respuesta = self.client.get("/inventario/productos/")
        self.assertContains(respuesta, "Gasohol 90")
        self.assertContains(respuesta, "S/ 16.50")
        self.assertContains(respuesta, "Sin precio")
        self.assertNotContains(respuesta, "Nuevo producto")

    def test_el_filtro_por_tipo_se_envia_a_la_api(self):
        con_sesion(self.client, "ADMIN")
        api = api_de_productos()
        with patch(API, api):
            self.client.get("/inventario/productos/?tipo=COMBUSTIBLE")
        self.assertEqual(api.parametros("GET", "/api/v1/productos"), {"soloActivos": "false", "tipo": "COMBUSTIBLE"})

    def test_un_tipo_desconocido_se_ignora(self):
        con_sesion(self.client, "ADMIN")
        api = api_de_productos()
        with patch(API, api):
            self.client.get("/inventario/productos/?tipo=LUBRICANTE")
        self.assertEqual(api.parametros("GET", "/api/v1/productos"), {"soloActivos": "false"})


class AltaYEdicionDeProductosTests(SimpleTestCase):

    def setUp(self):
        con_sesion(self.client, "ADMIN")

    def test_el_admin_registra_un_producto_con_precio_exacto(self):
        api = api_de_productos({("POST", "/api/v1/productos"): respuesta_api(201, G90)})
        with patch(API, api):
            respuesta = self.client.post("/inventario/productos/nuevo/", {
                "codigo": "G90", "nombre": "Gasohol 90", "tipo": "COMBUSTIBLE", "unidad": "GAL", "precio": "16.50",
                "letra_ramal": "G"})
        self.assertRedirects(respuesta, "/inventario/productos/3/", fetch_redirect_response=False)
        self.assertEqual(api.enviado("POST", "/api/v1/productos"), {
            "codigo": "G90", "nombre": "Gasohol 90", "tipo": "COMBUSTIBLE", "unidad": "GAL", "precio": "16.50",
            "letraRamal": "G"})

    def test_sin_precio_inicial_se_envia_null(self):
        api = api_de_productos({("POST", "/api/v1/productos"): respuesta_api(201, AGUA)})
        with patch(API, api):
            self.client.post("/inventario/productos/nuevo/",
                             {"codigo": "AGUA", "nombre": "Agua", "tipo": "TIENDA", "unidad": "UND", "precio": ""})
        self.assertIsNone(api.enviado("POST", "/api/v1/productos")["precio"])

    def test_un_codigo_repetido_se_muestra_en_el_campo(self):
        problema = {"title": "Dato duplicado", "status": 409, "detail": "Ya existe un producto con el código G90"}
        with patch(API, api_de_productos({("POST", "/api/v1/productos"): respuesta_api(409, problema)})):
            respuesta = self.client.post("/inventario/productos/nuevo/", {
                "codigo": "G90", "nombre": "Otro", "tipo": "COMBUSTIBLE", "unidad": "GAL", "precio": "",
                "letra_ramal": "O"})
        self.assertEqual(respuesta.context["formulario"].errors["codigo"], ["Ya existe un producto con el código G90"])

    def test_valores_limite_del_precio_en_el_formulario(self):
        for precio, valido in (("0", False), ("0.01", True), ("16.505", False), ("99999999.99", True)):
            with self.subTest(precio=precio):
                api = api_de_productos({("PUT", "/api/v1/productos/3/precio"): respuesta_api(200, G90)})
                with patch(API, api):
                    respuesta = self.client.post("/inventario/productos/3/precio/", {"precio": precio})
                self.assertEqual(respuesta.status_code, 302 if valido else 400)

    def test_el_detalle_muestra_el_historial_de_precios(self):
        with patch(API, api_de_productos()):
            respuesta = self.client.get("/inventario/productos/3/")
        self.assertContains(respuesta, "S/ 15.90")
        self.assertContains(respuesta, "01/10/2026 08:00")
        self.assertContains(respuesta, "Vigente")

    def test_al_cambiar_el_precio_se_envia_a_la_api(self):
        api = api_de_productos({("PUT", "/api/v1/productos/3/precio"): respuesta_api(200, G90)})
        with patch(API, api):
            respuesta = self.client.post("/inventario/productos/3/precio/", {"precio": "17.20"})
        self.assertRedirects(respuesta, "/inventario/productos/3/", fetch_redirect_response=False)
        self.assertEqual(api.enviado("PUT", "/api/v1/productos/3/precio"), {"precio": "17.20"})

    def test_el_admin_edita_el_nombre_y_desactiva(self):
        api = api_de_productos({("PUT", "/api/v1/productos/3"): respuesta_api(200, G90)})
        with patch(API, api):
            self.client.post("/inventario/productos/3/editar/", {"nombre": "Gasohol 90 plus"})
        self.assertEqual(api.enviado("PUT", "/api/v1/productos/3"), {"nombre": "Gasohol 90 plus", "activo": False})

    def test_un_producto_inexistente_da_404(self):
        problema = {"title": "No encontrado", "status": 404, "detail": "No existe el producto 99"}
        with patch(API, ApiSimulada({("GET", "/api/v1/productos/99"): respuesta_api(404, problema)})):
            self.assertEqual(self.client.get("/inventario/productos/99/").status_code, 404)

    def test_el_cajero_no_cambia_precios(self):
        con_sesion(self.client, "DUENO")
        api = api_de_productos()
        with patch(API, api):
            respuesta = self.client.post("/inventario/productos/3/precio/", {"precio": "1.00"})
        self.assertEqual(respuesta.status_code, 403)
        self.assertEqual(api.enviado("PUT", "/api/v1/productos/3/precio"), "no se llamó")


class TanquesTests(SimpleTestCase):

    def setUp(self):
        con_sesion(self.client, "ADMIN")

    def test_el_listado_muestra_capacidad_y_niveles(self):
        with patch(API, api_de_tanques()):
            respuesta = self.client.get("/inventario/tanques/")
        for texto in ("TQ-01", "Gasohol 90", "10,000 gal", "2,000 gal", "1,000 gal", "Editar"):
            self.assertContains(respuesta, texto)

    def test_el_formulario_solo_ofrece_combustibles_activos(self):
        api = api_de_tanques()
        with patch(API, api):
            respuesta = self.client.get("/inventario/tanques/nuevo/")
        self.assertContains(respuesta, "G90 · Gasohol 90")
        self.assertEqual(api.parametros("GET", "/api/v1/productos"), {"soloActivos": "true", "tipo": "COMBUSTIBLE"})

    def test_el_admin_registra_un_tanque_por_la_api(self):
        api = api_de_tanques({("POST", "/api/v1/tanques"): respuesta_api(201, TQ1)})
        with patch(API, api):
            respuesta = self.client.post("/inventario/tanques/nuevo/", {
                "codigo": "TQ-01", "producto": "3", "capacidad": "10000", "nivel_minimo": "2000.5",
                "nivel_critico": "1000", "ramales": "1"})
        self.assertRedirects(respuesta, "/inventario/tanques/", fetch_redirect_response=False)
        # El tanque se registra en la estación elegida en el panel (v2).
        self.assertEqual(api.enviado("POST", "/api/v1/tanques"), {
            "estacionId": 1, "codigo": "TQ-01", "productoId": 3, "capacidadGal": "10000", "nivelMinimoGal": "2000.5",
            "nivelCriticoGal": "1000", "ramales": 1})

    def test_la_regla_de_niveles_de_la_api_se_muestra_en_pantalla(self):
        problema = {"title": "Operación no permitida", "status": 422,
                    "detail": "El nivel mínimo (12000 gal) debe ser menor que la capacidad (10000 gal)"}
        with patch(API, api_de_tanques({("POST", "/api/v1/tanques"): respuesta_api(422, problema)})):
            respuesta = self.client.post("/inventario/tanques/nuevo/", {
                "codigo": "TQ-02", "producto": "3", "capacidad": "10000", "nivel_minimo": "12000",
                "nivel_critico": "1000", "ramales": "1"})
        self.assertContains(respuesta, "El nivel mínimo (12000 gal) debe ser menor que la capacidad (10000 gal)",
                            status_code=400)

    def test_los_errores_de_campo_de_la_api_se_traducen_al_formulario(self):
        problema = {"title": "Datos inválidos", "status": 400, "errores": {"capacidadGal": "La capacidad es obligatoria"}}
        with patch(API, api_de_tanques({("POST", "/api/v1/tanques"): respuesta_api(400, problema)})):
            respuesta = self.client.post("/inventario/tanques/nuevo/", {
                "codigo": "TQ-02", "producto": "3", "capacidad": "1", "nivel_minimo": "0.5", "nivel_critico": "0",
                "ramales": "1"})
        self.assertEqual(respuesta.context["formulario"].errors["capacidad"], ["La capacidad es obligatoria"])

    def test_el_admin_edita_los_niveles_y_el_estado(self):
        api = api_de_tanques({("PUT", "/api/v1/tanques/7"): respuesta_api(200, TQ1)})
        with patch(API, api):
            formulario = self.client.get("/inventario/tanques/7/")
            self.assertContains(formulario, 'value="2000.000"')
            respuesta = self.client.post("/inventario/tanques/7/", {"nivel_minimo": "2500", "nivel_critico": "1200",
                                                                     "activo": "on"})
        self.assertRedirects(respuesta, "/inventario/tanques/", fetch_redirect_response=False)
        self.assertEqual(api.enviado("PUT", "/api/v1/tanques/7"),
                         {"nivelMinimoGal": "2500", "nivelCriticoGal": "1200", "activo": True})

    def test_el_cajero_ve_los_tanques_pero_no_los_edita(self):
        con_sesion(self.client, "DUENO")
        with patch(API, api_de_tanques()):
            listado = self.client.get("/inventario/tanques/")
            edicion = self.client.get("/inventario/tanques/7/")
        self.assertNotContains(listado, "Editar")
        self.assertEqual(edicion.status_code, 403)


class DecimalesDeLaApiTests(SimpleTestCase):
    """La API manda números JSON; el panel los lee como Decimal, nunca como float."""

    def test_los_precios_llegan_como_decimal(self):
        from types import SimpleNamespace

        from acceso.cliente_api import llamar

        respuesta = SimpleNamespace(status_code=200, content=b'{"precio": 16.10}')
        respuesta.json = lambda **kw: __import__("json").loads(respuesta.content, **kw)
        with patch(API, return_value=respuesta):
            datos = llamar(None, "GET", "/api/v1/productos/3")
        self.assertIsInstance(datos["precio"], Decimal)
        self.assertEqual(datos["precio"], Decimal("16.10"))


# ---------- Ramales de cada tanque (V15, docs/v2/backend.md 4.13) ----------

TQ_CON_RAMALES = TQ1 | {"ramales": [
    {"id": 4, "codigo": "G-R-1", "numero": 1, "activo": True, "mangueraId": 100, "mangueraCodigo": "M-1-6"},
    {"id": 5, "codigo": "G-R-2", "numero": 2, "activo": True, "mangueraId": None, "mangueraCodigo": None},
    {"id": 6, "codigo": "G-R-3", "numero": 3, "activo": False, "mangueraId": None, "mangueraCodigo": None}]}


class RamalesDeTanqueTests(SimpleTestCase):

    def setUp(self):
        con_sesion(self.client, "ADMIN")

    def test_el_tanque_nuevo_pide_cantidad_de_ramales(self):
        api = api_de_tanques({("POST", "/api/v1/tanques"): respuesta_api(201, TQ1)})
        with patch(API, api):
            self.client.post("/inventario/tanques/nuevo/", {
                "codigo": "TQ-01", "producto": "3", "capacidad": "10000", "nivel_minimo": "2000",
                "nivel_critico": "1000", "ramales": "3"})
            sin_ramales = self.client.post("/inventario/tanques/nuevo/", {
                "codigo": "TQ-02", "producto": "3", "capacidad": "10000", "nivel_minimo": "2000",
                "nivel_critico": "1000", "ramales": "13"})
        self.assertEqual(api.enviado("POST", "/api/v1/tanques")["ramales"], 3)
        self.assertEqual(sin_ramales.status_code, 400)

    def test_la_ficha_del_tanque_lista_sus_ramales_y_su_estado(self):
        with patch(API, api_de_tanques({("GET", "/api/v1/tanques/7"): respuesta_api(200, TQ_CON_RAMALES)})):
            respuesta = self.client.get("/inventario/tanques/7/")
        for texto in ("G-R-1", "M-1-6", "G-R-2", "Libre", "G-R-3", "Retirado"):
            self.assertContains(respuesta, texto)

    def test_subir_los_ramales_envia_la_cantidad_activa(self):
        api = api_de_tanques({("GET", "/api/v1/tanques/7"): respuesta_api(200, TQ_CON_RAMALES),
                              ("PUT", "/api/v1/tanques/7"): respuesta_api(200, TQ1)})
        with patch(API, api):
            self.client.post("/inventario/tanques/7/", {"nivel_minimo": "2000", "nivel_critico": "1000",
                                                         "activo": "on", "ramales": "3"})
        self.assertEqual(api.enviado("PUT", "/api/v1/tanques/7")["ramales"], 3)

    def test_retirar_un_ramal_libre(self):
        api = api_de_tanques({("DELETE", "/api/v1/tanques/7/ramales/5"): respuesta_api(204, None)})
        with patch(API, api):
            respuesta = self.client.post("/inventario/tanques/7/ramales/5/retirar/")
        self.assertRedirects(respuesta, "/inventario/tanques/7/", fetch_redirect_response=False)
        self.assertIsNone(api.enviado("DELETE", "/api/v1/tanques/7/ramales/5"))


class LetraDeRamalTests(SimpleTestCase):
    """Un combustible nuevo lleva la letra de sus códigos de ramal: P-R-1 (4.13)."""

    def setUp(self):
        con_sesion(self.client, "ADMIN")

    def test_un_combustible_nuevo_pide_letra_de_ramal(self):
        api = api_de_productos({("POST", "/api/v1/productos"): respuesta_api(201, G90)})
        with patch(API, api):
            sin_letra = self.client.post("/inventario/productos/nuevo/", {
                "codigo": "PRE", "nombre": "Premium", "tipo": "COMBUSTIBLE", "unidad": "GAL", "precio": ""})
            self.client.post("/inventario/productos/nuevo/", {
                "codigo": "PRE", "nombre": "Premium", "tipo": "COMBUSTIBLE", "unidad": "GAL", "precio": "",
                "letra_ramal": "p"})
        self.assertEqual(sin_letra.status_code, 400)
        self.assertEqual(api.enviado("POST", "/api/v1/productos")["letraRamal"], "P")

    def test_un_producto_de_tienda_no_lleva_letra(self):
        api = api_de_productos({("POST", "/api/v1/productos"): respuesta_api(201, AGUA)})
        with patch(API, api):
            self.client.post("/inventario/productos/nuevo/",
                             {"codigo": "AGUA", "nombre": "Agua", "tipo": "TIENDA", "unidad": "UND", "precio": ""})
        self.assertNotIn("letraRamal", api.enviado("POST", "/api/v1/productos"))
