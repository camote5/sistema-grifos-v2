"""
Comparar las ventas de las sedes por mes (docs/v2/backend.md 4.22): solo el dueño y solo en el asistente del centro.
Los datos salen de GET /api/v1/reportes/meses de ms-central (aquí simulado): el total, las ventas y el ticket de cada
sede en el rango los da la API; el código solo ordena, resta y saca porcentajes entre dos cifras de la API.
"""
import unittest
from datetime import date
from decimal import Decimal
from unittest.mock import patch

import httpx
from fastapi.testclient import TestClient

from asistente import app as servicio
from asistente import config, herramientas, modelo, sedes, seguimiento
from asistente.api_grifo import ClienteGrifo, ErrorApi
from asistente.herramientas import texto_de
from asistente.verificacion import no_respaldados
from pruebas import test_estructura

HOY = date(2026, 12, 4)
NOMBRES = {"E01": "Estación principal", "E02": "Sede Norte", "E03": "Sede Sur"}
IDS = {"E01": 1, "E02": 2, "E03": 3}
# Lo vendido por mes; E03 no vendió nada. Diciembre de 2026 va en curso.
VENDIDO = {
    "E01": {"2026-06": "10000", "2026-07": "12000", "2026-08": "11000", "2026-09": "15000", "2026-10": "14000",
            "2026-11": "16000.50", "2026-12": "3000"},
    "E02": {"2026-06": "8000", "2026-07": "7000", "2026-08": "9000", "2026-09": "8500", "2026-10": "9500",
            "2026-11": "9000", "2026-12": "1000"},
}
# Lo que la API da ya calculado para el rango: el asistente no lo suma.
TOTALES = {"E01": ("81000.50", 700, "115.72"), "E02": ("52000.00", 520, "100.00"), "E03": ("0", 0, "0")}
CENTRO = "http://centro.prueba"


def _meses(desde: str, hasta: str) -> list[str]:
    a, m = int(desde[:4]), int(desde[5:])
    lista = []
    while f"{a}-{m:02d}" <= hasta:
        lista.append(f"{a}-{m:02d}")
        a, m = (a + 1, 1) if m == 12 else (a, m + 1)
    return lista


class Centro:
    """ms-central simulado: lo que responde GET /reportes/meses y lo que se le pidió."""

    def __init__(self, estado=200, totales=TOTALES, vendido=VENDIDO):
        self.estado, self.totales, self.vendido = estado, totales, vendido
        self.pedidos: list[tuple[str, str, dict]] = []

    def transporte(self) -> httpx.MockTransport:
        def responder(peticion: httpx.Request) -> httpx.Response:
            ruta, params = peticion.url.path, dict(peticion.url.params)
            self.pedidos.append((peticion.url.host, ruta, params))
            if ruta == "/api/v1/auth/yo":
                return httpx.Response(200, json={"rol": "DUENO", "nombre": "Ana Torres", "username": "ana"})
            if ruta == "/api/v1/sedes":
                return httpx.Response(200, json=[{"id": IDS[c], "codigo": c, "nombre": n, "activa": True}
                                                 for c, n in NOMBRES.items()])
            if ruta == "/api/v1/reportes/meses":
                assert peticion.url.host == "centro.prueba", peticion.url
                if self.estado != 200:
                    return httpx.Response(self.estado, json={"detail": "no"})
                codigos = [params["sede"]] if "sede" in params else list(NOMBRES)
                meses = _meses(params["desde"], params["hasta"])
                return httpx.Response(200, json={
                    "desde": params["desde"], "hasta": params["hasta"],
                    "sedes": [{"id": IDS[c], "codigo": c, "nombre": NOMBRES[c]} for c in codigos],
                    "meses": [{"mes": m, "sedeId": IDS[c], "sedeCodigo": c, "ventas": 10,
                               "total": float(self.vendido.get(c, {}).get(m, 0)), "ticketPromedio": 1,
                               "volumenes": [{"unidad": "GAL", "cantidad": 1}]} for m in meses for c in codigos],
                    "totalesPorSede": [{"sedeId": IDS[c], "sedeCodigo": c, "ventas": self.totales[c][1],
                                        "total": float(self.totales[c][0]), "ticketPromedio": float(self.totales[c][2])}
                                       for c in codigos]})
            return httpx.Response(404, json={"detail": "no simulado"})
        return httpx.MockTransport(responder)


