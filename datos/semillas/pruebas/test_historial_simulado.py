"""
El historial simulado (sin base de datos): repetible con la misma semilla, cada venta cuadra, los correlativos no
saltan ni se repiten, ningún tanque queda negativo ni pasa su capacidad, los precios cambian por tramos y el patrón de
un grifo se nota (más el sábado que el martes, más en hora punta). Correr desde la raíz del repositorio:

    python3 -m unittest discover -s datos/semillas/pruebas -t datos/semillas
"""
import unittest
from collections import Counter, defaultdict
from datetime import date, datetime, timedelta
from decimal import ROUND_HALF_UP, Decimal
from zoneinfo import ZoneInfo

import historial_simulado as hs

LIMA = ZoneInfo("America/Lima")
HASTA = date(2026, 11, 26)


def equipo() -> hs.Equipo:
    vigente = datetime(2026, 11, 25, 20, 29, tzinfo=LIMA)
    return hs.Equipo(
        estacion_id=1, admin_id=1, siguiente_caja_id=10,
        operadores=[hs.Operador(usuario_id=20 + i, trabajador_id=30 + i) for i in range(6)],
        turnos=[hs.Turno(1, 6, 14), hs.Turno(2, 14, 22), hs.Turno(3, 22, 6)],
        serie=hs.Serie(id=4, serie="B001", ultimo_numero=54),
        tanques=[hs.Tanque(1, "T-REG", 2, Decimal("6000"), Decimal("1500"), Decimal("0")),
                 hs.Tanque(2, "T-DIE", 5, Decimal("8000"), Decimal("2000"), Decimal("3000")),
                 hs.Tanque(3, "T-GLP", 1, Decimal("4000"), Decimal("800"), Decimal("0"))],
        mangueras=[hs.Manguera(1, 1, 101), hs.Manguera(2, 1, 101), hs.Manguera(3, 2, 101), hs.Manguera(4, 3, 102)],
        precios={2: hs.Precio(Decimal("17.33"), vigente), 5: hs.Precio(Decimal("21.81"), vigente),
                 1: hs.Precio(Decimal("7.72"), vigente)})


