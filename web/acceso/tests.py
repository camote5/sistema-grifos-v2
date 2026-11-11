"""
Pruebas del acceso al panel (GRIFO-20, v2). Criterios:
1. Con credenciales correctas se entra; el operador va a su terminal y el administrador al panel.
2. Si el navegador es una terminal activada, su credencial viaja con el inicio de sesión.
3. Un operador sin terminal no entra; una activación revocada se quita del navegador.
4. Las páginas protegidas piden sesión y no quedan en caché; al salir se avisa a la API.
5. El equipo se activa con la solicitud que aprueba el administrador (V14); su cookie es firmada y HttpOnly.
6. En una terminal activada el operador toca su nombre y escribe su PIN; usuario y contraseña
   siguen disponibles con ?modo=clave.
7. Si su ingreso espera aprobación, el operador ve la pantalla de espera (y nada más) hasta que el
   aviso en vivo lo lleva a la terminal o al inicio con el motivo del rechazo.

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
        return client.post("/acceso/", {"username": username, "password": password, "modo": "clave"})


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

    def test_muestra_los_intentos_que_quedan_y_el_bloqueo(self):
        # V23: la API cuenta las contraseñas incorrectas y bloquea el nombre de usuario 15 minutos.
        quedan = {"title": "Credenciales inválidas", "status": 401,
                  "detail": "Usuario o contraseña incorrectos. Te quedan 2 intentos"}
        with patch(API, return_value=respuesta_api(401, quedan)):
            respuesta = self.client.post("/acceso/", {"username": "ana", "password": "mala"})
        self.assertContains(respuesta, "Usuario o contraseña incorrectos. Te quedan 2 intentos")
        bloqueo = {"title": "Demasiados intentos", "status": 429,
                   "detail": "Demasiados intentos fallidos. Vuelve a intentar en 15 minutos"}
        with patch(API, return_value=respuesta_api(429, bloqueo)):
            respuesta = self.client.post("/acceso/", {"username": "ana", "password": "mala"})
        self.assertContains(respuesta, "Demasiados intentos fallidos. Vuelve a intentar en 15 minutos")
        self.assertNotIn("token", self.client.session)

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
        self.assertContains(self.client.get("/acceso/?modo=clave"), "Terminal P1")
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

    def test_una_sesion_doble_muestra_el_mensaje_de_la_api(self):
        con_terminal_activada(self.client)
        problema = {"status": 403, "detail": "Tu cuenta ya tiene una sesión abierta en la terminal 05. "
                                             "Ciérrala o pide al administrador que la libere."}
        respuesta = entrar(self.client, ApiSimulada({("POST", "/api/v1/auth/login"): respuesta_api(403, problema)}))
        self.assertContains(respuesta, "Tu cuenta ya tiene una sesión abierta en la terminal 05")

    def test_ya_no_existe_activar_este_equipo(self):
        # El equipo se activa con la solicitud que aprueba el administrador desde su panel (V14).
        con_sesion(self.client, "ADMIN")
        self.assertEqual(self.client.get("/acceso/terminal/").status_code, 404)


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

    def test_una_terminal_cuya_sesion_se_cerro_vuelve_al_ingreso(self):
        # La API cerró la sesión (otro equipo se activó como esta terminal, el administrador sacó al
        # operador o desvinculó el equipo): el panel no debe quedar dando vueltas en «Sin permiso».
        con_sesion(self.client, "OPERADOR")
        cerrada = respuesta_api(403, {"status": 403,
                                      "detail": "Tu sesión en esta terminal ya se cerró; vuelve a iniciar sesión"})
        with patch(API, return_value=cerrada):
            respuesta = self.client.get("/playa/")
        self.assertRedirects(respuesta, "/acceso/?siguiente=%2Fplaya%2F", fetch_redirect_response=False)
        self.assertNotIn("token", self.client.session)
        aviso = self.client.get("/acceso/?modo=clave")
        self.assertContains(aviso, "Tu sesión en esta terminal ya se cerró")

    def test_otro_403_sigue_mostrando_sin_permiso_sin_cerrar_la_sesion(self):
        con_sesion(self.client, "OPERADOR")
        with patch(API, return_value=respuesta_api(403, {"status": 403, "detail": "No puedes hacer esto"})):
            respuesta = self.client.get("/playa/")
        self.assertEqual(respuesta.status_code, 403)
        self.assertIn("token", self.client.session)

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


OPERADORES = [{"usuarioId": 4, "nombre": "Rosa Quispe"}, {"usuarioId": 5, "nombre": "Luis Pari"}]


class IngresoConPinTests(SimpleTestCase):

    def setUp(self):
        con_terminal_activada(self.client)

    def pantalla(self, api):
        with patch(API, api):
            return self.client.get("/acceso/")

    def marcar(self, api, usuario="4", pin="2580"):
        with patch(API, api):
            return self.client.post("/acceso/", {"usuario": usuario, "pin": pin})

    def test_la_terminal_muestra_a_los_operadores_con_su_credencial(self):
        api = ApiSimulada({("POST", "/api/v1/auth/terminal/operadores"): respuesta_api(200, OPERADORES)})
        respuesta = self.pantalla(api)
        for texto in ("Terminal P1", "Rosa Quispe", "Luis Pari", 'name="pin"', "Entrar con usuario y contraseña"):
            self.assertContains(respuesta, texto)
        self.assertNotContains(respuesta, 'name="password"')
        self.assertEqual(api.enviado("POST", "/api/v1/auth/terminal/operadores"), {"terminal": CREDENCIAL})

    def test_con_el_pin_correcto_el_operador_entra_y_va_a_vender(self):
        api = ApiSimulada({("POST", "/api/v1/auth/login-pin"): login_correcto("OPERADOR", "rosa", TERMINAL)})
        respuesta = self.marcar(api)
        self.assertEqual(api.enviado("POST", "/api/v1/auth/login-pin"),
                         {"terminal": CREDENCIAL, "usuarioId": 4, "pin": "2580"})
        self.assertRedirects(respuesta, "/", fetch_redirect_response=False)
        self.assertEqual(self.client.session["rol"], "OPERADOR")
        self.assertEqual(self.client.session["terminal"]["codigo"], "P1")

    def test_un_pin_incorrecto_muestra_cuantos_intentos_quedan_y_recuerda_al_operador(self):
        problema = {"status": 401, "detail": "PIN incorrecto. Te quedan 4 intentos"}
        api = ApiSimulada({("POST", "/api/v1/auth/login-pin"): respuesta_api(401, problema),
                           ("POST", "/api/v1/auth/terminal/operadores"): respuesta_api(200, OPERADORES)})
        respuesta = self.marcar(api)
        self.assertContains(respuesta, "PIN incorrecto. Te quedan 4 intentos")
        self.assertContains(respuesta, 'value="4" required checked')
        self.assertNotIn("token", self.client.session)

    def test_una_sesion_doble_con_pin_muestra_el_mensaje_de_la_api(self):
        problema = {"status": 403, "detail": "Tu cuenta ya tiene una sesión abierta en la terminal 05. "
                                             "Ciérrala o pide al administrador que la libere."}
        api = ApiSimulada({("POST", "/api/v1/auth/login-pin"): respuesta_api(403, problema),
                           ("POST", "/api/v1/auth/terminal/operadores"): respuesta_api(200, OPERADORES)})
        self.assertContains(self.marcar(api), "Tu cuenta ya tiene una sesión abierta en la terminal 05")

    def test_un_pin_mal_escrito_no_llama_a_la_api(self):
        api = ApiSimulada({("POST", "/api/v1/auth/terminal/operadores"): respuesta_api(200, OPERADORES)})
        respuesta = self.marcar(api, pin="12a")
        self.assertContains(respuesta, "Toca tu nombre y escribe tu PIN de 4 a 6 dígitos.")
        self.assertEqual(api.enviado("POST", "/api/v1/auth/login-pin"), "no se llamó")

    def test_sin_operadores_con_pin_explica_como_asignarlo(self):
        respuesta = self.pantalla(ApiSimulada({("POST", "/api/v1/auth/terminal/operadores"): respuesta_api(200, [])}))
        self.assertContains(respuesta, "Aún no hay operadores con PIN")

    def test_una_activacion_revocada_se_quita_del_navegador(self):
        problema = {"status": 403, "detail": "Este equipo no es una terminal activa; pide al administrador que lo active"}
        respuesta = self.pantalla(ApiSimulada({("POST", "/api/v1/auth/terminal/operadores"): respuesta_api(403, problema)}))
        self.assertRedirects(respuesta, "/acceso/", fetch_redirect_response=False)
        self.assertEqual(respuesta.cookies[settings.TERMINAL_COOKIE].value, "")

    def test_con_modo_clave_sigue_el_usuario_y_la_contrasena(self):
        respuesta = self.client.get("/acceso/?modo=clave")
        self.assertContains(respuesta, 'name="password"')
        self.assertContains(respuesta, 'name="modo" value="clave"')
        self.assertContains(respuesta, "Entrar con PIN")


TERMINAL_PENDIENTE = dict(TERMINAL, estado="PENDIENTE")


class EsperaDeAprobacionTests(SimpleTestCase):

    def setUp(self):
        con_terminal_activada(self.client)
        api = ApiSimulada({("POST", "/api/v1/auth/login-pin"): login_correcto("OPERADOR", "rosa", TERMINAL_PENDIENTE)})
        with patch(API, api):
            self.ingreso = self.client.post("/acceso/", {"usuario": "4", "pin": "2580"})

    def continuar(self, respuesta):
        with patch(API, ApiSimulada({("POST", "/api/v1/auth/renovar"): respuesta})):
            return self.client.post("/acceso/espera/continuar/")

    def test_un_ingreso_pendiente_va_a_la_pantalla_de_espera(self):
        self.assertRedirects(self.ingreso, "/acceso/espera/", fetch_redirect_response=False)
        respuesta = self.client.get("/acceso/espera/")
        self.assertContains(respuesta, "Tu ingreso está en proceso de aprobación")
        self.assertContains(respuesta, "js/espera.js")

    def test_mientras_espera_no_entra_a_la_terminal(self):
        self.assertRedirects(self.client.get("/playa/"), "/acceso/espera/", fetch_redirect_response=False)

    def test_al_aprobarse_cambia_el_token_y_entra_a_vender(self):
        respuesta = self.continuar(login_correcto("OPERADOR", "rosa", dict(TERMINAL, estado="APROBADA")))
        self.assertRedirects(respuesta, "/", fetch_redirect_response=False)
        self.assertFalse(self.client.session["pendiente"])
        self.assertRedirects(self.client.get("/"), "/playa/", fetch_redirect_response=False)

    def test_al_rechazarse_vuelve_al_inicio_con_el_motivo(self):
        problema = {"status": 403, "detail": "El administrador rechazó tu ingreso: No te toca turno hoy"}
        respuesta = self.continuar(respuesta_api(403, problema))
        self.assertRedirects(respuesta, "/acceso/", fetch_redirect_response=False)
        self.assertNotIn("token", self.client.session)
        with patch(API, ApiSimulada({("POST", "/api/v1/auth/terminal/operadores"): respuesta_api(200, [])})):
            self.assertContains(self.client.get("/acceso/"), "No te toca turno hoy")

    def test_si_aun_espera_se_queda_en_la_pantalla(self):
        problema = {"status": 422, "detail": "Tu ingreso aún espera la aprobación del administrador"}
        self.assertRedirects(self.continuar(respuesta_api(422, problema)), "/acceso/espera/",
                             fetch_redirect_response=False)
        self.assertTrue(self.client.session["pendiente"])

    def test_el_ticket_de_avisos_lleva_a_la_api_sin_exponer_el_token(self):
        with patch(API, ApiSimulada({("POST", "/api/v1/auth/eventos/ticket"): respuesta_api(200, {"ticket": "t-1"})})):
            datos = self.client.get("/acceso/avisos/ticket/").json()
        self.assertEqual(datos, {"url": "/api/v1/eventos?ticket=t-1"})
        self.client.session.flush()
        self.client.cookies.clear()
        self.assertEqual(self.client.get("/acceso/avisos/ticket/").status_code, 401)


CREDENCIAL_NUEVA = {"credencial": "credencial-nueva", "terminal": {
    "id": 9, "codigo": "05", "nombre": "Isla 3 · Terminal A", "estacionCodigo": "E01", "islaCodigo": "I-03"}}


class RegistroDeEquipoTests(SimpleTestCase):
    """Un equipo sin activar pide ser terminal; escribe el código que le da el administrador (V14, 4.1)."""

    def solicitar(self, referencia="PC caja isla 3"):
        api = ApiSimulada({("POST", "/api/v1/activacion/solicitudes"): respuesta_api(201, {
            "solicitudId": 41, "secreto": "secreto-del-equipo", "venceEn": "2026-10-26T15:30:00-05:00"})})
        with patch(API, api):
            respuesta = self.client.post("/acceso/registro/", {"referencia": referencia})
        return api, respuesta

    def canjear(self, respuesta_canje, codigo="abcd-2345"):
        api = ApiSimulada({("POST", "/api/v1/activacion/canje"): respuesta_canje})
        with patch(API, api):
            return api, self.client.post("/acceso/registro/codigo/", {"codigo": codigo})

    def test_un_equipo_sin_activar_puede_registrarse(self):
        self.assertContains(self.client.get("/acceso/"), "Registrar terminal")
        self.assertContains(self.client.get("/acceso/registro/"), 'name="referencia"')

    def test_la_solicitud_guarda_su_secreto_en_el_equipo_y_pide_el_codigo(self):
        api, respuesta = self.solicitar()
        self.assertEqual(api.enviado("POST", "/api/v1/activacion/solicitudes"), {"referencia": "PC caja isla 3"})
        self.assertRedirects(respuesta, "/acceso/registro/codigo/", fetch_redirect_response=False)
        cookie = respuesta.cookies["grifo_solicitud"]
        self.assertTrue(cookie["httponly"])
        self.assertNotIn("secreto-del-equipo", cookie.value)
        pantalla = self.client.get("/acceso/registro/codigo/")
        self.assertContains(pantalla, 'name="codigo"')
        # El número de la solicitud le permite al administrador confirmar que aprueba este equipo.
        self.assertContains(pantalla, "Solicitud N.º 41")
        # Mientras espera el código, la pantalla de ingreso lleva directo a escribirlo.
        self.assertRedirects(self.client.get("/acceso/"), "/acceso/registro/codigo/", fetch_redirect_response=False)

    def test_con_el_codigo_correcto_el_equipo_queda_activado(self):
        self.solicitar()
        api, respuesta = self.canjear(respuesta_api(200, CREDENCIAL_NUEVA))
        self.assertEqual(api.enviado("POST", "/api/v1/activacion/canje"),
                         {"solicitudId": 41, "secreto": "secreto-del-equipo", "codigo": "abcd-2345"})
        self.assertRedirects(respuesta, "/acceso/", fetch_redirect_response=False)
        self.assertIn(settings.TERMINAL_COOKIE, respuesta.cookies)
        self.assertEqual(respuesta.cookies["grifo_solicitud"].value, "")

    def test_un_codigo_incorrecto_dice_cuantos_intentos_quedan(self):
        self.solicitar()
        problema = {"status": 422, "detail": "Código incorrecto. Te quedan 4 intentos"}
        _, respuesta = self.canjear(respuesta_api(422, problema))
        self.assertContains(respuesta, "Código incorrecto. Te quedan 4 intentos")
        self.assertNotIn(settings.TERMINAL_COOKIE, respuesta.cookies)

    def test_un_rechazo_muestra_el_motivo_y_permite_pedir_otra(self):
        self.solicitar()
        problema = {"status": 403, "detail": "El administrador rechazó la activación: No reconozco este equipo"}
        _, respuesta = self.canjear(respuesta_api(403, problema))
        self.assertRedirects(respuesta, "/acceso/registro/", fetch_redirect_response=False)
        self.assertEqual(respuesta.cookies["grifo_solicitud"].value, "")
        self.assertContains(self.client.get("/acceso/registro/"), "No reconozco este equipo")

    def test_sin_solicitud_el_codigo_lleva_a_registrarse(self):
        self.assertRedirects(self.client.get("/acceso/registro/codigo/"), "/acceso/registro/",
                             fetch_redirect_response=False)
