"""
Toda respuesta lleva estructura (docs/v2/backend.md 4.12): un título y renglones cortos, agrupados, que arma el código
con los mismos datos de la plantilla. El modelo, si redacta, aporta solo el resumen. «Mañana» es un día y lo calcula
el código; preguntar por un día responde ese día.
"""
import unittest
from datetime import datetime, timedelta
from unittest.mock import patch

import httpx
from fastapi.testclient import TestClient

from asistente import app as servicio
from asistente import config, conversacion, herramientas, modelo
from asistente.api_grifo import ClienteGrifo
from asistente.herramientas import bloque, bloques_de, texto_de
from asistente.proveedores import Respuesta
from asistente.verificacion import no_respaldados, numeros
from pruebas import (sede_simulada, test_asistente, test_envios_sunat, test_personal, test_precios,
                     test_quiebre_de_la_empresa, test_quiebre_de_stock, test_sesiones_operador, test_terminales,
                     test_ventas_operador)

LIMA = herramientas.LIMA
HOY = datetime.now(LIMA).date()
HOY_PERIODO = herramientas.periodo("hoy")
# Tres turnos y un descanso, para un día.
PERSONAL = [("Ana Carga", "Mañana"), ("Luis Pari", "Tarde"), ("Rosa Quispe", "Mañana"), ("Juan Soto", "Noche"),
            ("Elena Ríos", None)]


def programacion(peticion: httpx.Request) -> list[dict]:
    desde = datetime.fromisoformat(peticion.url.params["desde"]).date()
    hasta = datetime.fromisoformat(peticion.url.params["hasta"]).date()
    dias = [desde + timedelta(days=i) for i in range((hasta - desde).days + 1)]
    return [{"trabajadorId": i, "nombre": nombre, "dias": [{"fecha": d.isoformat(), "turnoId": 1, "turno": turno,
                                                            "trabajada": False} for d in dias]}
            for i, (nombre, turno) in enumerate(PERSONAL)]


def api(llamadas: list, rol="ADMIN") -> httpx.MockTransport:
    def responder(peticion: httpx.Request) -> httpx.Response:
        llamadas.append((peticion.url.path, dict(peticion.url.params)))
        if peticion.url.path == "/api/v1/auth/yo":
            return httpx.Response(200, json={"rol": rol, "nombre": "Manuel Paz", "username": "manuel"})
        if peticion.url.path == "/api/v1/programacion":
            return httpx.Response(200, json=programacion(peticion))
        if peticion.url.path.startswith("/api/v1/reportes/"):
            return httpx.Response(200, json=test_asistente.REPORTE)
        return httpx.Response(404, json={"detail": "no simulado"})
    return httpx.MockTransport(responder)


class BloquesTests(unittest.TestCase):

    def test_lo_vacio_no_entra(self):
        b = bloque("Título", ["uno", None, ""], [("Grupo", ["a"]), ("Vacío", []), ("Solo nulos", [None])])
        self.assertEqual(b, {"titulo": "Título", "nota": None, "grupos": [
            {"titulo": None, "renglones": ["uno"]}, {"titulo": "Grupo", "renglones": ["a"]}]})

    def test_en_texto_va_un_renglon_por_linea(self):
        b = bloque("Título", ["uno"], [("Grupo", ["a", "b"])], nota="Nota.")
        self.assertEqual(texto_de([b]), "Título\n- uno\nGrupo:\n- a\n- b\nNota.")

    def test_una_consulta_sin_bloques_da_su_plantilla_como_bloque(self):
        r = herramientas.Resultado("ventas", {}, "No hubo ventas hoy.")
        self.assertEqual(bloques_de(r), [{"titulo": "No hubo ventas hoy.", "grupos": [], "nota": None}])


