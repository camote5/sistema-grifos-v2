"""
Pruebas del acceso al panel (GRIFO-20, v2). Criterios:
1. Con credenciales correctas se entra; el operador va a su terminal y el administrador al panel.
2. Si el navegador es una terminal activada, su credencial viaja con el inicio de sesión.
3. Un operador sin terminal no entra; una activación revocada se quita del navegador.
4. Las páginas protegidas piden sesión y no quedan en caché; al salir se avisa a la API.
5. El administrador activa el equipo con un código; queda una cookie firmada y HttpOnly.

La API se simula con unittest.mock: las pruebas no la necesitan corriendo.
"""
from unittest.mock import patch

import requests
from django.conf import settings
from django.test import SimpleTestCase

from . import terminal_local
from .simulacion import ESTACIONES, TERMINAL, ApiSimulada, con_sesion, login_correcto, respuesta_api

API = "acceso.cliente_api.requests.request"
CREDENCIAL = "credencial-secreta-del-equipo"


def con_terminal_activada(client) -> None:
    """Pone en el navegador la cookie de una terminal activada."""
    from django.http import HttpResponse
    respuesta = HttpResponse()
    terminal_local.guardar(respuesta, {"credencial": CREDENCIAL, "terminal": dict(TERMINAL, islaCodigo="I1")})
    client.cookies[settings.TERMINAL_COOKIE] = respuesta.cookies[settings.TERMINAL_COOKIE].value


def entrar(client, api, username="rosa", password="clave-segura-123"):
    with patch(API, api):
        return client.post("/acceso/", {"username": username, "password": password})


class InicioDeSesionTests(SimpleTestCase):

    def test_la_pantalla_de_acceso_tiene_el_formulario_con_csrf(self):
        respuesta = self.client.get("/acceso/")
        self.assertContains(respuesta, 'name="csrfmiddlewaretoken"')
        self.assertContains(respuesta, 'name="username"')

    def test_el_administrador_entra_al_panel_y_carga_sus_estaciones(self):
        api = ApiSimulada({("POST", "/api/v1/auth/login"): login_correcto("ADMIN"),
                           ("GET", "/api/v1/estaciones"): respuesta_api(200, ESTACIONES)})
        respuesta = entrar(self.client, api)
        self.assertRedirects(respuesta, "/", fetch_redirect_response=False)
        sesion = self.client.session
        self.assertEqual(sesion["token"], "token-de-prueba.admin")
        self.assertEqual(sesion["nombre"], "Rosa Quispe")
        self.assertEqual(sesion["estacion_id"], 1)
        self.assertNotIn("terminal", api.enviado("POST", "/api/v1/auth/login"))
        self.assertRedirects(self.client.get("/"), "/panel/", fetch_redirect_response=False)

    def test_la_sesion_vence_junto_con_el_token(self):
        api = ApiSimulada({("POST", "/api/v1/auth/login"): login_correcto("DUENO")})
        entrar(self.client, api)
        self.assertEqual(self.client.session.get_expiry_age(), 28800)

    def test_con_credenciales_incorrectas_muestra_un_error(self):
        problema = {"title": "Credenciales inválidas", "status": 401, "detail": "Usuario o contraseña incorrectos"}
        respuesta = entrar(self.client, ApiSimulada({("POST", "/api/v1/auth/login"): respuesta_api(401, problema)}))
        self.assertContains(respuesta, "Usuario o contraseña incorrectos.")
        self.assertNotIn("token", self.client.session)

    def test_los_campos_vacios_no_llaman_a_la_api(self):
        with patch(API) as api:
            self.client.post("/acceso/", {"username": "", "password": ""})
        api.assert_not_called()

    def test_la_cuenta_de_servicio_no_usa_el_panel(self):
        respuesta = entrar(self.client, ApiSimulada({("POST", "/api/v1/auth/login"): login_correcto("REPORTES")}))
        self.assertContains(respuesta, "Esta cuenta no usa el panel.")

    def test_si_la_api_esta_caida_lo_dice_sin_error_500(self):
        with patch(API, side_effect=requests.ConnectionError()):
            respuesta = self.client.post("/acceso/", {"username": "a", "password": "b"})
        self.assertContains(respuesta, "No se pudo conectar con el servidor")

    def test_no_redirige_a_otro_sitio(self):
        api = ApiSimulada({("POST", "/api/v1/auth/login"): login_correcto("DUENO")})
        with patch(API, api):
            respuesta = self.client.post("/acceso/?siguiente=https://malo.example/",
                                         {"username": "a", "password": "b", "siguiente": "https://malo.example/"})
        self.assertRedirects(respuesta, "/", fetch_redirect_response=False)


