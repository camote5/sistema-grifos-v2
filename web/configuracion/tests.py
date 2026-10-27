"""
Pruebas de configuración. Criterios: elegir la estación del panel; registrar terminales en la
estación elegida y generar su código; bloquear una estación con motivo (también el dueño);
registrar un cliente de crédito solo con su RUC (la razón social la pone SUNAT).
"""
from unittest.mock import patch

from django.conf import settings
from django.test import SimpleTestCase

from acceso.simulacion import ESTACIONES, ApiSimulada, con_sesion, respuesta_api

API = "acceso.cliente_api.requests.request"


class ConfiguracionTests(SimpleTestCase):

    def test_se_elige_la_estacion_del_panel(self):
        con_sesion(self.client, "ADMIN")
        sesion = self.client.session
        sesion["estaciones"] = ESTACIONES + [{"id": 2, "codigo": "E02", "nombre": "San Isidro"}]
        sesion.save()
        # La sesión va en una cookie firmada: hay que poner la cookie nueva en el cliente.
        self.client.cookies[settings.SESSION_COOKIE_NAME] = sesion.session_key
        self.client.post("/configuracion/estacion-elegida/", {"estacion": "2", "siguiente": "/panel/"})
        self.assertEqual(self.client.session["estacion_id"], 2)
        self.client.post("/configuracion/estacion-elegida/", {"estacion": "99", "siguiente": "/panel/"})
        self.assertEqual(self.client.session["estacion_id"], 2)

    def test_terminales_se_listan_por_isla_sin_formulario_de_alta(self):
        con_sesion(self.client, "ADMIN")
        terminales = [{"id": 7, "codigo": "01", "numero": 1, "nombre": "Isla 1 · Terminal A", "islaId": 1,
                       "islaCodigo": "I-01", "activada": True, "activo": True, "ocupante": None},
                      {"id": 8, "codigo": "02", "numero": 2, "nombre": "Isla 1 · Terminal B", "islaId": 1,
                       "islaCodigo": "I-01", "activada": False, "activo": True, "ocupante": None}]
        with patch(API, ApiSimulada({("GET", "/api/v1/terminales"): respuesta_api(200, terminales)})):
            respuesta = self.client.get("/configuracion/terminales/")
        for texto in ("Isla I-01", "<strong>01</strong> · Isla 1 · Terminal A", "<strong>02</strong> · Isla 1 · Terminal B",
                      "Sin activar"):
            self.assertContains(respuesta, texto)
        for texto in ('value="crear"', 'value="codigo"', "Generar código", "Nuevo código", "Activar este equipo"):
            self.assertNotContains(respuesta, texto)

    def test_la_estacion_nueva_envia_su_cantidad_de_islas(self):
        con_sesion(self.client, "ADMIN")
        api = ApiSimulada({("POST", "/api/v1/estaciones"): respuesta_api(201, {"id": 3, "codigo": "E03"})})
        with patch(API, api):
            self.client.post("/configuracion/estaciones/nueva/", {"codigo": "E03", "nombre": "Norte", "direccion": "Av. 3",
                                                                  "codigoSunat": "0003", "activo": "on",
                                                                  "cantidadIslas": "4"})
        self.assertEqual(api.enviado("POST", "/api/v1/estaciones")["cantidadIslas"], 4)

    def test_el_dueno_bloquea_una_estacion_con_motivo(self):
        con_sesion(self.client, "DUENO")
        api = ApiSimulada({("POST", "/api/v1/estaciones/1/bloqueo"): respuesta_api(200, dict(ESTACIONES[0], bloqueada=True))})
        with patch(API, api):
            self.client.post("/configuracion/estaciones/1/bloqueo/", {"bloquear": "1", "motivo": "Fuga"})
        self.assertEqual(api.enviado("POST", "/api/v1/estaciones/1/bloqueo"), {"bloquear": True, "motivo": "Fuga"})

    def test_el_cliente_de_credito_se_registra_solo_con_su_ruc(self):
        con_sesion(self.client, "ADMIN")
        formulario = self.client.get("/configuracion/clientes/nuevo/")
        self.assertContains(formulario, "La razón social y la dirección fiscal se toman de SUNAT")
        self.assertNotContains(formulario, 'name="razonSocial"')
        api = ApiSimulada({("POST", "/api/v1/clientes"): respuesta_api(201, {
            "id": 3, "ruc": "20100070970", "razonSocial": "SUPERMERCADOS PERUANOS SOCIEDAD ANONIMA"})})
        with patch(API, api):
            respuesta = self.client.post("/configuracion/clientes/nuevo/", {"ruc": "20100070970",
                                                                            "limiteCredito": "500"}, follow=True)
        self.assertEqual(api.enviado("POST", "/api/v1/clientes"), {"ruc": "20100070970", "limiteCredito": "500"})
        self.assertContains(respuesta, "SUPERMERCADOS PERUANOS SOCIEDAD ANONIMA guardado.")


SOLICITUD = {"sesionId": 31, "usuarioId": 4, "nombre": "Rosa Quispe", "terminalId": 7, "terminalCodigo": "P1",
             "terminalNombre": "Playa isla 1", "estacionId": 1, "estacionCodigo": "E01", "islaCodigo": "I1",
             "desde": "2026-10-26T06:00:00-05:00"}


