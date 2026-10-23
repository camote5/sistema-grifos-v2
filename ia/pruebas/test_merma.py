"""Los tres niveles de merma de la captura del dueño, con números controlados."""
import unittest
from datetime import datetime, timedelta
from decimal import Decimal as D

from asistente.merma import Lectura, Movimiento, clasificar

T0 = datetime(2026, 10, 23, 8, 0)


def en(minutos: int) -> datetime:
    return T0 + timedelta(minutes=minutos)


def jornada(perdida_por_venta: dict[str, D], ventas: int = 6, volumen: D = D("100")):
    """ventas intervalos entre lecturas del ATG; en cada uno despacha una manguera, por turnos, como al leer cada minuto."""
    lecturas, despachos, nivel = [Lectura(T0, D("10000"))], [], D("10000")
    mangueras = list(perdida_por_venta)
    for i in range(1, ventas + 1):
        manguera = mangueras[(i - 1) % len(mangueras)]
        despachos.append(Movimiento(en(i * 10 - 5), volumen, manguera=manguera, operador=f"op-{manguera}"))
        nivel -= volumen * (1 + perdida_por_venta[manguera] / 100)
        lecturas.append(Lectura(en(i * 10), nivel))
    return lecturas, despachos


class MermaTests(unittest.TestCase):

    def test_una_merma_pequena_es_tolerable(self):
        lecturas, despachos = jornada({"m1": D("0.3"), "m2": D("0.3")})
        r = clasificar(lecturas, [], despachos)
        self.assertEqual(r.nivel, "TOLERABLE")
        self.assertEqual(r.porcentaje, D("0.30"))
        self.assertEqual(r.despachado, D("600.000"))

    def test_una_manguera_que_pierde_mas_es_anomalia_operativa(self):
        lecturas, despachos = jornada({"m1": D("0.1"), "m2": D("0.6")})
        r = clasificar(lecturas, [], despachos)
        self.assertEqual(r.nivel, "OPERATIVA")
        self.assertEqual([s.nombre for s in r.sospechosos if s.tipo == "manguera"], ["m2"])

    def test_perder_sin_ventas_es_posible_fuga(self):
        lecturas = [Lectura(en(0), D("8000")), Lectura(en(60), D("7996")), Lectura(en(120), D("7992"))]
        r = clasificar(lecturas, [], [])
        self.assertEqual(r.nivel, "FUGA")
        self.assertEqual(r.perdida_en_reposo, D("8.000"))
        self.assertEqual(r.intervalos_en_reposo, 2)

    def test_una_recepcion_no_se_confunde_con_ganancia_ni_fuga(self):
        lecturas = [Lectura(en(0), D("5000")), Lectura(en(30), D("9000")), Lectura(en(60), D("9000"))]
        r = clasificar(lecturas, [Movimiento(en(10), D("4000"))], [])
        self.assertEqual(r.nivel, "TOLERABLE")
        self.assertEqual(r.perdida, D("0.000"))

    def test_sin_dos_lecturas_no_hay_conclusion(self):
        self.assertEqual(clasificar([Lectura(T0, D("1"))], [], []).nivel, "SIN_DATOS")


if __name__ == "__main__":
    unittest.main()