class TerminalTests(SimpleTestCase):

    def test_desde_una_terminal_activada_el_operador_entra_y_va_a_vender(self):
        con_terminal_activada(self.client)
        self.assertContains(self.client.get("/acceso/"), "Terminal P1")
        api = ApiSimulada({("POST", "/api/v1/auth/login"): login_correcto("OPERADOR", "rosa", TERMINAL)})
        entrar(self.client, api)
        self.assertEqual(api.enviado("POST", "/api/v1/auth/login")["terminal"], CREDENCIAL)
        self.assertEqual(self.client.session["terminal"]["codigo"], "P1")
        self.assertRedirects(self.client.get("/"), "/playa/", fetch_redirect_response=False)

    def test_un_operador_sin_terminal_recibe_la_explicacion(self):
        problema = {"status": 403, "detail": "Los operadores inician sesión desde una terminal registrada"}
        respuesta = entrar(self.client, ApiSimulada({("POST", "/api/v1/auth/login"): respuesta_api(403, problema)}))
        self.assertContains(respuesta, "Los operadores entran desde una terminal activada")

    def test_una_activacion_revocada_se_quita_del_navegador(self):
        con_terminal_activada(self.client)
        problema = {"status": 403, "detail": "Este equipo no es una terminal activa; pide al administrador que lo active"}
        respuesta = entrar(self.client, ApiSimulada({("POST", "/api/v1/auth/login"): respuesta_api(403, problema)}))
        self.assertContains(respuesta, "La activación de este equipo ya no es válida")
        self.assertEqual(respuesta.cookies[settings.TERMINAL_COOKIE].value, "")

    def test_el_administrador_activa_el_equipo_con_el_codigo(self):
        con_sesion(self.client, "ADMIN")
        activacion = {"credencial": CREDENCIAL, "terminal": {"codigo": "P2", "nombre": "Playa 2",
                                                             "estacionCodigo": "E01", "islaCodigo": "I2"}}
        api = ApiSimulada({("POST", "/api/v1/terminales/activar"): respuesta_api(200, activacion)})
        with patch(API, api):
            respuesta = self.client.post("/acceso/terminal/", {"codigo": "abcd-2345"})
        self.assertEqual(api.enviado("POST", "/api/v1/terminales/activar"), {"codigo": "abcd-2345"})
        cookie = respuesta.cookies[settings.TERMINAL_COOKIE]
        self.assertTrue(cookie["httponly"])
        self.assertNotIn(CREDENCIAL, cookie.value)  # firmada y codificada (no cifrada); JavaScript no la lee
        self.assertEqual(self.client.get("/acceso/terminal/").context["terminal"]["codigo"], "P2")

    def test_solo_el_administrador_activa_equipos(self):
        con_sesion(self.client, "DUENO")
        self.assertEqual(self.client.get("/acceso/terminal/").status_code, 403)


class PaginasProtegidasTests(SimpleTestCase):

    def test_sin_sesion_redirige_al_inicio_de_sesion(self):
        respuesta = self.client.get("/panel/")
        self.assertRedirects(respuesta, "/acceso/?siguiente=%2Fpanel%2F", fetch_redirect_response=False)

    def test_las_paginas_protegidas_no_se_guardan_en_cache(self):
        con_sesion(self.client, "ADMIN")
        with patch(API, ApiSimulada()):
            respuesta = self.client.get("/personal/")
        self.assertIn("no-store", respuesta["Cache-Control"])

    def test_el_operador_no_entra_al_panel_administrativo(self):
        con_sesion(self.client, "OPERADOR")
        self.assertEqual(self.client.get("/personal/").status_code, 403)

    def test_si_el_token_vencio_cierra_la_sesion(self):
        con_sesion(self.client, "ADMIN")
        with patch(API, return_value=respuesta_api(401, {"status": 401})):
            respuesta = self.client.get("/personal/")
        self.assertRedirects(respuesta, "/acceso/?siguiente=%2Fpersonal%2F", fetch_redirect_response=False)
        self.assertNotIn("token", self.client.session)

    def test_la_salud_responde_si_alcanza_a_la_api(self):
        with patch(API, return_value=respuesta_api(200, {"estado": "OK"})):
            self.assertEqual(self.client.get("/salud/").json()["estado"], "OK")
        with patch(API, side_effect=requests.ConnectionError()):
            self.assertEqual(self.client.get("/salud/").status_code, 503)


class CierreDeSesionTests(SimpleTestCase):

    def test_al_salir_se_avisa_a_la_api_y_ya_no_se_puede_volver(self):
        con_sesion(self.client, "OPERADOR")
        api = ApiSimulada({("POST", "/api/v1/auth/salir"): respuesta_api(204)})
        with patch(API, api):
            self.client.post("/acceso/salir/")
        self.assertEqual(api.enviado("POST", "/api/v1/auth/salir"), None)
        self.assertNotIn("token", self.client.session)
        self.assertRedirects(self.client.get("/panel/"), "/acceso/?siguiente=%2Fpanel%2F",
                             fetch_redirect_response=False)

    def test_cerrar_sesion_exige_post(self):
        self.assertEqual(self.client.get("/acceso/salir/").status_code, 405)

    def test_cada_uno_cambia_su_contrasena(self):
        con_sesion(self.client, "DUENO")
        api = ApiSimulada({("POST", "/api/v1/auth/clave"): respuesta_api(204)})
        with patch(API, api):
            respuesta = self.client.post("/acceso/clave/", {"actual": "vieja-123", "nueva": "nueva-clave-1",
                                                            "repetir": "nueva-clave-1"})
        self.assertRedirects(respuesta, "/", fetch_redirect_response=False)
        self.assertEqual(api.enviado("POST", "/api/v1/auth/clave"), {"actual": "vieja-123", "nueva": "nueva-clave-1"})
