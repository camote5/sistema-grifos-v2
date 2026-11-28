"""El puntaje del banco de preguntas: cuenta aciertos sin llamar a ningún modelo, y el banco del repositorio es válido."""
import json
import tempfile
import unittest
from collections import Counter
from pathlib import Path

from asistente.herramientas import PERIODOS, herramientas_de
from evaluacion import puntaje

CASOS = [{"pregunta": "¿cuánto vendí hoy?", "rol": "DUENO", "herramienta": "ventas", "periodo": "hoy"},
         {"pregunta": "¿cuánto queda en los tanques esta semana?", "rol": "DUENO", "herramienta": "tanques",
          "periodo": "semana"}]


def siempre(herramienta: str, periodo: str = "hoy", por: str = "modelo"):
    return lambda pregunta, rol: {"herramienta": herramienta, "periodo": periodo, "fecha": None, "por": por}


class PuntajeTests(unittest.TestCase):

    def test_cuenta_aciertos_de_herramienta_y_de_periodo(self):
        def elegir(pregunta, rol):
            return {"herramienta": "ventas" if "vendí" in pregunta else "tanques", "periodo": "hoy", "por": "modelo"}
        r = puntaje.calificar(CASOS, elegir)
        self.assertEqual((r["total"], r["herramienta_ok"], r["periodo_ok"]), (2, 2, 1))
        self.assertEqual(r["por_herramienta"], {"ventas": {"total": 1, "ok": 1}, "tanques": {"total": 1, "ok": 1}})
        self.assertEqual(len(r["segundos"]), 2)

    def test_registra_el_fallo_con_lo_esperado_y_lo_obtenido(self):
        r = puntaje.calificar(CASOS[:1], siempre("tanques"))
        self.assertEqual(r["herramienta_ok"], 0)
        self.assertEqual(r["periodo_ok"], 0)  # sin la herramienta correcta el periodo no cuenta
        self.assertEqual(r["fallos"], [{"pregunta": "¿cuánto vendí hoy?", "esperada": "ventas", "obtenida": "tanques"}])

    def test_un_caso_con_historial_se_lo_pasa_a_elegir_y_se_cuenta_aparte(self):
        turno = {"pregunta": "¿cuánto vendí hoy?", "herramienta": "ventas", "periodo": "hoy"}
        casos = [{"pregunta": "¿y ayer?", "rol": "DUENO", "herramienta": "ventas", "periodo": "ayer", "historial": [turno]},
                 CASOS[0]]
        recibido = []

        def elegir(pregunta, rol, historial=None):
            recibido.append(historial)
            return {"herramienta": "ventas", "periodo": "ayer" if historial else "hoy", "por": "modelo"}
        r = puntaje.calificar(casos, elegir)
        self.assertEqual(recibido, [[turno], None])
        self.assertEqual(r["seguimiento"], {"total": 1, "ok": 1})
        self.assertEqual((r["herramienta_ok"], r["periodo_ok"]), (2, 2))

    def test_la_conversacion_no_evalua_el_periodo(self):
        caso = [{"pregunta": "hola", "rol": "DUENO", "herramienta": "conversacion", "periodo": "hoy"}]
        self.assertEqual(puntaje.calificar(caso, siempre("conversacion", "mes"))["periodo_ok"], 1)

    def test_el_banco_rechaza_un_historial_mal_escrito(self):
        malo = [{"pregunta": "¿y ayer?", "rol": "DUENO", "herramienta": "ventas", "periodo": "ayer",
                 "historial": [{"pregunta": "faltas de Rosa", "herramienta": "asistencia", "periodo": "mes"}]}]
        with tempfile.TemporaryDirectory() as carpeta:
            ruta = Path(carpeta) / "banco.json"
            ruta.write_text(json.dumps(malo), encoding="utf-8")
            with self.assertRaises(ValueError):
                puntaje.cargar_banco(ruta)

    def test_cuenta_las_elegidas_por_palabras(self):
        self.assertEqual(puntaje.calificar(CASOS[:1], siempre("ventas", por="palabras"))["por_palabras"], 1)

    def test_fuera_de_alcance_no_evalua_el_periodo(self):
        caso = [{"pregunta": "¿va a llover?", "rol": "DUENO", "herramienta": "fuera_de_alcance", "periodo": "hoy"}]
        self.assertEqual(puntaje.calificar(caso, siempre("fuera_de_alcance", "mes"))["periodo_ok"], 1)

    def test_un_elegir_que_falla_cuenta_como_fallo_y_no_detiene_la_corrida(self):
        def elegir(pregunta, rol):
            raise RuntimeError("modelo caído")
        r = puntaje.calificar(CASOS, elegir)
        self.assertEqual((r["total"], r["herramienta_ok"]), (2, 0))
        self.assertEqual(r["fallos"][0]["obtenida"], "error: modelo caído")