class CadaConsultaTests(unittest.TestCase):
    """La estructura dice lo mismo que la plantilla: ni una cifra de más, ni una cifra de la plantilla de menos."""

    def comprobar(self, r: herramientas.Resultado, propias=()):
        self.assertTrue(r.bloques, r.herramienta)
        self.assertTrue(any(b["grupos"] for b in r.bloques), r.herramienta)
        texto = texto_de(r.bloques)
        self.assertEqual(no_respaldados(texto, r.hechos) - set(propias), set(), texto)
        self.assertEqual(numeros(r.plantilla) - numeros(texto), set(), f"{r.plantilla}\n---\n{texto}")
        for b in r.bloques:
            for g in b["grupos"]:
                for renglon in g["renglones"]:
                    self.assertNotIn("; ", renglon, renglon)   # un renglón es una cosa, no una lista pegada

    def cliente(self, transporte) -> ClienteGrifo:
        return ClienteGrifo("t", "http://api", transporte)

    def test_ventas(self):
        r = herramientas.ventas(self.cliente(test_asistente.api_simulada()), HOY_PERIODO)
        self.comprobar(r)
        self.assertEqual(r.bloques[0]["titulo"], "Ventas de hoy")
        self.assertIn({"titulo": "Por combustible", "renglones": ["Regular: 75.80 gal (S/ 1,250.50)"]},
                      r.bloques[0]["grupos"])

    def test_un_dia_cualquiera_se_nombra_con_del_y_no_con_de_el(self):
        dia = herramientas.periodo("fecha", "2026-11-03", hoy=herramientas.date(2026, 12, 3))
        r = herramientas.ventas(self.cliente(test_asistente.api_simulada()), dia)
        self.assertEqual(r.bloques[0]["titulo"], "Ventas del 03/11/2026")
        self.assertTrue(r.plantilla.startswith("Ventas del 03/11/2026: "))
        self.assertNotIn("de el ", r.plantilla)

    def test_la_comparacion_dice_contra_que_dia_cuanto_vendio_y_si_subio_o_bajo(self):
        def con(comparacion):
            reporte = test_asistente.REPORTE | {"comparacion": test_asistente.REPORTE["comparacion"] | comparacion}
            with patch.object(test_asistente, "REPORTE", reporte):
                return herramientas.ventas(self.cliente(test_asistente.api_simulada()), HOY_PERIODO)

        subio = con({"periodoAnterior": "2026-11-02", "totalAnterior": 16480.55, "variacionTotal": 6.5})
        self.assertIn("Frente al 02/11/2026 (S/ 16,480.55): subió 6.50 %", subio.bloques[0]["grupos"][0]["renglones"])
        self.assertIn("Frente al 02/11/2026 (S/ 16,480.55): subió 6.50 %.", subio.plantilla)
        self.assertEqual((subio.hechos["variacion_en_palabras"], subio.hechos["total_del_periodo_anterior"]),
                         ("subió 6.50 %", "S/ 16,480.55"))
        self.comprobar(subio)
        bajo = con({"periodoAnterior": "2026-11-02", "totalAnterior": 16480.55, "variacionTotal": -7.9})
        self.assertIn("Frente al 02/11/2026 (S/ 16,480.55): bajó 7.90 %", bajo.bloques[0]["grupos"][0]["renglones"])
        # una semana o un mes no son una fecha: se nombra «el periodo anterior»
        semana = con({"periodoAnterior": "2026-W44", "totalAnterior": 90000, "variacionTotal": 0})
        self.assertIn("Frente al periodo anterior (S/ 90,000.00): igual", semana.bloques[0]["grupos"][0]["renglones"])
        # sin ventas antes, el reporte no trae variación y no se dice nada
        sin = con({"periodoAnterior": "2026-11-02", "totalAnterior": 0, "variacionTotal": None})
        self.assertFalse(any(r.startswith("Frente") for r in sin.bloques[0]["grupos"][0]["renglones"]))

    def test_personal(self):
        cliente = self.cliente(test_personal.api_simulada("ADMIN", []))
        quincena = herramientas.periodo("quincena")
        asistencia = herramientas.asistencia(cliente, quincena)
        self.comprobar(asistencia)
        self.assertEqual([g["titulo"] for g in asistencia.bloques[0]["grupos"]], ["Rosa Quispe", "Luis Pari"])
        self.comprobar(herramientas.anomalias(cliente, quincena))
        self.comprobar(herramientas.horario(cliente, herramientas.periodo("semana")))

    def test_precios(self):
        r = herramientas.precios(test_precios.cliente_con(), HOY_PERIODO)
        self.comprobar(r)
        self.assertIn("Próxima lista de Petroperú", [g["titulo"] for g in r.bloques[0]["grupos"]])

    def test_envios_a_sunat(self):
        # «7» es de la regla («rechazados en los últimos 7 días»), no un dato: la plantilla también lo dice.
        self.comprobar(herramientas.envios_sunat(test_envios_sunat.cliente_con(test_envios_sunat.CON_PENDIENTES),
                                                 HOY_PERIODO), propias={7})
        uno = herramientas.envios_sunat(test_envios_sunat.cliente_con(test_envios_sunat.VACIO, [test_envios_sunat.UNO]),
                                        HOY_PERIODO, "F001-312")
        self.comprobar(uno)

    def test_quiebre_de_stock(self):
        t = test_quiebre_de_stock
        with patch.object(config, "ANALITICA_URL", "http://analitica.prueba"):
            r = herramientas.quiebre_de_stock(self.cliente(t.api(
                [t.DIESEL, t.GLP, t.REGULAR, t.PREMIUM],
                [t.pronostico(3, "T-DIE", "100"), t.pronostico(4, "T-GLP", "0", metodo=None),
                 t.pronostico(1, "T-REG", "120.250"), t.pronostico(2, "T-PRE", "50")])), HOY_PERIODO)
        self.comprobar(r)
        self.assertEqual([g["titulo"] for g in r.bloques[0]["grupos"]],
                         ["T-PRE (Gasohol Premium)", "T-REG (Gasohol Regular)", "T-DIE (Diésel B5 S-50)", "T-GLP (GLP vehicular)"])
        self.assertEqual(r.bloques[0]["grupos"][1]["renglones"][:3],
                         [f"Llega a su nivel mínimo en 8 días, el {(HOY + timedelta(days=8)):%d/%m}",
                          "Stock: 2,500.00 gal (mínimo 1,500.00 gal)", "Consumo: unos 120.25 gal por día"])


    def test_ventas_y_sesiones_de_un_operador(self):
        v, hoy = test_ventas_operador, test_ventas_operador.HOY
        ventas = herramientas.ventas_operador(v.cliente_con({hoy.isoformat(): [
            v.venta(hoy, "08:10", "Rosa Quispe Mamani", "20.00"),
            v.venta(hoy, "09:35", "Rosa Quispe Mamani", "50.00", "TARJETA", numero="B001-00000009")]}),
            herramientas.periodo("hoy", hoy=hoy), "rosa quispe")
        self.comprobar(ventas)
        self.assertEqual([g["titulo"] for g in ventas.bloques[0]["grupos"]], ["Última venta", "Ventas de hoy"])
        z = test_sesiones_operador
        sesiones = herramientas.sesiones_operador(z.cliente_con({hoy.isoformat(): [
            z.sesion(2, hoy, "09:12", "Rosa Quispe Mamani"),
            z.sesion(1, hoy, "06:02", "Rosa Quispe Mamani", terminal="11", isla="2", fin="09:00", motivo_fin="SALIDA")]}),
            herramientas.periodo("hoy", hoy=hoy), "rosa quispe")
        self.comprobar(sesiones)
        self.assertEqual(sesiones.bloques[0]["grupos"][0]["titulo"], "Último inicio de sesión")

    def test_terminales(self):
        t = test_terminales
        con_gente = herramientas.terminales(t.cliente_con(t.TERMINALES, t.VENDIDO), HOY_PERIODO)
        self.comprobar(con_gente)
        self.assertEqual([g["titulo"] for g in con_gente.bloques[0]["grupos"]],
                         ["Con un operador trabajando", "Ingresos que esperan aprobación", "Estado de las terminales",
                          "Libres", "Sin equipo activado", "Desactivadas"])
        self.comprobar(herramientas.terminales(t.cliente_con(t.SIN_NADIE), HOY_PERIODO))

    def test_equipamiento(self):
        r = herramientas.equipamiento(self.cliente(sede_simulada.api()), HOY_PERIODO, "M-7-1")
        self.assertEqual(r.bloques[0]["titulo"], "Manguera M-7-1")
        self.assertEqual([g["titulo"] for g in r.bloques[0]["grupos"]], [None, "Camino"])
        self.assertEqual(r.bloques[0]["grupos"][0]["renglones"],
                         ["Combustible Gasohol Regular, ramal R-R-2, tanque T-REG, en servicio"])
        resumen = herramientas.equipamiento(self.cliente(sede_simulada.api()), HOY_PERIODO, None)
        self.assertIn("Contiene", [g["titulo"] for g in resumen.bloques[0]["grupos"]])

    def test_el_quiebre_del_centro_lleva_un_bloque_por_sede_y_un_grupo_por_tanque(self):
        e = test_quiebre_de_la_empresa
        with patch.object(config, "ANALITICA_URL", "http://analitica.prueba"), \
                patch.object(config, "CENTRO_URL", "http://centro.prueba"):
            centro = e.Centro([e.sede("E01"), e.sede("E02", hace=timedelta(hours=3)), e.sede("E03")],
                              [e.REG1, e.DIE1, e.REG2], e.CONSUMOS)
            r = herramientas.quiebre_de_la_empresa(ClienteGrifo("t", "http://centro.prueba", centro.transporte()),
                                                   HOY_PERIODO, None, e.NOMBRES, e.AHORA)
            una = herramientas.quiebre_de_la_empresa(ClienteGrifo("t", "http://centro.prueba", centro.transporte()),
                                                     HOY_PERIODO, "E02", e.NOMBRES, e.AHORA)
        titulos = [b["titulo"] for b in r.bloques]
        self.assertTrue(titulos[0].startswith("Cuándo llega cada tanque de la empresa"))
        self.assertTrue(titulos[1].startswith("Sede Norte (E02; datos hasta el "))
        self.assertEqual(titulos[2:], ["Estación principal (E01)", "Sede Sur (E03)"])
        self.assertEqual([g["titulo"] for g in r.bloques[2]["grupos"]], ["T-REG (Gasohol Regular)", "T-DIE (Diésel B5 S-50)"])
        self.assertEqual(r.bloques[3]["grupos"], [{"titulo": None, "renglones": ["El centro aún no tiene sus tanques"]}])
        self.assertEqual(no_respaldados(texto_de(r.bloques), r.hechos), set())
        self.assertTrue(una.bloques[0]["nota"].startswith("Los datos de esta sede llegan hasta el "))


