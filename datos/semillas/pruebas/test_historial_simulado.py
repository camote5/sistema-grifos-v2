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
        precios={2: [hs.PrecioExistente(Decimal("17.33"), vigente, None, True)],
                 5: [hs.PrecioExistente(Decimal("21.81"), vigente, None, True)],
                 1: [hs.PrecioExistente(Decimal("7.72"), vigente, None, True)]})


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
        for producto, filas in self.e.precios.items():
            tramos = [t for t in self.h.precios if t.producto_id == producto]
            self.assertGreaterEqual(len(tramos), 3)
            self.assertEqual(tramos[-1].hasta, filas[0].desde)
            for a, b in zip(tramos, tramos[1:]):
                self.assertEqual(a.hasta, b.desde)
        for v in self.h.ventas:
            if v.fecha_hora >= self.e.precios[v.producto_id][0].desde:
                self.assertEqual(v.precio, self.e.precios[v.producto_id][0].precio)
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

    def test_las_semillas_de_dos_sedes_no_repiten_uuid(self):
        otra = equipo()
        otra.estacion_id = 2
        uuids = {v.uuid for v in self.h.ventas}
        self.assertFalse(uuids & {v.uuid for v in hs.simular(otra, dias=90, hasta=HASTA, semilla=7).ventas})

    def test_el_sql_se_niega_a_aplicarse_sobre_una_sede_con_operacion(self):
        texto = "\n".join(hs.a_sql(self.h, self.e))
        self.assertIn("RAISE EXCEPTION", texto)
        self.assertIn("FROM turno_caja WHERE estacion_id = 1", texto)
        self.assertLess(texto.index("RAISE EXCEPTION"), texto.index("INSERT INTO"))


class PreciosQueYaExistenTests(unittest.TestCase):
    """Una sede donde ms-precios ya publicó: los tramos simulados no pisan ningún precio que ya existe."""

    def test_los_tramos_terminan_antes_del_primer_precio_existente_y_despues_se_usan_los_reales(self):
        e = equipo()
        hasta = datetime(2026, 11, 26, 23, 59, tzinfo=LIMA)
        empresa = hs.PrecioExistente(Decimal("20.90"), hasta - timedelta(days=30), None, False)
        v1 = hs.PrecioExistente(Decimal("17.99"), hasta - timedelta(days=10), hasta - timedelta(days=2), True)
        v2 = hs.PrecioExistente(Decimal("17.33"), hasta - timedelta(days=2), None, True)
        e.precios[2] = [empresa, v1, v2]
        h = hs.simular(e, dias=60, hasta=HASTA, semilla=3)
        tramos = [t for t in h.precios if t.producto_id == 2]
        self.assertEqual(tramos[-1].hasta, empresa.desde)
        for v in (v for v in h.ventas if v.producto_id == 2):
            if v.fecha_hora >= v2.desde:
                self.assertEqual(v.precio, Decimal("17.33"))
            elif v.fecha_hora >= v1.desde:
                self.assertEqual(v.precio, Decimal("17.99"))  # el de la sede manda sobre el de la empresa
            elif v.fecha_hora >= empresa.desde:
                self.assertEqual(v.precio, Decimal("20.90"))

    def test_un_hueco_entre_precios_existentes_se_dice(self):
        e = equipo()
        hasta = datetime(2026, 11, 26, 23, 59, tzinfo=LIMA)
        e.precios[2] = [hs.PrecioExistente(Decimal("17.99"), hasta - timedelta(days=10), hasta - timedelta(days=5), True),
                        hs.PrecioExistente(Decimal("17.33"), hasta - timedelta(days=2), None, True)]
        with self.assertRaisesRegex(ValueError, "sin precio"):
            hs.simular(e, dias=30, hasta=HASTA, semilla=3)

    def test_unos_turnos_que_no_cubren_el_dia_se_dicen(self):
        e = equipo()
        e.turnos = [hs.Turno(1, 6, 14), hs.Turno(2, 14, 22)]
        with self.assertRaisesRegex(ValueError, "turnos no cubren las horas 0, 1, 2, 3, 4, 5, 22, 23"):
            hs.simular(e, dias=5, hasta=HASTA, semilla=3)


