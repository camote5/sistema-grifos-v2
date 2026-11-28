"""
El quiebre de stock en el centro (docs/v2/backend.md 4.22): cuándo llega a su mínimo cada tanque de toda la empresa, o
de una sede. El stock, el mínimo y el consumo salen de la copia del centro (su analítica); la fecha se calcula en
código. Si una sede lleva más de una hora sin comunicarse con el centro, la respuesta dice hasta cuándo llegan sus datos.
"""
import unittest
from datetime import datetime, timedelta, timezone
from unittest.mock import patch

import httpx
from fastapi.testclient import TestClient

from asistente import app as servicio
from asistente import config, herramientas, modelo, sedes
from asistente.api_grifo import ClienteGrifo, ErrorApi
from asistente.verificacion import no_respaldados

LIMA = herramientas.LIMA
AHORA = datetime.now(LIMA).replace(microsecond=0)
HOY = AHORA.date()
PERIODO = herramientas.periodo("hoy")
NOMBRES = {"E01": "Estación principal", "E02": "Sede Norte", "E03": "Sede Sur"}
IDS = {"E01": 1, "E02": 2, "E03": 3}
GLOBAL = 10 ** 12


def sede(codigo, *, hace: timedelta | None = timedelta(seconds=20), activa=True) -> dict:
    return {"id": IDS[codigo], "codigo": codigo, "nombre": NOMBRES[codigo], "activa": activa,
            "enLinea": hace is not None and hace < timedelta(minutes=2),
            "ultimoLatido": None if hace is None else (AHORA - hace).isoformat()}


def tanque(codigo_sede, n, codigo, combustible, stock, minimo, *, unidad="GAL") -> dict:
    return {"tanqueId": IDS[codigo_sede] * GLOBAL + n, "estacionId": IDS[codigo_sede], "estacion": codigo_sede,
            "estacionNombre": NOMBRES[codigo_sede], "tanque": codigo, "combustible": combustible, "unidad": unidad,
            "stockGal": stock, "nivelMinimoGal": minimo, "stockEn": (AHORA - timedelta(minutes=1)).isoformat()}


def consumo(de: dict, diario, *, metodo="promedio", dias=30, hoy=0) -> dict:
    return {"tanqueId": de["tanqueId"], "estacionId": de["estacionId"], "tanque": de["tanque"], "unidad": de["unidad"],
            "diasDeHistoria": 0 if metodo is None else 180, "metodo": metodo,
            "promedioDiario": None if metodo is None else float(diario), "consumoDeHoy": hoy, "error": None,
            "consumo": [] if metodo is None else [{"fecha": (HOY + timedelta(days=i)).isoformat(),
                                                   "cantidad": float(diario)} for i in range(dias)]}


class Centro:
    """Lo que responden ms-central y la analítica del centro, y lo que se les pidió."""

    def __init__(self, sedes_, tanques, consumos, *, sedes_estado=200, analitica_estado=200):
        self.sedes, self.tanques, self.consumos = sedes_, tanques, consumos
        self.sedes_estado, self.analitica_estado = sedes_estado, analitica_estado
        self.pedidos: list[tuple[str, str, str | None]] = []

    def transporte(self) -> httpx.MockTransport:
        def responder(peticion: httpx.Request) -> httpx.Response:
            ruta, estacion = peticion.url.path, peticion.url.params.get("estacionId")
            self.pedidos.append((peticion.url.host, ruta, estacion))
            if ruta == "/api/v1/auth/yo":
                return httpx.Response(200, json={"rol": "DUENO", "nombre": "Ana Torres", "username": "ana"})
            if ruta == "/api/v1/sedes":
                assert peticion.url.host == "centro.prueba", peticion.url
                return httpx.Response(self.sedes_estado, json=self.sedes if self.sedes_estado == 200 else {"detail": "no"})
            if ruta.startswith("/analitica/v1/pronostico/"):
                assert peticion.url.host == "analitica.prueba", peticion.url
                if self.analitica_estado != 200:
                    return httpx.Response(self.analitica_estado, json={"detail": "no"})
                filas = self.tanques if ruta.endswith("/tanques") else self.consumos
                return httpx.Response(200, json=[f for f in filas if estacion is None or str(f["estacionId"]) == estacion])
            return httpx.Response(404, json={"detail": "no simulado"})
        return httpx.MockTransport(responder)


