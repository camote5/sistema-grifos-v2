"""
Pruebas de Personal. Criterios: el administrador registra trabajadores y crea la cuenta del
operador vinculada a su trabajador; los errores de la API van a su campo; el dueño solo consulta
los trabajadores. El administrador asigna el PIN de la terminal solo en las cuentas de operador.
Horas del personal (4.14), solo ADMIN: estado de hoy y calificación en la lista, ficha con horario,
jornadas y resumen del período, corrección de una jornada con motivo, programación semanal, anomalías
y CSV del resumen.
"""
from unittest.mock import patch

from django.test import SimpleTestCase
from django.utils.timezone import localdate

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


RESUMEN = {"trabajadorId": 4, "nombre": "Rosa Quispe", "dni": "70000001", "usuario": "rosa.q", "diasProgramados": 10,
           "diasTrabajados": 9, "diasFaltados": 1, "minutosProgramados": 4800, "minutosTrabajados": 4350,
           "minutosExtra": 30, "minutosFalta": 480, "minutosTardanza": 20, "tardanzas": 1,
           "promedioMinutosPorDia": 483, "calificacion": "CON_OBSERVACIONES"}
HOY = dict(RESUMEN, diasProgramados=1, diasTrabajados=0, diasFaltados=1, calificacion="CON_OBSERVACIONES")
ADMINISTRATIVO = dict(TRABAJADOR, id=8, dni="70000008", nombres="Manuel", apellidos="Paz", nombreCompleto="Manuel Paz",
                      usuarioId=2, username="admin.prueba")
CUENTAS = [{"id": 2, "username": "admin.prueba", "rol": "ADMIN", "trabajador": "Manuel Paz", "trabajadorId": 8,
            "activo": True, "sesion": None},
           {"id": 9, "username": "rosa.q", "rol": "OPERADOR", "trabajador": "Rosa Quispe", "trabajadorId": 4,
            "activo": True, "sesion": None}]
JORNADA = {"id": 31, "trabajadorId": 4, "fecha": "2026-10-02", "turno": "Mañana", "programada": True,
           "programadoInicio": "2026-10-02T06:00:00-05:00", "programadoFin": "2026-10-02T14:00:00-05:00",
           "entrada": "2026-10-02T06:20:00-05:00", "salida": "2026-10-02T14:10:00-05:00", "minutosTrabajados": 470,
           "minutosExtra": 10, "minutosFalta": 20, "minutosTardanza": 20, "segundosTrabajados": 28200,
           "estado": "CERRADA", "cierre": "SIN_CIERRE", "motivoCorreccion": None, "ahora": "2026-10-30T10:00:00-05:00"}
SEMANA = [{"trabajadorId": 4, "nombre": "Rosa Quispe", "dias": [
    {"fecha": f"2026-11-0{d}", "turnoId": 1 if d == 2 else None, "turno": "Mañana" if d == 2 else None,
     "trabajada": d == 3} for d in range(2, 9)]}]


def api_de_personal(extra: dict | None = None) -> ApiSimulada:
    return ApiSimulada({("GET", "/api/v1/trabajadores"): respuesta_api(200, [TRABAJADOR, ADMINISTRATIVO]),
                        ("GET", "/api/v1/usuarios"): respuesta_api(200, CUENTAS),
                        ("GET", "/api/v1/personal/resumen"): respuesta_api(200, [RESUMEN]), **(extra or {})})


