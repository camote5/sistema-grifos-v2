"""
Pruebas del panel del administrador y del dueño (prototipo "Panel de control central"). Criterios:
1. El resumen muestra la estación elegida en vivo: ingresos con su variación, galones, islas,
   niveles con su precio, medios de pago, auditoría y alertas.
2. El administrador y el dueño cambian precios; el dueño no cierra cajas ni anula.
3. El administrador cuenta y cierra una caja entregada; ve la diferencia.
4. El administrador anula con nota de crédito o reintenta el envío de un comprobante.
5. Los reportes se exportan en CSV.
"""
from decimal import Decimal
from unittest.mock import patch

import requests

from django.test import SimpleTestCase

from acceso.simulacion import ApiSimulada, con_sesion, respuesta_api

API = "acceso.cliente_api.requests.request"


def numeros(dato):
    """Los montos de la API son números JSON: "18450.00" en los datos de prueba pasa a 18450.00."""
    import re
    if isinstance(dato, dict):
        return {k: numeros(v) for k, v in dato.items()}
    if isinstance(dato, list):
        return [numeros(v) for v in dato]
    if isinstance(dato, str) and re.fullmatch(r"-?\d+\.\d+", dato):
        return Decimal(dato)
    return dato

EN_VIVO = {
    "estacionId": 1, "codigo": "E01", "nombre": "Los Olivos", "bloqueada": False, "bloqueoMotivo": None,
    "hoy": {"ventas": 3, "total": "18450.00", "galones": "1024.800",
            "porMedioDePago": {"EFECTIVO": "8302.50", "TARJETA": "6457.50", "BILLETERA": "3690.00", "CREDITO": "0.00"},
            "ayerMismaHora": "16400.00", "variacion": "12.5", "ultimaVenta": "2026-10-20T10:42:08-05:00"},
    "islas": [{"islaId": 1, "codigo": "I1", "nombre": "Isla 1", "activa": True, "surtidores": 2,
               "surtidoresOperativos": 2, "operadores": ["Carlos Mendoza"], "total": "4820.50", "galones": "300.000"}],
    "cajasAbiertas": [{"cajaId": 5, "operador": "c.mendoza", "operadorNombre": "Carlos Mendoza",
                       "desde": "2026-10-20T06:00:00-05:00", "turno": "Mañana", "terminalActual": "P1", "ventas": 42,
                       "total": "4820.50", "efectivoEsperado": "2380.00"}],
    "cajasPorCerrar": 1, "terminales": [],
    "tanques": [{"tanqueId": 1, "tanque": "TQ-90", "producto": "Gasohol 90", "stockGal": "3600.000",
                 "capacidadGal": "5000.000", "porcentaje": "72.0", "nivel": "NORMAL"},
                {"tanqueId": 2, "tanque": "TQ-98", "producto": "Premium 98", "stockGal": "700.000",
                 "capacidadGal": "5000.000", "porcentaje": "14.0", "nivel": "CRITICO"}],
    "ultimasVentas": [{"ventaId": 9, "fechaHora": "2026-10-20T10:42:08-05:00", "isla": "I2",
                       "operador": "Carlos Mendoza", "productos": "Gasohol 90", "galones": "6.486", "total": "120.00",
                       "medioPago": "TARJETA", "comprobante": "B001-00000843", "estadoComprobante": "ACEPTADO",
                       "estado": "EMITIDA"}],
    "comprobantes": {"enCola": 0, "rechazadosHoy": 0, "colaDesde": None},
    "alertas": ["Premium 98 (TQ-98) al 14.0 %: nivel crítico"], "actualizadoEn": "2026-10-20T10:42:08-05:00"}
EN_VIVO = numeros(EN_VIVO)
PRODUCTOS = [{"id": 1, "codigo": "G90", "nombre": "Gasohol 90", "precioVigente": "16.90", "tipo": "COMBUSTIBLE"}]


