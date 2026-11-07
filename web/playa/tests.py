"""
Pruebas de la terminal de playa (prototipo "Terminal de ventas"). Criterios:
1. Solo se vende desde una terminal; sin caja abierta se pide abrirla.
2. La pantalla recibe los combustibles, surtidores, ventas y caja de la API.
3. La venta armada en el navegador llega a la API tal cual (con su uuid); los errores vuelven
   con su detalle y una caída de red se informa sin error 500.
4. El ticket lleva el QR del comprobante aceptado; uno en cola se imprime sin QR.
5. El operador entrega su caja declarando el efectivo.
6. La barra muestra el contador de la jornada; «Cerrar turno» cierra la jornada y vuelve al ingreso (4.14).
"""
import json
from decimal import Decimal
from unittest.mock import patch

import requests
from django.test import SimpleTestCase

from acceso.simulacion import ApiSimulada, con_sesion, respuesta_api

API = "acceso.cliente_api.requests.request"
CAJA = {"id": 5, "montoInicial": Decimal("200.00"), "abiertoEn": "2026-10-20T06:00:00-05:00", "turno": "Mañana",
        "efectivoEsperado": Decimal("286.40"), "resumen": {"ventas": 1, "total": Decimal("86.40"),
                                                           "galones": Decimal("5.112"), "ingresos": Decimal("0"),
                                                           "egresos": Decimal("0"),
                                                           "porMedioDePago": {"EFECTIVO": Decimal("86.40"),
                                                                              "TARJETA": Decimal("0"),
                                                                              "BILLETERA": Decimal("0"),
                                                                              "CREDITO": Decimal("0")}}}
PANEL = {"terminal": {"id": 7, "codigo": "P1", "islaCodigo": "I1"},
         "operador": {"usuarioId": 1, "username": "rosa", "nombre": "Rosa Quispe", "rol": "OPERADOR"},
         "turno": {"nombre": "Mañana", "horaInicio": "06:00:00", "horaFin": "14:00:00"},
         "estacionBloqueada": False, "bloqueoMotivo": None, "caja": CAJA,
         "combustibles": [{"productoId": 1, "codigo": "G95", "nombre": "Gasolina 95", "precio": Decimal("18.50"),
                           "mangueras": [{"mangueraId": 3, "numero": 1, "surtidor": "S03"}]}],
         "surtidores": [{"surtidorId": 3, "codigo": "S03", "isla": "I1", "estado": "DISPONIBLE",
                         "mangueras": [], "ultimoDespacho": None}], "actualizadoEn": "2026-10-20T10:42:08-05:00"}
VENTA = {"id": 9, "total": Decimal("120.00"), "gravada": Decimal("101.69"), "igv": Decimal("18.31"),
         "fechaHora": "2026-10-20T10:42:08-05:00", "estacionCodigo": "E01", "terminalCodigo": "P1",
         "operadorNombre": "Rosa Quispe", "estado": "EMITIDA",
         "items": [{"producto": "Gasolina 95", "galones": Decimal("6.486"), "precioUnitario": Decimal("18.50"),
                    "importe": Decimal("120.00")}],
         "pagos": [{"medio": "EFECTIVO", "monto": Decimal("120.00")}],
         "comprobante": {"numeroCompleto": "B001-00000843", "tipoDescripcion": "BOLETA", "estado": "ACEPTADO",
                         "hash": "abc123", "qr": "20600000005|03|B001|843|18.31|120.00|2026-10-20|-|-|abc123|"}}


def api_de_la_terminal(extra: dict | None = None) -> ApiSimulada:
    return ApiSimulada({("GET", "/api/v1/terminales/actual"): respuesta_api(200, PANEL),
                        ("GET", "/api/v1/ventas"): respuesta_api(200, [VENTA]), **(extra or {})})