def en_el_centro():
    return (patch.object(config, "SEDES", {c: f"http://{c.lower()}.prueba" for c in NOMBRES}),
            patch.object(config, "CENTRO_URL", CENTRO))


class ConCentro(unittest.TestCase):

    def setUp(self):
        for parche in en_el_centro():
            parche.start()
            self.addCleanup(parche.stop)

    def comparar(self, pregunta="compara las sedes", nombradas=None, centro=None, hoy=HOY):
        self.centro = centro or Centro()
        cliente = ClienteGrifo("t", "http://e01.prueba", self.centro.transporte())
        return herramientas.comparar_sedes(cliente, pregunta, nombradas, NOMBRES, hoy)

    def pedido(self) -> dict:
        return next(p for _, ruta, p in self.centro.pedidos if ruta == "/api/v1/reportes/meses")


class CompararTests(ConCentro):
    comprobar = test_estructura.CadaConsultaTests.comprobar

    def test_ranking_por_total_de_la_api_con_ventas_y_ticket(self):
        r = self.comparar()
        self.assertEqual([f["sede"] for f in r.hechos["ranking"]],
                         ["Estación principal (E01)", "Sede Norte (E02)", "Sede Sur (E03)"])
        self.assertEqual(r.hechos["ranking"][0], {"puesto": 1, "sede": "Estación principal (E01)",
                                                  "total": "S/ 81,000.50", "ventas": 700,
                                                  "ticket_promedio": "S/ 115.72"})
        self.assertEqual(r.bloques[0]["titulo"], "Ranking del periodo")
        self.assertIn("1. Estación principal (E01): S/ 81,000.50 en 700 ventas, ticket promedio S/ 115.72",
                      r.bloques[0]["grupos"][1]["renglones"])
        self.assertTrue(r.solo_plantilla)   # siempre la plantilla: la verificación no distingue de qué sede es cada cifra

    def test_la_que_mas_y_la_que_menos_con_la_diferencia_en_soles_y_en_porcentaje(self):
        r = self.comparar("compara E01 y E02", ["E01", "E02"])
        self.assertEqual((r.hechos["mas_vendio"], r.hechos["menos_vendio"]),
                         ("Estación principal (E01)", "Sede Norte (E02)"))
        # 81,000.50 − 52,000.00 = 29,000.50; sobre 52,000.00 es 55.77 %
        self.assertEqual(r.hechos["diferencia_entre_la_que_mas_y_la_que_menos"], "S/ 29,000.50")
        self.assertEqual(r.hechos["porcentaje_mas_que_la_que_menos"], "55.77 %")
        self.assertIn("Diferencia: S/ 29,000.50 (55.77 % más)", r.bloques[0]["grupos"][2]["renglones"])
        self.assertNotIn("Sede Sur", r.plantilla)
        self.assertNotIn("sede", self.pedido())   # dos sedes: se piden todas y se filtran

    def test_mejor_y_peor_mes_sin_contar_el_mes_en_curso(self):
        r = self.comparar()
        por_sede = {f["sede"]: f for f in r.hechos["por_sede"]}
        e01 = por_sede["Estación principal (E01)"]
        self.assertEqual((e01["mejor_mes"], e01["total_del_mejor_mes"], e01["peor_mes"], e01["total_del_peor_mes"]),
                         ("noviembre de 2026", "S/ 16,000.50", "agosto de 2026", "S/ 11,000.00"))
        e02 = por_sede["Sede Norte (E02)"]
        self.assertEqual((e02["mejor_mes"], e02["peor_mes"]), ("octubre de 2026", "julio de 2026"))
        bloque = r.bloques[1]
        self.assertEqual(bloque["titulo"], "Por sede")
        self.assertEqual(bloque["grupos"][0], {"titulo": "Estación principal (E01)", "renglones": [
            "Mejor mes: noviembre de 2026 con S/ 16,000.50", "Peor mes: agosto de 2026 con S/ 11,000.00"]})
        self.assertEqual(bloque["nota"], "Sin contar diciembre de 2026, que va en curso.")

    def test_el_ultimo_mes_completo_frente_al_anterior_sube_y_baja(self):
        r = self.comparar()
        self.assertEqual((r.hechos["ultimo_mes_completo"], r.hechos["mes_anterior"]),
                         ("noviembre de 2026", "octubre de 2026"))
        cambios = {f["sede"]: f["cambio"] for f in r.hechos["ultimo_mes_frente_al_anterior"]}
        self.assertEqual(cambios["Estación principal (E01)"], "subió S/ 2,000.50 (14.29 %)")
        self.assertEqual(cambios["Sede Norte (E02)"], "bajó S/ 500.00 (5.26 %)")
        self.assertEqual(cambios["Sede Sur (E03)"], "igual")
        bloque = r.bloques[2]
        self.assertEqual(bloque["titulo"], "Último mes frente al anterior")
        self.assertEqual(bloque["grupos"][0]["renglones"], ["Noviembre de 2026 frente a octubre de 2026"])
        self.assertIn("Sede Norte (E02): bajó S/ 500.00 (5.26 %), de S/ 9,500.00 a S/ 9,000.00",
                      bloque["grupos"][1]["renglones"])

    def test_una_sede_sin_ventas_sale_con_ceros_y_sin_porcentaje_inventado(self):
        r = self.comparar()
        self.assertEqual(r.hechos["ranking"][-1]["total"], "S/ 0.00")
        self.assertIn({"sede": "Sede Sur (E03)", "sin_ventas": True}, r.hechos["por_sede"])
        self.assertIsNone(r.hechos["porcentaje_mas_que_la_que_menos"])   # contra cero no hay porcentaje
        self.assertIn("Diferencia: S/ 81,000.50 (la que menos vendió no tuvo ventas)", r.bloques[0]["grupos"][2]["renglones"])
        # de cero a algo: sube, sin porcentaje
        vendido = VENDIDO | {"E03": {"2026-11": "500"}}
        r = self.comparar(centro=Centro(vendido=vendido))
        cambios = {f["sede"]: f["cambio"] for f in r.hechos["ultimo_mes_frente_al_anterior"]}
        self.assertEqual(cambios["Sede Sur (E03)"], "subió S/ 500.00 (el mes anterior no tuvo ventas)")
        self.comprobar(r)

    def test_ninguna_sede_vendio(self):
        ceros = {c: ("0", 0, "0") for c in NOMBRES}
        r = self.comparar(centro=Centro(totales=ceros, vendido={}))
        self.assertEqual(r.hechos["diferencia_entre_la_que_mas_y_la_que_menos"], "S/ 0.00")
        self.assertIn("Diferencia: S/ 0.00 (vendieron lo mismo)", r.bloques[0]["grupos"][2]["renglones"])
        self.comprobar(r)

    def test_una_sede_nombrada_se_pide_con_sede(self):
        r = self.comparar("ventas de los últimos meses de E02", ["E02"])
        self.assertEqual(self.pedido()["sede"], "E02")
        self.assertEqual([f["sede"] for f in r.hechos["ranking"]], ["Sede Norte (E02)"])
        self.assertNotIn("mas_vendio", r.hechos)   # con una sola no hay «la que más y la que menos»
        self.comprobar(r)

    def test_toda_cifra_de_la_plantilla_y_de_los_bloques_esta_en_los_hechos(self):
        for pregunta, nombradas in (("compara las sedes", None), ("compara E01 y E02 en los últimos 3 meses",
                                                                   ["E01", "E02"]), ("¿qué sede vendió más este año?", None),
                                    ("ranking de sedes del año pasado", None), ("este mes", None)):
            r = self.comparar(pregunta, nombradas)
            self.comprobar(r)
            self.assertEqual(no_respaldados(r.plantilla, r.hechos), set(), r.plantilla)
            self.assertEqual(no_respaldados(texto_de(r.bloques), r.hechos), set())

    def test_ejemplo_de_plantilla(self):
        r = self.comparar("compara E01 y E02 en los últimos 4 meses", ["E01", "E02"])
        self.assertEqual(r.plantilla,
                         "Ventas por sede. De septiembre de 2026 a diciembre de 2026: 4 meses (diciembre de 2026 va en "
                         "curso). Ranking: 1. Estación principal (E01): S/ 81,000.50 en 700 ventas, ticket promedio "
                         "S/ 115.72; 2. Sede Norte (E02): S/ 52,000.00 en 520 ventas, ticket promedio S/ 100.00. Más "
                         "vendió: Estación principal (E01). Menos vendió: Sede Norte (E02). Diferencia: S/ 29,000.50 "
                         "(55.77 % más). Mejor y peor mes (sin contar diciembre de 2026, que va en curso): Estación "
                         "principal (E01): mejor mes: noviembre de 2026 con S/ 16,000.50, peor mes: octubre de 2026 con "
                         "S/ 14,000.00; Sede Norte (E02): mejor mes: octubre de 2026 con S/ 9,500.00, peor mes: "
                         "septiembre de 2026 con S/ 8,500.00. Noviembre de 2026 frente a octubre de 2026: Estación "
                         "principal (E01): subió S/ 2,000.50 (14.29 %), de S/ 14,000.00 a S/ 16,000.50; Sede Norte "
                         "(E02): bajó S/ 500.00 (5.26 %), de S/ 9,500.00 a S/ 9,000.00.")

    def test_la_ruta_del_centro_recibe_desde_y_hasta(self):
        casos = {"compara las sedes": ("2026-07", "2026-12"),           # 6 meses contando el actual, como la app
                 "¿qué sede vendió más este año?": ("2026-01", "2026-12"),
                 "compara E01 y E02 en los últimos 3 meses": ("2026-10", "2026-12"),
                 "ranking de sedes de los últimos doce meses": ("2026-01", "2026-12"),
                 "ranking de sedes del año pasado": ("2025-01", "2025-12"),
                 "¿qué sede vendió más el mes pasado?": ("2026-11", "2026-11"),
                 "compara las sedes este mes": ("2026-12", "2026-12"),
                 "compara las sedes en los últimos 40 meses": ("2025-01", "2026-12")}   # nunca más de 24
        for pregunta, (desde, hasta) in casos.items():
            self.comparar(pregunta)
            self.assertEqual((self.pedido()["desde"], self.pedido()["hasta"]), (desde, hasta), pregunta)
            self.assertEqual([h for h, ruta, _ in self.centro.pedidos if ruta == "/api/v1/reportes/meses"],
                             ["centro.prueba"])   # siempre al centro, aunque el cliente apunte a una sede

    def test_el_rango_por_defecto_cruza_el_cambio_de_anio(self):
        self.assertEqual(herramientas.rango_de_meses("compara las sedes", date(2026, 2, 10)),
                         (date(2025, 9, 1), date(2026, 2, 1)))
        self.assertEqual(herramientas.rango_de_meses("últimos 3 meses", date(2026, 1, 31)),
                         (date(2025, 11, 1), date(2026, 1, 1)))

    def test_el_anio_pasado_compara_diciembre_con_noviembre(self):
        r = self.comparar("ranking de sedes del año pasado")
        self.assertEqual((r.hechos["ultimo_mes_completo"], r.hechos["mes_anterior"], r.hechos["mes_en_curso"]),
                         ("diciembre de 2025", "noviembre de 2025", None))

    def test_con_un_solo_mes_no_hay_ultimo_frente_al_anterior(self):
        r = self.comparar("¿qué sede vendió más el mes pasado?")
        self.assertNotIn("ultimo_mes_frente_al_anterior", r.hechos)
        self.assertEqual([b["titulo"] for b in r.bloques], ["Ranking del periodo", "Por sede"])
        self.assertIn("Un solo mes: noviembre de 2026 con S/ 16,000.50", r.bloques[1]["grupos"][0]["renglones"])


