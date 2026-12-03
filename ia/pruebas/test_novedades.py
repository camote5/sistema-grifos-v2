"""
Novedades en el chat (docs/v2/backend.md 4.12 y 4.28): el asistente pide a la API de quien mira las novedades que aún
no vio y las deja en su chat con una plantilla fija, sin el modelo. La primera vez no vuelca el pasado, no duplica
con dos revisiones a la vez, no avanza si la API no responde y a quien hizo la acción no se la cuenta como no leída.
"""
import json
import os
import sqlite3
import tempfile
import threading
import unittest
from contextlib import closing
from datetime import datetime
from unittest.mock import patch

import httpx
from fastapi.testclient import TestClient

from asistente import app as servicio
from asistente import avisos, config, historial, modelo, novedades
from asistente.api_grifo import ClienteGrifo
from asistente.herramientas import LIMA
from pruebas.test_avisos import hallazgo

AHORA = datetime(2026, 11, 28, 9, 0, tzinfo=LIMA)

EJEMPLOS = [
    ("comprobante_rechazado", {"comprobante": "B003-00047075", "motivo": "El RUC del receptor no existe"},
     "Se rechazó el comprobante B003-00047075: SUNAT dice «El RUC del receptor no existe».", "alerta"),
    ("comprobante_rechazado", {"comprobante": "B003-00047075", "motivo": None},
     "Se rechazó el comprobante B003-00047075.", "alerta"),
    ("caja_con_faltante", {"operador": "Jorge Paucar", "turno": "Mañana", "diferencia": "-20.00"},
     "La caja de Jorge Paucar (turno Mañana) cerró con S/ 20.00 de menos.", "alerta"),
    ("caja_con_faltante", {"operador": "Jorge Paucar", "turno": "Mañana", "diferencia": "20.00"},
     "La caja de Jorge Paucar (turno Mañana) cerró con S/ 20.00 de más.", "alerta"),
    ("estacion_bloqueada", {"motivo": "Falla en el surtidor 2"},
     "La estación quedó bloqueada: Falla en el surtidor 2.", "alerta"),
    ("estacion_desbloqueada", {}, "La estación volvió a operar.", "tranquilo"),
    ("precio_cambiado", {"combustible": "Gasohol Regular", "anterior": "17.33", "nuevo": "17.50", "origen": None},
     "Gasohol Regular pasó de S/ 17.33 a S/ 17.50.", "tranquilo"),
    ("precio_cambiado", {"combustible": "Gasohol Regular", "anterior": None, "nuevo": "17.50", "origen": None},
     "Gasohol Regular ahora está a S/ 17.50.", "tranquilo"),
    ("tanque_sin_stock", {"tanque": "T-01", "combustible": "Diésel B5 S-50"},
     "El tanque T-01 (Diésel B5 S-50) se quedó sin stock según las ventas.", "alerta"),
    ("ingreso_pendiente", {"operador": "Walter Huamán", "terminal": "T2", "isla": "I-01"},
     "Walter Huamán pide ingresar en la terminal T2 y espera tu aprobación.", "tranquilo"),
    ("activacion_pendiente", {"equipo": "Tablet de la isla 2", "solicitud": 79},
     "El equipo «Tablet de la isla 2» pide activarse como terminal: asígnale su terminal y apruébalo.", "tranquilo"),
]


def novedad(numero, tipo="comprobante_rechazado", datos=None, autor=None, sede="N01", nombre="Sede Norte"):
    return {"numero": numero, "tipo": tipo, "sede": sede, "sedeNombre": nombre,
            "cuando": f"2026-11-28T08:{numero % 60:02d}:00-05:00", "autor": autor,
            "datos": datos if datos is not None else {"comprobante": f"B003-{numero:08d}", "motivo": None}}


