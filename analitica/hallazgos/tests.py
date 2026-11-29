"""
Hallazgos de caja (docs/v2/backend.md 4.27). El cálculo se prueba con cierres armados a mano; el endpoint, contra la
base temporal: lee las vistas, respeta la estación y solo lo ven el administrador y el dueño.
"""
from datetime import date, datetime, timedelta
from decimal import Decimal
from zoneinfo import ZoneInfo

from django.test import SimpleTestCase, override_settings

from nucleo.pruebas.escenario import Escenario
from nucleo.pruebas.tokens import cabecera

from . import consultas
from .calculo import Cierre, Umbrales, de_caja
from . import duplicadas
from .duplicadas import VentaVista, de_ventas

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


DIA = date(2026, 11, 28)
INICIO = datetime(2026, 11, 28, 15, 0, 0, tzinfo=ZoneInfo("UTC"))      # 10:00 en Lima
_ids = iter(range(1, 10_000))


def venta(segundos: int = 0, lineas=((1, "50.00"),), pagos=(("EFECTIVO", "50.00"),), caja: int = 1, operador: int = 7,
          fecha: date = DIA, anulada: bool = False, estado_comprobante: str = "ACEPTADO", confirmo: bool = False,
          caja_estado: str = "CERRADO", diferencia: str | None = "0.00", comprobante: str | None = "",
          estacion: int = 1) -> VentaVista:
    n = next(_ids)
    return VentaVista(
        n, estacion, f"E0{estacion}", caja, operador, f"Operador {operador}",
        INICIO + timedelta(days=(fecha - DIA).days, seconds=segundos), anulada,
        f"B001-{n}" if comprobante == "" else comprobante, estado_comprobante, confirmo,
        tuple((m, Decimal(i)) for m, i in lineas), tuple((m, Decimal(x)) for m, x in pagos), caja_estado,
        None if diferencia is None else Decimal(diferencia), sum((Decimal(i) for _, i in lineas), Decimal("0")),
        "S1 M1")


def par(base: int = 0, separacion: int = 90, **datos) -> list[VentaVista]:
    return [venta(base, **datos), venta(base + separacion, **datos)]


def duplicada(ventas: list[VentaVista], hasta: date = DIA) -> list[dict]:
    return de_ventas(ventas, hasta)