class TerminalTests(SimpleTestCase):

    def test_el_operador_ve_la_terminal_con_sus_datos(self):
        con_sesion(self.client, "OPERADOR")
        api = api_de_la_terminal()
        with patch(API, api):
            respuesta = self.client.get("/playa/")
        self.assertContains(respuesta, "Nueva venta")
        self.assertContains(respuesta, "Rosa Quispe")
        self.assertContains(respuesta, "Isla I1")
        self.assertContains(respuesta, "Gasolina 95")  # en los datos iniciales para el navegador
        self.assertEqual(api.parametros("GET", "/api/v1/ventas"), {"cajaId": 5})

    def test_sin_caja_abierta_pide_abrirla(self):
        con_sesion(self.client, "OPERADOR")
        sin_caja = ApiSimulada({("GET", "/api/v1/terminales/actual"): respuesta_api(200, dict(PANEL, caja=None))})
        with patch(API, sin_caja):
            self.assertContains(self.client.get("/playa/"), "Abre tu caja para empezar")
        api = ApiSimulada({("POST", "/api/v1/cajas"): respuesta_api(201, CAJA)})
        with patch(API, api):
            self.client.post("/playa/caja/abrir", {"montoInicial": "200.00"})
        self.assertEqual(api.enviado("POST", "/api/v1/cajas"), {"montoInicial": "200.00"})

    def test_sin_terminal_no_se_vende(self):
        con_sesion(self.client, "ADMIN")
        self.assertContains(self.client.get("/playa/"), "Este equipo no es una terminal", status_code=403)

    def test_el_dueno_no_entra_a_la_terminal(self):
        con_sesion(self.client, "DUENO")
        self.assertEqual(self.client.get("/playa/").status_code, 403)


class VentaTests(SimpleTestCase):

    CUERPO = {"uuid": "6c1f1d0e-0d1b-4a52-9a50-6c8a3f5a2b11", "comprobante": "BOLETA",
              "items": [{"mangueraId": 3, "importe": "120.00"}], "pagos": [{"medio": "EFECTIVO", "monto": "120.00"}]}

    def setUp(self):
        con_sesion(self.client, "OPERADOR")

    def test_la_venta_llega_a_la_api_tal_cual(self):
        api = ApiSimulada({("POST", "/api/v1/ventas"): respuesta_api(201, VENTA)})
        with patch(API, api):
            respuesta = self.client.post("/playa/vender", json.dumps(self.CUERPO), content_type="application/json")
        self.assertEqual(respuesta.status_code, 201)
        self.assertEqual(api.enviado("POST", "/api/v1/ventas"), self.CUERPO)
        self.assertEqual(respuesta.json()["comprobante"]["numeroCompleto"], "B001-00000843")

    def test_una_regla_de_la_api_vuelve_con_su_detalle(self):
        problema = {"status": 422, "detail": "Desde S/ 700.00 la boleta debe identificar al cliente"}
        with patch(API, ApiSimulada({("POST", "/api/v1/ventas"): respuesta_api(422, problema)})):
            respuesta = self.client.post("/playa/vender", json.dumps(self.CUERPO), content_type="application/json")
        self.assertEqual(respuesta.status_code, 422)
        self.assertEqual(respuesta.json()["detail"], problema["detail"])

    def test_sin_red_se_avisa_que_no_se_registro(self):
        with patch(API, side_effect=requests.ConnectionError()):
            respuesta = self.client.post("/playa/vender", json.dumps(self.CUERPO), content_type="application/json")
        self.assertEqual(respuesta.status_code, 503)
        self.assertIn("no se registró", respuesta.json()["detail"])

    def test_el_documento_se_consulta_a_la_api(self):
        dato = {"tipoDocumento": "RUC", "numero": "20131312955", "valido": True, "nombre": "Transportes SAC"}
        with patch(API, ApiSimulada({("GET", "/api/v1/clientes/documento/20131312955"): respuesta_api(200, dato)})):
            respuesta = self.client.get("/playa/documento/20131312955.json")
        self.assertEqual(respuesta.json()["nombre"], "Transportes SAC")


class EmpresaConLineaEnLaTerminalTests(SimpleTestCase):
    """En una venta a crédito, placa y kilometraje son obligatorios (capas 1 a 3); al contado no se piden."""

    def test_la_terminal_trae_los_campos_de_placa_y_kilometraje(self):
        con_sesion(self.client, "OPERADOR")
        with patch(API, api_de_la_terminal()):
            respuesta = self.client.get("/playa/")
        self.assertContains(respuesta, 'id="datos-flota" class="flota oculto"')
        self.assertContains(respuesta, 'id="placa"')
        self.assertContains(respuesta, 'id="kilometraje"')

    def test_el_ticket_muestra_placa_y_kilometraje(self):
        con_sesion(self.client, "OPERADOR")
        con_placa = dict(VENTA, placa="ABC123", kilometraje=120500)
        with patch(API, ApiSimulada({("GET", "/api/v1/ventas/9"): respuesta_api(200, con_placa)})):
            respuesta = self.client.get("/playa/ticket/9/")
        self.assertContains(respuesta, "Placa: ABC123 · Km: 120500")

    def test_el_ticket_sin_placa_no_la_muestra(self):
        con_sesion(self.client, "OPERADOR")
        with patch(API, ApiSimulada({("GET", "/api/v1/ventas/9"): respuesta_api(200, VENTA)})):
            respuesta = self.client.get("/playa/ticket/9/")
        self.assertNotContains(respuesta, "Placa:")


