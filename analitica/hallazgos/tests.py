"""
Hallazgos de caja (docs/v2/backend.md 4.27). El cálculo se prueba con cierres armados a mano; el endpoint, contra la
base temporal: lee las vistas, respeta la estación y solo lo ven el administrador y el dueño.
"""
from datetime import date, datetime, timedelta
from decimal import Decimal
from zoneinfo import ZoneInfo

from django.test import SimpleTestCase

from nucleo.pruebas.escenario import Escenario
from nucleo.pruebas.tokens import cabecera

from .calculo import Cierre, Umbrales, de_caja

HOY = date(2026, 11, 28)
LIMA = ZoneInfo("America/Lima")


def cierres(operador: int, diferencias: list[str], hasta: date = HOY, turno: str = "Mañana",
            nombre: str | None = None, estacion: int = 1) -> list[Cierre]:
    """Un cierre por día hacia atrás desde «hasta», con esas diferencias (la primera es la más reciente)."""
    return [Cierre(estacion, f"E0{estacion}", operador, nombre or f"Operador {operador}", turno,
                   hasta - timedelta(days=i), Decimal(d)) for i, d in enumerate(diferencias)]


def uno(hallazgos: list[dict], tipo: str, sujeto) -> dict | None:
    return next((h for h in hallazgos if h["tipo"] == tipo and h["sujeto"]["id"] == sujeto), None)


