"""
Dos enlaces: administrador y terminales (V14, docs/v2/backend.md 4.1). nginx marca cada petición con
X-Grifo-Canal. Criterios:
1. Cada enlace solo abre sus páginas: /panel/ no existe en el de terminales ni /playa/ en el del
   administrador. Sin la cabecera (desarrollo), todo funciona como antes.
2. En el de administrador entran el administrador y el dueño; en el de terminales, los operadores.
3. Una sesión iniciada por un enlace no sirve en el otro (los navegadores comparten cookies entre
   puertos del mismo dominio).
4. En el de terminales, un equipo sin activar va directo a «Registrar terminal»; en el del
   administrador nunca aparece la pantalla de PIN.

La API se simula con unittest.mock: las pruebas no la necesitan corriendo.
"""
from unittest.mock import patch

from django.test import SimpleTestCase

from .simulacion import ESTACIONES, TERMINAL, ApiSimulada, login_correcto, respuesta_api
from .tests import API, con_terminal_activada

ADMIN = {"HTTP_X_GRIFO_CANAL": "admin"}
TERMINAL_CANAL = {"HTTP_X_GRIFO_CANAL": "terminal"}


class CanalTests(SimpleTestCase):

    def entrar(self, rol, canal, terminal=None):
        api = ApiSimulada({("POST", "/api/v1/auth/login"): login_correcto(rol, f"prueba.{rol.lower()}", terminal),
                           ("GET", "/api/v1/estaciones"): respuesta_api(200, ESTACIONES)})
        with patch(API, api):
            return self.client.post("/acceso/", {"username": f"prueba.{rol.lower()}", "password": "clave-segura-123",
                                                 "modo": "clave"}, **canal)

    def test_cada_enlace_solo_abre_sus_paginas(self):
        self.assertEqual(self.client.get("/panel/", **TERMINAL_CANAL).status_code, 404)
        self.assertEqual(self.client.get("/configuracion/terminales/", **TERMINAL_CANAL).status_code, 404)
        self.assertEqual(self.client.get("/playa/", **ADMIN).status_code, 404)
        self.assertEqual(self.client.get("/acceso/registro/", **ADMIN).status_code, 404)

    def test_sin_cabecera_todo_funciona_como_antes(self):
        self.assertEqual(self.client.get("/playa/").status_code, 302)
        self.assertEqual(self.client.get("/acceso/registro/").status_code, 200)

    def test_el_operador_no_entra_por_el_enlace_del_administrador(self):
        respuesta = self.entrar("OPERADOR", ADMIN)
        self.assertContains(respuesta, "Los operadores entran por el enlace de terminales")
        self.assertNotIn("token", self.client.session)

    def test_el_administrador_no_entra_por_el_enlace_de_terminales(self):
        con_terminal_activada(self.client)
        api = ApiSimulada({("POST", "/api/v1/auth/login"): login_correcto("ADMIN", "prueba.admin", TERMINAL)})
        with patch(API, api):
            respuesta = self.client.post("/acceso/", {"username": "prueba.admin", "password": "clave-segura-123",
                                                      "modo": "clave"}, **TERMINAL_CANAL)
        self.assertContains(respuesta, "El administrador y el dueño entran por su propio enlace")
        self.assertNotIn("token", self.client.session)
        self.assertNotEqual(api.enviado("POST", "/api/v1/auth/salir"), "no se llamó")

    def test_una_sesion_del_administrador_no_sirve_en_el_enlace_de_terminales(self):
        self.entrar("ADMIN", ADMIN)
        self.assertIn("token", self.client.session)
        respuesta = self.client.get("/acceso/espera/", **TERMINAL_CANAL)
        self.assertRedirects(respuesta, "/acceso/", fetch_redirect_response=False)
        self.assertNotIn("token", self.client.session)

    def test_en_el_enlace_de_terminales_un_equipo_sin_activar_va_a_registrarse(self):
        self.assertRedirects(self.client.get("/acceso/", **TERMINAL_CANAL), "/acceso/registro/",
                             fetch_redirect_response=False)
        # Un operador sin PIN aún puede entrar con contraseña.
        self.assertContains(self.client.get("/acceso/?modo=clave", **TERMINAL_CANAL), 'name="password"')

    def test_en_el_enlace_del_administrador_no_aparece_la_pantalla_de_pin(self):
        con_terminal_activada(self.client)
        respuesta = self.client.get("/acceso/", **ADMIN)
        self.assertContains(respuesta, 'name="password"')
        self.assertNotContains(respuesta, 'name="pin"')
        self.assertNotContains(respuesta, "Registrar terminal")
