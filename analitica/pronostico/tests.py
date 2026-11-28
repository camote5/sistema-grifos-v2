"""
El pronóstico de consumo por tanque: la historia cuenta los días sin ventas como cero y no incluye el día en curso;
con poca historia no se inventa un número; con suficiente, el árbol se mide contra un promedio simple sobre 28 días
que no vio y se usa el que menos se equivoca.
"""
import uuid
from datetime import date, datetime, time, timedelta
from decimal import Decimal
from zoneinfo import ZoneInfo

from django.test import SimpleTestCase

from nucleo.pruebas.escenario import Escenario
from nucleo.pruebas.tokens import cabecera, token_del_centro
from pronostico import consumo, modelo

LIMA = ZoneInfo("America/Lima")
HOY = datetime.now(LIMA).date()


def serie(dias: int, valor, hasta: date = HOY - timedelta(days=1)) -> list[tuple[date, Decimal]]:
    """«dias» días que terminan en «hasta»; el valor sale de valor(fecha)."""
    fechas = [hasta - timedelta(days=dias - 1 - i) for i in range(dias)]
    return [(f, Decimal(str(valor(f)))) for f in fechas]


def semanal(fecha: date) -> int:
    return 200 if fecha.weekday() >= 5 else 100


def con_ruido(fecha: date) -> float:
    """Patrón de un grifo: más el fin de semana y en quincena, con un vaivén fijo (sin azar: la prueba es repetible)."""
    base = 400 + (150 if fecha.weekday() in (4, 5) else 0) + (80 if fecha.day in (14, 15, 16, 29, 30, 31) else 0)
    return base + ((fecha.toordinal() * 37) % 41) - 20


class ModeloTests(SimpleTestCase):

    def test_con_menos_de_14_dias_no_hay_pronostico(self):
        p = modelo.pronosticar(serie(13, semanal), 7)
        self.assertIsNone(p.metodo)
        self.assertEqual(p.valores, [])
        self.assertIsNone(p.error)

    def test_sin_historia_tampoco(self):
        self.assertIsNone(modelo.pronosticar([], 7).metodo)

    def test_con_un_mes_usa_el_promedio_por_dia_de_la_semana(self):
        p = modelo.pronosticar(serie(30, semanal), 7)
        self.assertEqual(p.metodo, "promedio")
        self.assertIsNone(p.error)
        self.assertEqual([f for f, _ in p.valores], [HOY + timedelta(days=i) for i in range(7)])
        for fecha, cantidad in p.valores:
            self.assertEqual(cantidad, Decimal("200.000") if fecha.weekday() >= 5 else Decimal("100.000"), fecha)

    def test_con_seis_meses_mide_el_error_y_elige_el_mejor(self):
        p = modelo.pronosticar(serie(180, con_ruido), 14)
        self.assertEqual(p.error.dias, 28)
        self.assertEqual(p.metodo, "arbol" if p.error.arbol <= p.error.promedio else "promedio")
        self.assertLess(p.error.porcentual, Decimal("15"))
        por_dia = {f.weekday(): c for f, c in p.valores[:7]}
        self.assertGreater(por_dia[5], por_dia[1])  # el sábado se consume más que el martes
        self.assertEqual(len(p.valores), 14)
        for _, cantidad in p.valores:
            self.assertEqual(cantidad, cantidad.quantize(Decimal("0.001")))

    def test_el_arbol_aprende_la_quincena_que_el_promedio_no_ve(self):
        def quincena(fecha: date) -> int:
            return 900 if fecha.day in (15, 30) else 300
        p = modelo.pronosticar(serie(200, quincena), 30)
        self.assertEqual(p.metodo, "arbol")
        self.assertLess(p.error.arbol, p.error.promedio)
        de_quincena = [c for f, c in p.valores if f.day in (15, 30)]
        normales = [c for f, c in p.valores if f.day not in (14, 15, 16, 29, 30, 31, 1)]
        self.assertGreater(min(de_quincena), max(normales))

    def test_en_el_borde_entre_promedio_y_arbol_no_falla(self):
        for dias in (55, 56, 57, 83):
            p = modelo.pronosticar(serie(dias, con_ruido), 7)
            self.assertEqual((p.metodo, p.error), ("promedio", None), dias)
        p = modelo.pronosticar(serie(84, con_ruido), 7)
        self.assertEqual(p.error.dias, 28)

    def test_un_pronostico_repetido_no_vuelve_a_entrenar(self):
        from unittest.mock import patch
        modelo.olvidar()
        historia = serie(120, con_ruido)
        with patch.object(modelo, "_por_arbol", wraps=modelo._por_arbol) as entrenar:
            primero = modelo.pronosticar_con_cache(5, historia, 10)
            segundo = modelo.pronosticar_con_cache(5, historia, 10)
        self.assertEqual(primero, segundo)
        self.assertEqual(entrenar.call_count, 2)  # una medición y un reentrenamiento, una sola vez
        with patch.object(modelo, "_por_arbol", wraps=modelo._por_arbol) as entrenar:
            modelo.pronosticar_con_cache(5, historia + [(HOY, Decimal("400"))], 10)  # otra historia: otro pronóstico
        self.assertEqual(entrenar.call_count, 2)

    def test_el_mismo_historial_da_el_mismo_pronostico(self):
        self.assertEqual(modelo.pronosticar(serie(120, con_ruido), 10), modelo.pronosticar(serie(120, con_ruido), 10))

    def test_un_pronostico_nunca_es_negativo(self):
        def cae(fecha: date) -> int:  # baja 4 por día y lleva 10 días en cero
            return max(0, (HOY - fecha).days * 4 - 40)
        p = modelo.pronosticar(serie(120, cae), 30)
        self.assertTrue(all(c >= 0 for _, c in p.valores))

    def test_una_historia_en_ceros_pronostica_cero_sin_dividir_entre_cero(self):
        p = modelo.pronosticar(serie(90, lambda f: 0), 5)
        self.assertTrue(all(c == 0 for _, c in p.valores))
        self.assertIsNone(p.error.porcentual)