class SolicitudesDeIngresoTests(SimpleTestCase):
    """El administrador aprueba o rechaza cada ingreso a terminal (docs/v2/backend.md, 4.2)."""

    def test_el_administrador_ve_las_solicitudes_y_el_aviso_en_vivo(self):
        con_sesion(self.client, "ADMIN")
        with patch(API, ApiSimulada({("GET", "/api/v1/terminales/solicitudes"): respuesta_api(200, [SOLICITUD])})):
            respuesta = self.client.get("/configuracion/solicitudes/")
        for texto in ("Rosa Quispe", "P1 · Playa isla 1", "Aprobar", "Rechazar", "js/avisos.js", "globo-solicitudes"):
            self.assertContains(respuesta, texto)

    def test_aprobar_y_rechazar_llaman_a_la_api(self):
        con_sesion(self.client, "ADMIN")
        sesion = {"id": 31, "nombre": "Rosa Quispe", "terminalCodigo": "P1", "estado": "APROBADA"}
        api = ApiSimulada({("POST", "/api/v1/terminales/sesiones/31/aprobar"): respuesta_api(200, sesion),
                           ("POST", "/api/v1/terminales/sesiones/31/rechazar"): respuesta_api(200, sesion)})
        with patch(API, api):
            respuesta = self.client.post("/configuracion/solicitudes/", {"accion": "aprobar", "sesion": "31"})
            self.client.post("/configuracion/solicitudes/", {"accion": "rechazar", "sesion": "31",
                                                             "motivo": "No te toca turno"})
        self.assertRedirects(respuesta, "/configuracion/solicitudes/", fetch_redirect_response=False)
        self.assertEqual(api.enviado("POST", "/api/v1/terminales/sesiones/31/rechazar"), {"motivo": "No te toca turno"})
        self.assertNotEqual(api.enviado("POST", "/api/v1/terminales/sesiones/31/aprobar"), "no se llamó")

    def test_solo_el_administrador_las_resuelve(self):
        con_sesion(self.client, "DUENO")
        self.assertEqual(self.client.get("/configuracion/solicitudes/").status_code, 403)
        with patch(API, ApiSimulada()):
            self.assertNotContains(self.client.get("/configuracion/terminales/"), "js/avisos.js")


EQUIPO = {"id": 41, "referencia": "PC caja isla 3", "creadaEn": "2026-10-26T15:00:00-05:00",
          "venceEn": "2026-10-26T15:30:00-05:00"}
TERMINALES = [{"id": 9, "codigo": "05", "numero": 5, "nombre": "Isla 3 · Terminal A", "islaId": 3, "islaCodigo": "I-03",
               "activada": True, "activo": True, "ocupante": None},
              {"id": 10, "codigo": "06", "numero": 6, "nombre": "Isla 3 · Terminal B", "islaId": 3,
               "islaCodigo": "I-03", "activada": False, "activo": True, "ocupante": None}]


class ActivacionDeEquiposTests(SimpleTestCase):
    """El administrador aprueba el equipo asignándole una terminal y entrega el código (V14, 4.1)."""

    def api(self, extra=None):
        return ApiSimulada({("GET", "/api/v1/terminales/activaciones"): respuesta_api(200, [EQUIPO]),
                            ("GET", "/api/v1/terminales"): respuesta_api(200, TERMINALES), **(extra or {})})

    def test_el_administrador_ve_los_equipos_y_las_terminales_para_asignar(self):
        con_sesion(self.client, "ADMIN")
        with patch(API, self.api()):
            respuesta = self.client.get("/configuracion/solicitudes/")
        for texto in ("N.º 41", "PC caja isla 3", "05 · Isla 3 · Terminal A (reemplaza al equipo actual)",
                      "06 · Isla 3 · Terminal B", 'name="terminal"'):
            self.assertContains(respuesta, texto)

    def test_al_aprobar_el_panel_muestra_el_codigo_para_entregar(self):
        con_sesion(self.client, "ADMIN")
        codigo = {"solicitudId": 41, "codigo": "ABCD-2345", "venceEn": "2026-10-26T15:20:00-05:00",
                  "terminalCodigo": "05", "terminalNombre": "Isla 3 · Terminal A", "islaCodigo": "I-03",
                  "reemplaza": True}
        api = self.api({("POST", "/api/v1/terminales/activaciones/41/aprobar"): respuesta_api(200, codigo)})
        with patch(API, api):
            respuesta = self.client.post("/configuracion/solicitudes/", {"accion": "aprobar_equipo", "solicitud": "41",
                                                                         "terminal": "9"})
        self.assertEqual(api.enviado("POST", "/api/v1/terminales/activaciones/41/aprobar"), {"terminalId": 9})
        for texto in ("ABCD-2345", "terminal 05", "15:20", "El equipo que estaba en esa terminal dejará de servir"):
            self.assertContains(respuesta, texto)

    def test_rechazar_un_equipo_envia_el_motivo(self):
        con_sesion(self.client, "ADMIN")
        api = self.api({("POST", "/api/v1/terminales/activaciones/41/rechazar"): respuesta_api(204)})
        with patch(API, api):
            respuesta = self.client.post("/configuracion/solicitudes/", {"accion": "rechazar_equipo", "solicitud": "41",
                                                                         "motivo": "No lo conozco"})
        self.assertRedirects(respuesta, "/configuracion/solicitudes/", fetch_redirect_response=False)
        self.assertEqual(api.enviado("POST", "/api/v1/terminales/activaciones/41/rechazar"), {"motivo": "No lo conozco"})