class PersonalTests(unittest.TestCase):
    """La programación y las jornadas del año: de ahí salen los días trabajados, las faltas y las tardanzas."""

    @classmethod
    def setUpClass(cls):
        cls.e = equipo()
        cls.h = hs.simular(cls.e, dias=120, hasta=HASTA, semilla=11)

    def test_cada_caja_tiene_la_jornada_de_su_operador(self):
        jornadas = {(j.trabajador_id, j.fecha, j.turno_id): j for j in self.h.jornadas}
        trabajador = {o.usuario_id: o.trabajador_id for o in self.e.operadores}
        for c in self.h.cajas:
            j = jornadas[(trabajador[c.operador_id], c.fecha, c.turno_id)]
            self.assertLessEqual(j.entrada, c.cerrado_en)
            self.assertGreaterEqual(j.salida, j.entrada)

    def test_un_trabajador_tiene_a_lo_sumo_un_turno_programado_por_dia(self):
        claves = [(p.trabajador_id, p.fecha) for p in self.h.programacion]
        self.assertEqual(len(claves), len(set(claves)))

    def test_hay_faltas_y_quien_cubre_trabaja_sin_programacion(self):
        programado = {(p.trabajador_id, p.fecha, p.turno_id) for p in self.h.programacion}
        trabajado = {(j.trabajador_id, j.fecha, j.turno_id) for j in self.h.jornadas}
        faltas = programado - trabajado
        self.assertTrue(0.01 < len(faltas) / len(programado) < 0.08, len(faltas) / len(programado))
        coberturas = [j for j in self.h.jornadas if not j.programada]
        self.assertGreaterEqual(len(coberturas), len(faltas))
        for j in coberturas:
            self.assertEqual((j.minutos_extra, j.minutos_falta, j.minutos_tardanza), (j.minutos_trabajados, 0, 0))

    def test_los_minutos_siguen_las_reglas_de_la_jornada(self):
        for j in (j for j in self.h.jornadas if j.programada):
            trabajados = int((j.salida - j.entrada).total_seconds() // 60)
            self.assertEqual(j.minutos_trabajados, trabajados)
            tarde = int((j.entrada - j.programado_inicio).total_seconds() // 60)
            self.assertEqual(j.minutos_tardanza, tarde if tarde > 15 else 0)
            self.assertEqual(j.minutos_falta, tarde if tarde > 15 else 0)
            self.assertEqual(j.minutos_extra, max(int((j.salida - j.programado_fin).total_seconds() // 60), 0))
        tardanzas = sum(1 for j in self.h.jornadas if j.minutos_tardanza)
        self.assertTrue(0.02 < tardanzas / len(self.h.jornadas) < 0.15)

    def test_el_sql_trae_programacion_jornadas_y_la_fecha_de_ingreso(self):
        texto = "\n".join(hs.a_sql(self.h, self.e))
        self.assertIn("INSERT INTO programacion_turno", texto)
        self.assertIn("INSERT INTO asistencia", texto)
        self.assertIn("'CERRADA', 'TRABAJADOR'", texto)
        # el primer turno es la noche anterior al primer día: cubre las ventas de 00:00 a 06:00
        primero = min(p.fecha for p in self.h.programacion)
        self.assertEqual(primero, HASTA - timedelta(days=120))
        self.assertIn(f"UPDATE trabajador SET fecha_ingreso = LEAST(fecha_ingreso, '{primero}')", texto)

    def test_con_tres_operadores_alguien_dobla_turno_en_vez_de_fallar(self):
        e = equipo()
        e.operadores = e.operadores[:3]
        h = hs.simular(e, dias=200, hasta=HASTA, semilla=5)
        self.assertEqual(len(h.cajas), len(h.jornadas))
        claves = [(p.trabajador_id, p.fecha) for p in h.programacion]
        self.assertEqual(len(claves), len(set(claves)))