class BancoTests(unittest.TestCase):

    def test_el_banco_del_repositorio_es_valido(self):
        casos = puntaje.cargar_banco(puntaje.BANCO)
        self.assertGreaterEqual(len(casos), 50)
        for caso in casos:
            permitidas = {*herramientas_de(caso["rol"]), "conversacion", "fuera_de_alcance"}
            self.assertIn(caso["herramienta"], permitidas, caso["pregunta"])
            self.assertIn(caso["periodo"], PERIODOS, caso["pregunta"])
        veces = Counter(c["herramienta"] for c in casos)
        for herramienta in [*herramientas_de("ADMIN"), "fuera_de_alcance"]:
            self.assertGreaterEqual(veces[herramienta], 3, herramienta)
        # La misma pregunta de seguimiento («¿y ayer?») vale con conversaciones anteriores distintas.
        distintos = {(c["pregunta"], json.dumps(c.get("historial"), sort_keys=True)) for c in casos}
        self.assertEqual(len(distintos), len(casos), "hay preguntas repetidas")
        self.assertGreaterEqual(veces["conversacion"], 8)
        self.assertGreaterEqual(sum(1 for c in casos if c.get("historial")), 10)
        self.assertGreaterEqual(veces["equipamiento"], 6)
        self.assertGreaterEqual(veces["quiebre_de_stock"], 5)

    def test_un_caso_sin_pregunta_no_se_acepta(self):
        with tempfile.TemporaryDirectory() as carpeta:
            ruta = Path(carpeta) / "banco.json"
            ruta.write_text(json.dumps([CASOS[0], {"rol": "DUENO", "herramienta": "ventas", "periodo": "hoy"}]),
                            encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "caso 2"):
                puntaje.cargar_banco(ruta)

    def test_un_rol_desconocido_no_se_acepta(self):
        with tempfile.TemporaryDirectory() as carpeta:
            ruta = Path(carpeta) / "banco.json"
            ruta.write_text(json.dumps([CASOS[0] | {"rol": "OPERADOR"}]), encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "caso 1"):
                puntaje.cargar_banco(ruta)


class InformeTests(unittest.TestCase):

    def test_el_informe_trae_los_porcentajes_y_los_fallos(self):
        from evaluacion import evaluar
        eleccion = puntaje.calificar(CASOS, siempre("ventas"))
        texto = evaluar.informe("modelo-de-prueba", eleccion,
                                {"total": 2, "descartadas": 1, "sin_modelo": 0, "segundos": [0.5, 1.5],
                                 "ejemplos": [{"pregunta": "¿cuánto vendí hoy?", "cifras": ["1900"]}]})
        self.assertIn("# Evaluación del asistente: modelo-de-prueba", texto)
        self.assertIn("| Consulta correcta | 1 de 2 (50.0 %) |", texto)
        self.assertIn("esperaba `tanques`, eligió `ventas`", texto)
        self.assertIn("| Redacciones descartadas por cifras sin respaldo | 1 de 2 (50.0 %) |", texto)
        self.assertIn("mediana 1.00 s · máximo 1.50 s", texto)

    def test_sin_fallos_lo_dice(self):
        from evaluacion import evaluar
        texto = evaluar.informe("m", puntaje.calificar(CASOS[:1], siempre("ventas")), None)
        self.assertIn("Ninguno.", texto)
        self.assertNotIn("## Redactar", texto)
