"""
Pruebas de GRIFO-34: configuración de islas y surtidores desde el panel. Criterios de aceptación:
1. Puedo registrar islas y asignarles surtidores (y mangueras con su tanque).
2. No puedo repetir el código de una isla: el 409 de la API se muestra en el campo.
3. Los cambios se guardan a través de la API.

La API se simula: cada prueba indica qué responde y luego revisa qué se le envió.
"""
from unittest.mock import patch

import requests
from django.test import SimpleTestCase

from acceso.simulacion import ApiSimulada as ApiBase
from acceso.simulacion import con_sesion, respuesta_api

API = "acceso.cliente_api.requests.request"
TANQUES = [(7, "TQ-01 · Gasohol 90")]

ARBOL = [{
    "id": 1, "codigo": "I-01", "nombre": "Isla 1", "activo": True,
    "surtidores": [{
        "id": 10, "codigo": "S-01", "activo": True,
        "mangueras": [{"id": 100, "numero": 1, "activo": True, "tanqueId": 7, "tanqueCodigo": "TQ-01",
                       "productoId": 3, "productoCodigo": "G90", "productoNombre": "Gasohol 90"}],
    }],
}]


class ApiSimulada(ApiBase):
    """Lo no previsto devuelve el árbol de islas."""

    def __init__(self, respuestas: dict | None = None):
        super().__init__(respuestas, ARBOL)


@patch("inventario.cliente_api.tanques_para_elegir", return_value=TANQUES)
class ArbolDeIslasTests(SimpleTestCase):

    def test_el_cajero_ve_el_arbol_en_solo_lectura(self, _):
        con_sesion(self.client, "DUENO")
        with patch(API, ApiSimulada()):
            respuesta = self.client.get("/inventario/islas/")
        self.assertEqual(respuesta.status_code, 200)
        for texto in ("I-01 · Isla 1", "Surtidor S-01", "Gasohol 90", "TQ-01"):
            self.assertContains(respuesta, texto)
        self.assertNotContains(respuesta, "Registrar isla")
        self.assertNotContains(respuesta, "Desactivar")
        self.assertContains(respuesta, "Solo el administrador puede hacer cambios.")

    def test_el_admin_ve_los_formularios_y_botones(self, _):
        con_sesion(self.client, "ADMIN")
        with patch(API, ApiSimulada()):
            respuesta = self.client.get("/inventario/islas/")
        for texto in ("Registrar isla", "Agregar surtidor", "Agregar manguera", "Desactivar", "TQ-01 · Gasohol 90"):
            self.assertContains(respuesta, texto)

    def test_sin_sesion_redirige_al_acceso(self, _):
        respuesta = self.client.get("/inventario/islas/")
        self.assertRedirects(respuesta, "/acceso/?siguiente=%2Finventario%2Fislas%2F", fetch_redirect_response=False)

    def test_si_el_token_vencio_cierra_la_sesion(self, _):
        con_sesion(self.client, "ADMIN")
        with patch(API, return_value=respuesta_api(401, {"title": "No autenticado", "status": 401})):
            respuesta = self.client.get("/inventario/islas/")
        self.assertRedirects(respuesta, "/acceso/?siguiente=%2Finventario%2Fislas%2F", fetch_redirect_response=False)
        self.assertNotIn("token", self.client.session)

    def test_si_la_api_esta_caida_muestra_un_aviso(self, _):
        con_sesion(self.client, "ADMIN")
        with patch(API, side_effect=requests.Timeout()):
            respuesta = self.client.get("/inventario/islas/")
        self.assertContains(respuesta, "No se pudo conectar con el servidor", status_code=503)