REG1 = tanque("E01", 1, "T-REG", "Gasohol Regular", 2500, 1500)      # llega al mínimo en 8 días
DIE1 = tanque("E01", 2, "T-DIE", "Diésel B5 S-50", 7000, 1000)       # más de 30 días
REG2 = tanque("E02", 1, "T-REG", "Gasohol Regular", 1000, 1200)      # ya bajo el mínimo; mismo código que en E01
GLP3 = tanque("E03", 1, "T-GLP", "GLP vehicular", 3000, 500)         # sin historia
CONSUMOS = [consumo(REG1, "120.250"), consumo(DIE1, "100"), consumo(REG2, "50"), consumo(GLP3, 0, metodo=None)]
TRES = [sede("E01"), sede("E02"), sede("E03")]


class EmpresaTests(unittest.TestCase):

    def setUp(self):
        for parche in (patch.object(config, "ANALITICA_URL", "http://analitica.prueba"),
                       patch.object(config, "CENTRO_URL", "http://centro.prueba")):
            parche.start()
            self.addCleanup(parche.stop)

    def consultar(self, centro: Centro, sede_=None) -> herramientas.Resultado:
        return herramientas.quiebre_de_la_empresa(ClienteGrifo("t", "http://centro.prueba", centro.transporte()),
                                                  PERIODO, sede_, NOMBRES, AHORA)

    def test_sin_sede_responde_todas_agrupadas_por_sede_y_la_mas_urgente_primero(self):
        r = self.consultar(Centro(TRES, [REG1, DIE1, REG2, GLP3], CONSUMOS))
        self.assertTrue(r.solo_plantilla)
        self.assertEqual([s["sede"] for s in r.hechos["sedes"]], ["E02", "E01", "E03"])
        self.assertEqual([t["tanque"] for t in r.hechos["sedes"][1]["tanques"]], ["T-REG", "T-DIE"])
        self.assertTrue(r.plantilla.startswith("Pronóstico de toda la empresa (una estimación, no una certeza). "
                                               "Sede Norte (E02): T-REG (Gasohol Regular) ya está bajo su nivel mínimo"))
        self.assertLess(r.plantilla.index("Sede Norte (E02):"), r.plantilla.index("Estación principal (E01):"))
        self.assertLess(r.plantilla.index("Estación principal (E01):"), r.plantilla.index("Sede Sur (E03):"))

    def test_el_mismo_codigo_de_tanque_en_dos_sedes_son_dos_tanques(self):
        r = self.consultar(Centro(TRES, [REG1, REG2], CONSUMOS))
        estados = {s["sede"]: s["tanques"][0]["estado"] for s in r.hechos["sedes"] if s["tanques"]}
        self.assertEqual(estados, {"E01": "llega al mínimo", "E02": "ya bajo el mínimo"})
        self.assertEqual(r.hechos["sedes"][1]["tanques"][0]["dias"], 8)
        self.assertIn(f"llega a su nivel mínimo en 8 días, el {(HOY + timedelta(days=8)).strftime('%d/%m')}", r.plantilla)

    def test_con_sede_responde_solo_esa_y_solo_pide_sus_datos(self):
        centro = Centro(TRES, [REG1, DIE1, REG2, GLP3], CONSUMOS)
        r = self.consultar(centro, "E02")
        self.assertEqual([s["sede"] for s in r.hechos["sedes"]], ["E02"])
        self.assertTrue(r.plantilla.startswith("Pronóstico (una estimación, no una certeza): T-REG (Gasohol Regular) ya"))
        self.assertNotIn("Estación principal", r.plantilla)
        self.assertEqual({e for h, _, e in centro.pedidos if h == "analitica.prueba"}, {"2"})

    def test_una_sede_al_dia_no_lleva_aviso(self):
        r = self.consultar(Centro(TRES, [REG1, REG2], CONSUMOS))
        self.assertNotIn("datos hasta", r.plantilla)
        self.assertNotIn("datos hasta", r.hechos["sedes"][0])

    def test_una_sede_callada_mas_de_una_hora_dice_hasta_cuando_llegan_sus_datos(self):
        hace = timedelta(hours=3, minutes=5)
        r = self.consultar(Centro([sede("E01"), sede("E02", hace=hace)], [REG1, REG2], CONSUMOS))
        hasta = (AHORA - hace).strftime("%d/%m a las %H:%M")
        self.assertEqual(r.hechos["sedes"][0]["datos hasta"], hasta)
        self.assertIn(f"Sede Norte (E02; datos hasta el {hasta}):", r.plantilla)
        self.assertIn("Estación principal (E01):", r.plantilla)
        una = self.consultar(Centro([sede("E02", hace=hace)], [REG2], CONSUMOS), "E02")
        self.assertTrue(una.plantilla.endswith(f" Los datos de esta sede llegan hasta el {hasta}."))

    def test_cincuenta_y_nueve_minutos_todavia_es_al_dia(self):
        r = self.consultar(Centro([sede("E02", hace=timedelta(minutes=59))], [REG2], CONSUMOS))
        self.assertNotIn("datos hasta", r.plantilla)

    def test_una_sede_que_nunca_se_comunico_lo_dice_sin_inventar_una_hora(self):
        r = self.consultar(Centro([sede("E03", hace=None)], [GLP3], CONSUMOS))
        self.assertIn("Sede Sur (E03; el centro no tiene registro de cuándo se comunicó):", r.plantilla)

    def test_la_hora_del_centro_con_nanosegundos_o_en_utc_se_entiende(self):
        hace = AHORA - timedelta(hours=2)
        for texto in (hace.astimezone(timezone.utc).strftime("%Y-%m-%dT%H:%M:%S.123456789Z"),
                      hace.strftime("%Y-%m-%dT%H:%M:%S.123456789-05:00")):
            sedes_ = [sede("E02") | {"ultimoLatido": texto}]
            r = self.consultar(Centro(sedes_, [REG2], CONSUMOS))
            self.assertEqual(r.hechos["sedes"][0]["datos hasta"], hace.strftime("%d/%m a las %H:%M"), texto)

    def test_una_hora_que_no_se_entiende_no_se_da_por_reciente(self):
        r = self.consultar(Centro([sede("E02") | {"ultimoLatido": "ayer"}], [REG2], CONSUMOS))
        self.assertIn("el centro no tiene registro de cuándo se comunicó", r.plantilla)

    def test_un_tanque_cuyo_stock_no_llego_al_centro_no_se_pronostica(self):
        sin_stock = tanque("E01", 5, "T-NUE", "Gasohol Premium", None, 800)
        r = self.consultar(Centro(TRES, [sin_stock, REG1], CONSUMOS + [consumo(sin_stock, "10")]))
        fila = r.hechos["sedes"][0]["tanques"][-1]
        self.assertEqual((fila["tanque"], fila["estado"]), ("T-NUE", "sin stock en el centro"))
        self.assertNotIn("stock", fila)
        self.assertIn("T-NUE (Gasohol Premium): su stock aún no llegó al centro", r.plantilla)

    def test_una_sede_sin_tanques_en_la_copia_se_nombra_al_final(self):
        r = self.consultar(Centro(TRES, [REG1], CONSUMOS))
        self.assertEqual([s["sede"] for s in r.hechos["sedes"]], ["E01", "E02", "E03"])
        self.assertIn("Sede Norte (E02): el centro aún no tiene sus tanques.", r.plantilla)

    def test_una_sede_dada_de_baja_o_que_no_es_del_asistente_no_aparece(self):
        otra = {"id": 9, "codigo": "E09", "nombre": "Otra", "activa": True, "enLinea": True,
                "ultimoLatido": AHORA.isoformat()}
        de_otra = REG1 | {"tanqueId": 9 * GLOBAL + 1, "estacionId": 9, "estacion": "E09"}
        r = self.consultar(Centro([sede("E01"), sede("E02", activa=False), otra], [REG1, REG2, de_otra], CONSUMOS))
        self.assertEqual([s["sede"] for s in r.hechos["sedes"]], ["E01"])

    def test_la_plantilla_solo_trae_cifras_de_los_hechos(self):
        callada = sede("E02", hace=timedelta(hours=5, minutes=17))
        r = self.consultar(Centro([sede("E01"), callada, sede("E03")], [REG1, DIE1, REG2, GLP3], CONSUMOS))
        self.assertEqual(no_respaldados(r.plantilla, r.hechos), set())

    def test_lo_vendido_hoy_no_se_descuenta_dos_veces(self):
        justo = tanque("E01", 1, "T-REG", "Gasohol Regular", 1600, 1500)
        r = self.consultar(Centro(TRES, [justo], [consumo(justo, "150", hoy=140)]), "E01")
        self.assertIn("llega a su nivel mínimo mañana", r.plantilla)

    def test_sin_analitica_o_sin_centro_configurados_no_disponible(self):
        for nombre in ("ANALITICA_URL", "CENTRO_URL"):
            with patch.object(config, nombre, ""):
                r = self.consultar(Centro(TRES, [REG1], CONSUMOS))
            self.assertEqual((r.plantilla, r.solo_plantilla), ("El pronóstico no está disponible ahora.", True), nombre)

    def test_con_la_analitica_o_el_centro_caidos_no_disponible(self):
        for falla in ({"analitica_estado": 503}, {"analitica_estado": 500}, {"analitica_estado": 404},
                      {"sedes_estado": 503}):
            r = self.consultar(Centro(TRES, [REG1], CONSUMOS, **falla))
            self.assertEqual(r.plantilla, "El pronóstico no está disponible ahora.", falla)

    def test_un_403_no_es_servicio_caido(self):
        with self.assertRaises(ErrorApi):
            self.consultar(Centro(TRES, [REG1], CONSUMOS, analitica_estado=403))

    def test_una_sede_que_el_centro_no_tiene_registrada(self):
        r = self.consultar(Centro([sede("E01")], [REG1], CONSUMOS), "E02")
        self.assertEqual(r.plantilla, "El centro no tiene registrada la sede Sede Norte (E02).")
        self.assertEqual(r.hechos["sedes"], [])