class HorarioDeUnDiaTests(unittest.TestCase):

    def consultar(self, per, trabajador=None):
        self.llamadas = []
        return herramientas.horario(ClienteGrifo("t", "http://api", api(self.llamadas)), per, trabajador)

    def test_de_todo_el_personal_responde_solo_ese_dia_agrupado_por_turno(self):
        manana = HOY + timedelta(days=1)
        r = self.consultar(herramientas.periodo("fecha", manana.isoformat()))
        self.assertEqual(self.llamadas[0][1], {"desde": manana.isoformat(), "hasta": manana.isoformat()})
        self.assertEqual(r.bloques[0]["titulo"], f"Horario de mañana ({manana:%d/%m/%Y})")
        self.assertEqual(r.bloques[0]["grupos"][0]["renglones"],
                         ["Mañana: Ana Carga, Rosa Quispe", "Tarde: Luis Pari", "Noche: Juan Soto", "Descansan: Elena Ríos"])
        self.assertTrue(r.plantilla.startswith(f"Horario de mañana ({manana:%d/%m/%Y}): Mañana: Ana Carga, Rosa Quispe;"))
        self.assertTrue(r.solo_plantilla)

    def test_otro_dia_que_no_es_manana_se_titula_bien_y_ordena_los_turnos(self):
        dia = HOY + timedelta(days=2)
        r = self.consultar(herramientas.periodo("fecha", dia.isoformat()))
        self.assertEqual(r.bloques[0]["titulo"], f"Horario del {dia:%d/%m/%Y}")
        self.assertIn("semana", r.bloques[0]["nota"])
        with patch.object(__import__(__name__, fromlist=["PERSONAL"]), "PERSONAL",
                          [("Juan Soto", "Noche"), ("Luis Pari", "Tarde"), ("Ana Carga", "Mañana")]):
            ordenado = self.consultar(herramientas.periodo("fecha", dia.isoformat()))
        self.assertEqual([x.split(":")[0] for x in ordenado.bloques[0]["grupos"][0]["renglones"]], ["Mañana", "Tarde", "Noche"])

    def test_un_dia_sin_programar_no_dice_que_todos_descansan(self):
        with patch.object(__import__(__name__, fromlist=["PERSONAL"]), "PERSONAL", [("Ana Carga", None), ("Luis Pari", None)]):
            r = self.consultar(herramientas.periodo("fecha", (HOY + timedelta(days=1)).isoformat()))
        self.assertIn("Nadie tiene turno programado", texto_de(r.bloques))
        self.assertNotIn("Descansan", texto_de(r.bloques))

    def test_de_una_persona_sigue_siendo_su_semana(self):
        r = self.consultar(HOY_PERIODO, "Rosa")
        self.assertEqual(self.llamadas[0][1]["hasta"], (HOY + timedelta(days=6)).isoformat())
        self.assertEqual([g["titulo"] for g in r.bloques[0]["grupos"]], ["Rosa Quispe"])
        self.assertEqual(len(r.bloques[0]["grupos"][0]["renglones"]), 7)

    def test_la_semana_se_agrupa_por_persona(self):
        r = self.consultar(herramientas.periodo("semana"))
        self.assertEqual([g["titulo"] for g in r.bloques[0]["grupos"]], [n for n, _ in PERSONAL])