class DuplicadasTests(SimpleTestCase):

    def test_dos_ventas_iguales_a_90_segundos_son_un_hallazgo_nuevo(self):
        (h,) = duplicada(par())
        self.assertEqual(h["tipo"], "venta_posible_duplicada")
        self.assertEqual(h["clave"], "venta_posible_duplicada:1:7:2026-11-28")
        self.assertEqual(h["sujeto"], {"tipo": "operador", "id": 7, "nombre": "Operador 7"})
        self.assertEqual((h["estacionId"], h["estacionCodigo"]), (1, "E01"))
        self.assertEqual((h["gravedad"], h["cuenta"], h["cifras"]["pares"], h["tendencia"]), (1, 1, 1, "nuevo"))
        self.assertEqual(h["ventana"], {"desde": "2026-11-22", "hasta": "2026-11-28"})
        self.assertEqual(h["anterior"], {})
        c = h["cifras"]
        self.assertEqual((c["fecha"], c["corregidos"], c["confirmadas"], c["sospechosos"]), ("2026-11-28", 0, 0, 1))
        self.assertEqual((c["montoRepetido"], c["efectivoRepetido"]), (Decimal("50.00"), Decimal("50.00")))
        self.assertEqual((c["cajaEstado"], c["faltanteDeCaja"], c["respaldoDeCaja"]), ("CERRADO", Decimal("0.00"), False))
        (d,) = c["detalle"]
        self.assertEqual((d["hora"], d["segundos"], d["manguera"], d["importe"], d["medios"], d["segundaEnCola"]),
                         ("10:01", 90, "S1 M1", Decimal("50.00"), ["EFECTIVO"], False))

    def test_el_limite_son_120_segundos_y_lo_distinto_no_es_par(self):
        self.assertEqual(len(duplicada(par(separacion=120))), 1)
        self.assertEqual(duplicada(par(separacion=121)), [])
        self.assertEqual(duplicada([venta(0), venta(60, lineas=((2, "50.00"),))]), [])
        self.assertEqual(duplicada([venta(0), venta(60, lineas=((1, "50.50"),), pagos=(("EFECTIVO", "50.50"),))]), [])
        self.assertEqual(duplicada([venta(0), venta(60, pagos=(("TARJETA", "50.00"),))]), [])

    def test_tres_iguales_seguidas_son_dos_pares(self):
        (h,) = duplicada([venta(0), venta(60), venta(120)])
        self.assertEqual((h["cifras"]["pares"], h["gravedad"]), (2, 2))

    def test_una_venta_distinta_en_medio_no_impide_el_par(self):
        (h,) = duplicada([venta(0), venta(30, lineas=((2, "10.00"),), pagos=(("EFECTIVO", "10.00"),)), venta(100)])
        self.assertEqual(h["cifras"]["pares"], 1)
        self.assertEqual(h["cifras"]["detalle"][0]["segundos"], 100)

    def test_tres_pares_son_gravedad_tres(self):
        (h,) = duplicada([venta(0), venta(30), venta(60), venta(90)])
        self.assertEqual((h["cifras"]["pares"], h["gravedad"]), (3, 3))

    def test_las_cajas_distintas_no_se_mezclan(self):
        self.assertEqual(duplicada([venta(0, caja=1), venta(30, caja=2)]), [])

    def test_venta_de_dos_lineas_exige_las_dos_iguales(self):
        dos = ((1, "30.00"), (2, "20.00"))
        pagos = (("EFECTIVO", "50.00"),)
        self.assertEqual(len(duplicada([venta(0, lineas=dos, pagos=pagos), venta(30, lineas=dos[::-1], pagos=pagos)])), 1)
        self.assertEqual(duplicada([venta(0, lineas=dos, pagos=pagos), venta(30, lineas=dos[:1], pagos=pagos)]), [])

    def test_el_respaldo_de_caja_pide_faltante_cercano_al_efectivo_repetido(self):
        pagos = (("EFECTIVO", "20.00"),)
        base = dict(lineas=((1, "20.00"),), pagos=pagos)
        (h,) = duplicada(par(diferencia="-20.00", **base))
        self.assertEqual((h["cifras"]["respaldoDeCaja"], h["cifras"]["faltanteDeCaja"], h["gravedad"]),
                         (True, Decimal("20.00"), 2))
        (h,) = duplicada(par(diferencia="-19.00", **base))      # justo en la tolerancia
        self.assertTrue(h["cifras"]["respaldoDeCaja"])
        (h,) = duplicada(par(diferencia="-18.50", **base))
        self.assertEqual((h["cifras"]["respaldoDeCaja"], h["cifras"]["faltanteDeCaja"], h["gravedad"]),
                         (False, Decimal("18.50"), 1))
        (h,) = duplicada(par(diferencia="5.00", **base))
        self.assertEqual((h["cifras"]["respaldoDeCaja"], h["cifras"]["faltanteDeCaja"]), (False, Decimal("0.00")))

    def test_caja_abierta_no_da_respaldo(self):
        (h,) = duplicada(par(caja_estado="ABIERTO", diferencia=None))
        self.assertEqual((h["cifras"]["cajaEstado"], h["cifras"]["respaldoDeCaja"], h["gravedad"]), ("ABIERTO", False, 1))

    def test_sin_efectivo_repetido_no_hay_respaldo(self):
        (h,) = duplicada(par(pagos=(("TARJETA", "50.00"),), diferencia="-50.00"))
        self.assertEqual((h["cifras"]["efectivoRepetido"], h["cifras"]["respaldoDeCaja"]), (Decimal("0.00"), False))

    def test_dos_pares_con_respaldo_son_gravedad_tres(self):
        cajas = par(caja=1, diferencia="-50.00") + par(caja=2, diferencia="-50.00")
        (h,) = duplicada(cajas)
        self.assertEqual((h["cifras"]["pares"], h["cifras"]["respaldoDeCaja"], h["gravedad"]), (2, True, 3))

    def test_un_par_con_respaldo_en_una_de_dos_cajas(self):
        (h,) = duplicada(par(caja=1, diferencia="-50.00") + par(caja=2, diferencia="0.00", fecha=DIA))
        self.assertEqual((h["cifras"]["pares"], h["cifras"]["respaldoDeCaja"], h["gravedad"]), (2, True, 2))
        self.assertEqual(h["cifras"]["faltanteDeCaja"], Decimal("50.00"))

    def test_un_par_corregido_no_cuenta(self):
        (h,) = duplicada([venta(0), venta(60, anulada=True)])
        self.assertEqual((h["gravedad"], h["cuenta"], h["tendencia"]), (0, 0, "mejora"))
        self.assertEqual((h["cifras"]["pares"], h["cifras"]["corregidos"], h["cifras"]["detalle"]), (0, 1, []))
        (h,) = duplicada([venta(0, estado_comprobante="ANULADO"), venta(60)])
        self.assertEqual((h["gravedad"], h["cuenta"], h["cifras"]["corregidos"]), (0, 0, 1))

    def test_una_anulada_no_se_empareja_y_las_de_sus_lados_forman_el_par(self):
        # A, B (anulada) y C iguales: como en la API, la anulada no cuenta al buscar «la anterior igual».
        (h,) = duplicada([venta(0), venta(50, anulada=True), venta(100)])
        self.assertEqual((h["cifras"]["pares"], h["cifras"]["corregidos"], h["cuenta"], h["gravedad"], h["tendencia"]),
                         (1, 1, 1, 1, "nuevo"))
        self.assertEqual(h["cifras"]["detalle"][0]["segundos"], 100)

    def test_una_anulada_sin_otra_igual_cerca_no_es_corregida(self):
        self.assertEqual(duplicada([venta(0, anulada=True)]), [])
        self.assertEqual(duplicada([venta(0), venta(200, anulada=True)]), [])

    def test_un_corregido_junto_a_uno_sin_corregir(self):
        (h,) = duplicada(par() + [venta(500), venta(560, anulada=True)])
        self.assertEqual((h["cifras"]["pares"], h["cifras"]["corregidos"], h["gravedad"], h["tendencia"]),
                         (1, 1, 1, "nuevo"))

    def test_el_mismo_operador_en_dos_dias_da_dos_hallazgos(self):
        hallazgos = duplicada(par() + par(fecha=DIA - timedelta(days=2), caja=2))
        self.assertEqual(sorted(h["clave"] for h in hallazgos),
                         ["venta_posible_duplicada:1:7:2026-11-26", "venta_posible_duplicada:1:7:2026-11-28"])

    def test_fuera_de_la_ventana_no_cuenta(self):
        self.assertEqual(duplicada(par(fecha=DIA - timedelta(days=7), caja=2)), [])

    def test_la_segunda_en_cola_y_la_confirmada(self):
        (h,) = duplicada([venta(0), venta(60, estado_comprobante="PENDIENTE", confirmo=True)])
        self.assertTrue(h["cifras"]["detalle"][0]["segundaEnCola"])
        self.assertEqual((h["cuenta"], h["cifras"]["confirmadas"], h["cifras"]["detalle"][0]["confirmada"]), (1, 1, True))
        (h,) = duplicada([venta(0), venta(60, estado_comprobante="ENVIADO")])
        self.assertTrue(h["cifras"]["detalle"][0]["segundaEnCola"])

    def test_los_pares_confirmados_sin_respaldo_bajan_la_sospecha(self):
        ventas = [venta(0), venta(30, confirmo=True), venta(60, confirmo=True), venta(90, confirmo=True)]
        (h,) = duplicada(ventas)
        c = h["cifras"]
        self.assertEqual((c["pares"], c["confirmadas"], c["sospechosos"], h["cuenta"], h["gravedad"]), (3, 3, 0, 3, 1))
        (h,) = duplicada([venta(0), venta(30, confirmo=True), venta(60), venta(90, confirmo=True)])
        self.assertEqual((h["cifras"]["sospechosos"], h["gravedad"]), (1, 1))
        (h,) = duplicada([venta(0), venta(30), venta(60), venta(90, confirmo=True)])
        self.assertEqual((h["cifras"]["sospechosos"], h["gravedad"]), (2, 2))

    def test_con_respaldo_de_caja_los_confirmados_tambien_son_sospechosos(self):
        (h,) = duplicada(par(diferencia="-50.00", confirmo=True))
        self.assertEqual((h["cifras"]["respaldoDeCaja"], h["cifras"]["sospechosos"], h["gravedad"]), (True, 1, 2))
        dos_cajas = par(caja=1, diferencia="-50.00", confirmo=True) + par(caja=2, diferencia="-50.00", confirmo=True)
        (h,) = duplicada(dos_cajas)
        self.assertEqual((h["cifras"]["sospechosos"], h["gravedad"]), (2, 3))

    def test_el_detalle_trae_cinco_pares_los_mas_recientes_primero(self):
        ventas = [venta(i * 10) for i in range(8)]
        (h,) = duplicada(ventas)
        detalle = h["cifras"]["detalle"]
        self.assertEqual((h["cifras"]["pares"], len(detalle)), (7, 5))
        self.assertEqual([d["segundos"] for d in detalle], [10] * 5)
        self.assertEqual(detalle[0]["segunda"], ventas[7].comprobante)

    def test_venta_sin_comprobante_deja_el_numero_en_null(self):
        (h,) = duplicada([venta(0, comprobante=None), venta(60, comprobante=None)])
        self.assertEqual((h["cifras"]["detalle"][0]["primera"], h["cifras"]["detalle"][0]["segunda"]), (None, None))