ELIGE_QUIEBRE = {"herramienta": "quiebre_de_stock", "periodo": "hoy", "fecha": None, "comprobante": None,
                 "elemento": None, "por": "modelo"}


class ServicioDelCentroTests(unittest.TestCase):

    def setUp(self):
        sedes.olvidar()
        self.addCleanup(sedes.olvidar)
        self.centro = Centro(TRES, [REG1, DIE1, REG2, GLP3], CONSUMOS)
        self.cliente = TestClient(servicio.app)
        original, transporte = ClienteGrifo.__init__, self.centro.transporte()
        for parche in (patch.object(ClienteGrifo, "__init__",
                                    lambda s, token, base=None, transporte_=None: original(s, token, base, transporte)),
                       patch.object(config, "SEDES", {c: f"http://{c.lower()}.prueba" for c in NOMBRES}),
                       patch.object(config, "CENTRO_URL", "http://centro.prueba"),
                       patch.object(config, "ANALITICA_URL", "http://analitica.prueba"),
                       patch.object(modelo, "elegir", return_value=dict(ELIGE_QUIEBRE)),
                       patch.object(modelo, "redactar", side_effect=AssertionError("no debe redactar"))):
            parche.start()
            self.addCleanup(parche.stop)

    def preguntar(self, texto, **mas):
        return self.cliente.post("/api/v1/asistente/preguntar", json={"pregunta": texto} | mas,
                                 headers={"Authorization": "Bearer t"})

    def test_sin_nombrar_una_sede_responde_de_toda_la_empresa_y_no_pide_elegir(self):
        r = self.preguntar("¿cuándo se acaba el diésel?").json()
        self.assertEqual((r["herramienta"], r["origen"], r["verificada"]), ("quiebre_de_stock", "plantilla", True))
        self.assertTrue(r["respuesta"].startswith("Pronóstico de toda la empresa"))
        self.assertEqual(len(r["datos"]["sedes"]), 3)
        self.assertIsNone(r["contexto"]["sede"])
        self.assertNotIn("sedeNombre", r)

    def test_nombrando_la_sede_responde_solo_esa_desde_la_copia_del_centro(self):
        r = self.preguntar("¿cuándo se acaba el regular en la sede norte?").json()
        self.assertTrue(r["respuesta"].startswith("Sede Norte (E02). Pronóstico (una estimación, no una certeza): T-REG"))
        self.assertEqual([s["sede"] for s in r["datos"]["sedes"]], ["E02"])
        # el stock no se le pide a la sede: sale de la copia del centro, igual que el consumo
        self.assertNotIn("/api/v1/tanques/stock", [ruta for _, ruta, _ in self.centro.pedidos])

    def test_en_todas_las_sedes_despues_de_hablar_de_una(self):
        historial = [{"pregunta": "¿cuándo se acaba el regular en la sede norte?", "herramienta": "quiebre_de_stock",
                      "periodo": "hoy", "sede": "E02"}]
        r = self.preguntar("¿y en todas las sedes?", historial=historial).json()
        self.assertTrue(r["respuesta"].startswith("Pronóstico de toda la empresa"))


if __name__ == "__main__":
    unittest.main()
