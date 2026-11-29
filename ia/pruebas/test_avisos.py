"""
Avisos por iniciativa (docs/v2/backend.md 4.28): el asistente revisa los hallazgos de la analítica con el token de
quien mira, decide con reglas fijas qué avisar, lo redacta (verificando las cifras) y lo deja en su chat. No repite lo
ya dicho, vuelve cuando algo empeora o se corrige, y propone sin decidir.
"""
import os
import tempfile
import unittest
from datetime import date, datetime, timedelta
from decimal import Decimal
from unittest.mock import patch

import httpx
from fastapi.testclient import TestClient

from asistente import app as servicio
from asistente import avisos, config, historial, modelo, proveedores
from asistente.api_grifo import ClienteGrifo
from asistente.herramientas import LIMA

HOY = date(2026, 11, 28)
AHORA = datetime(2026, 11, 28, 9, 0, tzinfo=LIMA)


def cifras(cierres, descuadres, faltante="0", sobrante="0", operadores=1):
    return {"cierres": cierres, "descuadres": descuadres, "faltante": Decimal(faltante), "sobrante": Decimal(sobrante),
            "neto": Decimal(sobrante) - Decimal(faltante),
            "porcentaje": (Decimal(descuadres) * 100 / cierres).quantize(Decimal("0.1")) if cierres else None,
            "operadoresConDescuadre": operadores if descuadres else 0}


def hallazgo(tipo="caja_descuadre_operador", sujeto=7, nombre="Jorge Huamán", gravedad=2, tendencia="nuevo",
             actual=None, anterior=None, sede="E01"):
    return {"tipo": tipo, "clave": f"{tipo}:1:{sujeto}", "estacionId": 1, "estacionCodigo": sede,
            "sujeto": {"tipo": "turno" if tipo.endswith("turno") else "operador", "id": sujeto, "nombre": nombre},
            "ventana": {"desde": "2026-10-30", "hasta": "2026-11-28"},
            "cifras": actual or cifras(9, 5, "171.00"), "anterior": anterior or cifras(11, 0),
            "tendencia": tendencia, "gravedad": gravedad}


def avisado(estado=avisos.PROBLEMA, gravedad=2, hace_dias=1):
    return {"estado": estado, "gravedad": gravedad, "cuando": (AHORA - timedelta(days=hace_dias)).isoformat()}


class DecidirTests(unittest.TestCase):

    def motivos(self, lista, ya=None, tope=None):
        return [(h["clave"].split(":")[-1], m) for h, m in avisos.decidir(lista, ya or {}, HOY, tope)]

    def test_lo_nunca_avisado_entra_si_es_problema_o_reconocimiento_y_una_mejora_suelta_no(self):
        lista = [hallazgo(sujeto=7), hallazgo("caja_impecable_operador", 8, gravedad=0),
                 hallazgo(sujeto=9, gravedad=0, tendencia="mejora")]
        self.assertEqual(self.motivos(lista), [("7", "nuevo"), ("8", "reconocimiento")])

    def test_lo_ya_avisado_que_sigue_igual_no_se_repite(self):
        h = hallazgo(sujeto=7)
        self.assertEqual(self.motivos([h], {h["clave"]: avisado()}), [])

    def test_vuelve_si_empeora_si_se_corrige_o_como_recordatorio(self):
        h = hallazgo(sujeto=7, gravedad=3)
        self.assertEqual(self.motivos([h], {h["clave"]: avisado(gravedad=2)}), [("7", "empeoro")])
        mejor = hallazgo(sujeto=7, gravedad=0, tendencia="mejora")
        self.assertEqual(self.motivos([mejor], {mejor["clave"]: avisado()}), [("7", "mejoro")])
        igual = hallazgo(sujeto=7)
        self.assertEqual(self.motivos([igual], {igual["clave"]: avisado(hace_dias=13)}), [])
        self.assertEqual(self.motivos([igual], {igual["clave"]: avisado(hace_dias=14)}), [("7", "sigue")])

    def test_tras_una_mejora_o_un_reconocimiento_solo_vuelve_si_hay_problema(self):
        mejor = hallazgo(sujeto=7, gravedad=0, tendencia="mejora")
        self.assertEqual(self.motivos([mejor], {mejor["clave"]: avisado(avisos.MEJORA, 0, 30)}), [])
        recae = hallazgo(sujeto=7)
        self.assertEqual(self.motivos([recae], {recae["clave"]: avisado(avisos.MEJORA, 0, 30)}), [("7", "nuevo")])
        impecable = hallazgo("caja_impecable_operador", 8, gravedad=0)
        self.assertEqual(self.motivos([impecable], {impecable["clave"]: avisado(avisos.RECONOCIMIENTO, 0, 40)}), [])

    def test_lo_mas_grave_primero_y_con_tope(self):
        lista = [hallazgo("caja_impecable_operador", 8, gravedad=0), hallazgo(sujeto=5, gravedad=1),
                 hallazgo(sujeto=6, gravedad=3), hallazgo(sujeto=7, gravedad=2)]
        self.assertEqual(self.motivos(lista, tope=3), [("6", "nuevo"), ("7", "nuevo"), ("5", "nuevo")])