@patch("inventario.cliente_api.tanques_para_elegir", return_value=TANQUES)
class RegistroDeIslasTests(SimpleTestCase):

    def setUp(self):
        con_sesion(self.client, "ADMIN")

    def test_el_admin_registra_una_isla_por_la_api(self, _):
        api = ApiSimulada({("POST", "/api/v1/islas"): respuesta_api(201, {"id": 2, "codigo": "I-02"})})
        with patch(API, api):
            respuesta = self.client.post("/inventario/islas/nueva/", {"codigo": "i-02", "nombre": "Isla 2"})
        self.assertRedirects(respuesta, "/inventario/islas/", fetch_redirect_response=False)
        # La isla se registra en la estación elegida en el panel (v2).
        self.assertEqual(api.enviado("POST", "/api/v1/islas"), {"estacionId": 1, "codigo": "i-02", "nombre": "Isla 2"})

    def test_un_codigo_repetido_se_muestra_en_el_campo(self, _):
        problema = {"title": "Dato duplicado", "status": 409, "detail": "Ya existe una isla con el código I-01"}
        with patch(API, ApiSimulada({("POST", "/api/v1/islas"): respuesta_api(409, problema)})):
            respuesta = self.client.post("/inventario/islas/nueva/", {"codigo": "I-01", "nombre": "Otra"})
        self.assertEqual(respuesta.status_code, 400)
        self.assertEqual(respuesta.context["form_isla"].errors["codigo"], ["Ya existe una isla con el código I-01"])
        self.assertContains(respuesta, "Ya existe una isla con el código I-01", status_code=400)

    def test_los_errores_de_validacion_de_la_api_van_a_su_campo(self, _):
        problema = {"title": "Datos inválidos", "status": 400, "errores": {"nombre": "El nombre es obligatorio"}}
        with patch(API, ApiSimulada({("POST", "/api/v1/islas"): respuesta_api(400, problema)})):
            respuesta = self.client.post("/inventario/islas/nueva/", {"codigo": "I-09", "nombre": "x"})
        self.assertEqual(respuesta.context["form_isla"].errors["nombre"], ["El nombre es obligatorio"])

    def test_un_codigo_con_espacios_no_llega_a_la_api(self, _):
        api = ApiSimulada()
        with patch(API, api):
            respuesta = self.client.post("/inventario/islas/nueva/", {"codigo": "I 01", "nombre": "Isla"})
        self.assertEqual(respuesta.status_code, 400)
        self.assertEqual(api.enviado("POST", "/api/v1/islas"), "no se llamó")

    def test_el_admin_desactiva_una_isla(self, _):
        api = ApiSimulada({("PUT", "/api/v1/islas/1"): respuesta_api(200, {"id": 1, "codigo": "I-01"})})
        with patch(API, api):
            self.client.post("/inventario/islas/1/estado/", {"nombre": "Isla 1", "activo": "false"})
        self.assertEqual(api.enviado("PUT", "/api/v1/islas/1"), {"nombre": "Isla 1", "activo": False})