def api_del_resumen(**extra) -> ApiSimulada:
    return ApiSimulada(dict({("GET", "/api/v1/monitoreo/estaciones/1"): respuesta_api(200, EN_VIVO),
                             ("GET", "/api/v1/productos"): respuesta_api(200, PRODUCTOS)}, **extra))


class ResumenTests(SimpleTestCase):

    def test_el_resumen_muestra_la_estacion_en_vivo(self):
        con_sesion(self.client, "ADMIN")
        with patch(API, api_del_resumen()):
            respuesta = self.client.get("/panel/")
        self.assertContains(respuesta, "Resumen de operaciones")
        self.assertContains(respuesta, "18,450.00")
        self.assertContains(respuesta, "12.5 %")
        self.assertContains(respuesta, "1 / 1")
        self.assertContains(respuesta, "Carlos Mendoza")
        self.assertContains(respuesta, "Premium 98 (TQ-98) al 14.0 %: nivel crítico")
        self.assertContains(respuesta, 'value="16.90"')
        self.assertContains(respuesta, "Completada")

    def test_el_bloque_en_vivo_se_refresca_solo(self):
        con_sesion(self.client, "DUENO")
        with patch(API, api_del_resumen()):
            respuesta = self.client.get("/panel/en-vivo/")
        self.assertContains(respuesta, "Auditoría de transacciones")
        # Las ventas de días anteriores se mezclan con las de hoy: cada una muestra su fecha.
        self.assertContains(respuesta, "20/10/2026 10:42:08")
        self.assertNotContains(respuesta, "<html")

    def test_el_dueno_cambia_un_precio(self):
        con_sesion(self.client, "DUENO")
        api = ApiSimulada({("PUT", "/api/v1/productos/1/precio"): respuesta_api(200, dict(PRODUCTOS[0], precioVigente="17.10"))})
        with patch(API, api):
            respuesta = self.client.post("/panel/precios/1/", {"precio": "17.10"})
        self.assertRedirects(respuesta, "/panel/", fetch_redirect_response=False)
        self.assertEqual(api.enviado("PUT", "/api/v1/productos/1/precio"), {"precio": "17.10"})


CAJA = {"id": 5, "estacionId": 1, "estacionCodigo": "E01", "operadorId": 3, "operador": "c.mendoza",
        "operadorNombre": "Carlos Mendoza", "turno": "Mañana", "fecha": "2026-10-20",
        "abiertoEn": "2026-10-20T06:00:00-05:00", "cerradoEn": None, "estado": "ENTREGADO", "montoInicial": "200.00",
        "efectivoEsperado": "2380.00", "efectivoDeclarado": "2375.00", "entregadoEn": "2026-10-20T14:01:00-05:00",
        "efectivoContado": None, "diferencia": None, "cerradoPor": None, "observacion": "Fin de turno",
        "resumen": {"ventas": 42, "anuladas": 0, "total": "4820.50", "galones": "300.000",
                    "porMedioDePago": {"EFECTIVO": "2180.00", "TARJETA": "2000.00", "BILLETERA": "640.50",
                                       "CREDITO": "0.00"}, "ingresos": "0.00", "egresos": "0.00",
                    "efectivoEsperado": "2380.00"},
        "terminales": [{"terminalId": 7, "codigo": "P1", "nombre": "Playa 1", "desde": "2026-10-20T06:00:00-05:00",
                        "hasta": None}], "movimientos": []}
CAJA = numeros(CAJA)