class HistorialTests(unittest.TestCase):

    @classmethod
    def setUpClass(cls):
        cls.e = equipo()
        cls.h = hs.simular(cls.e, dias=90, hasta=HASTA, semilla=7)

    def test_la_misma_semilla_da_el_mismo_sql(self):
        otro = hs.simular(equipo(), dias=90, hasta=HASTA, semilla=7)
        self.assertEqual(list(hs.a_sql(self.h, self.e)), list(hs.a_sql(otro, equipo())))
        distinto = hs.simular(equipo(), dias=90, hasta=HASTA, semilla=8)
        self.assertNotEqual(len(distinto.ventas), 0)
        self.assertNotEqual([v.total for v in distinto.ventas[:50]], [v.total for v in self.h.ventas[:50]])

    def test_cubre_los_dias_pedidos_y_ninguno_despues(self):
        dias = {v.fecha_hora.astimezone(LIMA).date() for v in self.h.ventas}
        self.assertEqual(min(dias), HASTA - timedelta(days=89))
        self.assertEqual(max(dias), HASTA)
        self.assertEqual(len(dias), 90)

    def test_cada_venta_cuadra(self):
        for v in self.h.ventas:
            self.assertEqual(v.importe, (v.galones * v.precio).quantize(Decimal("0.01"), ROUND_HALF_UP))
            self.assertEqual(v.total, v.importe)
            self.assertEqual(v.gravada, (v.total / Decimal("1.18")).quantize(Decimal("0.01"), ROUND_HALF_UP))
            self.assertEqual(v.gravada + v.igv, v.total)
            self.assertEqual(v.galones, v.galones.quantize(Decimal("0.001")))
            self.assertGreater(v.total, 0)
            self.assertLess(v.total, Decimal("700"))  # una boleta desde S/ 700 exige identificar al cliente
            self.assertIn(v.medio_pago, ("EFECTIVO", "TARJETA", "BILLETERA"))

    def test_los_correlativos_siguen_al_ultimo_sin_huecos_ni_repetidos(self):
        numeros = [v.numero for v in self.h.ventas]
        self.assertEqual(numeros, list(range(55, 55 + len(numeros))))

    def test_cada_venta_cae_en_una_caja_de_su_turno_y_su_operador(self):
        cajas = {c.id: c for c in self.h.cajas}
        for v in self.h.ventas:
            c = cajas[v.caja_id]
            self.assertTrue(c.abierto_en <= v.fecha_hora < c.cerrado_en, (v, c))
            self.assertEqual(v.trabajador_id, next(o.trabajador_id for o in self.e.operadores
                                                    if o.usuario_id == c.operador_id))
        ids = [c.id for c in self.h.cajas]
        self.assertEqual(ids, list(range(10, 10 + len(ids))))

    def test_el_efectivo_esperado_de_cada_caja_es_el_de_sus_ventas(self):
        efectivo = defaultdict(Decimal)
        for v in self.h.ventas:
            if v.medio_pago == "EFECTIVO":
                efectivo[v.caja_id] += v.total
        for c in self.h.cajas:
            self.assertEqual(c.efectivo_esperado, c.monto_inicial + efectivo[c.id])

    def test_un_operador_nunca_tiene_dos_cajas_a_la_vez(self):
        por_operador = defaultdict(list)
        for c in self.h.cajas:
            por_operador[c.operador_id].append(c)
        for cajas in por_operador.values():
            cajas.sort(key=lambda c: c.abierto_en)
            for a, b in zip(cajas, cajas[1:]):
                self.assertLessEqual(a.cerrado_en, b.abierto_en)

    def test_ningun_tanque_queda_negativo_ni_pasa_su_capacidad(self):
        movimientos = sorted([(r.fecha_hora, r.tanque_id, r.volumen) for r in self.h.recepciones]
                             + [(v.fecha_hora, v.tanque_id, -v.galones) for v in self.h.ventas])
        stock = {t.id: t.stock_inicial for t in self.e.tanques}
        capacidad = {t.id: t.capacidad for t in self.e.tanques}
        for _, tanque, cantidad in movimientos:
            stock[tanque] += cantidad
            self.assertGreaterEqual(stock[tanque], 0)
            self.assertLessEqual(stock[tanque], capacidad[tanque])

    def test_una_medicion_por_tanque_y_dia_con_merma_pequena(self):
        por_tanque = Counter(m.tanque_id for m in self.h.mediciones)
        self.assertEqual(set(por_tanque.values()), {90})
        capacidad = {t.id: t.capacidad for t in self.e.tanques}
        for m in self.h.mediciones:
            self.assertTrue(0 <= m.volumen <= capacidad[m.tanque_id])

    def test_las_guias_no_se_repiten_en_un_tanque(self):
        guias = [(r.tanque_id, r.guia) for r in self.h.recepciones]
        self.assertEqual(len(guias), len(set(guias)))

    def test_el_precio_cambia_por_tramos_y_termina_en_el_vigente(self):
        for producto, precio in self.e.precios.items():
            tramos = [t for t in self.h.precios if t.producto_id == producto]
            self.assertGreaterEqual(len(tramos), 3)
            self.assertEqual(tramos[-1].hasta, precio.vigente_desde)
            for a, b in zip(tramos, tramos[1:]):
                self.assertEqual(a.hasta, b.desde)
        for v in self.h.ventas:
            if v.fecha_hora >= self.e.precios[v.producto_id].vigente_desde:
                self.assertEqual(v.precio, self.e.precios[v.producto_id].precio)
            else:
                tramo = next(t for t in self.h.precios if t.producto_id == v.producto_id
                             and t.desde <= v.fecha_hora < t.hasta)
                self.assertEqual(v.precio, tramo.precio)

    def test_el_patron_de_un_grifo(self):
        por_dia = Counter(v.fecha_hora.astimezone(LIMA).weekday() for v in self.h.ventas)
        self.assertGreater(por_dia[5], por_dia[1] * 1.15)  # sábado frente a martes
        por_hora = Counter(v.fecha_hora.astimezone(LIMA).hour for v in self.h.ventas)
        self.assertGreater(por_hora[7], por_hora[3] * 3)   # hora punta frente a madrugada

    def test_el_sql_es_una_sola_transaccion_y_actualiza_la_serie(self):
        sql = list(hs.a_sql(self.h, self.e))
        self.assertEqual(sql[0], "BEGIN;")
        self.assertEqual(sql[-1], "COMMIT;")
        texto = "\n".join(sql)
        self.assertIn(f"UPDATE serie_comprobante SET ultimo_numero = {self.h.ventas[-1].numero} WHERE id = 4;", texto)
        self.assertIn("setval('turno_caja_id_seq'", texto)
        self.assertIn("Historial SIMULADO", texto)