class ArmarTests(unittest.TestCase):

    def test_el_aviso_de_un_operador_dice_las_cifras_compara_y_propone(self):
        a = avisos.armar(hallazgo(), "nuevo")
        self.assertEqual(a.plantilla,
                         "Jorge Huamán (E01) descuadró 5 de sus 9 cierres entre el 30/10/2026 y el 28/11/2026 (55.60 %), "
                         "con faltante de S/ 171.00. En los 30 días anteriores fueron 0 de 11. Conviene revisar con esa "
                         "persona sus cierres y el conteo del efectivo.")
        self.assertEqual(a.titulo, "Cajas que no cuadran: Jorge Huamán")
        self.assertIn("Cierres descuadrados: 5 de 9 (55.60 %)", a.renglones)
        self.assertEqual(a.contexto, {"herramienta": "aviso", "tipo": "caja_descuadre_operador", "sede": "E01",
                                      "motivo": "nuevo", "trabajador": "Jorge Huamán"})
        self.assertEqual((a.estado, a.gravedad, a.hechos["requiere_aprobacion_del_dueno"]), ("problema", 2, False))

    def test_lo_grave_dice_que_la_medida_la_aprueba_el_dueno(self):
        a = avisos.armar(hallazgo(gravedad=3), "empeoro")
        self.assertTrue(a.hechos["requiere_aprobacion_del_dueno"])
        self.assertTrue(a.plantilla.endswith("cualquier medida le corresponde aprobarla al dueño."))

    def test_el_turno_dice_que_son_varias_personas(self):
        a = avisos.armar(hallazgo("caja_descuadre_turno", "Noche", "Noche", 2, actual=cifras(30, 20, "220", "12", 11),
                                  anterior=cifras(30, 0), sede="E02"), "nuevo")
        self.assertIn("En el turno Noche de E02 descuadraron 20 de 30 cierres", a.plantilla)
        self.assertIn("faltante de S/ 220.00 y sobrante de S/ 12.00, entre 11 personas", a.plantilla)
        self.assertEqual(a.hechos["personas_con_descuadre"], 11)
        self.assertEqual(a.contexto["turno"], "Noche")

    def test_la_mejora_y_el_reconocimiento_son_buenas_noticias(self):
        mejora = avisos.armar(hallazgo(gravedad=0, tendencia="mejora", actual=cifras(8, 0), anterior=cifras(11, 6, "189.50")),
                              "mejoro")
        self.assertEqual(mejora.plantilla, "Jorge Huamán (E01) ya no descuadra: 0 de 8 cierres entre el 30/10/2026 y el "
                                           "28/11/2026. En los 30 días anteriores fueron 6 de 11.")
        premio = avisos.armar(hallazgo("caja_impecable_operador", gravedad=0, actual=cifras(12, 0)), "reconocimiento")
        self.assertIn("cerró 12 cajas", premio.plantilla)
        self.assertIn("un incentivo lo decide quien administra", premio.plantilla)
        self.assertEqual(premio.estado, "reconocimiento")