class HorasDelPersonalTests(SimpleTestCase):

    def setUp(self):
        con_sesion(self.client, "ADMIN")

    def test_la_lista_muestra_la_calificacion_y_a_los_administrativos_sin_horas(self):
        api = api_de_personal()
        with patch(API, api):
            respuesta = self.client.get("/personal/")
        self.assertContains(respuesta, "Con observaciones")
        self.assertContains(respuesta, "Manuel Paz")
        self.assertContains(respuesta, "Administrativo · sin control de horas")
        self.assertContains(respuesta, "/personal/trabajadores/4/ficha/")
        self.assertContains(respuesta, "Programación")

    def test_la_lista_muestra_el_estado_de_hoy(self):
        hoy = localdate().isoformat()

        class PorFecha(ApiSimulada):
            def __call__(self, metodo, url, **kwargs):
                if url.endswith("/api/v1/personal/resumen") and (kwargs.get("params") or {}).get("desde") == hoy \
                        and kwargs["params"].get("hasta") == hoy:
                    self.llamadas.append((metodo, "/api/v1/personal/resumen?hoy", None, kwargs.get("params")))
                    return respuesta_api(200, [HOY])
                return super().__call__(metodo, url, **kwargs)

        api = PorFecha(api_de_personal().respuestas)
        with patch(API, api):
            respuesta = self.client.get("/personal/")
        self.assertContains(respuesta, "Falta")

    def test_la_ficha_muestra_datos_horario_jornadas_y_resumen_de_la_quincena(self):
        api = api_de_personal({("GET", "/api/v1/trabajadores/4"): respuesta_api(200, TRABAJADOR),
                               ("GET", "/api/v1/personal/4/jornadas"): respuesta_api(200, [JORNADA]),
                               ("GET", "/api/v1/programacion"): respuesta_api(200, SEMANA)})
        with patch(API, api):
            respuesta = self.client.get("/personal/trabajadores/4/ficha/?desde=2026-10-01&hasta=2026-10-15")
        for texto in ("Rosa Quispe", "70000001", "rosa.q", "72 h 30 min", "Con observaciones", "06:20", "14:10",
                      "Cerrada sola", "20 min", "Mañana"):
            self.assertContains(respuesta, texto)
        self.assertEqual(api.parametros("GET", "/api/v1/personal/4/jornadas"),
                         {"desde": "2026-10-01", "hasta": "2026-10-15"})
        self.assertEqual(api.parametros("GET", "/api/v1/personal/resumen"), {"desde": "2026-10-01", "hasta": "2026-10-15"})

    def test_la_ficha_por_defecto_es_la_quincena_actual(self):
        hoy = localdate()
        desde = hoy.replace(day=1 if hoy.day <= 15 else 16)
        api = api_de_personal({("GET", "/api/v1/trabajadores/4"): respuesta_api(200, TRABAJADOR),
                               ("GET", "/api/v1/personal/4/jornadas"): respuesta_api(200, []),
                               ("GET", "/api/v1/programacion"): respuesta_api(200, SEMANA)})
        with patch(API, api):
            self.client.get("/personal/trabajadores/4/ficha/")
        self.assertEqual(api.parametros("GET", "/api/v1/personal/4/jornadas")["desde"], desde.isoformat())

    def test_corregir_una_jornada_exige_motivo(self):
        api = ApiSimulada({("PUT", "/api/v1/jornadas/31"): respuesta_api(200, JORNADA)})
        with patch(API, api):
            self.client.post("/personal/jornadas/31/corregir/", {"trabajador": "4", "entrada": "2026-10-02T06:20",
                                                                 "salida": "2026-10-02T14:00", "motivo": ""})
        self.assertEqual(api.enviado("PUT", "/api/v1/jornadas/31"), "no se llamó")
        with patch(API, api):
            respuesta = self.client.post("/personal/jornadas/31/corregir/", {
                "trabajador": "4", "entrada": "2026-10-02T06:20", "salida": "2026-10-02T14:00",
                "motivo": "Olvidó cerrar turno"})
        self.assertEqual(api.enviado("PUT", "/api/v1/jornadas/31"),
                         {"entrada": "2026-10-02T06:20:00-05:00", "salida": "2026-10-02T14:00:00-05:00",
                          "motivo": "Olvidó cerrar turno"})
        self.assertRedirects(respuesta, "/personal/trabajadores/4/ficha/", fetch_redirect_response=False)

    def test_la_cuadricula_semanal_envia_solo_los_dias_cambiados(self):
        api = ApiSimulada({("GET", "/api/v1/programacion"): respuesta_api(200, SEMANA),
                           ("PUT", "/api/v1/programacion"): respuesta_api(200)})
        with patch(API, api):
            pagina = self.client.get("/personal/programacion/?semana=2026-11-02")
            self.assertContains(pagina, 'name="c_4_2026-11-04"')
            self.assertContains(pagina, "Ya trabajado")
            datos = {f"c_4_2026-11-0{d}": ("1" if d == 2 else "") for d in range(2, 9) if d != 3}
            datos["c_4_2026-11-05"] = "3"
            datos["semana"] = "2026-11-02"
            respuesta = self.client.post("/personal/programacion/", datos)
        self.assertEqual(api.enviado("PUT", "/api/v1/programacion"),
                         {"trabajadorId": 4, "fecha": "2026-11-05", "turnoId": 3})
        self.assertEqual(len([l for l in api.llamadas if l[0] == "PUT"]), 1)
        self.assertRedirects(respuesta, "/personal/programacion/?semana=2026-11-02", fetch_redirect_response=False)

    def test_copiar_la_semana_anterior(self):
        api = ApiSimulada({("POST", "/api/v1/programacion/copiar-semana"): respuesta_api(200, SEMANA)})
        with patch(API, api):
            self.client.post("/personal/programacion/copiar/", {"semana": "2026-11-02"})
        self.assertEqual(api.enviado("POST", "/api/v1/programacion/copiar-semana"), {"desde": "2026-11-02"})

    def test_las_anomalias_del_periodo(self):
        anomalia = {"tipo": "SIN_CIERRE", "trabajadorId": 4, "trabajador": "Rosa Quispe", "fecha": "2026-10-02",
                    "detalle": "La jornada se cerró sola: no se usó «Cerrar turno»"}
        api = ApiSimulada({("GET", "/api/v1/personal/anomalias"): respuesta_api(200, [anomalia])})
        with patch(API, api):
            respuesta = self.client.get("/personal/anomalias/?desde=2026-10-01&hasta=2026-10-15")
        self.assertContains(respuesta, "Cerrada sola")
        self.assertContains(respuesta, "no se usó «Cerrar turno»")

    def test_el_resumen_se_descarga_en_csv(self):
        with patch(API, api_de_personal()):
            respuesta = self.client.get("/personal/resumen.csv?desde=2026-10-01&hasta=2026-10-15")
        self.assertEqual(respuesta["Content-Type"], "text/csv; charset=utf-8")
        contenido = respuesta.content.decode("utf-8")
        self.assertIn("70000001", contenido)
        self.assertIn("4350", contenido)
        self.assertIn("CON_OBSERVACIONES", contenido)

    def test_el_dueno_no_ve_programacion_ficha_ni_anomalias(self):
        con_sesion(self.client, "DUENO")
        with patch(API, api_de_personal()):
            respuesta = self.client.get("/personal/")
            self.assertNotContains(respuesta, "Programación")
            self.assertNotContains(respuesta, "calificación")
            for ruta in ("/personal/programacion/", "/personal/trabajadores/4/ficha/", "/personal/anomalias/",
                         "/personal/resumen.csv"):
                self.assertEqual(self.client.get(ruta).status_code, 403, ruta)