class MananaTests(unittest.TestCase):

    def fecha(self, pregunta, eleccion=None):
        elegido = servicio._con_manana(eleccion or {"herramienta": "horario", "periodo": "hoy", "fecha": None}, pregunta, HOY)
        return elegido["periodo"], elegido["fecha"]

    def test_manana_es_el_dia_siguiente_y_lo_calcula_el_codigo(self):
        for pregunta in ("¿Quién trabaja mañana?", "horario de mañana", "Turnos de mañana", "¿y mañana?", "y manana"):
            self.assertEqual(self.fecha(pregunta), ("fecha", (HOY + timedelta(days=1)).isoformat()), pregunta)

    def test_pasado_manana_son_dos_dias(self):
        self.assertEqual(self.fecha("¿quién trabaja pasado mañana?"), ("fecha", (HOY + timedelta(days=2)).isoformat()))

    def test_la_manana_como_parte_del_dia_no_cambia_el_periodo(self):
        for pregunta in ("¿cuánto se vendió en la mañana?", "ventas de esta mañana", "¿quién está en el turno mañana?",
                         "¿quién faltó ayer en el turno de mañana?", "hasta mañana", "¿cuánto se vendió hoy por la mañana?",
                         "¿cuánto se vendió en el turno de mañana?", "¿quién está de mañana?", "a media mañana",
                         "ventas de cada mañana", "los turnos mañana y tarde", "turno: mañana", "en la  mañana",
                         "tardanzas de los de mañana", "¿a quién le toca de mañana?", "¿quién trabaja de mañana?"):
            self.assertEqual(self.fecha(pregunta), ("hoy", None), pregunta)

    def test_no_pisa_un_periodo_o_una_fecha_que_ya_se_eligio(self):
        for periodo in ("semana", "mes", "quincena"):
            elegido = {"herramienta": "horario", "periodo": periodo, "fecha": None}
            self.assertEqual(self.fecha("horario de mañana", elegido), (periodo, None))
        con_fecha = {"herramienta": "horario", "periodo": "fecha", "fecha": "2026-12-05"}
        self.assertEqual(self.fecha("¿quién trabaja mañana 5 de diciembre?", con_fecha), ("fecha", "2026-12-05"))
        de_ayer = {"herramienta": "horario", "periodo": "ayer", "fecha": None}   # heredado de un turno anterior
        self.assertEqual(self.fecha("¿y mañana?", de_ayer), ("fecha", (HOY + timedelta(days=1)).isoformat()))

    def test_la_enie_escrita_con_tilde_aparte_tambien_es_manana(self):
        self.assertEqual(self.fecha("¿quién trabaja man\u0303ana?"), ("fecha", (HOY + timedelta(days=1)).isoformat()))

    def test_quien_trabaja_un_dia_que_viene_es_una_pregunta_de_horario(self):
        disponibles = herramientas.herramientas_de("ADMIN")
        manana = (HOY + timedelta(days=1)).isoformat()
        for herramienta, pregunta in (("asistencia", "¿Quién trabaja mañana?"), ("fuera_de_alcance", "¿quién abre mañana?")):
            elegido = servicio._al_horario({"herramienta": herramienta, "periodo": "fecha", "fecha": manana}, pregunta,
                                           disponibles, HOY)
            self.assertEqual(elegido["herramienta"], "horario", pregunta)
        # el dueño no tiene la consulta de horario; y de hoy o de ayer la asistencia sigue siendo asistencia
        self.assertEqual(servicio._al_horario({"herramienta": "asistencia", "periodo": "fecha", "fecha": manana},
                                              "¿Quién trabaja mañana?", herramientas.herramientas_de("DUENO"), HOY)
                         ["herramienta"], "asistencia")
        self.assertEqual(servicio._al_horario({"herramienta": "asistencia", "periodo": "hoy", "fecha": None},
                                              "¿quién trabajó hoy?", disponibles, HOY)["herramienta"], "asistencia")
        self.assertEqual(servicio._al_horario({"herramienta": "fuera_de_alcance", "periodo": "fecha", "fecha": manana},
                                              "¿lloverá mañana?", disponibles, HOY)["herramienta"], "fuera_de_alcance")