class CalculoTests(SimpleTestCase):

    def test_descuadres_repetidos_de_un_operador_son_un_hallazgo_nuevo(self):
        h = uno(de_caja(cierres(7, ["-30", "0", "-45.50", "0", "-20", "10", "0", "0"]), HOY),
                "caja_descuadre_operador", 7)
        self.assertEqual(h["clave"], "caja_descuadre_operador:1:7")
        self.assertEqual(h["cifras"]["cierres"], 8)
        self.assertEqual(h["cifras"]["descuadres"], 4)
        self.assertEqual(h["cifras"]["faltante"], Decimal("95.50"))
        self.assertEqual(h["cifras"]["sobrante"], Decimal("10"))
        self.assertEqual(h["cifras"]["neto"], Decimal("-85.50"))
        self.assertEqual(h["cifras"]["porcentaje"], Decimal("50.0"))
        self.assertEqual(h["tendencia"], "nuevo")
        self.assertEqual(h["gravedad"], 2)
        self.assertEqual(h["ventana"], {"desde": "2026-10-30", "hasta": "2026-11-28"})

    def test_un_solo_descuadre_o_pocos_cierres_no_son_un_patron(self):
        self.assertEqual(de_caja(cierres(7, ["-300", "0", "0", "0", "0", "0"]), HOY), [])
        # tres descuadres de tres cierres: 100 %, pero con tan pocos cierres no se afirma nada
        self.assertEqual(de_caja(cierres(7, ["-30", "-30", "-30"]), HOY), [])

    def test_los_centimos_dentro_de_la_tolerancia_cuentan_como_cuadrados(self):
        self.assertIsNone(uno(de_caja(cierres(7, ["-1.00", "0.90", "-0.50", "1.00", "0", "0"]), HOY),
                              "caja_descuadre_operador", 7))
        estricto = Umbrales(tolerancia=Decimal("0"))
        self.assertIsNotNone(uno(de_caja(cierres(7, ["-1.00", "0.90", "-0.50", "1.00", "0", "0"]), HOY, estricto),
                                 "caja_descuadre_operador", 7))

    def test_la_tendencia_compara_con_los_treinta_dias_anteriores(self):
        antes = HOY - timedelta(days=30)
        malos, regular, buenos = ["-20"] * 6 + ["0"] * 4, ["-20"] * 4 + ["0"] * 6, ["0"] * 10
        casos = {"empeora": (malos, regular), "mejora": (regular, malos), "igual": (regular, regular),
                 "nuevo": (regular, buenos)}
        for tendencia, (actual, anterior) in casos.items():
            h = uno(de_caja(cierres(7, actual) + cierres(7, anterior, antes), HOY), "caja_descuadre_operador", 7)
            self.assertEqual(h["tendencia"], tendencia, tendencia)
            self.assertEqual(h["anterior"]["cierres"], 10)

    def test_un_patron_que_ya_no_se_cumple_sale_una_vez_como_mejora(self):
        antes = HOY - timedelta(days=30)
        h = uno(de_caja(cierres(7, ["0"] * 8) + cierres(7, ["-20"] * 5 + ["0"] * 3, antes), HOY),
                "caja_descuadre_operador", 7)
        self.assertEqual((h["tendencia"], h["gravedad"]), ("mejora", 0))
        self.assertEqual((h["cifras"]["descuadres"], h["anterior"]["descuadres"]), (0, 5))
        # sin cierres recientes no se puede afirmar que mejoró
        self.assertEqual(de_caja(cierres(7, ["-20"] * 5 + ["0"] * 3, antes), HOY), [])

    def test_la_gravedad_sube_con_el_porcentaje_o_con_el_faltante(self):
        self.assertEqual(uno(de_caja(cierres(7, ["-5"] * 3 + ["0"] * 7), HOY), "caja_descuadre_operador", 7)["gravedad"], 1)
        self.assertEqual(uno(de_caja(cierres(7, ["-5"] * 6 + ["0"] * 4), HOY), "caja_descuadre_operador", 7)["gravedad"], 3)
        self.assertEqual(uno(de_caja(cierres(7, ["-70"] * 3 + ["0"] * 7), HOY), "caja_descuadre_operador", 7)["gravedad"], 3)

    def test_quien_cuadra_todas_sus_cajas_recibe_un_reconocimiento(self):
        h = uno(de_caja(cierres(7, ["0", "0.50"] * 6), HOY), "caja_impecable_operador", 7)
        self.assertEqual((h["cifras"]["cierres"], h["cifras"]["descuadres"], h["gravedad"]), (12, 0, 0))
        # con pocos cierres todavía no
        self.assertEqual(de_caja(cierres(7, ["0"] * 7), HOY), [])

    def test_el_turno_que_descuadra_por_una_sola_persona_no_es_hallazgo_del_turno(self):
        noche = cierres(7, ["-20"] * 5 + ["0"] * 3, turno="Noche") + cierres(8, ["0"] * 8, turno="Noche")
        hallazgos = de_caja(noche, HOY)
        self.assertIsNotNone(uno(hallazgos, "caja_descuadre_operador", 7))
        self.assertIsNone(uno(hallazgos, "caja_descuadre_turno", "Noche"))

    def test_el_turno_que_descuadra_con_varias_personas_si_lo_es(self):
        noche = (cierres(7, ["-20", "0", "-15", "0", "0", "0"], turno="Noche")
                 + cierres(8, ["-10", "0", "0", "-25", "0", "0"], turno="Noche")
                 + cierres(9, ["0"] * 6, turno="Mañana"))
        hallazgos = de_caja(noche, HOY)
        h = uno(hallazgos, "caja_descuadre_turno", "Noche")
        self.assertEqual((h["cifras"]["cierres"], h["cifras"]["descuadres"], h["cifras"]["operadoresConDescuadre"]),
                         (12, 4, 2))
        # ninguno de los dos llega solo al patrón, y la mañana está limpia
        self.assertIsNone(uno(hallazgos, "caja_descuadre_operador", 7))
        self.assertIsNone(uno(hallazgos, "caja_descuadre_turno", "Mañana"))

    def test_cada_sede_lleva_lo_suyo_y_lo_mas_grave_va_primero(self):
        todo = (cierres(7, ["-5"] * 3 + ["0"] * 7, estacion=1) + cierres(7, ["-90"] * 6 + ["0"] * 4, estacion=2)
                + cierres(9, ["0"] * 12, estacion=1))
        hallazgos = [h for h in de_caja(todo, HOY) if h["sujeto"]["tipo"] == "operador"]
        self.assertEqual([(h["estacionCodigo"], h["tipo"], h["gravedad"]) for h in hallazgos],
                         [("E02", "caja_descuadre_operador", 3), ("E01", "caja_descuadre_operador", 1),
                          ("E01", "caja_impecable_operador", 0)])