@patch("inventario.cliente_api.tanques_para_elegir", return_value=TANQUES)
class SurtidoresYManguerasTests(SimpleTestCase):

    def setUp(self):
        con_sesion(self.client, "ADMIN")

    def test_el_admin_asigna_un_surtidor_a_una_isla(self, _):
        api = ApiSimulada({("POST", "/api/v1/islas/1/surtidores"): respuesta_api(201, ARBOL[0])})
        with patch(API, api):
            respuesta = self.client.post("/inventario/islas/1/surtidores/", {"codigo": "S-02"})
        self.assertRedirects(respuesta, "/inventario/islas/", fetch_redirect_response=False)
        self.assertEqual(api.enviado("POST", "/api/v1/islas/1/surtidores"), {"codigo": "S-02"})

    def test_un_surtidor_repetido_abre_su_formulario_con_el_error(self, _):
        problema = {"title": "Dato duplicado", "status": 409, "detail": "Ya existe un surtidor con el código S-01"}
        with patch(API, ApiSimulada({("POST", "/api/v1/islas/1/surtidores"): respuesta_api(409, problema)})):
            respuesta = self.client.post("/inventario/islas/1/surtidores/", {"codigo": "S-01"})
        self.assertContains(respuesta, "Ya existe un surtidor con el código S-01", status_code=400)
        self.assertContains(respuesta, "<details open>", status_code=400)

    def test_el_admin_agrega_una_manguera_con_su_tanque(self, _):
        ruta = "/api/v1/islas/1/surtidores/10/mangueras"
        api = ApiSimulada({("POST", ruta): respuesta_api(201, ARBOL[0])})
        with patch(API, api):
            respuesta = self.client.post(f"/inventario{ruta.removeprefix('/api/v1')}/", {"numero": "2", "tanque": "7"})
        self.assertRedirects(respuesta, "/inventario/islas/", fetch_redirect_response=False)
        self.assertEqual(api.enviado("POST", ruta), {"numero": 2, "tanqueId": 7})

    def test_valores_limite_del_numero_de_manguera(self, _):
        for numero, valido in (("0", False), ("1", True), ("8", True), ("9", False)):
            with self.subTest(numero=numero):
                api = ApiSimulada({("POST", "/api/v1/islas/1/surtidores/10/mangueras"): respuesta_api(201, ARBOL[0])})
                with patch(API, api):
                    respuesta = self.client.post("/inventario/islas/1/surtidores/10/mangueras/",
                                                 {"numero": numero, "tanque": "7"})
                self.assertEqual(respuesta.status_code, 302 if valido else 400)

    def test_una_regla_de_la_api_se_muestra_en_el_formulario(self, _):
        problema = {"title": "Operación no permitida", "status": 422, "detail": "El tanque TQ-01 está inactivo"}
        ruta = "/api/v1/islas/1/surtidores/10/mangueras"
        with patch(API, ApiSimulada({("POST", ruta): respuesta_api(422, problema)})):
            respuesta = self.client.post("/inventario/islas/1/surtidores/10/mangueras/", {"numero": "3", "tanque": "7"})
        self.assertContains(respuesta, "El tanque TQ-01 está inactivo", status_code=400)

    def test_el_admin_desactiva_un_surtidor_y_una_manguera(self, _):
        api = ApiSimulada({
            ("PUT", "/api/v1/islas/1/surtidores/10"): respuesta_api(200, ARBOL[0]),
            ("PUT", "/api/v1/islas/1/surtidores/10/mangueras/100"): respuesta_api(200, ARBOL[0]),
        })
        with patch(API, api):
            self.client.post("/inventario/islas/1/surtidores/10/estado/", {"activo": "false"})
            self.client.post("/inventario/islas/1/surtidores/10/mangueras/100/estado/",
                             {"tanque_id": "7", "activo": "false"})
        self.assertEqual(api.enviado("PUT", "/api/v1/islas/1/surtidores/10"), {"activo": False})
        self.assertEqual(api.enviado("PUT", "/api/v1/islas/1/surtidores/10/mangueras/100"),
                         {"tanqueId": 7, "activo": False})


class PermisosDeIslasTests(SimpleTestCase):

    def test_el_cajero_no_puede_registrar_islas(self):
        con_sesion(self.client, "DUENO")
        api = ApiSimulada()
        with patch(API, api):
            respuesta = self.client.post("/inventario/islas/nueva/", {"codigo": "I-05", "nombre": "Isla 5"})
        self.assertContains(respuesta, "No tienes permiso", status_code=403)
        self.assertEqual(api.llamadas, [])

    def test_los_cambios_exigen_post(self):
        con_sesion(self.client, "ADMIN")
        self.assertEqual(self.client.get("/inventario/islas/nueva/").status_code, 405)


class CatalogoDeTanquesTests(SimpleTestCase):
    """El tanque de una manguera se elige entre los tanques activos de la estación, pedidos a la API."""

    def test_los_tanques_se_piden_a_la_api_con_la_estacion_elegida(self):
        con_sesion(self.client, "ADMIN")
        api = ApiSimulada({("GET", "/api/v1/tanques"): respuesta_api(200, [
            {"id": 3, "codigo": "TQ-1", "productoNombre": "Gasohol 90", "activo": True},
            {"id": 4, "codigo": "TQ-2", "productoNombre": "Diésel B5", "activo": False}])})
        with patch(API, api):
            from django.test import RequestFactory
            from . import cliente_api
            peticion = RequestFactory().get("/")
            peticion.session = self.client.session
            self.assertEqual(cliente_api.tanques_para_elegir(peticion), [(3, "TQ-1 · Gasohol 90")])
        self.assertEqual(api.parametros("GET", "/api/v1/tanques"), {"estacionId": 1})