class ServicioTests(unittest.TestCase):

    def setUp(self):
        self.llamadas = []
        self.rol = "ADMIN"
        original = ClienteGrifo.__init__
        for parche in (patch.object(ClienteGrifo, "__init__", lambda s, token, base=None, transporte_=None:
                                    original(s, token, "http://api", api(self.llamadas, self.rol))),
                       patch.object(config, "SEDES", {})):
            parche.start()
            self.addCleanup(parche.stop)

    def preguntar(self, texto: str) -> dict:
        return TestClient(servicio.app).post("/api/v1/asistente/preguntar", json={"pregunta": texto},
                                             headers={"Authorization": "Bearer t"}).json()

    @patch.object(modelo, "elegir", return_value={"herramienta": "horario", "periodo": "hoy", "fecha": None,
                                                  "trabajador": None, "por": "modelo"})
    def test_quien_trabaja_manana_responde_el_dia_de_manana_con_estructura(self, _):
        with patch.object(modelo, "redactar", side_effect=AssertionError("varias personas: no redacta")):
            r = self.preguntar("¿Quién trabaja mañana?")
        manana = HOY + timedelta(days=1)
        self.assertEqual((r["contexto"]["periodo"], r["contexto"]["fecha"]), ("fecha", manana.isoformat()))
        self.assertEqual(r["bloques"][0]["titulo"], f"Horario de mañana ({manana:%d/%m/%Y})")
        self.assertEqual(len(r["bloques"][0]["grupos"][0]["renglones"]), 4)
        self.assertIsNone(r["resumen"])

    @patch.object(modelo, "redactar", return_value=Respuesta("Hoy se vendió S/ 1,250.50 en 12 ventas.", "prueba"))
    @patch.object(modelo, "elegir", return_value={"herramienta": "ventas", "periodo": "hoy", "fecha": None, "por": "modelo"})
    def test_cuando_redacta_el_modelo_su_texto_es_el_resumen_y_la_estructura_sale_igual(self, *_):
        r = self.preguntar("¿cuánto se vendió hoy?")
        self.assertEqual((r["origen"], r["resumen"]), ("modelo", "Hoy se vendió S/ 1,250.50 en 12 ventas."))
        self.assertEqual(r["bloques"][0]["titulo"], "Ventas de hoy")

    @patch.object(modelo, "redactar", return_value=Respuesta("Hoy se vendió S/ 9,999.00.", "prueba"))
    @patch.object(modelo, "elegir", return_value={"herramienta": "ventas", "periodo": "hoy", "fecha": None, "por": "modelo"})
    def test_un_resumen_con_una_cifra_inventada_no_sale_y_la_estructura_si(self, *_):
        r = self.preguntar("¿cuánto se vendió hoy?")
        self.assertEqual((r["origen"], r["resumen"]), ("plantilla", None))
        self.assertNotIn("9,999", texto_de(r["bloques"]))
        self.assertEqual(r["bloques"][0]["titulo"], "Ventas de hoy")

    @patch.object(modelo, "elegir", return_value={"herramienta": "asistencia", "periodo": "hoy", "fecha": None,
                                                  "trabajador": None, "por": "palabras"})
    def test_sin_modelo_quien_trabaja_manana_tambien_responde_el_horario(self, _):
        r = self.preguntar("¿Quién trabaja mañana?")
        self.assertEqual(r["herramienta"], "horario")
        self.assertTrue(r["bloques"][0]["titulo"].startswith("Horario de mañana"))

    @patch.object(modelo, "redactar", return_value=Respuesta("Hoy no hubo ventas.", "prueba"))
    @patch.object(modelo, "elegir", return_value={"herramienta": "ventas", "periodo": "hoy", "fecha": None, "por": "modelo"})
    def test_sin_estructura_propia_no_se_repite_la_frase_como_resumen(self, *_):
        sin_ventas = test_asistente.REPORTE | {"ventas": test_asistente.REPORTE["ventas"] | {"cantidad": 0}}
        with patch.object(test_asistente, "REPORTE", sin_ventas):
            r = self.preguntar("¿cuánto se vendió hoy?")
        self.assertIsNone(r["resumen"])
        self.assertEqual(r["bloques"], [{"titulo": "No hubo ventas hoy.", "grupos": [], "nota": None}])

    def test_el_modelo_redacta_una_sola_oracion_de_resumen(self):
        prompt = (modelo.PROMPTS / "redactar.md").read_text(encoding="utf-8")
        self.assertIn("una sola oración", prompt)
        self.assertNotIn("2 a 5 oraciones", prompt)

    @patch.object(modelo, "elegir", return_value={"herramienta": "ventas", "periodo": "hoy", "fecha": None, "por": "modelo"})
    def test_de_un_dia_que_aun_no_llega_no_hay_ventas_que_contar(self, _):
        r = self.preguntar("¿cuánto se venderá mañana?")
        self.assertIn("Todavía no hay datos de mañana", r["respuesta"])
        self.assertIn("el horario", r["respuesta"])   # al administrador sí se le ofrece
        self.assertEqual(r["herramienta"], "fuera_de_alcance")   # no consultó nada: no lleva la marca de datos del sistema
        self.rol = "DUENO"
        self.assertNotIn("el horario", self.preguntar("¿cuánto se venderá mañana?")["respuesta"])
        with patch.object(modelo, "elegir", return_value={"herramienta": "ventas", "periodo": "fecha",
                                                          "fecha": (HOY + timedelta(days=9)).isoformat(), "por": "modelo"}):
            self.assertIn(f"Todavía no hay datos del {HOY + timedelta(days=9):%d/%m/%Y}",
                          self.preguntar("¿cuánto se venderá ese día?")["respuesta"])
        self.assertIsNone(r["datos"])
        self.assertNotIn("/api/v1/reportes/diario", [ruta for ruta, _ in self.llamadas])

    @patch.object(modelo, "elegir", return_value={"herramienta": "conversacion", "periodo": "hoy", "fecha": None,
                                                  "por": "modelo"})
    def test_un_saludo_tambien_lleva_estructura_con_un_tema_por_renglon(self, _):
        with patch.object(modelo, "conversar", side_effect=modelo.ModeloNoDisponible("sin modelo")):
            r = self.preguntar("hola")
        b = r["bloques"][0]
        self.assertTrue(b["titulo"].startswith("Hola, Manuel"))
        self.assertEqual(b["grupos"], [{"titulo": "Puedo contarte de",
                                        "renglones": list(conversacion.TEMAS_EN_LISTA["ADMIN"])}])
        self.assertIsNone(r["resumen"])

    def test_los_temas_en_lista_son_los_mismos_de_la_frase(self):
        def palabras(texto: str) -> set[str]:
            return set(texto.replace(",", " ").split()) - {"y"}
        for rol, frase in conversacion.TEMAS.items():
            self.assertEqual(palabras(" ".join(conversacion.TEMAS_EN_LISTA[rol])), palabras(frase), rol)

    def test_fuera_de_alcance_y_la_ayuda_tambien(self):
        fuera = conversacion.bloques(conversacion.fuera_de_alcance(None, "DUENO"))[0]
        self.assertEqual(fuera["titulo"], "Eso no lo puedo consultar desde aquí.")
        self.assertTrue(fuera["nota"].startswith("Pregúntame, por ejemplo:"))
        for saludo in ("¡Hola!", "Hola."):   # un saludo corto del modelo queda tal cual, sin componer un título raro
            self.assertEqual(conversacion.bloques(conversacion.con_temas(saludo, "DUENO"))[0]["titulo"], saludo)
        ayuda = conversacion.bloques(conversacion.plantilla("ayuda", "Manuel", "ADMIN", datetime.now(LIMA)))[0]
        self.assertEqual(ayuda["titulo"], "Manuel, esto es lo que puedo contarte")
        self.assertEqual(conversacion.bloques("Con gusto.")[0], {"titulo": "Con gusto.", "grupos": [], "nota": None})


if __name__ == "__main__":
    unittest.main()