class RutaQueAunNoExisteTests(ConCentro):

    def test_un_404_403_o_500_del_centro_es_un_mensaje_claro(self):
        for estado in (404, 403, 405, 500, 503):
            r = self.comparar(centro=Centro(estado=estado))
            self.assertEqual(r.plantilla, herramientas.NO_DISPONIBLE_COMPARACION, estado)
            self.assertTrue(r.solo_plantilla)

    def test_una_respuesta_con_otra_forma_es_el_mismo_mensaje_y_no_un_500(self):
        for raro in ({"sedes": []}, {"sedes": [], "meses": [], "totalesPorSede": [{"sedeId": 1}]}, [], "texto",
                     {"sedes": [], "meses": [], "totalesPorSede": [{"sedeId": 1, "sedeCodigo": "E01", "ventas": 1,
                                                                   "total": None, "ticketPromedio": 1}]}):
            with patch.object(ClienteGrifo, "get", lambda s, ruta, **p: raro):
                r = self.comparar()
            self.assertEqual(r.plantilla, herramientas.NO_DISPONIBLE_COMPARACION, raro)
        # un ticket nulo de una sede sin ventas no tumba la respuesta
        with patch.object(ClienteGrifo, "get", lambda s, ruta, **p: {"sedes": [], "meses": [], "totalesPorSede": [
                {"sedeId": 3, "sedeCodigo": "E03", "ventas": 0, "total": 0, "ticketPromedio": None}]}):
            self.assertEqual(self.comparar().hechos["ranking"][0]["ticket_promedio"], "S/ 0.00")

    def test_un_401_se_propaga(self):
        with self.assertRaises(ErrorApi):
            self.comparar(centro=Centro(estado=401))