class ConArchivo(unittest.TestCase):

    def setUp(self):
        carpeta = tempfile.TemporaryDirectory()
        self.addCleanup(carpeta.cleanup)
        self.lista = [hallazgo()]
        self.pedidos = []
        self.usuarios = {"t-manuel": {"rol": "ADMIN", "username": "manuel", "nombre": "Manuel Paz"},
                         "t-rosa": {"rol": "ADMIN", "username": "rosa", "nombre": "Rosa Díaz"},
                         "t-operador": {"rol": "OPERADOR", "username": "luis"}}
        self.estado_de_analitica = 200

        def responder(peticion: httpx.Request) -> httpx.Response:
            self.pedidos.append((peticion.url.host, peticion.url.path))
            yo = self.usuarios.get(peticion.headers["Authorization"].removeprefix("Bearer "))
            if peticion.url.path == "/api/v1/auth/yo":
                return httpx.Response(200, json=yo) if yo else httpx.Response(401, json={"detail": "Sesión vencida"})
            if peticion.url.path == "/analitica/v1/hallazgos":
                if self.estado_de_analitica != 200:
                    return httpx.Response(self.estado_de_analitica, json={"detail": "no"})
                return httpx.Response(200, content=__import__("json").dumps(self.lista, default=str))
            return httpx.Response(404, json={"detail": "no simulado"})
        self.transporte = httpx.MockTransport(responder)
        original = ClienteGrifo.__init__
        for parche in (patch.object(config, "HISTORIAL", os.path.join(carpeta.name, "historial.db")),
                       patch.object(config, "ANALITICA_URL", "http://analitica"),
                       patch.object(config, "SEDES", {}),
                       patch.object(ClienteGrifo, "__init__", lambda s, token, base=None, transporte_=None:
                                    original(s, token, base or "http://api", self.transporte))):
            parche.start()
            self.addCleanup(parche.stop)

    def revisar(self, de="ADMIN:manuel", ahora=AHORA, redactar=lambda aviso: None, **mas):
        cliente = ClienteGrifo("t-manuel")
        try:
            return avisos.revisar(de, cliente, redactar, ahora, **mas)
        finally:
            cliente.cerrar()


class RevisarTests(ConArchivo):

    def test_el_aviso_queda_en_el_chat_de_la_persona_con_su_estructura(self):
        nuevos = self.revisar()
        self.assertEqual(len(nuevos), 1)
        turno = historial.leer("ADMIN:manuel")["turnos"][0]
        self.assertEqual(turno["id"], nuevos[0]["id"])
        self.assertEqual(turno["pregunta"], "")
        r = turno["respuesta"]
        self.assertEqual((r["herramienta"], r["origen"], r["aviso"], r["eleccion"]), ("aviso", "plantilla", True, "iniciativa"))
        self.assertIn("descuadró 5 de sus 9 cierres", r["respuesta"])
        self.assertEqual(r["bloques"][0]["titulo"], "Cajas que no cuadran: Jorge Huamán")
        self.assertEqual(r["contexto"]["trabajador"], "Jorge Huamán")
        self.assertEqual(historial.leer("ADMIN:rosa")["turnos"], [])
        self.assertIn(("analitica", "/analitica/v1/hallazgos"), self.pedidos)

    def test_no_repite_y_no_vuelve_a_la_analitica_antes_de_tiempo(self):
        self.revisar()
        self.pedidos.clear()
        self.assertEqual(self.revisar(ahora=AHORA + timedelta(hours=5)), [])
        self.assertEqual(self.pedidos, [])
        # pasado el plazo sí consulta, pero lo ya avisado que sigue igual no se repite
        self.assertEqual(self.revisar(ahora=AHORA + timedelta(hours=7)), [])
        self.assertEqual(len(self.pedidos), 1)
        self.assertEqual(len(historial.leer("ADMIN:manuel")["turnos"]), 1)

    def test_vuelve_con_el_seguimiento_cuando_se_corrige(self):
        self.revisar()
        self.lista = [hallazgo(gravedad=0, tendencia="mejora", actual=cifras(8, 0), anterior=cifras(11, 6, "189.50"))]
        nuevos = self.revisar(ahora=AHORA + timedelta(days=20))
        self.assertEqual(nuevos[0]["respuesta"]["contexto"]["motivo"], "mejoro")
        self.assertEqual(self.revisar(ahora=AHORA + timedelta(days=40)), [])

    def test_cada_persona_tiene_su_propia_memoria_de_avisos(self):
        self.revisar()
        self.assertEqual(len(self.revisar(de="ADMIN:rosa")), 1)

    def test_sin_analitica_no_avisa_y_lo_reintenta_en_la_siguiente(self):
        self.estado_de_analitica = 503
        self.assertEqual(self.revisar(), [])
        self.estado_de_analitica = 200
        self.assertEqual(len(self.revisar(ahora=AHORA + timedelta(minutes=10))), 1)

    def test_si_la_analitica_no_le_da_permiso_no_hay_avisos(self):
        self.estado_de_analitica = 403
        self.assertEqual(self.revisar(), [])

    def test_la_redaccion_del_modelo_se_usa_si_la_entregan(self):
        nuevos = self.revisar(redactar=lambda aviso: ("Jorge descuadró 5 de 9 cierres.", "deepseek-chat"))
        r = nuevos[0]["respuesta"]
        self.assertEqual((r["respuesta"], r["origen"], r["modelo"]), ("Jorge descuadró 5 de 9 cierres.", "modelo",
                                                                      "deepseek-chat"))

    def test_los_avisos_sin_leer_se_cuentan_hasta_marcarlos(self):
        self.assertEqual(avisos.sin_leer("ADMIN:manuel"), 0)
        self.revisar()
        historial.guardar("ADMIN:manuel", "¿y ayer?", {"respuesta": "nada"})   # una pregunta no es un aviso
        self.assertEqual(avisos.sin_leer("ADMIN:manuel"), 1)
        avisos.marcar_leidos("ADMIN:manuel")
        self.assertEqual(avisos.sin_leer("ADMIN:manuel"), 0)
        # marcar como leído no adelanta ni atrasa la siguiente revisión
        self.assertEqual(self.revisar(ahora=AHORA + timedelta(hours=1)), [])

    def test_sin_historial_configurado_no_se_avisa(self):
        with patch.object(config, "HISTORIAL", ""):
            self.assertEqual(self.revisar(), [])
            self.assertEqual(avisos.sin_leer("ADMIN:manuel"), 0)


