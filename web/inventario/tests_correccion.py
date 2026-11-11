"""
Corregir errores de registro desde el panel (docs/v2/backend.md, 4.11):
1. Lo registrado hace menos de una hora muestra "Corregir o eliminar"; lo antiguo, no.
2. La corrección envía a la API los datos de registro (código, número, tanque, capacidad).
3. Eliminar llama al DELETE de la API; si la API lo rechaza (movimientos), se muestra su motivo.
4. El historial de cambios muestra quién cambió qué, con los datos antes y después.
"""
from datetime import UTC, datetime
from unittest.mock import patch

from django.test import SimpleTestCase

from acceso.simulacion import ApiSimulada, con_sesion, respuesta_api

API = "acceso.cliente_api.requests.request"
TANQUES = [(7, "TQ-01 · Gasohol 90"), (8, "TQ-02 · Diésel B5")]
AHORA = datetime.now(UTC).isoformat()
ANTIGUO = "2026-01-01T08:00:00-05:00"


def _arbol(creado_en: str) -> list[dict]:
    return [{
        "id": 1, "codigo": "I-01", "nombre": "Isla 1", "activo": True, "creadoEn": creado_en,
        "surtidores": [{
            "id": 10, "codigo": "S-01", "activo": True, "creadoEn": creado_en,
            "mangueras": [{"id": 100, "numero": 1, "codigo": "M-1-1", "activo": True, "ramalId": 4,
                           "ramalCodigo": "G-R-1", "tanqueId": 7, "tanqueCodigo": "TQ-01",
                           "productoId": 3, "productoCodigo": "G90", "productoNombre": "Gasohol 90",
                           "creadoEn": creado_en}],
        }],
    }]


@patch("inventario.cliente_api.ramales_libres", return_value=TANQUES)
class CorreccionDeIslasTests(SimpleTestCase):

    def setUp(self):
        con_sesion(self.client, "ADMIN")

    def test_lo_reciente_se_puede_corregir_y_lo_antiguo_no(self, _):
        with patch(API, ApiSimulada(por_defecto=_arbol(AHORA))):
            reciente = self.client.get("/inventario/islas/")
        with patch(API, ApiSimulada(por_defecto=_arbol(ANTIGUO))):
            antiguo = self.client.get("/inventario/islas/")
        self.assertContains(reciente, "Corregir o eliminar")
        self.assertContains(reciente, "Reasignar el ramal de M-1-1 o eliminarla")
        self.assertContains(reciente, "Sí, eliminar")
        self.assertNotContains(antiguo, "Corregir o eliminar")
        self.assertNotContains(antiguo, "o eliminarla")
        self.assertNotContains(antiguo, "Sí, eliminar")

    def test_el_dueno_no_ve_la_correccion(self, _):
        con_sesion(self.client, "DUENO")
        with patch(API, ApiSimulada(por_defecto=_arbol(AHORA))):
            respuesta = self.client.get("/inventario/islas/")
        self.assertNotContains(respuesta, "Corregir o eliminar")

    def test_corregir_la_isla_envia_codigo_y_nombre(self, _):
        api = ApiSimulada(por_defecto=_arbol(AHORA)[0])
        with patch(API, api):
            respuesta = self.client.post("/inventario/islas/1/corregir/",
                                         {"codigo": "I-02", "nombre": "Isla norte", "activo": "true"})
        self.assertRedirects(respuesta, "/inventario/islas/", fetch_redirect_response=False)
        self.assertEqual(api.enviado("PUT", "/api/v1/islas/1"), {"nombre": "Isla norte", "activo": True, "codigo": "I-02"})

    def test_la_manguera_ya_no_se_corrige_se_reasigna_su_ramal(self, _):
        api = ApiSimulada(por_defecto=_arbol(AHORA)[0])
        with patch(API, api):
            self.client.post("/inventario/islas/1/surtidores/10/mangueras/100/ramal/", {"ramal": "8", "activo": "true"})
        self.assertEqual(api.enviado("PUT", "/api/v1/islas/1/surtidores/10/mangueras/100"),
                         {"ramalId": 8, "activo": True})

    def test_activar_o_desactivar_no_envia_datos_de_correccion(self, _):
        api = ApiSimulada(por_defecto=_arbol(AHORA)[0])
        with patch(API, api):
            self.client.post("/inventario/islas/1/estado/", {"nombre": "Isla 1", "activo": "false"})
        self.assertEqual(api.enviado("PUT", "/api/v1/islas/1"), {"nombre": "Isla 1", "activo": False})

    def test_eliminar_la_manguera_llama_al_delete(self, _):
        api = ApiSimulada(por_defecto=_arbol(AHORA))
        with patch(API, api):
            respuesta = self.client.post("/inventario/islas/1/surtidores/10/mangueras/100/eliminar/", follow=True)
        self.assertIn(("DELETE", "/api/v1/islas/1/surtidores/10/mangueras/100", None, None), api.llamadas)
        self.assertContains(respuesta, "Manguera eliminada.")

    def test_si_la_api_rechaza_eliminar_se_muestra_el_motivo(self, _):
        motivo = "La isla I-01 tiene surtidores: elimínalos primero"
        api = ApiSimulada({("DELETE", "/api/v1/islas/1"): respuesta_api(422, {"status": 422, "detail": motivo})},
                          por_defecto=_arbol(AHORA))
        with patch(API, api):
            respuesta = self.client.post("/inventario/islas/1/eliminar/", follow=True)
        self.assertContains(respuesta, motivo)
        self.assertNotContains(respuesta, "Isla eliminada.")