class ConApi(unittest.TestCase):
    """Un historial temporal y una API simulada (sede o centro) que responde /auth/yo y /novedades."""

    def setUp(self):
        carpeta = tempfile.TemporaryDirectory()
        self.addCleanup(carpeta.cleanup)
        self.lista: list[dict] = []
        self.caida = False
        self.antes_de_responder = lambda peticion: None
        self.pedidos: list[httpx.Request] = []
        self.usuarios = {"t-manuel": {"rol": "ADMIN", "username": "Manuel"},
                         "t-rosa": {"rol": "ADMIN", "username": "rosa"},
                         "t-dueno": {"rol": "DUENO", "username": "dueno"},
                         "t-ana": {"rol": "DUENO", "username": "ana"},
                         "t-ana-sede": {"rol": "ADMIN", "username": "ana"},
                         "t-operador": {"rol": "OPERADOR", "username": "luis"}}

        def responder(peticion: httpx.Request) -> httpx.Response:
            self.pedidos.append(peticion)
            if peticion.url.path == "/api/v1/auth/yo":
                yo = self.usuarios.get(peticion.headers["Authorization"].removeprefix("Bearer "))
                return httpx.Response(200, json=yo) if yo else httpx.Response(401, json={"detail": "Sesión vencida"})
            if peticion.url.path == "/api/v1/novedades":
                if self.caida:
                    return httpx.Response(503, json={"detail": "sin servicio"})
                self.antes_de_responder(peticion)
                limite = int(peticion.url.params.get("limite", 50))
                despues = peticion.url.params.get("despuesDe")
                todas = sorted(self.lista, key=lambda n: n["numero"])
                elegidas = [n for n in todas if n["numero"] > int(despues)][:limite] if despues is not None \
                    else todas[-limite:]
                return httpx.Response(200, json={
                    "novedades": elegidas, "ultimo": todas[-1]["numero"] if todas else 0,
                    "total": len([n for n in todas if n["numero"] > int(despues or 0)])})
            return httpx.Response(404, json={"detail": "no simulado"})
        transporte = httpx.MockTransport(responder)
        original = ClienteGrifo.__init__
        for parche in (patch.object(config, "HISTORIAL", os.path.join(carpeta.name, "historial.db")),
                       patch.object(config, "SEDES", {}),
                       patch.object(ClienteGrifo, "__init__", lambda s, token, base=None, transporte_=None:
                                    original(s, token, base or "http://api", transporte))):
            parche.start()
            self.addCleanup(parche.stop)
        self.cliente = TestClient(servicio.app)

    def revisar(self, token="t-manuel"):
        return self.cliente.post("/api/v1/asistente/novedades/revisar", headers={"Authorization": f"Bearer {token}"})

    def empezar(self, token="t-manuel", desde=0):
        """La primera revisión: deja el punto de partida en «desde»."""
        self.lista = [novedad(n) for n in range(1, desde + 1)]
        self.assertEqual(self.revisar(token).json()["nuevos"], [])

    def textos(self, respuesta):
        return [n["respuesta"]["respuesta"] for n in respuesta.json()["nuevos"]]

    def turnos(self, de="ADMIN:manuel"):
        with closing(sqlite3.connect(config.HISTORIAL)) as conexion:
            return [(pregunta, json.loads(respuesta)) for pregunta, respuesta in conexion.execute(
                "SELECT pregunta, respuesta FROM turno WHERE quien = ? ORDER BY id", (de,))]


class TextoTests(unittest.TestCase):

    def test_cada_tipo_sale_con_su_texto_exacto_y_su_gesto(self):
        for tipo, datos, texto, gesto in EJEMPLOS:
            with self.subTest(tipo=tipo, datos=datos):
                self.assertEqual(novedades.texto(novedad(1, tipo, datos), "ADMIN"), texto)
                self.assertEqual(novedades.gesto(tipo), gesto)

    def test_al_dueno_se_le_dice_la_sede(self):
        esperado = {
            "Se rechazó el comprobante B003-00047075 en Sede Norte: SUNAT dice «El RUC del receptor no existe».",
            "Se rechazó el comprobante B003-00047075 en Sede Norte.",
            "La caja de Jorge Paucar (turno Mañana) cerró con S/ 20.00 de menos en Sede Norte.",
            "La estación quedó bloqueada en Sede Norte: Falla en el surtidor 2.",
            "La estación volvió a operar en Sede Norte.",
            "Gasohol Regular pasó de S/ 17.33 a S/ 17.50 en Sede Norte.",
            "El tanque T-01 (Diésel B5 S-50) se quedó sin stock según las ventas en Sede Norte."}
        dichos = {novedades.texto(novedad(1, tipo, datos), "DUENO") for tipo, datos, _, _ in EJEMPLOS}
        self.assertTrue(esperado <= dichos, esperado - dichos)
        # sin nombre de la sede, su código; sin ninguno de los dos, nada
        self.assertEqual(novedades.texto(novedad(1, "estacion_desbloqueada", {}, nombre=None), "DUENO"),
                         "La estación volvió a operar en N01.")
        self.assertEqual(novedades.texto(novedad(1, "estacion_desbloqueada", {}, sede=None, nombre=None), "DUENO"),
                         "La estación volvió a operar.")