class EndpointTests(SimpleTestCase):
    databases = {"default"}

    @classmethod
    def setUpClass(cls):
        super().setUpClass()
        e = cls.e = Escenario("h").preparar()
        hoy = datetime.now(LIMA).date()
        e.cerrar_caja("331.00", "301.00")   # la de hoy: faltan 30
        for dias, diferencia in ((1, "-25"), (2, "0"), (3, "-40"), (4, "0"), (5, "12"), (6, "0")):
            e.conexion.execute(
                "INSERT INTO turno_caja (operador_id, turno_id, fecha, monto_inicial, estacion_id, estado, cerrado_en, "
                "efectivo_esperado, efectivo_contado, diferencia) VALUES (%s, 1, %s, 100, %s, 'CERRADO', now(), 500, "
                "500 + %s, %s)", (e.operador, hoy - timedelta(days=dias), e.estacion, Decimal(diferencia),
                                  Decimal(diferencia)))

    @classmethod
    def tearDownClass(cls):
        cls.e.cerrar()
        super().tearDownClass()

    def pedir(self, rol: str = "ADMIN", **parametros):
        parametros.setdefault("estacionId", self.e.estacion)
        usuario = self.e.dueno if rol == "DUENO" else self.e.admin
        return self.client.get("/analitica/v1/hallazgos", parametros, **cabecera(usuario, f"h.{rol.lower()}", rol))

    def test_lee_los_cierres_de_las_vistas_y_nombra_al_operador(self):
        r = self.pedir()
        self.assertEqual(r.status_code, 200)
        h = uno(r.json(), "caja_descuadre_operador", self.e.operador)
        self.assertEqual(h["sujeto"]["nombre"], "Rosa Quispe")
        self.assertEqual(h["estacionCodigo"], "H-EST")
        self.assertEqual((h["cifras"]["cierres"], h["cifras"]["descuadres"]), (7, 4))
        self.assertEqual((h["cifras"]["faltante"], h["cifras"]["sobrante"], h["cifras"]["neto"]), (95.00, 12.00, -83.00))
        self.assertEqual(h["tendencia"], "nuevo")

    def test_otra_estacion_no_ve_estos_cierres_y_el_dueno_si(self):
        self.assertEqual(self.pedir(estacionId=self.e.estacion + 1000).json(), [])
        self.assertIsNotNone(uno(self.pedir("DUENO").json(), "caja_descuadre_operador", self.e.operador))

    def test_hasta_mueve_la_ventana_y_no_admite_el_futuro(self):
        hoy = datetime.now(LIMA).date()
        # hace 40 días no había cierres
        self.assertEqual(self.pedir(hasta=(hoy - timedelta(days=40)).isoformat()).json(), [])
        self.assertEqual(self.pedir(hasta=(hoy + timedelta(days=1)).isoformat()).status_code, 422)
        self.assertEqual(self.pedir(hasta="ayer").status_code, 422)

    def test_solo_el_administrador_y_el_dueno(self):
        respuesta = self.client.get("/analitica/v1/hallazgos", **cabecera(self.e.operador, "h.operador", "OPERADOR"))
        self.assertEqual(respuesta.status_code, 403)
        respuesta = self.client.get("/analitica/v1/hallazgos", **cabecera(self.e.admin, "h.reportes", "REPORTES"))
        self.assertEqual(respuesta.status_code, 403)
        self.assertEqual(self.client.get("/analitica/v1/hallazgos").status_code, 401)