class CajasTests(SimpleTestCase):

    def test_la_lista_muestra_las_cajas_por_cerrar(self):
        con_sesion(self.client, "ADMIN")
        api = ApiSimulada({("GET", "/api/v1/cajas"): respuesta_api(200, [CAJA])})
        with patch(API, api):
            respuesta = self.client.get("/panel/cajas/")
        self.assertEqual(api.parametros("GET", "/api/v1/cajas"), {"estado": "ENTREGADO", "estacionId": 1})
        self.assertContains(respuesta, "Contar y cerrar")
        self.assertContains(respuesta, "S/ 2375.00")

    def test_el_administrador_cierra_la_caja_y_ve_la_diferencia(self):
        con_sesion(self.client, "ADMIN")
        cerrada = dict(CAJA, estado="CERRADO", efectivoContado=Decimal("2370.00"), diferencia=Decimal("-10.00"))
        api = ApiSimulada({("POST", "/api/v1/cajas/5/cierre"): respuesta_api(200, cerrada),
                           ("GET", "/api/v1/cajas/5"): respuesta_api(200, cerrada)})
        with patch(API, api):
            respuesta = self.client.post("/panel/cajas/5/", {"efectivoContado": "2370.00", "observacion": ""}, follow=True)
        self.assertEqual(api.enviado("POST", "/api/v1/cajas/5/cierre"), {"efectivoContado": "2370.00", "observacion": ""})
        self.assertContains(respuesta, "faltan S/ 10.00")

    def test_el_dueno_ve_la_caja_pero_no_la_cierra(self):
        con_sesion(self.client, "DUENO")
        with patch(API, ApiSimulada({("GET", "/api/v1/cajas/5"): respuesta_api(200, CAJA)})):
            respuesta = self.client.get("/panel/cajas/5/")
            self.assertNotContains(respuesta, "Cerrar caja")
            self.assertEqual(self.client.post("/panel/cajas/5/", {"efectivoContado": "1"}).status_code, 403)


COMPROBANTE = {"id": 11, "ventaId": 9, "tipo": "03", "tipoDescripcion": "BOLETA", "serie": "B001", "numero": 843,
               "numeroCompleto": "B001-00000843", "fechaEmision": "2026-10-20T10:42:08-05:00",
               "clienteTipoDocumento": None, "clienteNumeroDocumento": None, "clienteNombre": None, "total": "120.00",
               "estado": "ACEPTADO", "intentos": 1, "mensajeRespuesta": "Aceptada", "referenciaNumero": None}


class FormatoTests(SimpleTestCase):

    def test_la_fecha_y_hora_se_muestran_juntas(self):
        from tablero.templatetags.formato import fecha_hora
        self.assertEqual(fecha_hora("2026-10-20T22:12:54-05:00"), "20/10/2026 22:12")
        self.assertEqual(fecha_hora("2026-10-20T22:12:54-05:00", True), "20/10/2026 22:12:54")
        self.assertEqual(fecha_hora(None), "")


class ComprobantesTests(SimpleTestCase):

    def test_el_administrador_anula_con_nota_de_credito(self):
        con_sesion(self.client, "ADMIN")
        nota = dict(COMPROBANTE, id=12, tipo="07", numeroCompleto="BC01-00000001", estado="ACEPTADO")
        api = ApiSimulada({("POST", "/api/v1/comprobantes/11/nota-credito"): respuesta_api(201, nota)})
        with patch(API, api):
            respuesta = self.client.post("/panel/comprobantes/11/anular/", {"motivo": "01", "descripcion": "Error"},
                                         follow=True)
        self.assertEqual(api.enviado("POST", "/api/v1/comprobantes/11/nota-credito"),
                         {"motivo": "01", "descripcion": "Error"})
        self.assertContains(respuesta, "Se emitió la nota de crédito BC01-00000001")

    def test_la_lista_ofrece_anular_lo_aceptado_y_reintentar_lo_que_esta_en_cola(self):
        con_sesion(self.client, "ADMIN")
        en_cola = dict(COMPROBANTE, id=13, estado="ENVIADO", numeroCompleto="B001-00000844")
        with patch(API, ApiSimulada(por_defecto=[COMPROBANTE, en_cola])):
            respuesta = self.client.get("/panel/comprobantes/")
        self.assertContains(respuesta, "Emitir nota de crédito")
        self.assertContains(respuesta, "Reintentar")

    def test_la_lista_marca_los_documentos_sin_verificar(self):
        con_sesion(self.client, "ADMIN")
        pendiente = dict(COMPROBANTE, id=14, clienteTipoDocumento="DNI", clienteNumeroDocumento="41234567",
                         clienteNombre="Ana Torres", clienteVerificacion="PENDIENTE")
        inexistente = dict(pendiente, id=15, clienteVerificacion="NO_EXISTE")
        with patch(API, ApiSimulada(por_defecto=[pendiente, inexistente])):
            respuesta = self.client.get("/panel/comprobantes/")
        self.assertContains(respuesta, "Sin verificar")
        self.assertContains(respuesta, "Documento inexistente")

    def test_el_dueno_no_anula(self):
        con_sesion(self.client, "DUENO")
        self.assertEqual(self.client.post("/panel/comprobantes/11/anular/", {"descripcion": "x"}).status_code, 403)