class EleccionTests(unittest.TestCase):

    def test_en_el_centro_el_dueno_la_elige_por_palabras(self):
        # «compara con el mes pasado», de una sola sede, elige lo mismo que fuera del centro (no es comparar sedes)
        fuera = modelo.elegir_por_palabras("compara con el mes pasado", "DUENO")["herramienta"]
        with en_el_centro()[0], en_el_centro()[1]:
            self.assertEqual(modelo.elegir_por_palabras("compara con el mes pasado", "DUENO")["herramienta"], fuera)
            for pregunta in ("compara las ventas de los últimos meses de todas las sedes", "¿qué sede vendió más este año?",
                             "compara E01 y E02 en los últimos 3 meses", "comparar ventas de E01 y E02",
                             "ranking de sedes", "¿cuál sede vendió menos?", "ventas de cada sede mes a mes"):
                e = modelo.elegir_por_palabras(pregunta, "DUENO")
                self.assertEqual((e["herramienta"], e["periodo"]), ("comparar_sedes", "hoy"), pregunta)
            for pregunta, consulta in (("ventas de hoy", "ventas"), ("compara las ventas con el mes pasado", "ventas"),
                                       ("¿cuánto se vendió este mes comparado con el anterior?", "ventas"),
                                       ("¿cuándo se acaba el diésel?", "quiebre_de_stock")):
                self.assertEqual(modelo.elegir_por_palabras(pregunta, "DUENO")["herramienta"], consulta, pregunta)
            # comparar las sedes en otro tema sigue con la consulta de ese tema
            for pregunta, consulta in (("compara los precios de las sedes", "precios"),
                                       ("¿qué sede tiene más merma?", "merma"), ("¿qué sede tiene menos stock?", "tanques"),
                                       ("¿qué sede tiene la caja que más descuadra?", "cajas")):
                self.assertEqual(modelo.elegir_por_palabras(pregunta, "DUENO")["herramienta"], consulta, pregunta)
            # «ranking» sin hablar de sedes no es comparar sedes
            self.assertNotEqual(modelo.elegir_por_palabras("ranking de operadores", "DUENO")["herramienta"],
                                "comparar_sedes")

    def test_fuera_del_centro_no_existe(self):
        self.assertNotIn("comparar_sedes", herramientas.herramientas_de("DUENO"))
        self.assertNotIn("comparar_sedes", modelo.esquema_de_eleccion("DUENO")["properties"]["herramienta"]["enum"])
        self.assertNotEqual(modelo.elegir_por_palabras("compara las ventas de todas las sedes", "DUENO")["herramienta"],
                            "comparar_sedes")
        # con IA_SEDES pero sin IA_CENTRO_URL tampoco: no habría a quién pedirle los datos
        with patch.object(config, "SEDES", {"E01": "http://e01"}):
            self.assertNotIn("comparar_sedes", herramientas.herramientas_de("DUENO"))

    def test_el_administrador_no_la_recibe(self):
        with en_el_centro()[0], en_el_centro()[1]:
            self.assertIn("comparar_sedes", herramientas.herramientas_de("DUENO"))
            self.assertIn("comparar_sedes", modelo.esquema_de_eleccion("DUENO")["properties"]["herramienta"]["enum"])
            self.assertNotIn("comparar_sedes", herramientas.herramientas_de("ADMIN"))
            self.assertNotIn("comparar_sedes", modelo.esquema_de_eleccion("ADMIN")["properties"]["herramienta"]["enum"])
            self.assertNotEqual(modelo.elegir_por_palabras("compara las ventas de todas las sedes", "ADMIN")["herramienta"],
                                "comparar_sedes")

    def test_el_prompt_del_centro_solo_le_llega_al_dueno_del_centro(self):
        vistos = []

        def chat(sistema, usuario, formato=None, solo_local=False):
            vistos.append(("comparar_sedes" in sistema, "comparar_sedes" in formato["properties"]["herramienta"]["enum"]))
            raise modelo.ModeloNoDisponible("sin modelo")

        with patch.object(modelo, "_chat", chat):
            modelo.elegir("compara las sedes", "DUENO")
            with en_el_centro()[0], en_el_centro()[1]:
                modelo.elegir("compara las sedes", "DUENO")
                modelo.elegir("compara las sedes", "ADMIN")
        self.assertEqual(vistos, [(False, False), (True, True), (False, False)])

    def test_las_sugerencias_de_despues(self):
        with en_el_centro()[0], en_el_centro()[1]:
            preguntas = [s["pregunta"] for s in seguimiento.despues_de("comparar_sedes", "hoy", "DUENO")]
        self.assertEqual(preguntas, ["¿Cuánto se vendió hoy?", "¿Cómo van los precios?",
                                     "¿Cuándo se acaba cada combustible?"])

    def test_el_banco_tiene_al_menos_tres_casos(self):
        from evaluacion import puntaje
        casos = [c for c in puntaje.cargar_banco() if c["herramienta"] == "comparar_sedes"]
        self.assertGreaterEqual(len(casos), 3)
        self.assertTrue(all(c.get("centro") and c["rol"] == "DUENO" for c in casos))
        # sin modelo, por palabras, cada uno cae en comparar_sedes
        r = puntaje.calificar(casos, modelo.elegir_por_palabras)
        self.assertEqual(r["herramienta_ok"], len(casos), r["fallos"])


