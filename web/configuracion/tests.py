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


CLIENTE = {"id": 3, "ruc": "20601234565", "razonSocial": "Taxis de Prueba S.A.C.", "direccion": None, "telefono": None,
           "email": None, "limiteCredito": 10000, "saldoPendiente": 350, "disponible": 9650, "activo": True,
           "estadoLinea": "SUSPENDIDA"}
LINEA = {"limite": 10000, "deuda": 350, "disponible": 9650, "estado": "SUSPENDIDA",
         "motivo": "Falta de pago del período 10/2026", "porSistema": True, "desde": "2026-11-02T00:05:00-05:00",
         "historial": [{"estadoAnterior": "ACTIVA", "estadoNuevo": "SUSPENDIDA", "limiteAnterior": None,
                        "limiteNuevo": None, "motivo": "Falta de pago del período 10/2026", "porSistema": True,
                        "usuarioId": None, "en": "2026-11-02T00:05:00-05:00"}]}
CUENTA = {"mes": "2026-11-01", "estado": "PARCIAL", "cargado": 400, "pagado": 50, "pendiente": 350, "deudaTotal": 350,
          "disponible": 9650,
          "cargos": [{"ventaId": 81, "fechaHora": "2026-11-05T09:12:00-05:00", "comprobante": "F001-00000312",
                      "estadoSunat": "ACEPTADO", "placa": "ABC123", "kilometraje": 120500, "combustibles": "Regular",
                      "monto": 400, "anulada": False}],
          "pagos": [{"id": 9, "fecha": "2026-11-05T18:00:00-05:00", "monto": 50, "medio": "TRANSFERENCIA",
                     "referencia": "OP-1", "observacion": None, "anulado": False, "anuladoMotivo": None,
                     "adjuntos": [{"id": 4, "nombre": "contrato.pdf", "tipoContenido": "application/pdf", "tamano": 900,
                                   "subidoEn": "2026-11-05T18:01:00-05:00"}],
                     "aplicado": [{"mes": "2026-11-01", "monto": 50}]}],
          "devoluciones": []}
UNIDADES = [{"id": 5, "placa": "ABC123", "descripcion": "Toyota Yaris", "activa": True, "topePorCarga": 200,
             "topePorDia": 300, "productos": [], "productosNombres": []}]


def _api_de_credito(extra: dict | None = None) -> ApiSimulada:
    respuestas = {("GET", "/api/v1/clientes/3"): respuesta_api(200, CLIENTE),
                  ("GET", "/api/v1/clientes/3/linea"): respuesta_api(200, LINEA),
                  ("GET", "/api/v1/clientes/3/cuenta"): respuesta_api(200, CUENTA),
                  ("GET", "/api/v1/clientes/3/periodos"): respuesta_api(200, [
                      {"mes": "2026-11-01", "cargado": 400, "pagado": 50, "pendiente": 350, "estado": "PARCIAL"}]),
                  ("GET", "/api/v1/clientes/3/unidades"): respuesta_api(200, UNIDADES),
                  ("GET", "/api/v1/productos"): respuesta_api(200, [])}
    respuestas.update(extra or {})
    return ApiSimulada(respuestas)


