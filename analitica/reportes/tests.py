"""
Los reportes de la analítica dan los mismos números que Spring (api/src/test/.../ReporteControllerTest).
Una jornada: tres ventas (165.00 en efectivo, 33.00 con tarjeta y una factura de 66.00), una de 16.50
anulada con nota de crédito y la caja cerrada con un faltante de 1.00. Criterios: suma solo lo vigente,
separa por medio de pago, comprobante, producto, manguera y operador, muestra la diferencia de caja y los
comprobantes; la semana y el mes contienen el día; galones y m³ no se suman; el inventario no se muda.
"""
from datetime import date, datetime, timedelta
from decimal import Decimal
from zoneinfo import ZoneInfo

from django.test import SimpleTestCase

from nucleo.pruebas.escenario import Escenario
from nucleo.pruebas.tokens import cabecera

LIMA = ZoneInfo("America/Lima")


def hoy() -> date:
    return datetime.now(LIMA).date()


class ReportesTests(SimpleTestCase):
    databases = {"default"}

    @classmethod
    def setUpClass(cls):
        super().setUpClass()
        e = cls.e = Escenario("v").preparar()
        e.vender("10", "EFECTIVO")
        e.vender("2", "TARJETA")
        e.vender("4", "EFECTIVO", factura=True)
        e.anular(e.vender("1", "EFECTIVO"))
        e.cerrar_caja("331.00", "330.00")

    @classmethod
    def tearDownClass(cls):
        cls.e.cerrar()
        super().tearDownClass()

    def pedir(self, ruta: str, **parametros):
        parametros.setdefault("estacionId", self.e.estacion)
        return self.client.get("/analitica/v1/reportes/" + ruta, parametros,
                               **cabecera(self.e.dueno, "v.dueno", "DUENO"))

    def test_el_reporte_diario_suma_solo_las_ventas_vigentes(self):
        r = self.pedir("diario").json()
        self.assertEqual(r["periodo"]["tipo"], "DIARIO")
        self.assertEqual(r["periodo"]["estacionCodigo"], "V-EST")
        ventas = r["ventas"]
        self.assertEqual((ventas["cantidad"], ventas["anuladas"]), (3, 1))
        self.assertEqual(ventas["total"], 264.00)
        self.assertEqual(ventas["porMedioDePago"], {"EFECTIVO": 231.00, "TARJETA": 33.00, "BILLETERA": 0, "CREDITO": 0})
        self.assertEqual(ventas["porComprobante"], {"BOLETA": 198.00, "FACTURA": 66.00})
        self.assertEqual(ventas["ticketPromedio"], 88.00)   # 264.00 / 3, como la API de la sede
        self.assertEqual(r["combustible"]["galones"], 16.000)
        productos = {p["codigo"]: p for p in r["combustible"]["porProducto"]}
        self.assertEqual(productos["V-G90"]["importe"], 264.00)
        mangueras = {m["isla"]: m for m in r["combustible"]["porManguera"]}
        self.assertEqual(mangueras["V-I1"]["galones"], 16.000)

    def test_muestra_cada_operador_con_sus_terminales_y_la_diferencia_de_caja(self):
        r = self.pedir("diario").json()
        operador = {o["operador"]: o for o in r["operadores"]}["v.operador"]
        self.assertEqual((operador["ventas"], operador["nombre"], operador["terminales"]), (3, "Rosa Quispe", ["V-T1"]))
        self.assertEqual(r["comparacion"]["totalAnterior"], 0)
        self.assertIsNone(r["comparacion"]["variacionTotal"])
        cierre = {c["operador"]: c for c in r["cajas"]["cierres"]}["v.operador"]
        self.assertEqual((cierre["esperado"], cierre["diferencia"]), (331.00, -1.00))
        self.assertEqual((r["cajas"]["cerradas"], r["cajas"]["abiertas"], r["cajas"]["diferenciaTotal"]), (1, 0, -1.00))
        comprobantes = r["comprobantes"]
        self.assertEqual((comprobantes["porEstado"]["ACEPTADO"], comprobantes["porEstado"]["ANULADO"]), (3, 1))
        self.assertEqual((comprobantes["notasDeCredito"], comprobantes["totalAnulado"]), (1, 16.50))

    def test_el_inventario_no_se_muda_a_la_analitica(self):
        self.assertEqual(list(self.pedir("diario").json()), ["periodo", "ventas", "comparacion", "combustible",
                                                             "operadores", "cajas", "comprobantes"])

    def test_los_decimales_salen_con_su_escala(self):
        texto = self.pedir("diario").content.decode()
        self.assertIn('"totalAnulado":16.50', texto)
        self.assertIn('"galones":16.000', texto)

    def test_la_semana_y_el_mes_incluyen_el_dia(self):
        dia = hoy()
        anio, semana, _ = dia.isocalendar()
        clave = f"{anio}-W{semana:02d}"
        r = self.pedir("semanal", semana=clave).json()
        self.assertEqual((r["periodo"]["clave"], r["ventas"]["total"]), (clave, 264.00))
        self.assertEqual(self.pedir("mensual", mes=dia.strftime("%Y-%m")).json()["ventas"]["cantidad"], 3)
        ayer = self.pedir("diario", fecha=(dia - timedelta(days=1)).isoformat()).json()
        self.assertEqual((ayer["ventas"]["cantidad"], ayer["ventas"]["total"]), (0, 0))
        self.assertIsNone(ayer["ventas"]["ticketPromedio"])   # sin ventas no hay ticket
        # Hoy contra ayer: ayer no hubo ventas, así que no hay variación.
        self.assertEqual(self.pedir("diario").json()["comparacion"]["periodoAnterior"],
                         (dia - timedelta(days=1)).isoformat())

    def test_un_periodo_mal_escrito_responde_422(self):
        for ruta, parametro, mensaje in (("semanal", {"semana": "43"}, "La semana debe tener el formato 2026-W43"),
                                         ("mensual", {"mes": "2026-13"}, "El mes debe tener el formato 2026-10"),
                                         ("diario", {"fecha": "x"}, "El día debe tener el formato 2026-10-20")):
            respuesta = self.pedir(ruta, **parametro)
            self.assertEqual(respuesta.status_code, 422, ruta)
            self.assertEqual(respuesta.json()["detail"], mensaje)

    def test_una_estacion_inexistente_o_inactiva(self):
        self.assertEqual(self.pedir("diario", estacionId=9999).json()["detail"], "No existe la estación 9999")
        otra = Escenario("x").preparar()
        otra.conexion.execute("UPDATE estacion SET activo = false WHERE id = %s", (otra.estacion,))
        respuesta = self.pedir("diario", estacionId=otra.estacion)
        self.assertEqual(respuesta.status_code, 422)
        self.assertEqual(respuesta.json()["detail"], "La estación X-EST está inactiva")
        otra.cerrar()
        self.assertEqual(self.pedir("diario", estacionId="abc").status_code, 422)


class VolumenesTests(SimpleTestCase):
    databases = {"default"}

    def test_los_totales_separan_galones_de_metros_cubicos(self):
        e = Escenario("g").preparar()
        e.vender("16", "EFECTIVO")
        gnv, tanque, manguera = e.combustible("G-GNV", "GNV", "M3", "G-TQ-GNV")
        e.vender("5", "EFECTIVO", producto=gnv, manguera=manguera, tanque=tanque, precio=Decimal("2.00"))
        r = self.client.get("/analitica/v1/reportes/diario", {"estacionId": e.estacion},
                            **cabecera(e.dueno, "g.dueno", "DUENO")).json()
        e.cerrar()
        self.assertEqual(r["combustible"]["volumenes"], [{"unidad": "GAL", "cantidad": 16.000},
                                                         {"unidad": "M3", "cantidad": 5.000}])
        self.assertEqual({p["codigo"]: p["unidad"] for p in r["combustible"]["porProducto"]}["G-GNV"], "M3")
        self.assertEqual({m["mangueraId"]: m["unidad"] for m in r["combustible"]["porManguera"]}[manguera], "M3")
        self.assertEqual(len({o["operador"]: o for o in r["operadores"]}["g.operador"]["volumenes"]), 2)