class ServicioDelCentroTests(unittest.TestCase):

    def setUp(self):
        sedes.olvidar()
        self.addCleanup(sedes.olvidar)
        self.centro = Centro()
        self.cliente = TestClient(servicio.app)
        original, transporte = ClienteGrifo.__init__, self.centro.transporte()
        for parche in (patch.object(ClienteGrifo, "__init__",
                                    lambda s, token, base=None, transporte_=None: original(s, token, base, transporte)),
                       *en_el_centro(),
                       patch.object(modelo, "_chat", side_effect=modelo.ModeloNoDisponible("sin modelo"))):
            parche.start()
            self.addCleanup(parche.stop)

    def preguntar(self, texto, **mas):
        return self.cliente.post("/api/v1/asistente/preguntar", json={"pregunta": texto} | mas,
                                 headers={"Authorization": "Bearer t"})

    def test_compara_dos_sedes_sin_pedir_que_se_elija_una(self):
        r = self.preguntar("compara E01 y E02 en los últimos 3 meses")
        self.assertEqual(r.status_code, 200, r.text)
        r = r.json()
        self.assertEqual((r["herramienta"], r["origen"], r["verificada"]), ("comparar_sedes", "plantilla", True))
        self.assertTrue(r["respuesta"].startswith("Ventas por sede. De "), r["respuesta"])
        self.assertEqual([b["titulo"] for b in r["bloques"]],
                         ["Ranking del periodo", "Por sede", "Último mes frente al anterior"])
        self.assertNotIn("sedeNombre", r)   # es de dos sedes: no se presenta como de una
        self.assertIsNone(r["contexto"]["sede"])
        self.assertEqual([s["texto"] for s in r["sugerencias"]], ["Ventas de hoy", "Precios", "¿Cuándo se acaba?"])

    def test_aunque_la_peticion_traiga_una_sede_compara_todas(self):
        r = self.preguntar("¿qué sede vendió más este año?", sede="E02").json()
        self.assertEqual(r["herramienta"], "comparar_sedes")
        self.assertEqual(len(r["datos"]["ranking"]), 3)
        hosts = [h for h, ruta, _ in self.centro.pedidos if ruta == "/api/v1/reportes/meses"]
        self.assertEqual(hosts, ["centro.prueba"])

    def test_si_la_ruta_del_centro_aun_no_existe_responde_un_mensaje_y_no_un_error(self):
        for estado in (404, 403):
            self.centro.estado = estado
            r = self.preguntar("compara las ventas de todas las sedes")
            self.assertEqual(r.status_code, 200, r.text)
            self.assertEqual(r.json()["respuesta"], herramientas.NO_DISPONIBLE_COMPARACION)

    def test_un_administrador_no_entra(self):
        yo = {"rol": "ADMIN", "nombre": "Manuel", "username": "manuel"}
        with patch.object(ClienteGrifo, "get", lambda s, ruta, **p: yo if ruta == "/api/v1/auth/yo" else []):
            self.assertEqual(self.preguntar("compara las ventas de todas las sedes").status_code, 403)


class EnUnaSedeTests(unittest.TestCase):
    """En una sede (sin IA_SEDES) el administrador y el dueño no la tienen: ni por palabras ni por el modelo."""

    def test_si_el_modelo_la_eligiera_en_una_sede_sale_fuera_de_alcance(self):
        yo = {"rol": "ADMIN", "nombre": "Manuel", "username": "manuel"}
        eleccion = {"herramienta": "comparar_sedes", "periodo": "hoy", "fecha": None, "por": "modelo"}
        with patch.object(ClienteGrifo, "get", lambda s, ruta, **p: yo if ruta == "/api/v1/auth/yo" else []), \
                patch.object(modelo, "elegir", return_value=eleccion):
            r = TestClient(servicio.app).post("/api/v1/asistente/preguntar", json={"pregunta": "compara las sedes"},
                                              headers={"Authorization": "Bearer t"}).json()
        self.assertEqual(r["herramienta"], "fuera_de_alcance")


if __name__ == "__main__":
    unittest.main()
