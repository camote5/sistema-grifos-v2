"""
Pruebas de GRIFO-20: inicio y cierre de sesión del panel. Criterios de aceptación:
1. Con credenciales correctas entro al panel; con incorrectas veo un mensaje de error.
2. Las páginas protegidas redirigen al inicio de sesión si no hay sesión.
3. Al cerrar sesión ya no se puede volver con el botón Atrás.

La API se simula con unittest.mock: las pruebas no la necesitan corriendo.
"""
from unittest.mock import patch

import requests
from django.conf import settings
from django.test import TestCase

from .simulacion import con_sesion, login_correcto, respuesta_api

API = "acceso.cliente_api.requests.request"


class InicioDeSesionTests(TestCase):

    def test_la_pantalla_de_acceso_tiene_el_formulario_con_csrf(self):
        respuesta = self.client.get("/acceso/")
        self.assertEqual(respuesta.status_code, 200)
        self.assertContains(respuesta, "csrfmiddlewaretoken")
        self.assertContains(respuesta, 'name="password"')

    def test_con_credenciales_correctas_entra_al_panel(self):
        with patch(API, return_value=login_correcto("ADMIN", "rosa.admin")) as api:
            respuesta = self.client.post("/acceso/", {"username": "rosa.admin", "password": "clave-segura-123"})
        self.assertRedirects(respuesta, "/", fetch_redirect_response=False)
        metodo, url = api.call_args.args
        self.assertEqual((metodo, url), ("POST", f"{settings.API_BASE_URL}/api/v1/auth/login"))
        self.assertEqual(api.call_args.kwargs["timeout"], 5)
        self.assertEqual(self.client.session["token"], "token-de-rosa.admin")
        self.assertEqual(self.client.session["rol"], "ADMIN")

    def test_la_sesion_vence_junto_con_el_token(self):
        with patch(API, return_value=login_correcto("CAJERO")):
            self.client.post("/acceso/", {"username": "prueba.cajero", "password": "clave-segura-123"})
        self.assertEqual(self.client.session.get_expiry_age(), 28800)

    def test_con_credenciales_incorrectas_muestra_un_error(self):
        problema = {"title": "Credenciales inválidas", "status": 401, "detail": "Usuario o contraseña incorrectos"}
        with patch(API, return_value=respuesta_api(401, problema)):
            respuesta = self.client.post("/acceso/", {"username": "rosa.admin", "password": "mala"})
        self.assertEqual(respuesta.status_code, 200)
        self.assertContains(respuesta, "Usuario o contraseña incorrectos.")
        self.assertNotIn("token", self.client.session)

    def test_los_campos_vacios_no_llaman_a_la_api(self):
        with patch(API) as api:
            respuesta = self.client.post("/acceso/", {"username": "", "password": ""})
        api.assert_not_called()
        self.assertContains(respuesta, "Este campo es obligatorio", count=2)

    def test_un_playero_no_entra_al_panel(self):
        with patch(API, return_value=login_correcto("PLAYERO", "prueba.playero")):
            respuesta = self.client.post("/acceso/", {"username": "prueba.playero", "password": "clave-segura-123"})
        self.assertContains(respuesta, "Los playeros usan la app móvil.")
        self.assertNotIn("token", self.client.session)

    def test_si_la_api_esta_caida_lo_dice_sin_error_500(self):
        with patch(API, side_effect=requests.ConnectionError("rechazada")):
            respuesta = self.client.post("/acceso/", {"username": "rosa.admin", "password": "clave-segura-123"})
        self.assertEqual(respuesta.status_code, 200)
        self.assertContains(respuesta, "No se pudo conectar con el servidor.")

    def test_vuelve_a_la_pagina_que_pidio(self):
        with patch(API, return_value=login_correcto()):
            respuesta = self.client.post("/acceso/?siguiente=/salud/",
                                         {"username": "prueba.admin", "password": "x", "siguiente": "/salud/"})
        self.assertRedirects(respuesta, "/salud/", fetch_redirect_response=False)

    def test_no_redirige_a_otro_sitio(self):
        with patch(API, return_value=login_correcto()):
            respuesta = self.client.post("/acceso/", {"username": "prueba.admin", "password": "x",
                                                      "siguiente": "https://sitio-malicioso.com/"})
        self.assertRedirects(respuesta, "/", fetch_redirect_response=False)


class PaginasProtegidasTests(TestCase):

    def test_sin_sesion_redirige_al_inicio_de_sesion(self):
        respuesta = self.client.get("/")
        self.assertRedirects(respuesta, "/acceso/?siguiente=%2F", fetch_redirect_response=False)

    def test_con_sesion_entra_y_ve_su_usuario_y_rol(self):
        con_sesion(self.client, "CAJERO")
        respuesta = self.client.get("/")
        self.assertEqual(respuesta.status_code, 200)
        self.assertContains(respuesta, "prueba.cajero")
        self.assertContains(respuesta, "CAJERO")

    def test_las_paginas_protegidas_no_se_guardan_en_cache(self):
        con_sesion(self.client)
        respuesta = self.client.get("/")
        self.assertIn("no-store", respuesta["Cache-Control"])

    def test_con_sesion_iniciada_el_acceso_lleva_al_inicio(self):
        con_sesion(self.client)
        self.assertRedirects(self.client.get("/acceso/"), "/", fetch_redirect_response=False)

    def test_la_salud_sigue_siendo_publica(self):
        self.assertEqual(self.client.get("/salud/").status_code, 200)


class CierreDeSesionTests(TestCase):

    def test_al_cerrar_sesion_ya_no_se_puede_volver(self):
        con_sesion(self.client)
        respuesta = self.client.post("/acceso/salir/")
        self.assertRedirects(respuesta, "/acceso/", fetch_redirect_response=False)
        self.assertNotIn("token", self.client.session)
        self.assertRedirects(self.client.get("/"), "/acceso/?siguiente=%2F", fetch_redirect_response=False)

    def test_cerrar_sesion_exige_post(self):
        con_sesion(self.client)
        self.assertEqual(self.client.get("/acceso/salir/").status_code, 405)
        self.assertIn("token", self.client.session)