class TicketYEntregaTests(SimpleTestCase):

    def test_el_ticket_aceptado_lleva_qr_y_hash(self):
        con_sesion(self.client, "OPERADOR")
        empresa = {"ruc": "20600000005", "razonSocial": "Grifos Demo S.A.C.", "nombreComercial": "Grifo Demo",
                   "direccionFiscal": "Av. 1"}
        api = ApiSimulada({("GET", "/api/v1/ventas/9"): respuesta_api(200, VENTA),
                           ("GET", "/api/v1/empresa"): respuesta_api(200, empresa)})
        with patch(API, api):
            respuesta = self.client.get("/playa/ticket/9/")
        self.assertContains(respuesta, "BOLETA DE VENTA ELECTRÓNICA")
        self.assertContains(respuesta, "B001-00000843")
        self.assertContains(respuesta, "<svg")
        self.assertContains(respuesta, "Hash: abc123")

    def test_un_comprobante_en_cola_se_imprime_sin_qr(self):
        con_sesion(self.client, "OPERADOR")
        en_cola = dict(VENTA, comprobante=dict(VENTA["comprobante"], estado="ENVIADO", qr=None, hash=None))
        with patch(API, ApiSimulada({("GET", "/api/v1/ventas/9"): respuesta_api(200, en_cola)})):
            respuesta = self.client.get("/playa/ticket/9/")
        self.assertContains(respuesta, "Comprobante en envío a SUNAT")
        self.assertNotContains(respuesta, "<svg")

    def test_el_operador_entrega_su_caja(self):
        con_sesion(self.client, "OPERADOR")
        entregada = dict(CAJA, estado="ENTREGADO", efectivoDeclarado=Decimal("286.40"))
        api = api_de_la_terminal({("POST", "/api/v1/cajas/actual/entrega"): respuesta_api(200, entregada)})
        with patch(API, api):
            self.assertContains(self.client.get("/playa/arqueo/"), "Entregar caja y terminar el turno")
            respuesta = self.client.post("/playa/arqueo/", {"efectivoDeclarado": "286.40", "observacion": ""})
        self.assertEqual(api.enviado("POST", "/api/v1/cajas/actual/entrega"),
                         {"efectivoDeclarado": "286.40", "observacion": ""})
        self.assertContains(respuesta, "Caja entregada")


class CodigosDeMangueraTests(SimpleTestCase):
    """La terminal rotula cada manguera con su código fijo (M-8-6) y cada surtidor con el suyo (4.13)."""

    def test_la_terminal_rotula_las_mangueras_con_su_codigo(self):
        from pathlib import Path
        from django.conf import settings
        js = (Path(settings.BASE_DIR) / "estaticos" / "js" / "terminal.js").read_text(encoding="utf-8")
        self.assertIn("m.codigo", js)
        self.assertNotIn('" · manguera " + m.numero', js)


JORNADA = {"id": 3, "fecha": "2026-10-30", "turno": "Mañana", "programada": True,
           "programadoInicio": "2026-10-30T06:00:00-05:00", "programadoFin": "2026-10-30T14:00:00-05:00",
           "entrada": "2026-10-30T06:20:00-05:00", "salida": None, "minutosTrabajados": 262, "minutosExtra": 0,
           "minutosFalta": 20, "minutosTardanza": 20, "segundosTrabajados": 15730, "estado": "ABIERTA",
           "cierre": None, "ahora": "2026-10-30T10:42:10-05:00"}