class ConsultaTests(SimpleTestCase):
    databases = {"default"}

    @classmethod
    def setUpClass(cls):
        super().setUpClass()
        e = cls.e = Escenario("d").preparar()
        cls.a = e.vender("2", "EFECTIVO")
        cls.b = e.vender("2", "EFECTIVO")
        cls.c = e.vender("1", "TARJETA", factura=True)
        e.anular(cls.c)
        e.conexion.execute("UPDATE venta SET confirmo_parecida = true WHERE id = %s", (cls.b["venta"],))
        e.conexion.execute("UPDATE comprobante SET estado = 'PENDIENTE' WHERE id = %s", (cls.b["comprobante"],))
        e.cerrar_caja("133.00", "100.00")

    @classmethod
    def tearDownClass(cls):
        cls.e.cerrar()
        super().tearDownClass()

    def test_trae_cada_venta_con_sus_lineas_pagos_y_comprobante(self):
        hoy = datetime.now(LIMA).date()
        ventas = consultas.ventas_para_duplicadas(self.e.estacion, hoy - timedelta(days=6), hoy)
        por_id = {v.venta_id: v for v in ventas}
        self.assertEqual(len(ventas), 3)
        a, b, c = (por_id[x["venta"]] for x in (self.a, self.b, self.c))
        self.assertEqual((a.estacion_id, a.estacion, a.caja_id, a.operador_id), (
            self.e.estacion, "D-EST", self.e.caja, self.e.operador))
        self.assertEqual(a.operador, "Rosa Quispe")
        self.assertEqual((a.lineas, a.pagos), (((self.e.manguera, Decimal("33.00")),), (("EFECTIVO", Decimal("33.00")),)))
        self.assertEqual((a.caja_estado, a.caja_diferencia), ("CERRADO", Decimal("-33.00")))
        self.assertRegex(a.comprobante, r"^BD90-\d{8}$")   # como lo muestran la API y la terminal
        self.assertEqual(a.comprobante_estado, "ACEPTADO")
        self.assertEqual((b.comprobante_estado, b.confirmo_parecida, a.confirmo_parecida), ("PENDIENTE", True, False))
        # de la venta anulada se toma el comprobante propio, no la nota de crédito
        self.assertEqual((c.anulada, c.comprobante, c.comprobante_estado), (True, "FD90-00000001", "ANULADO"))
        self.assertEqual(a.manguera_codigo, "S1-D 1")
        self.assertEqual(a.total, Decimal("33.00"))

    def test_otra_estacion_o_fuera_de_ventana_no_trae_nada(self):
        hoy = datetime.now(LIMA).date()
        self.assertEqual(consultas.ventas_para_duplicadas(self.e.estacion + 1000, hoy - timedelta(days=6), hoy), [])
        self.assertEqual(consultas.ventas_para_duplicadas(self.e.estacion, hoy - timedelta(days=20),
                                                          hoy - timedelta(days=10)), [])