class LineaDeCreditoPanelTests(SimpleTestCase):
    """La línea de crédito de una empresa en el panel (docs/v2/backend.md 4.15)."""

    def test_la_pagina_de_credito_muestra_estado_y_cargos(self):
        con_sesion(self.client, "ADMIN")
        with patch(API, _api_de_credito()):
            respuesta = self.client.get("/configuracion/clientes/3/credito/?mes=2026-11")
        self.assertContains(respuesta, "Taxis de Prueba S.A.C.")
        self.assertContains(respuesta, "Suspendida")
        self.assertContains(respuesta, "Falta de pago del período 10/2026")
        self.assertContains(respuesta, "F001-00000312")
        self.assertContains(respuesta, "ABC123")
        self.assertContains(respuesta, "contrato.pdf")
        self.assertContains(respuesta, 'name="monto"')

    def test_registrar_pago_con_adjunto_llama_a_la_api(self):
        con_sesion(self.client, "ADMIN")
        api = _api_de_credito({("POST", "/api/v1/clientes/3/pagos"): respuesta_api(201, CUENTA["pagos"][0]),
                               ("POST", "/api/v1/clientes/3/pagos/9/documentos"): respuesta_api(201, {"id": 7})})
        from django.core.files.uploadedfile import SimpleUploadedFile
        archivo = SimpleUploadedFile("firmado.pdf", b"%PDF-1.4", content_type="application/pdf")
        with patch(API, api):
            respuesta = self.client.post("/configuracion/clientes/3/credito/pagos/", {
                "monto": "50.00", "medio": "TRANSFERENCIA", "referencia": "OP-1", "observacion": "",
                "archivo": archivo, "mes": "2026-11"}, follow=True)
        self.assertEqual(api.enviado("POST", "/api/v1/clientes/3/pagos"),
                         {"monto": "50.00", "medio": "TRANSFERENCIA", "referencia": "OP-1", "observacion": None})
        self.assertIn(("POST", "/api/v1/clientes/3/pagos/9/documentos"), [(m, r) for m, r, _, _ in api.llamadas])
        self.assertContains(respuesta, "Pago de S/ 50.00 registrado.")

    def test_si_el_adjunto_falla_avisa_que_el_pago_si_quedo_registrado(self):
        con_sesion(self.client, "ADMIN")
        api = _api_de_credito({("POST", "/api/v1/clientes/3/pagos"): respuesta_api(201, CUENTA["pagos"][0]),
                               ("POST", "/api/v1/clientes/3/pagos/9/documentos"): respuesta_api(
                                   422, {"detail": "El archivo no es un PDF, JPG ni PNG"})})
        from django.core.files.uploadedfile import SimpleUploadedFile
        archivo = SimpleUploadedFile("firmado.pdf", b"MZ", content_type="application/pdf")
        with patch(API, api):
            respuesta = self.client.post("/configuracion/clientes/3/credito/pagos/", {
                "monto": "50.00", "medio": "EFECTIVO", "archivo": archivo, "mes": "2026-11"}, follow=True)
        self.assertContains(respuesta, "Pago de S/ 50.00 registrado.")
        self.assertContains(respuesta, "firmado.pdf no se adjuntó: El archivo no es un PDF, JPG ni PNG")

    def test_un_adjunto_de_mas_de_5_mb_no_se_envia_y_el_pago_queda(self):
        con_sesion(self.client, "ADMIN")
        api = _api_de_credito({("POST", "/api/v1/clientes/3/pagos"): respuesta_api(201, CUENTA["pagos"][0])})
        from django.core.files.uploadedfile import SimpleUploadedFile
        archivo = SimpleUploadedFile("grande.pdf", b"%PDF" + b"0" * (5 * 1024 * 1024), content_type="application/pdf")
        with patch(API, api):
            respuesta = self.client.post("/configuracion/clientes/3/credito/pagos/", {
                "monto": "50.00", "medio": "EFECTIVO", "archivo": archivo, "mes": "2026-11"}, follow=True)
        self.assertContains(respuesta, "Pago de S/ 50.00 registrado.")
        self.assertContains(respuesta, "grande.pdf no se adjuntó: pesa más de 5 MB")
        self.assertNotIn(("POST", "/api/v1/clientes/3/pagos/9/documentos"), [(m, r) for m, r, _, _ in api.llamadas])

    def test_el_dueno_ve_pero_no_registra_pagos(self):
        con_sesion(self.client, "DUENO")
        api = _api_de_credito()
        with patch(API, api):
            pagina = self.client.get("/configuracion/clientes/3/credito/")
            self.client.post("/configuracion/clientes/3/credito/pagos/", {"monto": "50.00", "medio": "EFECTIVO"})
        self.assertEqual(pagina.status_code, 200)
        self.assertNotContains(pagina, 'name="monto"')
        self.assertEqual(api.enviado("POST", "/api/v1/clientes/3/pagos"), "no se llamó")

    def test_la_descarga_del_mes_pide_el_rango_del_mes(self):
        from unittest.mock import MagicMock
        con_sesion(self.client, "ADMIN")
        zip_ = MagicMock(status_code=200, content=b"PK\x03\x04zip",
                         headers={"Content-Type": "application/zip",
                                  "Content-Disposition": 'attachment; filename="20601234565-2026-11-01-2026-11-30.zip"'})
        api = ApiSimulada({("GET", "/api/v1/clientes/3/comprobantes/descarga"): zip_})
        with patch(API, api):
            respuesta = self.client.get("/configuracion/clientes/3/credito/descarga/?rango=mes&fecha=2026-11-06")
        self.assertEqual(api.parametros("GET", "/api/v1/clientes/3/comprobantes/descarga"),
                         {"desde": "2026-11-01", "hasta": "2026-11-30"})
        self.assertEqual(respuesta.content, b"PK\x03\x04zip")
        self.assertEqual(respuesta["Content-Disposition"], 'attachment; filename="20601234565-2026-11-01-2026-11-30.zip"')

    def test_la_descarga_de_la_semana_va_de_lunes_a_domingo(self):
        from unittest.mock import MagicMock
        con_sesion(self.client, "ADMIN")
        api = ApiSimulada({("GET", "/api/v1/clientes/3/comprobantes/descarga"):
                           MagicMock(status_code=200, content=b"PK", headers={"Content-Type": "application/zip"})})
        with patch(API, api):
            self.client.get("/configuracion/clientes/3/credito/descarga/?rango=semana&fecha=2026-11-06")
        self.assertEqual(api.parametros("GET", "/api/v1/clientes/3/comprobantes/descarga"),
                         {"desde": "2026-11-02", "hasta": "2026-11-08"})

    def test_mes_invalido_muestra_mensaje_y_no_falla(self):
        con_sesion(self.client, "ADMIN")
        for mes in ("2026-13", "abc", "2026-11%0A", "%D9%A2%D9%A0%D9%A2%D9%A6-11"):
            api = _api_de_credito()
            with patch(API, api):
                respuesta = self.client.get(f"/configuracion/clientes/3/credito/?mes={mes}")
            self.assertEqual(respuesta.status_code, 200)
            self.assertContains(respuesta, "El mes debe tener la forma AAAA-MM")
            self.assertIsNone(api.parametros("GET", "/api/v1/clientes/3/cuenta"))

    def test_si_la_api_rechaza_el_mes_se_muestra_el_actual(self):
        con_sesion(self.client, "ADMIN")
        api = _api_de_credito({("GET", "/api/v1/clientes/3/cuenta"): respuesta_api(400, {"detail": "Mes inválido"})})
        with patch(API, api):
            respuesta = self.client.get("/configuracion/clientes/3/credito/?mes=2026-11")
        self.assertEqual(respuesta.status_code, 200)
        self.assertContains(respuesta, "Mes inválido")

    def test_documento_que_no_existe_vuelve_con_mensaje(self):
        con_sesion(self.client, "ADMIN")
        api = _api_de_credito({("GET", "/api/v1/clientes/3/documentos/99"): respuesta_api(
            404, {"detail": "No existe el documento 99"})})
        with patch(API, api):
            respuesta = self.client.get("/configuracion/clientes/3/credito/documentos/99/", follow=True)
        self.assertContains(respuesta, "No existe el documento 99")

    def test_producto_no_numerico_en_la_placa_da_mensaje(self):
        con_sesion(self.client, "ADMIN")
        api = _api_de_credito()
        with patch(API, api):
            respuesta = self.client.post("/configuracion/clientes/3/credito/unidades/", {
                "placa": "XYZ999", "productos": ["abc"]}, follow=True)
        self.assertContains(respuesta, "Elige los combustibles de la lista")
        self.assertEqual(api.enviado("POST", "/api/v1/clientes/3/unidades"), "no se llamó")

    def test_redireccion_codifica_el_mes(self):
        from configuracion.views import _a_credito
        self.assertTrue(_a_credito(3, "2026-11&x=1")["Location"].endswith("?mes=2026-11%26x%3D1"))

    def test_pagos_del_mes_muestran_lo_aplicado(self):
        con_sesion(self.client, "ADMIN")
        pago = dict(CUENTA["pagos"][0], monto=500, aplicadoAlMes=300)
        api = _api_de_credito({("GET", "/api/v1/clientes/3/cuenta"): respuesta_api(200, dict(CUENTA, pagos=[pago]))})
        with patch(API, api):
            respuesta = self.client.get("/configuracion/clientes/3/credito/?mes=2026-11")
        self.assertContains(respuesta, "S/ 300.00")
        self.assertContains(respuesta, "de S/ 500.00")

    def test_el_pago_envia_el_uuid_del_formulario(self):
        import re
        con_sesion(self.client, "ADMIN")
        api = _api_de_credito({("POST", "/api/v1/clientes/3/pagos"): respuesta_api(201, CUENTA["pagos"][0])})
        with patch(API, api):
            pagina = self.client.get("/configuracion/clientes/3/credito/").content.decode()
            otra = self.client.get("/configuracion/clientes/3/credito/").content.decode()
            self.client.post("/configuracion/clientes/3/credito/pagos/", {
                "monto": "50.00", "medio": "EFECTIVO", "uuid": "7d3f6a1e-2b4c-4e8f-9a1b-3c5d7e9f1a2b"})
        patron = r'<input type="hidden" name="uuid" value="([0-9a-f-]{36})">'
        self.assertNotEqual(re.search(patron, pagina).group(1), re.search(patron, otra).group(1))
        self.assertEqual(api.enviado("POST", "/api/v1/clientes/3/pagos")["uuid"], "7d3f6a1e-2b4c-4e8f-9a1b-3c5d7e9f1a2b")

    def test_la_lista_de_clientes_muestra_la_linea_suspendida(self):
        con_sesion(self.client, "ADMIN")
        with patch(API, ApiSimulada({("GET", "/api/v1/clientes"): respuesta_api(200, [CLIENTE])})):
            respuesta = self.client.get("/configuracion/clientes/")
        self.assertContains(respuesta, "Línea suspendida")
        self.assertContains(respuesta, "/configuracion/clientes/3/credito/")