class JornadaTests(SimpleTestCase):

    def setUp(self):
        con_sesion(self.client, "OPERADOR")

    def test_la_barra_muestra_el_contador_de_la_jornada(self):
        api = api_de_la_terminal({("GET", "/api/v1/jornadas/actual"): respuesta_api(200, JORNADA)})
        with patch(API, api):
            respuesta = self.client.get("/playa/")
        self.assertContains(respuesta, 'data-segundos="15730"')
        self.assertContains(respuesta, "Entrada 06:20")
        self.assertContains(respuesta, "20 min de tardanza")
        self.assertContains(respuesta, "Cerrar turno")
        self.assertContains(respuesta, "js/jornada.js")

    def test_sin_jornada_no_hay_contador(self):
        problema = {"status": 404, "detail": "No tienes una jornada abierta"}
        api = api_de_la_terminal({("GET", "/api/v1/jornadas/actual"): respuesta_api(404, problema)})
        with patch(API, api):
            respuesta = self.client.get("/playa/")
        self.assertContains(respuesta, "Nueva venta")
        self.assertNotContains(respuesta, "data-segundos")

    def test_cerrar_turno_cierra_la_jornada_y_vuelve_al_ingreso(self):
        cerrada = dict(JORNADA, estado="CERRADA", cierre="TRABAJADOR", minutosTrabajados=492,
                       salida="2026-10-30T14:32:00-05:00")
        api = ApiSimulada({("POST", "/api/v1/jornadas/actual/cierre"): respuesta_api(200, cerrada)})
        with patch(API, api):
            respuesta = self.client.post("/playa/cerrar-turno")
        self.assertNotEqual(api.enviado("POST", "/api/v1/jornadas/actual/cierre"), "no se llamó")
        self.assertRedirects(respuesta, "/acceso/", fetch_redirect_response=False)
        self.assertIsNone(self.client.session.get("token"))
        mensajes = [str(m) for m in respuesta.wsgi_request._messages]
        self.assertIn("Cerraste tu turno: 8 h 12 min trabajados.", mensajes)

    def test_si_la_api_no_cierra_el_turno_se_queda_en_la_terminal(self):
        problema = {"status": 404, "detail": "No tienes una jornada abierta"}
        api = ApiSimulada({("POST", "/api/v1/jornadas/actual/cierre"): respuesta_api(404, problema)})
        with patch(API, api):
            respuesta = self.client.post("/playa/cerrar-turno")
        self.assertRedirects(respuesta, "/playa/", fetch_redirect_response=False)
        self.assertIsNotNone(self.client.session.get("token"))

    def test_cerrar_turno_exige_post(self):
        self.assertEqual(self.client.get("/playa/cerrar-turno").status_code, 405)


class JornadaEnVivoTests(SimpleTestCase):
    """Turno largo sin volver a entrar, «extra desde» y salir sin conexión (4.14)."""

    def setUp(self):
        con_sesion(self.client, "OPERADOR")

    def test_cerca_del_vencimiento_el_token_se_renueva_solo(self):
        import time
        sesion = self.client.session
        sesion["token_vence"] = time.time() + 5 * 60
        sesion.save()
        from django.conf import settings
        self.client.cookies[settings.SESSION_COOKIE_NAME] = sesion.session_key  # sesión en cookie firmada
        renovado = {"token": "token-renovado", "tipo": "Bearer", "expiraEnSegundos": 28800,
                    "usuario": {"username": "rosa", "nombre": "Rosa Quispe", "rol": "OPERADOR"}, "terminal": None}
        api = api_de_la_terminal({("POST", "/api/v1/auth/renovar"): respuesta_api(200, renovado)})
        with patch(API, api):
            self.assertEqual(self.client.get("/playa/estado.json").status_code, 200)
        self.assertEqual(self.client.session["token"], "token-renovado")
        self.assertGreater(self.client.session["token_vence"], time.time() + 7 * 3600)

    def test_lejos_del_vencimiento_no_se_renueva(self):
        api = api_de_la_terminal()
        with patch(API, api):
            self.client.get("/playa/estado.json")
        self.assertEqual(api.enviado("POST", "/api/v1/auth/renovar"), "no se llamó")

    def test_pasado_el_fin_del_turno_la_barra_dice_extra_desde(self):
        despues = dict(JORNADA, ahora="2026-10-30T14:20:00-05:00")
        api = api_de_la_terminal({("GET", "/api/v1/jornadas/actual"): respuesta_api(200, despues)})
        with patch(API, api):
            respuesta = self.client.get("/playa/")
        self.assertContains(respuesta, "extra desde las 14:00")

    def test_antes_del_fin_la_barra_sabe_cuando_empieza_el_extra(self):
        api = api_de_la_terminal({("GET", "/api/v1/jornadas/actual"): respuesta_api(200, JORNADA)})
        with patch(API, api):
            respuesta = self.client.get("/playa/")
        # 10:42:10 → 14:00:00 son 11 870 s: el contador cambia el texto al llegar.
        self.assertContains(respuesta, 'data-segundos-para-extra="11870"')

    def test_salir_sin_conexion_no_deja_la_sesion_abierta_a_escondidas(self):
        with patch(API, side_effect=requests.ConnectionError()):
            respuesta = self.client.post("/acceso/salir/")
        self.assertRedirects(respuesta, "/playa/", fetch_redirect_response=False)
        self.assertIsNotNone(self.client.session.get("token"))
        mensajes = [str(m) for m in respuesta.wsgi_request._messages]
        self.assertTrue(any("sigue abierta" in m for m in mensajes), mensajes)