class CorreccionesDelPanelTests(SimpleTestCase):

    def setUp(self):
        con_sesion(self.client, "ADMIN")

    def test_un_periodo_invalido_muestra_el_error_sin_caerse(self):
        problema = {"status": 422, "detail": "La fecha final no puede ser anterior a la inicial"}
        api = api_de_personal({("GET", "/api/v1/personal/resumen"): respuesta_api(422, problema),
                               ("GET", "/api/v1/personal/anomalias"): respuesta_api(422, problema),
                               ("GET", "/api/v1/personal/4/jornadas"): respuesta_api(422, problema),
                               ("GET", "/api/v1/trabajadores/4"): respuesta_api(200, TRABAJADOR),
                               ("GET", "/api/v1/programacion"): respuesta_api(200, SEMANA)})
        with patch(API, api):
            for ruta in ("/personal/", "/personal/anomalias/", "/personal/trabajadores/4/ficha/"):
                respuesta = self.client.get(ruta + "?desde=2026-10-15&hasta=2026-10-01")
                self.assertContains(respuesta, "La fecha final no puede ser anterior a la inicial", msg_prefix=ruta)

    def test_los_turnos_de_la_cuadricula_vienen_de_la_api(self):
        turnos = [{"id": 1, "nombre": "Mañana", "horaInicio": "06:00:00", "horaFin": "14:00:00"},
                  {"id": 7, "nombre": "Refuerzo", "horaInicio": "10:00:00", "horaFin": "18:00:00"}]
        api = ApiSimulada({("GET", "/api/v1/programacion"): respuesta_api(200, SEMANA),
                           ("GET", "/api/v1/programacion/turnos"): respuesta_api(200, turnos)})
        with patch(API, api):
            respuesta = self.client.get("/personal/programacion/?semana=2026-11-02")
        self.assertContains(respuesta, '<option value="7">Refuerzo 10:00–18:00</option>')

    def test_un_dia_pasado_se_cambia_con_el_motivo(self):
        api = ApiSimulada({("GET", "/api/v1/programacion"): respuesta_api(200, SEMANA),
                           ("PUT", "/api/v1/programacion"): respuesta_api(200)})
        with patch(API, api):
            self.client.post("/personal/programacion/", {"semana": "2026-11-02", "c_4_2026-11-02": "",
                                                         "motivo": "Descanso médico"})
        self.assertEqual(api.enviado("PUT", "/api/v1/programacion"),
                         {"trabajadorId": 4, "fecha": "2026-11-02", "turnoId": None, "motivo": "Descanso médico"})