class EndpointTests(SimpleTestCase):
    databases = {"default"}

    @classmethod
    def setUpClass(cls):
        super().setUpClass()
        e = cls.e = Escenario("h").preparar()
        hoy = datetime.now(LIMA).date()
        e.vender("2", "EFECTIVO")           # dos ventas iguales seguidas: una posible duplicada
        e.vender("2", "EFECTIVO")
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

    def test_suma_las_ventas_iguales_seguidas_a_la_lista(self):
        hoy = datetime.now(LIMA).date()
        h = uno(self.pedir().json(), "venta_posible_duplicada", self.e.operador)
        self.assertEqual(h["clave"], f"venta_posible_duplicada:{self.e.estacion}:{self.e.operador}:{hoy.isoformat()}")
        self.assertEqual((h["cuenta"], h["cifras"]["pares"], h["cifras"]["montoRepetido"]), (1, 1, 33.00))
        self.assertEqual(h["ventana"], {"desde": (hoy - timedelta(days=6)).isoformat(), "hasta": hoy.isoformat()})
        self.assertEqual(self.pedir(estacionId=self.e.estacion + 1000).json(), [])
        self.assertIsNotNone(uno(self.pedir("DUENO").json(), "venta_posible_duplicada", self.e.operador))
        # «hasta» mueve la ventana de las duplicadas también
        self.assertIsNone(uno(self.pedir(hasta=(hoy - timedelta(days=8)).isoformat()).json(),
                              "venta_posible_duplicada", self.e.operador))

    def test_los_umbrales_de_las_duplicadas_salen_de_la_configuracion(self):
        # Como los de caja (GRIFO_HALLAZGOS_DUPLICADAS_*): una ventana de 0 segundos ya no empareja estas dos ventas.
        with override_settings(HALLAZGOS_DUPLICADAS=duplicadas.Umbrales(segundos=0)):
            self.assertIsNone(uno(self.pedir().json(), "venta_posible_duplicada", self.e.operador))
        self.assertIsNotNone(uno(self.pedir().json(), "venta_posible_duplicada", self.e.operador))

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
