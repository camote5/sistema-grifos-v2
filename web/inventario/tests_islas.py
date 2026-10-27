"""
Pruebas de GRIFO-34: configuración de islas y surtidores desde el panel. Criterios de aceptación:
1. Puedo agregar la isla siguiente (numerada, V14) y asignarle surtidores (y mangueras con su tanque).
2. El número y el código de la isla los pone el sistema; no se escriben.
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
    "id": 1, "codigo": "I-01", "nombre": "Isla 1", "activo": True, "numero": 1,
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


@patch("inventario.cliente_api.ramales_libres", return_value=TANQUES)
class ArbolDeIslasTests(SimpleTestCase):

    def test_el_cajero_ve_el_arbol_en_solo_lectura(self, _):
        con_sesion(self.client, "DUENO")
        with patch(API, ApiSimulada()):
            respuesta = self.client.get("/inventario/islas/")
        self.assertEqual(respuesta.status_code, 200)
        for texto in ("I-01 · Isla 1", "Surtidor S-01", "Gasohol 90", "TQ-01"):
            self.assertContains(respuesta, texto)
        self.assertNotContains(respuesta, "Agregar isla")
        self.assertNotContains(respuesta, "Desactivar")
        self.assertContains(respuesta, "Solo el administrador puede hacer cambios.")

    def test_el_admin_ve_los_formularios_y_botones(self, _):
        con_sesion(self.client, "ADMIN")
        with patch(API, ApiSimulada()):
            respuesta = self.client.get("/inventario/islas/")
        for texto in ("Agregar isla", "Agregar surtidor", "Agregar manguera", "Desactivar", "TQ-01 · Gasohol 90"):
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


@patch("inventario.cliente_api.ramales_libres", return_value=TANQUES)
class RegistroDeIslasTests(SimpleTestCase):

    def setUp(self):
        con_sesion(self.client, "ADMIN")

    def test_agregar_isla_pide_la_siguiente_a_la_api(self, _):
        isla = {"id": 2, "codigo": "I-02", "nombre": "Isla 2", "numero": 2}
        api = ApiSimulada({("POST", "/api/v1/islas"): respuesta_api(201, isla)})
        with patch(API, api):
            respuesta = self.client.post("/inventario/islas/nueva/")
        self.assertRedirects(respuesta, "/inventario/islas/", fetch_redirect_response=False)
        # La isla se agrega en la estación elegida en el panel (v2); número y código los pone la API.
        self.assertEqual(api.enviado("POST", "/api/v1/islas"), {"estacionId": 1})
        with patch(API, ApiSimulada()):
            self.assertContains(self.client.get("/inventario/islas/"), "Isla I-02 agregada con las terminales 3 y 4.")

    def test_el_boton_ofrece_la_isla_siguiente(self, _):
        with patch(API, ApiSimulada()):
            self.assertContains(self.client.get("/inventario/islas/"), "Agregar isla 2")

    def test_el_admin_desactiva_una_isla(self, _):
        api = ApiSimulada({("PUT", "/api/v1/islas/1"): respuesta_api(200, {"id": 1, "codigo": "I-01"})})
        with patch(API, api):
            self.client.post("/inventario/islas/1/estado/", {"nombre": "Isla 1", "activo": "false"})
        self.assertEqual(api.enviado("PUT", "/api/v1/islas/1"), {"nombre": "Isla 1", "activo": False})


@patch("inventario.cliente_api.ramales_libres", return_value=TANQUES)
class SurtidoresYManguerasTests(SimpleTestCase):

    def setUp(self):
        con_sesion(self.client, "ADMIN")

    def test_el_admin_asigna_un_surtidor_a_una_isla(self, _):
        api = ApiSimulada({("POST", "/api/v1/islas/1/surtidores"): respuesta_api(201, ARBOL[0])})
        with patch(API, api):
            respuesta = self.client.post("/inventario/islas/1/surtidores/")
        self.assertRedirects(respuesta, "/inventario/islas/", fetch_redirect_response=False)
        self.assertIsNone(api.enviado("POST", "/api/v1/islas/1/surtidores"))

    def test_si_la_api_rechaza_el_surtidor_se_muestra_el_motivo(self, _):
        problema = {"title": "Operación no permitida", "status": 422, "detail": "La isla I-01 ya tiene 9 surtidores"}
        with patch(API, ApiSimulada({("POST", "/api/v1/islas/1/surtidores"): respuesta_api(422, problema)})):
            respuesta = self.client.post("/inventario/islas/1/surtidores/", follow=True)
        self.assertContains(respuesta, "La isla I-01 ya tiene 9 surtidores")

    def test_el_admin_agrega_una_manguera_con_su_ramal(self, _):
        ruta = "/api/v1/islas/1/surtidores/10/mangueras"
        api = ApiSimulada({("POST", ruta): respuesta_api(201, ARBOL[0])})
        with patch(API, api):
            respuesta = self.client.post(f"/inventario{ruta.removeprefix('/api/v1')}/", {"ramal": "7"})
        self.assertRedirects(respuesta, "/inventario/islas/", fetch_redirect_response=False)
        self.assertEqual(api.enviado("POST", ruta), {"ramalId": 7})

    def test_sin_ramal_no_se_llama_a_la_api(self, _):
        api = ApiSimulada()
        with patch(API, api):
            respuesta = self.client.post("/inventario/islas/1/surtidores/10/mangueras/", {"ramal": ""})
        self.assertEqual(respuesta.status_code, 400)
        self.assertEqual(api.enviado("POST", "/api/v1/islas/1/surtidores/10/mangueras"), "no se llamó")

    def test_una_regla_de_la_api_se_muestra_en_el_formulario(self, _):
        problema = {"title": "Operación no permitida", "status": 422, "detail": "El tanque TQ-01 está inactivo"}
        ruta = "/api/v1/islas/1/surtidores/10/mangueras"
        with patch(API, ApiSimulada({("POST", ruta): respuesta_api(422, problema)})):
            respuesta = self.client.post("/inventario/islas/1/surtidores/10/mangueras/", {"ramal": "7"})
        self.assertContains(respuesta, "El tanque TQ-01 está inactivo", status_code=400)

    def test_el_admin_desactiva_un_surtidor_y_una_manguera(self, _):
        api = ApiSimulada({
            ("PUT", "/api/v1/islas/1/surtidores/10"): respuesta_api(200, ARBOL[0]),
            ("PUT", "/api/v1/islas/1/surtidores/10/mangueras/100"): respuesta_api(200, ARBOL[0]),
        })
        with patch(API, api):
            self.client.post("/inventario/islas/1/surtidores/10/estado/", {"activo": "false"})
            self.client.post("/inventario/islas/1/surtidores/10/mangueras/100/estado/",
                             {"ramal_id": "7", "activo": "false"})
        self.assertEqual(api.enviado("PUT", "/api/v1/islas/1/surtidores/10"), {"activo": False})
        self.assertEqual(api.enviado("PUT", "/api/v1/islas/1/surtidores/10/mangueras/100"),
                         {"ramalId": 7, "activo": False})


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


# ---------- Surtidores y mangueras numerados con ramales (V15, docs/v2/backend.md 4.13) ----------

def _manguera(id_: int, numero: int, ramal: str, ramal_id: int, activo: bool = True) -> dict:
    return {"id": id_, "numero": numero, "codigo": f"M-{numero}-1", "activo": activo, "ramalId": ramal_id,
            "ramalCodigo": ramal, "tanqueId": 7, "tanqueCodigo": "TQ-01", "productoId": 3, "productoCodigo": "PRE",
            "productoNombre": "Premium"}


def _arbol(*mangueras: dict) -> list[dict]:
    return [{"id": 1, "codigo": "I-01", "nombre": "Isla 1", "activo": True, "numero": 1,
             "surtidores": [{"id": 10, "codigo": "S1-I1", "numero": 1, "activo": True, "mangueras": list(mangueras)}]}]


RAMALES_LIBRES = [(5, "P-R-2 · Premium · tanque TQ-01")]


@patch("inventario.cliente_api.ramales_libres", return_value=RAMALES_LIBRES)
class SurtidoresNumeradosTests(SimpleTestCase):

    def setUp(self):
        con_sesion(self.client, "ADMIN")

    def test_el_arbol_muestra_surtidores_y_sus_6_posiciones(self, _):
        with patch(API, ApiBase(None, _arbol(_manguera(100, 1, "P-R-1", 4)))):
            respuesta = self.client.get("/inventario/islas/")
        for texto in ("Surtidor S1-I1", "M-1-1", "P-R-1", "Premium", "M-6-1"):
            self.assertContains(respuesta, texto)
        self.assertContains(respuesta, "Libre", count=5)

    def test_agregar_surtidor_no_pide_codigo(self, _):
        api = ApiBase({("POST", "/api/v1/islas/1/surtidores"): respuesta_api(201, _arbol()[0])}, _arbol())
        with patch(API, api):
            respuesta = self.client.post("/inventario/islas/1/surtidores/")
        self.assertRedirects(respuesta, "/inventario/islas/", fetch_redirect_response=False)
        self.assertIsNone(api.enviado("POST", "/api/v1/islas/1/surtidores"))

    def test_agregar_manguera_elige_un_ramal_libre(self, _):
        ruta = "/api/v1/islas/1/surtidores/10/mangueras"
        api = ApiBase({("POST", ruta): respuesta_api(201, _arbol()[0])}, _arbol())
        with patch(API, api):
            pantalla = self.client.get("/inventario/islas/")
            respuesta = self.client.post("/inventario/islas/1/surtidores/10/mangueras/", {"ramal": "5"})
        self.assertContains(pantalla, "P-R-2 · Premium · tanque TQ-01")
        self.assertRedirects(respuesta, "/inventario/islas/", fetch_redirect_response=False)
        self.assertEqual(api.enviado("POST", ruta), {"ramalId": 5})

    def test_reasignar_ramal_envia_el_ramal_y_conserva_activo(self, _):
        ruta = "/api/v1/islas/1/surtidores/10/mangueras/100"
        api = ApiBase({("PUT", ruta): respuesta_api(200, _arbol()[0])}, _arbol())
        with patch(API, api):
            respuesta = self.client.post("/inventario/islas/1/surtidores/10/mangueras/100/ramal/",
                                         {"ramal": "5", "activo": "true"})
        self.assertRedirects(respuesta, "/inventario/islas/", fetch_redirect_response=False)
        self.assertEqual(api.enviado("PUT", ruta), {"ramalId": 5, "activo": True})

    def test_desactivar_una_manguera_envia_su_ramal(self, _):
        ruta = "/api/v1/islas/1/surtidores/10/mangueras/100"
        api = ApiBase({("PUT", ruta): respuesta_api(200, _arbol()[0])}, _arbol())
        with patch(API, api):
            self.client.post("/inventario/islas/1/surtidores/10/mangueras/100/estado/", {"ramal_id": "4", "activo": "false"})
        self.assertEqual(api.enviado("PUT", ruta), {"ramalId": 4, "activo": False})

    def test_un_surtidor_lleno_no_ofrece_agregar_manguera(self, _):
        llenas = [_manguera(100 + n, n, f"P-R-{n}", n) for n in range(1, 7)]
        with patch(API, ApiBase(None, _arbol(*llenas))):
            respuesta = self.client.get("/inventario/islas/")
        self.assertNotContains(respuesta, "Agregar manguera")
        self.assertContains(respuesta, "tiene sus 6 mangueras")

    def test_el_error_de_ramal_ocupado_se_muestra(self, _):
        problema = {"title": "Dato duplicado", "status": 409, "detail": "El ramal P-R-2 ya alimenta la manguera M-1-6"}
        ruta = "/api/v1/islas/1/surtidores/10/mangueras"
        with patch(API, ApiBase({("POST", ruta): respuesta_api(409, problema)}, _arbol())):
            respuesta = self.client.post("/inventario/islas/1/surtidores/10/mangueras/", {"ramal": "5"})
        self.assertContains(respuesta, "El ramal P-R-2 ya alimenta la manguera M-1-6", status_code=400)