class ReportesTests(SimpleTestCase):

    REPORTE = {"periodo": {"tipo": "DIARIO", "clave": "2026-10-20", "desde": "2026-10-20", "hasta": "2026-10-20",
                           "estacionId": 1, "estacionCodigo": "E01"},
               "ventas": {"cantidad": 3, "anuladas": 1, "total": "264.00", "gravada": "223.73", "igv": "40.27",
                          "porMedioDePago": {"EFECTIVO": "231.00"}, "porComprobante": {"BOLETA": "198.00"}},
               "comparacion": {"periodoAnterior": "2026-10-19", "ventasAnterior": 0, "totalAnterior": "0",
                               "galonesAnterior": "0", "variacionTotal": None, "variacionGalones": None},
               "combustible": {"galones": "16.000", "porProducto": [{"codigo": "G90", "nombre": "Gasohol 90",
                                                                     "galones": "16.000", "importe": "264.00"}],
                               "porManguera": []},
               "operadores": [{"operadorId": 1, "operador": "rosa", "nombre": "Rosa Quispe", "ventas": 3,
                               "total": "264.00", "galones": "16.000", "terminales": ["P1"]}],
               "cajas": {"cerradas": 0, "abiertas": 1, "diferenciaTotal": "0.00", "cierres": []},
               "inventario": [], "comprobantes": {"porEstado": {"ACEPTADO": 3}, "notasDeCredito": 0,
                                                  "totalAnulado": "0", "rechazados": []}}

    def test_el_reporte_se_ve_y_se_exporta_en_csv(self):
        con_sesion(self.client, "DUENO")
        api = ApiSimulada({("GET", "/api/v1/reportes/diario"): respuesta_api(200, self.REPORTE)})
        with patch(API, api):
            self.assertContains(self.client.get("/panel/reportes/"), "Rosa Quispe")
            csv = self.client.get("/panel/reportes/?tipo=diario&formato=csv")
        self.assertEqual(csv["Content-Type"], "text/csv; charset=utf-8")
        contenido = csv.content.decode("utf-8")
        self.assertIn("Gasohol 90,16.000,gal,264.00", contenido)
        self.assertIn("Rosa Quispe,3,264.00,16.000,,,P1", contenido)


