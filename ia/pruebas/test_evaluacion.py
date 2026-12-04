"""El puntaje del banco de preguntas: cuenta aciertos sin llamar a ningún modelo, y el banco del repositorio es válido."""
import json
import tempfile
import unittest
from collections import Counter
from pathlib import Path
from unittest.mock import patch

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
            permitidas = {*herramientas_de(caso["rol"], centro=bool(caso.get("centro"))), "conversacion",
                          "fuera_de_alcance"}
            self.assertIn(caso["herramienta"], permitidas, caso["pregunta"])
            self.assertIn(caso["periodo"], PERIODOS, caso["pregunta"])
        veces = Counter(c["herramienta"] for c in casos)
        for herramienta in [*herramientas_de("ADMIN"), *herramientas_de("DUENO", centro=True), "fuera_de_alcance"]:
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


class RetrospectivaTests(unittest.TestCase):
    """Los tropiezos del asistente entran al banco solo confirmados por una persona (docs/v2/backend.md 4.30)."""

    def setUp(self):
        carpeta = tempfile.TemporaryDirectory()
        self.addCleanup(carpeta.cleanup)
        self.banco = Path(carpeta.name) / "banco.json"
        self.candidatos = Path(carpeta.name) / "candidatos.json"
        self.banco.write_text(json.dumps(CASOS, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")

    def recibido(self, pregunta, **mas):
        return {"pregunta": pregunta, "rol": "DUENO", "herramienta": "ventas", "periodo": "ayer",
                "motivo": "cifra_sin_respaldo", "confianza": "alta", "seguimiento": False, "veces": 2,
                "ultima": "2026-12-02T10:00:00-05:00"} | mas

    def pendientes(self):
        return json.loads(self.candidatos.read_text(encoding="utf-8"))

    def test_recoge_solo_lo_que_el_banco_no_tiene_y_sin_confirmar(self):
        from evaluacion import recoger
        nuevos = recoger.recoger([self.recibido("¿Cuánto vendí HOY?"),      # ya está en el banco, escrita de otro modo
                                  self.recibido("¿cuánto vendí ayer?"), self.recibido("cuanto vendi ayer")],
                                 self.banco, self.candidatos)
        self.assertEqual(nuevos, 1)
        self.assertEqual([(c["pregunta"], c["confirmado"]) for c in self.pendientes()], [("¿cuánto vendí ayer?", False)])

    def test_recoger_otra_vez_no_duplica_ni_pisa_lo_ya_revisado(self):
        from evaluacion import recoger
        recoger.recoger([self.recibido("¿cuánto vendí ayer?")], self.banco, self.candidatos)
        revisado = self.pendientes()
        revisado[0] |= {"confirmado": True, "periodo": "ayer"}
        self.candidatos.write_text(json.dumps(revisado), encoding="utf-8")
        self.assertEqual(recoger.recoger([self.recibido("¿cuánto vendí ayer?"), self.recibido("¿y la semana?")],
                                         self.banco, self.candidatos), 1)
        self.assertEqual([(c["pregunta"], c["confirmado"]) for c in self.pendientes()],
                         [("¿cuánto vendí ayer?", True), ("¿y la semana?", False)])

    def test_incorpora_solo_los_confirmados_y_el_banco_queda_valido(self):
        from evaluacion import recoger
        recoger.recoger([self.recibido("¿cuánto vendí ayer?"), self.recibido("¿y la semana?", periodo="semana")],
                        self.banco, self.candidatos)
        revisado = self.pendientes()
        revisado[0]["confirmado"] = True
        self.candidatos.write_text(json.dumps(revisado), encoding="utf-8")
        self.assertEqual(recoger.incorporar(self.banco, self.candidatos), 1)
        casos = puntaje.cargar_banco(self.banco)
        self.assertEqual(casos[:2], CASOS)   # lo que ya estaba no cambia
        self.assertEqual(casos[2], {"pregunta": "¿cuánto vendí ayer?", "rol": "DUENO", "herramienta": "ventas",
                                    "periodo": "ayer", "origen": "retrospectiva", "motivo": "cifra_sin_respaldo"})
        self.assertEqual([c["pregunta"] for c in self.pendientes()], ["¿y la semana?"])

    def test_un_confirmado_mal_etiquetado_no_toca_el_banco(self):
        from evaluacion import recoger
        recoger.recoger([self.recibido("¿cuánto vendí ayer?")], self.banco, self.candidatos)
        revisado = self.pendientes()
        revisado[0] |= {"confirmado": True, "herramienta": "no_existe"}
        self.candidatos.write_text(json.dumps(revisado), encoding="utf-8")
        antes = self.banco.read_text(encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "caso 3"):
            recoger.incorporar(self.banco, self.candidatos)
        self.assertEqual(self.banco.read_text(encoding="utf-8"), antes)
        self.assertEqual(len(self.pendientes()), 1)
        self.assertEqual(list(self.banco.parent.glob("*.nuevo.json")), [])

    def test_sin_confirmados_no_cambia_nada(self):
        from evaluacion import recoger
        recoger.recoger([self.recibido("¿cuánto vendí ayer?")], self.banco, self.candidatos)
        antes = self.banco.read_text(encoding="utf-8")
        self.assertEqual(recoger.incorporar(self.banco, self.candidatos), 0)
        self.assertEqual(self.banco.read_text(encoding="utf-8"), antes)

    def test_el_banco_real_se_reescribe_igual(self):
        # incorporar reescribe el archivo entero: su formato no debe mover ni una línea de lo que ya estaba
        texto = puntaje.BANCO.read_text(encoding="utf-8")
        self.assertEqual(json.dumps(json.loads(texto), ensure_ascii=False, indent=1) + "\n", texto)

    def test_los_casos_de_la_retrospectiva_se_cuentan_aparte_y_salen_en_el_informe(self):
        from evaluacion import evaluar
        casos = [CASOS[0] | {"origen": "retrospectiva", "motivo": "por_palabras"},
                 CASOS[1] | {"origen": "retrospectiva", "motivo": "sin_respuesta"}]
        r = puntaje.calificar(casos, siempre("ventas"))
        self.assertEqual(r["retrospectiva"], {"total": 2, "ok": 1})
        self.assertIn("| Tropiezos reales que entraron por la retrospectiva: consulta y periodo correctos | 1 de 2 (50.0 %) |",
                      evaluar.informe("m", r, None))
        self.assertNotIn("retrospectiva", evaluar.informe("m", puntaje.calificar(CASOS, siempre("ventas")), None))

    def test_desde_un_archivo_de_retrospectiva(self):
        from asistente import config, retrospectiva
        from evaluacion import recoger
        archivo = self.banco.parent / "retrospectiva.db"
        with patch.object(config, "RETROSPECTIVA", str(archivo)):
            retrospectiva.empezar()
            retrospectiva.anotar("por_palabras")
            retrospectiva.cerrar("bentas de ayer", "DUENO", {"contexto": {"herramienta": "ventas", "periodo": "ayer"}})
        self.assertEqual([(c["pregunta"], c["confianza"]) for c in recoger.desde_el_archivo(archivo)],
                         [("bentas de ayer", "media")])
        self.assertNotEqual(config.RETROSPECTIVA, str(archivo))   # la configuración queda como estaba
