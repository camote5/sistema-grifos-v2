"""
Pruebas de Personal. Criterios: el administrador registra trabajadores y crea la cuenta del
operador vinculada a su trabajador; los errores de la API van a su campo; el dueño solo consulta
los trabajadores. El administrador asigna el PIN de la terminal solo en las cuentas de operador.
"""
from unittest.mock import patch

from django.test import SimpleTestCase

from acceso.simulacion import ApiSimulada, con_sesion, respuesta_api

API = "acceso.cliente_api.requests.request"
TRABAJADOR = {"id": 4, "dni": "70000001", "nombres": "Rosa", "apellidos": "Quispe", "nombreCompleto": "Rosa Quispe",
              "telefono": None, "fechaIngreso": "2026-10-01", "activo": True, "usuarioId": None, "username": None}


class PersonalTests(SimpleTestCase):

    def test_el_administrador_registra_un_trabajador(self):
        con_sesion(self.client, "ADMIN")
        api = ApiSimulada({("POST", "/api/v1/trabajadores"): respuesta_api(201, TRABAJADOR)})
        with patch(API, api):
            respuesta = self.client.post("/personal/trabajadores/nuevo/", {
                "dni": "70000001", "nombres": "Rosa", "apellidos": "Quispe", "fechaIngreso": "2026-10-01"})
        self.assertRedirects(respuesta, "/personal/", fetch_redirect_response=False)
        self.assertEqual(api.enviado("POST", "/api/v1/trabajadores"),
                         {"dni": "70000001", "nombres": "Rosa", "apellidos": "Quispe", "fechaIngreso": "2026-10-01"})

    def test_la_cuenta_del_operador_se_vincula_a_su_trabajador(self):
        con_sesion(self.client, "ADMIN")
        cuenta = {"id": 9, "username": "rosa.q", "rol": "OPERADOR", "trabajadorId": 4}
        api = ApiSimulada({("GET", "/api/v1/trabajadores"): respuesta_api(200, [TRABAJADOR]),
                           ("POST", "/api/v1/usuarios"): respuesta_api(201, cuenta)})
        with patch(API, api):
            self.client.post("/personal/cuentas/nueva/", {"username": "rosa.q", "password": "clave-segura-1",
                                                          "rol": "OPERADOR", "trabajadorId": "4"})
        self.assertEqual(api.enviado("POST", "/api/v1/usuarios"),
                         {"username": "rosa.q", "password": "clave-segura-1", "rol": "OPERADOR", "trabajadorId": 4})

    def test_la_regla_de_la_api_se_muestra_en_el_formulario(self):
        con_sesion(self.client, "ADMIN")
        problema = {"status": 422, "detail": "Un operador debe estar vinculado a un trabajador"}
        api = ApiSimulada({("GET", "/api/v1/trabajadores"): respuesta_api(200, [TRABAJADOR]),
                           ("POST", "/api/v1/usuarios"): respuesta_api(422, problema)})
        with patch(API, api):
            respuesta = self.client.post("/personal/cuentas/nueva/", {"username": "x.y", "password": "clave-segura-1",
                                                                      "rol": "OPERADOR"})
        self.assertContains(respuesta, "Un operador debe estar vinculado a un trabajador")

    def test_el_dueno_ve_los_trabajadores_pero_no_las_cuentas(self):
        con_sesion(self.client, "DUENO")
        api = ApiSimulada({("GET", "/api/v1/trabajadores"): respuesta_api(200, [TRABAJADOR])})
        with patch(API, api):
            respuesta = self.client.get("/personal/")
        self.assertContains(respuesta, "Rosa Quispe")
        self.assertNotContains(respuesta, "Cuentas de acceso")
        self.assertEqual(api.parametros("GET", "/api/v1/usuarios"), "no se llamó")
        self.assertEqual(self.client.get("/personal/trabajadores/nuevo/").status_code, 403)

    def test_el_administrador_asigna_el_pin_del_operador(self):
        con_sesion(self.client, "ADMIN")
        cuenta = {"id": 9, "username": "rosa.q", "email": None, "rol": "OPERADOR", "activo": True,
                  "trabajadorId": 4, "tienePin": False}
        api = ApiSimulada({("GET", "/api/v1/usuarios/9"): respuesta_api(200, cuenta),
                           ("GET", "/api/v1/trabajadores"): respuesta_api(200, [TRABAJADOR]),
                           ("POST", "/api/v1/usuarios/9/pin"): respuesta_api(204)})
        with patch(API, api):
            self.assertContains(self.client.get("/personal/cuentas/9/"), "PIN de la terminal")
            respuesta = self.client.post("/personal/cuentas/9/pin/", {"pin": "2580"})
        self.assertRedirects(respuesta, "/personal/cuentas/9/", fetch_redirect_response=False)
        self.assertEqual(api.enviado("POST", "/api/v1/usuarios/9/pin"), {"pin": "2580"})

    def test_un_pin_mal_escrito_no_llama_a_la_api(self):
        con_sesion(self.client, "ADMIN")
        api = ApiSimulada()
        with patch(API, api):
            self.client.post("/personal/cuentas/9/pin/", {"pin": "12"})
        self.assertEqual(api.enviado("POST", "/api/v1/usuarios/9/pin"), "no se llamó")

    def test_solo_las_cuentas_de_operador_tienen_pin(self):
        con_sesion(self.client, "ADMIN")
        cuenta = {"id": 3, "username": "anders", "email": None, "rol": "DUENO", "activo": True,
                  "trabajadorId": None, "tienePin": False}
        api = ApiSimulada({("GET", "/api/v1/usuarios/3"): respuesta_api(200, cuenta),
                           ("GET", "/api/v1/trabajadores"): respuesta_api(200, [TRABAJADOR])})
        with patch(API, api):
            self.assertNotContains(self.client.get("/personal/cuentas/3/"), "PIN de la terminal")