class RevisarTests(ConApi):

    def test_la_primera_vez_no_recibe_el_pasado(self):
        self.lista = [novedad(n) for n in range(1, 8)]
        r = self.revisar()
        self.assertEqual((r.status_code, r.json()), (200, {"nuevos": [], "sinLeer": 0}))
        self.assertEqual(novedades.visto("ADMIN:manuel"), 7)
        self.assertEqual(self.pedidos[-1].url.params.get("limite"), "1")
        self.assertNotIn("despuesDe", self.pedidos[-1].url.params)
        self.assertEqual(self.turnos(), [])

    def test_recibe_solo_las_posteriores_a_lo_ya_visto(self):
        self.empezar(desde=3)
        self.lista += [novedad(4), novedad(5)]
        r = self.revisar()
        self.assertEqual(self.pedidos[-1].url.params.get("despuesDe"), "3")
        self.assertEqual(self.textos(r), ["Se rechazó el comprobante B003-00000004.",
                                          "Se rechazó el comprobante B003-00000005."])
        self.assertEqual(r.json()["sinLeer"], 2)
        turno = r.json()["nuevos"][0]
        self.assertEqual(turno["pregunta"], "")
        self.assertEqual({k: turno["respuesta"][k] for k in ("aviso", "novedad", "gesto", "propio", "generadoEn",
                                                             "sede", "sedeNombre", "origen")},
                         {"aviso": True, "novedad": "comprobante_rechazado", "gesto": "alerta", "propio": False,
                          "generadoEn": "2026-11-28T08:04:00-05:00", "sede": "N01", "sedeNombre": "Sede Norte",
                          "origen": "plantilla"})
        self.assertEqual(novedades.visto("ADMIN:manuel"), 5)
        self.assertEqual(turno["respuesta"]["destino"], "comprobantes")   # a un clic de la sección (4.28)
        self.assertEqual(self.turnos()[0][1]["destino"], "comprobantes")  # y queda guardado
        # lo guardado es lo mismo que se devolvió, con sus campos nuevos
        self.assertEqual([t[1]["novedad"] for t in self.turnos()], ["comprobante_rechazado"] * 2)
        self.assertEqual(self.revisar().json()["nuevos"], [])
        self.assertEqual(self.turnos("ADMIN:rosa"), [])

    def test_cada_tipo_de_novedad_lleva_a_su_seccion_del_panel(self):
        self.assertEqual({tipo: novedades.destino(tipo) for tipo in novedades.PLANTILLAS},
                         {"comprobante_rechazado": "comprobantes", "caja_con_faltante": "cajas",
                          "estacion_bloqueada": "estaciones", "estacion_desbloqueada": "estaciones",
                          "precio_cambiado": "combustibles", "tanque_sin_stock": "tanques",
                          "ingreso_pendiente": "solicitudes", "activacion_pendiente": "solicitudes"})
        self.assertIsNone(novedades.destino("resumen"))

    def test_dos_revisiones_a_la_vez_no_duplican(self):
        self.empezar(desde=2)
        self.lista += [novedad(n) for n in range(3, 9)]
        juntas = threading.Barrier(2, timeout=5)
        # las dos piden a la API antes de que ninguna escriba
        self.antes_de_responder = lambda peticion: juntas.wait() if "despuesDe" in peticion.url.params else None
        resultados = []

        def una():
            cliente = ClienteGrifo("t-manuel")
            try:
                resultados.append(novedades.revisar("ADMIN:manuel", "ADMIN", "manuel", cliente))
            finally:
                cliente.cerrar()
        hilos = [threading.Thread(target=una) for _ in range(2)]
        for hilo in hilos:
            hilo.start()
        for hilo in hilos:
            hilo.join()
        self.assertEqual(sorted(len(r["nuevos"]) for r in resultados), [0, 6])
        textos = [t[1]["respuesta"] for t in self.turnos()]
        self.assertEqual(textos, [f"Se rechazó el comprobante B003-{n:08d}." for n in range(3, 9)])
        self.assertEqual(novedades.visto("ADMIN:manuel"), 8)

    def test_con_35_pendientes_escribe_19_y_un_resumen_y_avanza_al_final(self):
        self.empezar(desde=0)
        self.lista = [novedad(n) for n in range(1, 36)]
        textos = self.textos(self.revisar())
        self.assertEqual(len(textos), 20)
        self.assertEqual(textos[0], "Y 16 novedades más mientras no mirabas.")
        self.assertEqual(textos[1:], [f"Se rechazó el comprobante B003-{n:08d}." for n in range(17, 36)])
        self.assertEqual(novedades.visto("ADMIN:manuel"), 35)
        resumen = self.turnos()[0][1]
        self.assertEqual((resumen["novedad"], resumen["gesto"], resumen["propio"], resumen["aviso"]),
                         ("resumen", "alerta", False, True))
        self.assertNotIn("destino", resumen)   # junta tipos distintos: no lleva a una sola sección

    def test_con_mas_de_100_pendientes_escribe_las_ultimas(self):
        self.empezar(desde=0)
        self.lista = [novedad(n) for n in range(1, 151)]
        textos = self.textos(self.revisar())
        self.assertEqual(textos[0], "Y 131 novedades más mientras no mirabas.")
        self.assertEqual(textos[1:], [f"Se rechazó el comprobante B003-{n:08d}." for n in range(132, 151)])
        self.assertEqual(novedades.visto("ADMIN:manuel"), 150)

    def test_si_la_api_no_responde_no_avanza_ni_falla(self):
        self.empezar(desde=4)
        self.lista += [novedad(5)]
        self.assertEqual(self.revisar().json()["sinLeer"], 1)
        self.lista += [novedad(6)]
        self.caida = True
        r = self.revisar()
        # ya se sabe quién mira: 200 sin mensajes nuevos y su contador de verdad, no un cero
        self.assertEqual((r.status_code, r.json()), (200, {"nuevos": [], "sinLeer": 1}))
        self.assertEqual(novedades.visto("ADMIN:manuel"), 5)
        self.caida = False
        self.assertEqual(self.textos(self.revisar()), ["Se rechazó el comprobante B003-00000006."])

    def test_si_no_se_puede_identificar_a_quien_mira_responde_como_los_avisos(self):
        self.empezar(desde=4)
        self.lista += [novedad(5)]

        def ambas():
            return [self.cliente.post(f"/api/v1/asistente/{ruta}/revisar", headers={"Authorization": "Bearer t-manuel"})
                    for ruta in ("novedades", "avisos")]
        with patch.object(httpx.MockTransport, "handle_request", side_effect=httpx.ConnectError("sin red")):
            novedad_, aviso = ambas()
        self.assertEqual((novedad_.status_code, novedad_.json()), (aviso.status_code, aviso.json()))
        self.assertEqual(novedad_.status_code, 503)
        with patch.object(httpx.MockTransport, "handle_request", return_value=httpx.Response(401, json={"detail": "Sesión vencida"})):
            novedad_, aviso = ambas()
        self.assertEqual((novedad_.status_code, novedad_.json()), (aviso.status_code, aviso.json()))
        self.assertEqual(novedad_.status_code, 401)
        self.assertEqual(novedades.visto("ADMIN:manuel"), 4)

    def test_una_novedad_que_no_se_puede_contar_se_salta_sin_trabar_las_siguientes(self):
        self.empezar(desde=0)
        self.lista = [novedad(1, "tipo_que_no_existe", {}), novedad(2, "caja_con_faltante", {"operador": "Ana"}),
                      novedad(3)]
        self.assertEqual(self.textos(self.revisar()), ["Se rechazó el comprobante B003-00000003."])
        self.assertEqual(novedades.visto("ADMIN:manuel"), 3)

    def test_la_accion_propia_no_cuenta_como_no_leida(self):
        self.empezar(desde=0)
        caja = {"operador": "Jorge Paucar", "turno": "Mañana", "diferencia": "-20.00"}
        self.lista = [novedad(1, "caja_con_faltante", caja, autor="manuel"), novedad(2)]
        r = self.revisar().json()
        self.assertEqual([n["respuesta"]["propio"] for n in r["nuevos"]], [True, False])
        self.assertEqual(r["sinLeer"], 1)
        self.assertEqual(avisos.sin_leer("ADMIN:manuel"), 1)
        self.assertEqual(len(self.turnos()), 2)   # la propia queda en el chat
        self.empezar("t-rosa", desde=0)
        self.lista = [novedad(1, "caja_con_faltante", caja, autor="manuel"), novedad(2)]
        self.assertEqual(self.revisar("t-rosa").json()["sinLeer"], 2)

    def test_el_precio_fijado_a_mano_es_propio_para_el_dueno_y_el_automatico_no(self):
        for parche in (patch.object(config, "SEDES", {"N01": "http://n01"}),
                       patch.object(config, "CENTRO_URL", "http://centro")):
            parche.start()
            self.addCleanup(parche.stop)
        self.empezar("t-dueno", desde=0)
        precio = {"combustible": "Gasohol Regular", "anterior": "17.33", "nuevo": "17.50"}
        self.lista = [novedad(1, "precio_cambiado", precio | {"origen": "MANUAL"}),
                      novedad(2, "precio_cambiado", precio | {"origen": "AUTOMATICO"}),
                      novedad(3, "precio_cambiado", precio | {"origen": None})]
        r = self.revisar("t-dueno").json()
        self.assertEqual([n["respuesta"]["propio"] for n in r["nuevos"]], [True, False, False])
        self.assertEqual(r["sinLeer"], 2)
        self.assertEqual(r["nuevos"][0]["respuesta"]["respuesta"], "Gasohol Regular pasó de S/ 17.33 a S/ 17.50 en Sede Norte.")
        self.assertEqual({p.url.host for p in self.pedidos if p.url.path == "/api/v1/novedades"}, {"centro"})
        # para el administrador, un precio fijado a mano en ms-precios no es suyo
        self.assertFalse(novedades._propio(novedad(1, "precio_cambiado", precio | {"origen": "MANUAL"}), "ADMIN", "manuel"))

    def por_el_centro(self):
        for parche in (patch.object(config, "SEDES", {"N01": "http://n01"}),
                       patch.object(config, "CENTRO_URL", "http://centro")):
            parche.start()
            self.addCleanup(parche.stop)

    def test_el_bloqueo_que_ordeno_el_dueno_desde_el_centro_es_propio_para_el(self):
        self.por_el_centro()
        self.empezar("t-ana", desde=0)
        self.lista = [novedad(1, "estacion_bloqueada", {"motivo": "Orden del dueño"}, autor="ana@centro")]
        r = self.revisar("t-ana").json()
        self.assertEqual([n["respuesta"]["propio"] for n in r["nuevos"]], [True])
        self.assertEqual(r["sinLeer"], 0)
        # el nombre espejo se corta a 33 letras antes del sufijo
        largo = "a" * 40
        self.assertTrue(novedades._propio(novedad(2, "estacion_bloqueada", {}, autor="a" * 33 + "@centro"), "DUENO", largo))

    def test_el_dueno_no_toma_por_propias_las_acciones_de_un_administrador_con_su_mismo_nombre(self):
        self.por_el_centro()
        self.empezar("t-ana", desde=0)
        caja = {"operador": "Jorge Paucar", "turno": "Mañana", "diferencia": "-20.00"}
        self.lista = [novedad(1, "caja_con_faltante", caja, autor="ana")]
        r = self.revisar("t-ana").json()
        self.assertEqual([n["respuesta"]["propio"] for n in r["nuevos"]], [False])
        self.assertEqual(r["sinLeer"], 1)

    def test_un_administrador_con_el_mismo_nombre_no_es_el_dueno(self):
        self.empezar("t-ana-sede", desde=0)
        self.lista = [novedad(1, "estacion_bloqueada", {"motivo": "Orden del dueño"}, autor="ana@centro")]
        r = self.revisar("t-ana-sede").json()
        self.assertEqual([n["respuesta"]["propio"] for n in r["nuevos"]], [False])
        self.assertEqual(r["sinLeer"], 1)

    def test_si_los_numeros_vuelven_a_empezar_se_parte_del_ultimo(self):
        self.empezar(desde=5)
        self.lista = [novedad(1), novedad(2)]   # una base restaurada: el último es 2
        self.assertEqual(self.revisar().json()["nuevos"], [])
        self.assertEqual(novedades.visto("ADMIN:manuel"), 2)
        self.lista.append(novedad(3))
        self.assertEqual(self.textos(self.revisar()), ["Se rechazó el comprobante B003-00000003."])

    def test_las_novedades_no_expulsan_la_conversacion(self):
        self.empezar(desde=0)
        with patch.object(historial, "MAXIMO", 10):
            for i in range(10):
                historial.guardar("ADMIN:manuel", f"pregunta {i}", {"respuesta": "ok"})
            for vuelta in range(13):   # 13 revisiones de 20: 260 novedades
                self.lista = [novedad(n) for n in range(1, 20 * (vuelta + 1) + 1)]
                self.assertEqual(len(self.revisar().json()["nuevos"]), 20)
            historial.guardar("ADMIN:manuel", "pregunta 10", {"respuesta": "ok"})
        turnos = self.turnos()
        self.assertEqual(len([t for t in turnos if t[1].get("novedad")]), 200)
        self.assertEqual([t[0] for t in turnos if t[0]], [f"pregunta {i}" for i in range(1, 11)])
        self.assertEqual(turnos[-2][1]["respuesta"], "Se rechazó el comprobante B003-00000260.")

    def test_ninguna_plantilla_llama_al_modelo(self):
        self.empezar(desde=0)
        self.lista = [novedad(i + 1, tipo, datos) for i, (tipo, datos, _, _) in enumerate(EJEMPLOS)]
        prohibido = AssertionError("las novedades no pasan por el modelo")
        with patch.object(modelo, "redactar", side_effect=prohibido) as redactar, \
                patch.object(modelo, "avisar", side_effect=prohibido) as avisar, \
                patch.object(modelo, "conversar", side_effect=prohibido) as conversar, \
                patch.object(modelo, "elegir", side_effect=prohibido) as elegir, \
                patch.object(modelo, "_chat", side_effect=prohibido) as chat:
            self.assertEqual(self.textos(self.revisar()), [texto for _, _, texto, _ in EJEMPLOS])
        for simulado in (redactar, avisar, conversar, elegir, chat):
            simulado.assert_not_called()

    def test_los_avisos_existentes_llevan_gesto(self):
        cliente = ClienteGrifo("t-manuel")
        self.addCleanup(cliente.cerrar)
        with patch.object(avisos, "hallazgos", return_value=[hallazgo(sujeto=7),
                                                             hallazgo("caja_impecable_operador", 8, "Ana", gravedad=0)]):
            nuevos = avisos.revisar("ADMIN:manuel", cliente, lambda aviso: None, AHORA)
        self.assertEqual([n["respuesta"]["gesto"] for n in nuevos], ["alerta", "contento"])
        self.assertEqual([t[1]["gesto"] for t in self.turnos()], ["alerta", "contento"])

    def test_un_operador_recibe_403(self):
        self.assertEqual(self.revisar("t-operador").status_code, 403)
        self.assertEqual(self.revisar("t-vencido").status_code, 401)
        self.assertEqual(self.cliente.post("/api/v1/asistente/novedades/revisar").status_code, 401)

    def test_sin_historial_configurado_no_hace_nada(self):
        with patch.object(config, "HISTORIAL", ""):
            r = self.revisar()
        self.assertEqual((r.status_code, r.json()), (200, {"nuevos": [], "sinLeer": 0}))
        self.assertFalse([p for p in self.pedidos if p.url.path == "/api/v1/novedades"])


if __name__ == "__main__":
    unittest.main()