class ConsumoTests(SimpleTestCase):
    databases = {"default"}

    @classmethod
    def setUpClass(cls):
        super().setUpClass()
        e = cls.e = Escenario("p").preparar()
        cls.otro_producto, cls.otro_tanque, cls.otra_manguera = e.combustible("P-DIE", "Diésel", "GAL", "P-TQ2")
        _, cls.tanque_con_un_mes, _ = e.combustible("P-GLP", "GLP", "GAL", "P-TQ3")
        for dia in range(1, 35):
            cls.despachar(cls.tanque_con_un_mes, HOY - timedelta(days=dia), "120.25")
        cls.despachar(e.tanque, HOY - timedelta(days=5), "100.500")
        cls.despachar(e.tanque, HOY - timedelta(days=5), "50")
        cls.despachar(e.tanque, HOY - timedelta(days=2), "30")
        cls.despachar(e.tanque, HOY, "999")  # hoy va a medias: no entra
        cls.despachar(e.tanque, HOY - timedelta(days=3), "7", hora=time(23, 30))  # 23:30 de Lima sigue siendo ese día

    @classmethod
    def tearDownClass(cls):
        cls.e.cerrar()
        super().tearDownClass()

    @classmethod
    def despachar(cls, tanque: int, dia: date, galones: str, hora: time = time(10, 0)) -> None:
        cls.e.conexion.execute(
            "INSERT INTO despacho (uuid_dispositivo, manguera_id, trabajador_id, fecha_hora, galones, precio_unitario, "
            "monto, tanque_id) VALUES (%s, %s, %s, %s, %s, 10, %s, %s)",
            (uuid.uuid4(), cls.e.manguera, cls.e.trabajador, datetime.combine(dia, hora, LIMA), Decimal(galones),
             Decimal(galones) * 10, tanque))

    def test_los_dias_sin_ventas_cuentan_como_cero(self):
        historia = consumo.diario(self.e.estacion, HOY - timedelta(days=1))[self.e.tanque]
        self.assertEqual(historia, [(HOY - timedelta(days=5), Decimal("150.500")), (HOY - timedelta(days=4), Decimal("0")),
                                    (HOY - timedelta(days=3), Decimal("7")), (HOY - timedelta(days=2), Decimal("30")),
                                    (HOY - timedelta(days=1), Decimal("0"))])

    def test_el_dia_de_hoy_no_entra(self):
        historia = consumo.diario(self.e.estacion, HOY - timedelta(days=1))[self.e.tanque]
        self.assertNotIn(HOY, [f for f, _ in historia])
        self.assertNotIn(Decimal("999"), [c for _, c in historia])

    def test_un_tanque_sin_despachos_tiene_historia_vacia(self):
        self.assertEqual(consumo.diario(self.e.estacion, HOY - timedelta(days=1))[self.otro_tanque], [])

    def test_el_servicio_responde_un_tanque_por_fila(self):
        r = self.client.get("/analitica/v1/pronostico/consumo", {"estacionId": self.e.estacion},
                            **cabecera(self.e.dueno, "p.dueno", "DUENO"))
        self.assertEqual(r.status_code, 200)
        filas = {f["tanqueId"]: f for f in r.json()}
        self.assertEqual(set(filas), {self.e.tanque, self.otro_tanque, self.tanque_con_un_mes})
        con_pocos = filas[self.e.tanque]
        self.assertEqual((con_pocos["tanque"], con_pocos["unidad"], con_pocos["estacionId"]),
                         ("P-TQ", "GAL", self.e.estacion))
        self.assertEqual((con_pocos["diasDeHistoria"], con_pocos["metodo"], con_pocos["consumo"], con_pocos["error"]),
                         (5, None, [], None))
        self.assertEqual(con_pocos["consumoDeHoy"], 999)  # lo despachado hoy, para no descontarlo dos veces
        self.assertEqual(filas[self.otro_tanque]["diasDeHistoria"], 0)

    def test_las_cantidades_salen_con_tres_decimales(self):
        r = self.client.get("/analitica/v1/pronostico/consumo", {"estacionId": self.e.estacion, "dias": 3},
                            **cabecera(self.e.dueno, "p.dueno", "DUENO"))
        fila = next(f for f in r.json() if f["tanqueId"] == self.tanque_con_un_mes)
        self.assertEqual((fila["metodo"], fila["diasDeHistoria"]), ("promedio", 34))
        self.assertIn('"cantidad":120.250', r.content.decode())
        self.assertEqual(len(fila["consumo"]), 3)
        self.assertEqual(fila["consumo"][0]["fecha"], HOY.isoformat())
        self.assertIn('"promedioDiario":', r.content.decode())
        self.assertRegex(r.content.decode(), r'"cantidad":\d+\.\d{3}[,}]')

    def test_los_dias_fuera_de_rango_no_se_aceptan(self):
        for dias in ("0", "31", "x", "-1", "1.5"):
            r = self.client.get("/analitica/v1/pronostico/consumo", {"dias": dias},
                                **cabecera(self.e.dueno, "p.dueno", "DUENO"))
            self.assertEqual(r.status_code, 422, dias)

    def test_el_operador_no_lo_ve(self):
        r = self.client.get("/analitica/v1/pronostico/consumo", **cabecera(self.e.operador, "p.operador", "OPERADOR"))
        self.assertEqual(r.status_code, 403)

    def test_otra_estacion_no_trae_estos_tanques(self):
        r = self.client.get("/analitica/v1/pronostico/consumo", {"estacionId": 32000},
                            **cabecera(self.e.dueno, "p.dueno", "DUENO"))
        self.assertEqual(r.json(), [])


