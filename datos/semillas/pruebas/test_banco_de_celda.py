"""
El plan del banco de celda (sin API ni base de datos): E03 es una sede chica de 2 islas completas, sin isla de pruebas,
con 3 trabajadores nuevos y 2 clientes de crédito de 10 vehículos; E01 y E02 conservan el suyo. Correr desde la raíz
del repositorio:

    python3 -m unittest discover -s datos/semillas/pruebas -t datos/semillas
"""
import re
import unittest
from types import SimpleNamespace

import banco_de_celda as bc

PLACA = re.compile(r"^[A-Z0-9]{6,7}$")


class PlanDeE03Tests(unittest.TestCase):

    def test_dos_islas_completas(self):
        self.assertEqual(bc.ISLAS["E03"], {1: bc.TODOS, 2: bc.TODOS})
        self.assertEqual(len(bc.TODOS), 5)

    def test_e03_no_reserva_isla_de_pruebas_y_las_otras_si(self):
        self.assertIn("E03", bc.SIN_ISLA_DE_PRUEBAS)
        self.assertNotIn("E01", bc.SIN_ISLA_DE_PRUEBAS)
        self.assertNotIn("E02", bc.SIN_ISLA_DE_PRUEBAS)

    def test_tres_trabajadores_nuevos_con_dni_7199003x(self):
        personal = bc.PERSONAL["E03"]
        self.assertEqual(len(personal), 3)
        self.assertEqual([p[0] for p in personal], ["71990031", "71990032", "71990033"])
        self.assertNotIn("manuel.vega", [p[3] for p in personal])  # el operador de E03 ya existe: no se toca
        self.assertEqual(len({p[3] for p in personal}), 3)

    def test_dos_clientes_con_diez_placas_validas_cada_uno(self):
        clientes = bc.CLIENTES["E03"]
        self.assertEqual(len(clientes), 2)
        todas = []
        for base, limite, vehiculos in clientes:
            self.assertEqual(len(bc.ruc_valido(base)), 11)
            self.assertGreater(limite, 0)
            self.assertEqual(len(vehiculos), 10)
            todas += [bc.normalizar_placa(placa) for placa, _ in vehiculos]
        self.assertEqual(len(set(todas)), 20)
        for placa in todas:
            self.assertRegex(placa, PLACA)

    def test_e01_y_e02_conservan_su_plan(self):
        self.assertEqual(sorted(bc.ISLAS["E01"]), [1, 2, 3, 4, 5])
        self.assertEqual(sorted(bc.ISLAS["E02"]), [1, 2, 3, 4, 5])
        self.assertEqual((len(bc.PERSONAL["E01"]), len(bc.PERSONAL["E02"])), (8, 6))
        self.assertEqual(len(bc.CLIENTES["E01"]), 10)
        self.assertEqual(sum(len(v) for _, _, v in bc.CLIENTES["E01"]), 13)
        self.assertNotIn("E02", bc.CLIENTES)  # E02 sigue usando los clientes de E01


class FalsaApi:
    """Responde a lo mínimo que usa dejar_las_del_plan: listar islas, quitarlas y desactivarlas."""

    def __init__(self, numeros, viejas=False):
        self.islas = [{"id": n, "numero": n, "codigo": f"I-0{n}", "nombre": f"Isla {n}", "activo": True}
                      for n in numeros]
        self.todas = list(numeros)
        self.viejas = viejas  # pasó la hora: solo se desactiva
        self.quitadas, self.desactivadas = [], []

    def llamar(self, metodo, ruta, cuerpo=None, token=None):
        if metodo == "GET":
            return [dict(i) for i in self.islas]
        id_ = int(ruta.rsplit("/", 1)[1])
        if metodo == "DELETE":
            if self.viejas:
                raise bc.ErrorApi(422, f"La isla I-0{id_} se registró hace más de 60 minutos: solo se puede desactivar")
            self.quitadas.append(id_)
            self.islas = [i for i in self.islas if i["id"] != id_]
            return None
        assert metodo == "PUT" and cuerpo["activo"] is False and cuerpo["nombre"] == f"Isla {id_}"
        self.desactivadas.append(id_)
        self.islas = [i for i in self.islas if i["id"] != id_]


class QuitarIslasSobrantesTests(unittest.TestCase):

    def banco(self, numeros, viejas=False):
        api = FalsaApi(numeros, viejas)
        banco = bc.BancoDeCelda.__new__(bc.BancoDeCelda)
        banco.api, banco.admin, banco.resumen = api, "token", []
        banco.anotar = lambda texto: None
        return banco, api

    def test_quita_de_la_ultima_a_la_primera_las_que_no_estan_en_el_plan(self):
        banco, api = self.banco(range(1, 7))
        quedan = banco.dejar_las_del_plan({"id": 1, "codigo": "E03"}, {1: bc.TODOS, 2: bc.TODOS})
        self.assertEqual(api.quitadas, [6, 5, 4, 3])
        self.assertEqual([i["numero"] for i in quedan], [1, 2])

    def test_si_ya_son_las_del_plan_no_quita_nada(self):
        banco, api = self.banco([1, 2])
        banco.dejar_las_del_plan({"id": 1, "codigo": "E03"}, {1: bc.TODOS, 2: bc.TODOS})
        self.assertEqual(api.quitadas, [])

    def test_si_la_api_dice_que_ya_pasó_la_hora_desactiva_y_sigue(self):
        banco, api = self.banco(range(1, 7), viejas=True)
        quedan = banco.dejar_las_del_plan({"id": 1, "codigo": "E03"}, {1: bc.TODOS, 2: bc.TODOS})
        self.assertEqual(api.desactivadas, [6, 5, 4, 3])
        self.assertEqual([i["numero"] for i in quedan], [1, 2])

    def test_segunda_corrida_no_intenta_nada_sobre_las_inactivas(self):
        banco, api = self.banco(range(1, 7), viejas=True)
        banco.dejar_las_del_plan({"id": 1, "codigo": "E03"}, {1: bc.TODOS, 2: bc.TODOS})
        api.desactivadas.clear()
        banco.dejar_las_del_plan({"id": 1, "codigo": "E03"}, {1: bc.TODOS, 2: bc.TODOS})
        self.assertEqual((api.quitadas, api.desactivadas), ([], []))

    def test_otro_rechazo_de_la_api_no_se_traga(self):
        banco, api = self.banco(range(1, 4))
        listar = api.llamar

        def llamar(metodo, ruta, cuerpo=None, token=None):
            if metodo == "GET":
                return listar(metodo, ruta)
            raise bc.ErrorApi(422, "La isla I-03 tiene mangueras")
        api.llamar = llamar
        with self.assertRaises(bc.ErrorApi):
            banco.dejar_las_del_plan({"id": 1, "codigo": "E03"}, {1: bc.TODOS, 2: bc.TODOS})


if __name__ == "__main__":
    unittest.main()