class ServicioTests(ConArchivo):

    def setUp(self):
        super().setUp()
        self.cliente = TestClient(servicio.app)
        self.redaccion = "Jorge Huamán descuadró 5 de sus 9 cierres, con un faltante de S/ 171.00; conviene revisarlo."
        parche = patch.object(modelo, "avisar", side_effect=lambda hechos:
                              proveedores.Respuesta(self.redaccion, "deepseek-chat"))
        self.avisar = parche.start()
        self.addCleanup(parche.stop)

    def pedir(self, metodo, ruta, token="t-manuel"):
        return self.cliente.request(metodo, "/api/v1/asistente/avisos" + ruta, headers={"Authorization": f"Bearer {token}"})

    def test_revisar_devuelve_el_aviso_redactado_y_el_contador(self):
        r = self.pedir("POST", "/revisar").json()
        self.assertEqual(r["sinLeer"], 1)
        self.assertEqual((r["nuevos"][0]["respuesta"]["respuesta"], r["nuevos"][0]["respuesta"]["modelo"]),
                         (self.redaccion, "deepseek-chat"))
        self.assertEqual(self.pedir("GET", "").json(), {"sinLeer": 1})
        self.assertEqual(self.pedir("POST", "/leidos").json(), {"sinLeer": 0})
        self.assertEqual(self.pedir("GET", "").json(), {"sinLeer": 0})
        self.assertEqual(self.pedir("GET", "", "t-rosa").json(), {"sinLeer": 0})

    def test_una_cifra_que_no_esta_en_los_hechos_descarta_la_redaccion(self):
        self.redaccion = "Jorge Huamán descuadró 6 de sus 9 cierres y debe S/ 500.00."
        r = self.pedir("POST", "/revisar").json()["nuevos"][0]["respuesta"]
        self.assertEqual(r["origen"], "plantilla")
        self.assertIn("descuadró 5 de sus 9 cierres", r["respuesta"])

    def test_una_redaccion_que_acusa_o_no_nombra_a_la_persona_se_descarta(self):
        for mala in ("Jorge Huamán descuadró 5 de sus 9 cierres: conviene investigar un posible robo.",
                     "Manuel descuadró 5 de sus 9 cierres; conviene revisarlo."):
            self.redaccion = mala
            cliente = TestClient(servicio.app)
            with patch.object(config, "AVISOS_CADA_HORAS", 0), patch.object(avisos, "avisados", return_value={}):
                r = cliente.post("/api/v1/asistente/avisos/revisar", headers={"Authorization": "Bearer t-manuel"})
            self.assertEqual(r.json()["nuevos"][0]["respuesta"]["origen"], "plantilla", mala)

    def test_lo_grave_sin_decir_que_decide_el_dueno_se_descarta(self):
        self.lista = [hallazgo(gravedad=3)]
        self.assertEqual(self.pedir("POST", "/revisar").json()["nuevos"][0]["respuesta"]["origen"], "plantilla")

    def test_sin_modelo_sale_la_plantilla(self):
        self.avisar.side_effect = modelo.ModeloNoDisponible("sin modelo")
        self.assertEqual(self.pedir("POST", "/revisar").json()["nuevos"][0]["respuesta"]["origen"], "plantilla")

    def test_solo_el_dueno_y_el_administrador_con_sesion(self):
        self.assertEqual(self.cliente.post("/api/v1/asistente/avisos/revisar").status_code, 401)
        self.assertEqual(self.pedir("POST", "/revisar", "t-vencido").status_code, 401)
        self.assertEqual(self.pedir("POST", "/revisar", "t-operador").status_code, 403)
        self.assertEqual(self.pedir("GET", "", "t-operador").status_code, 403)