class AsistenteDelAdministradorTests(SimpleTestCase):
    """El administrador pregunta al servicio ia/ con el token de su sesión; el dueño no ve la página (4.14)."""

    RESPUESTA = {"respuesta": "Rosa Quispe tiene 1 h 35 min de horas extra en la quincena.", "origen": "modelo",
                 "herramienta": "asistencia", "verificada": True, "datos": {}}

    def test_el_administrador_pregunta_y_ve_la_respuesta(self):
        from unittest.mock import MagicMock
        from django.conf import settings
        con_sesion(self.client, "ADMIN")
        self.assertContains(self.client.get("/panel/asistente/"), 'name="pregunta"')
        ia = MagicMock(return_value=MagicMock(status_code=200, json=MagicMock(return_value=self.RESPUESTA)))
        with patch("tablero.cliente_api.requests.post", ia):
            respuesta = self.client.post("/panel/asistente/", {"pregunta": "¿cuántas horas extra tiene Rosa?"})
        self.assertContains(respuesta, "Rosa Quispe tiene 1 h 35 min de horas extra")
        self.assertContains(respuesta, "¿cuántas horas extra tiene Rosa?")
        url, = ia.call_args.args
        self.assertEqual(url, f"{settings.IA_URL}/api/v1/asistente/preguntar")
        self.assertEqual(ia.call_args.kwargs["json"], {"pregunta": "¿cuántas horas extra tiene Rosa?"})
        self.assertEqual(ia.call_args.kwargs["headers"], {"Authorization": f"Bearer {self.client.session['token']}"})

    def test_si_el_asistente_no_responde_se_avisa(self):
        con_sesion(self.client, "ADMIN")
        with patch("tablero.cliente_api.requests.post", side_effect=requests.ConnectionError()):
            respuesta = self.client.post("/panel/asistente/", {"pregunta": "¿quién faltó hoy?"})
        self.assertContains(respuesta, "El asistente no está disponible")

    def test_el_chat_pregunta_sin_recargar_y_recibe_json(self):
        from unittest.mock import MagicMock
        con_sesion(self.client, "ADMIN")
        ia = MagicMock(return_value=MagicMock(status_code=200, json=MagicMock(return_value=self.RESPUESTA)))
        with patch("tablero.cliente_api.requests.post", ia):
            respuesta = self.client.post("/panel/asistente/", {"pregunta": "¿cuántas horas extra tiene Rosa?"},
                                         HTTP_ACCEPT="application/json")
        datos = respuesta.json()
        self.assertEqual(datos["respuesta"], self.RESPUESTA["respuesta"])
        self.assertEqual(datos["pie"], "Redactado por la IA con cifras verificadas · consulta asistencia")
        self.assertRegex(datos["fecha_hora"], r"^\d{2}/\d{2}/\d{4} \d{2}:\d{2}$")

    def test_el_chat_recibe_el_error_en_json(self):
        con_sesion(self.client, "ADMIN")
        with patch("tablero.cliente_api.requests.post", side_effect=requests.ConnectionError()):
            caido = self.client.post("/panel/asistente/", {"pregunta": "¿quién faltó hoy?"}, HTTP_ACCEPT="application/json")
        self.assertEqual(caido.status_code, 503)
        self.assertIn("no está disponible", caido.json()["detail"])
        vacia = self.client.post("/panel/asistente/", {"pregunta": " "}, HTTP_ACCEPT="application/json")
        self.assertEqual((vacia.status_code, vacia.json()["detail"]), (400, "Escribe tu pregunta."))

    def test_fuera_de_alcance_no_nombra_una_consulta(self):
        from .views import _pie_del_asistente
        self.assertEqual(_pie_del_asistente({"origen": "plantilla", "herramienta": "fuera_de_alcance"}),
                         "Respuesta armada con los datos del sistema")
        self.assertEqual(_pie_del_asistente({"origen": "plantilla", "herramienta": "anomalias"}),
                         "Respuesta armada con los datos del sistema · consulta anomalías")
        self.assertEqual(_pie_del_asistente({"origen": "modelo", "herramienta": "ventas_operador"}),
                         "Redactado por la IA con cifras verificadas · consulta ventas del operador")
        self.assertEqual(_pie_del_asistente({"origen": "plantilla", "herramienta": "sesiones_operador"}),
                         "Respuesta armada con los datos del sistema · consulta sesiones del operador")

    def test_la_conversacion_se_guarda_con_una_clave_de_la_sesion(self):
        con_sesion(self.client, "ADMIN")
        primera = self.client.get("/panel/asistente/")
        clave = self.client.session["asistente_clave"]
        self.assertContains(primera, f'data-clave="{clave}"')
        self.assertContains(primera, "js/asistente.js")
        self.assertContains(self.client.get("/panel/asistente/"), f'data-clave="{clave}"')

    def test_el_dueno_no_ve_el_asistente_del_administrador(self):
        con_sesion(self.client, "DUENO")
        self.assertEqual(self.client.get("/panel/asistente/").status_code, 403)
        with patch(API, api_del_resumen()):
            self.assertNotContains(self.client.get("/panel/"), "/panel/asistente/")