class CorreccionDeTanquesYProductosTests(SimpleTestCase):

    def setUp(self):
        con_sesion(self.client, "ADMIN")

    @staticmethod
    def _tanque(creado_en: str) -> dict:
        return {"id": 5, "estacionId": 1, "estacionCodigo": "E01", "codigo": "TQ-01", "productoId": 3,
                "productoCodigo": "G90", "productoNombre": "Gasohol 90", "capacidadGal": 10000,
                "nivelMinimoGal": 1500, "nivelCriticoGal": 500, "activo": True, "creadoEn": creado_en}

    def _api_tanque(self, creado_en: str) -> ApiSimulada:
        combustibles = [{"id": 3, "codigo": "G90", "nombre": "Gasohol 90"}, {"id": 4, "codigo": "GNV", "nombre": "GNV"}]
        return ApiSimulada({("GET", "/api/v1/tanques/5"): respuesta_api(200, self._tanque(creado_en)),
                            ("GET", "/api/v1/productos"): respuesta_api(200, combustibles)},
                           por_defecto=self._tanque(creado_en))

    def test_un_tanque_reciente_corrige_capacidad_y_combustible(self):
        with patch(API, self._api_tanque(AHORA)):
            respuesta = self.client.get("/inventario/tanques/5/")
        self.assertContains(respuesta, "Capacidad (gal)")
        self.assertContains(respuesta, "Sí, eliminar")

        api = self._api_tanque(AHORA)
        with patch(API, api):
            self.client.post("/inventario/tanques/5/", {"codigo": "TQ-09", "producto": "4", "capacidad": "8000",
                                                        "nivel_minimo": "1500", "nivel_critico": "500",
                                                        "activo": "on"})
        self.assertEqual(api.enviado("PUT", "/api/v1/tanques/5"), {
            "nivelMinimoGal": "1500", "nivelCriticoGal": "500", "activo": True, "codigo": "TQ-09",
            "productoId": 4, "capacidadGal": "8000"})

    def test_un_tanque_antiguo_solo_edita_niveles_y_estado(self):
        with patch(API, self._api_tanque(ANTIGUO)):
            respuesta = self.client.get("/inventario/tanques/5/")
        self.assertNotContains(respuesta, "Capacidad (gal)")
        self.assertNotContains(respuesta, "Sí, eliminar")
        self.assertContains(respuesta, "la capacidad y el combustible no se editan")

    def test_eliminar_un_producto_vuelve_a_la_lista(self):
        api = ApiSimulada()
        with patch(API, api):
            respuesta = self.client.post("/inventario/productos/4/eliminar/")
        self.assertRedirects(respuesta, "/inventario/productos/", fetch_redirect_response=False)
        self.assertIn(("DELETE", "/api/v1/productos/4", None, None), api.llamadas)


class HistorialDeCambiosTests(SimpleTestCase):

    CAMBIOS = [{"id": 2, "fechaHora": "2026-10-23T10:15:00-05:00", "usuario": "admin.prueba", "entidad": "ISLA",
                "entidadId": 1, "accion": "MODIFICAR", "descripcion": "Isla I-02 modificada",
                "antes": {"codigo": "I-01", "nombre": "Isla 1"}, "despues": {"codigo": "I-02", "nombre": "Isla 1"}}]

    def test_muestra_quien_cambio_que_con_antes_y_despues(self):
        con_sesion(self.client, "DUENO")
        api = ApiSimulada({("GET", "/api/v1/historial-configuracion"): respuesta_api(200, self.CAMBIOS)})
        with patch(API, api):
            respuesta = self.client.get("/configuracion/historial/?entidad=ISLA")
        for texto in ("23/10/2026 10:15:00", "admin.prueba", "Modificación", "Isla I-02 modificada",
                      "<s>I-01</s> → <strong>I-02</strong>"):
            self.assertContains(respuesta, texto, html=False)
        self.assertEqual(api.parametros("GET", "/api/v1/historial-configuracion"), {"entidad": "ISLA"})

    def test_el_operador_no_entra(self):
        con_sesion(self.client, "OPERADOR")
        with patch(API, ApiSimulada()):
            respuesta = self.client.get("/configuracion/historial/")
        self.assertNotEqual(respuesta.status_code, 200)