class StockDeLaCopiaTests(SimpleTestCase):
    """
    GET /analitica/v1/pronostico/tanques: el stock y el mínimo de cada tanque según la copia del centro, para decir
    cuándo se acaba cada uno en toda la empresa. Solo existe en el centro: en una sede el stock lo da su API.
    """
    databases = {"default"}
    RUTA = "/analitica/v1/pronostico/tanques"
    CALCULADO = datetime(2026, 11, 27, 14, 30, tzinfo=LIMA)

    @classmethod
    def setUpClass(cls):
        super().setUpClass()
        e = cls.e = Escenario("k").preparar()
        _, cls.inactivo, _ = e.combustible("K-DIE", "Diésel", "GAL", "K-TQ2")
        _, cls.sin_stock, _ = e.combustible("K-GLP", "GLP", "GAL", "K-TQ3")
        c = e.conexion
        c.execute("UPDATE tanque SET activo = false WHERE id = %s", (cls.inactivo,))
        # En el centro estas vistas las crea ms-central (V3): el tanque trae el stock que envió la sede, y hay un dueño.
        c.execute("CREATE TABLE IF NOT EXISTS stock_de_prueba (tanque_id int PRIMARY KEY, stock_gal numeric(12,3), "
                  "stock_en timestamptz)")
        c.execute("DELETE FROM stock_de_prueba")
        c.execute("INSERT INTO stock_de_prueba VALUES (%s, 2500.5, %s)", (e.tanque, cls.CALCULADO))
        c.execute("CREATE OR REPLACE VIEW analitica.tanque AS SELECT t.id, t.estacion_id, t.codigo, t.producto_id, "
                  "t.capacidad_gal, t.nivel_minimo_gal, t.nivel_critico_gal, t.activo, s.stock_gal, s.stock_en "
                  "FROM tanque t LEFT JOIN stock_de_prueba s ON s.tanque_id = t.id")
        c.execute("CREATE TABLE IF NOT EXISTS dueno_de_prueba (id int PRIMARY KEY, username text, activo boolean)")
        c.execute("DELETE FROM dueno_de_prueba")
        c.execute("INSERT INTO dueno_de_prueba VALUES (7, 'ana', true)")
        c.execute("CREATE OR REPLACE VIEW analitica.dueno AS SELECT id, username, activo FROM dueno_de_prueba")
        c.execute("GRANT SELECT ON analitica.dueno TO grifo_analitica")

    @classmethod
    def tearDownClass(cls):
        c = cls.e.conexion
        c.execute("DROP VIEW analitica.tanque")   # la de una sede, como la deja V31
        c.execute("CREATE VIEW analitica.tanque AS SELECT id, estacion_id, codigo, producto_id, capacidad_gal, "
                  "nivel_minimo_gal, nivel_critico_gal, activo FROM tanque")
        c.execute("GRANT SELECT ON analitica.tanque TO grifo_analitica")
        c.execute("DROP VIEW IF EXISTS analitica.dueno")
        c.execute("DROP TABLE IF EXISTS dueno_de_prueba, stock_de_prueba")
        cls.e.cerrar()
        super().tearDownClass()

    def del_dueno(self) -> dict:
        return {"HTTP_AUTHORIZATION": "Bearer " + token_del_centro(7, "ana")}

    def test_en_el_centro_da_el_stock_el_minimo_y_cuando_se_calculo(self):
        with self.settings(GRIFO_JWT_EMISOR="grifo-central"):
            r = self.client.get(self.RUTA, {"estacionId": self.e.estacion}, **self.del_dueno())
        self.assertEqual(r.status_code, 200)
        filas = {f["tanqueId"]: f for f in r.json()}
        self.assertEqual(set(filas), {self.e.tanque, self.sin_stock})   # el inactivo no sale
        fila = filas[self.e.tanque]
        self.assertEqual((fila["estacionId"], fila["estacion"], fila["estacionNombre"]),
                         (self.e.estacion, "K-EST", "Estación de prueba"))
        self.assertEqual((fila["tanque"], fila["combustible"], fila["unidad"]), ("K-TQ", "Gasohol Regular", "GAL"))
        self.assertEqual(Decimal(str(fila["stockGal"])), Decimal("2500.5"))
        self.assertEqual(Decimal(str(fila["nivelMinimoGal"])),
                         self.e.uno("SELECT nivel_minimo_gal FROM tanque WHERE id = %s", self.e.tanque))
        self.assertEqual(datetime.fromisoformat(fila["stockEn"]), self.CALCULADO)

    def test_un_tanque_del_que_aun_no_llego_el_stock_sale_sin_el(self):
        with self.settings(GRIFO_JWT_EMISOR="grifo-central"):
            filas = {f["tanqueId"]: f for f in self.client.get(self.RUTA, **self.del_dueno()).json()}
        self.assertIsNone(filas[self.sin_stock]["stockGal"])
        self.assertIsNone(filas[self.sin_stock]["stockEn"])

    def test_otra_sede_no_trae_estos_tanques(self):
        with self.settings(GRIFO_JWT_EMISOR="grifo-central"):
            self.assertEqual(self.client.get(self.RUTA, {"estacionId": 32000}, **self.del_dueno()).json(), [])

    def test_en_una_sede_no_existe(self):
        r = self.client.get(self.RUTA, **cabecera(self.e.dueno, "k.dueno", "DUENO"))
        self.assertEqual(r.status_code, 404)
