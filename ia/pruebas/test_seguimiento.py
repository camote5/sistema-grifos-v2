"""
Cómo sigue la conversación (docs/v2/backend.md 4.32): sugerencias tras una respuesta, aclarar una pregunta que no se
entendió, preguntas compuestas y la respuesta en dos tiempos. Todo lo decide el código; el modelo solo redacta.
"""
import json
import unittest
from decimal import Decimal
from pathlib import Path
from unittest.mock import patch

import httpx
from fastapi.testclient import TestClient

from asistente import app as servicio
from asistente import config, herramientas, modelo, proveedores, seguimiento
from asistente.api_grifo import ClienteGrifo
from asistente.herramientas import Resultado, bloque, herramientas_de

FUERA = {"herramienta": "fuera_de_alcance", "periodo": "hoy", "fecha": None, "por": "modelo"}


class SugerenciasTests(unittest.TestCase):

    def test_cada_sugerencia_es_de_una_consulta_que_existe_y_que_el_rol_tiene(self):
        todas = herramientas_de("ADMIN")
        for herramienta in todas:
            for rol in ("DUENO", "ADMIN"):
                for periodo in ("hoy", "ayer", "semana", "mes", "fecha", None):
                    sugerencias = seguimiento.despues_de(herramienta, periodo, rol)
                    self.assertLessEqual(len(sugerencias), seguimiento.MAXIMO)
                    for s in sugerencias:
                        elegida = modelo.elegir_por_palabras(s["pregunta"], rol)["herramienta"]
                        self.assertIn(elegida, herramientas_de(rol), (herramienta, rol, s))
        # comparar_sedes es del dueño en el centro: el administrador no la tiene (test_comparar_sedes la cubre)
        self.assertEqual(set(seguimiento.DESPUES_DE), set(todas) | {"comparar_sedes"})

    def test_tras_las_ventas_de_hoy_ofrece_las_de_ayer(self):
        self.assertEqual(seguimiento.despues_de("ventas", "hoy", "DUENO")[0],
                         {"texto": "Ventas de ayer", "pregunta": "¿Cuánto se vendió ayer?"})
        self.assertEqual(seguimiento.despues_de("ventas", "mes", "DUENO")[0]["texto"], "Ventas de hoy")

    def test_el_dueno_no_recibe_sugerencias_del_personal(self):
        for herramienta in herramientas_de("DUENO"):
            preguntas = [s["pregunta"] for s in seguimiento.despues_de(herramienta, "hoy", "DUENO")]
            self.assertFalse([p for p in preguntas if "tarde" in p or "trabaja" in p or "personal" in p], herramienta)

    def test_aclarar_ofrece_lo_del_tema_si_lo_reconoce(self):
        reconocido, sugerencias = seguimiento.aclarar("¿cuánta plata entró?", "DUENO")
        self.assertTrue(reconocido)
        self.assertEqual(sugerencias[0]["texto"], "Ventas de hoy")
        reconocido, sugerencias = seguimiento.aclarar("¿va a llover?", "DUENO")
        self.assertFalse(reconocido)
        self.assertEqual(len(sugerencias), 3)
        # al dueño no se le ofrece lo del personal aunque la pregunta lo nombre
        self.assertEqual(seguimiento.aclarar("la gente del turno", "DUENO"), (False, seguimiento.aclarar("x", "DUENO")[1]))
        self.assertTrue(seguimiento.aclarar("la gente del turno", "ADMIN")[0])


class PartesTests(unittest.TestCase):

    def test_parte_una_pregunta_que_pide_consultas_distintas(self):
        self.assertEqual(seguimiento.partes("¿Cuánto se vendió hoy y cuánto stock queda?"),
                         ["¿Cuánto se vendió hoy?", "¿Cuánto stock queda hoy?"])
        self.assertEqual(seguimiento.partes("ventas y merma de ayer"), ["¿Ventas de ayer?", "¿Merma de ayer?"])
        self.assertEqual(len(seguimiento.partes("¿cómo van las ventas, los tanques y la merma?")), 3)
        # entre dos oraciones el periodo no se hereda
        self.assertEqual(seguimiento.partes("¿Cómo van las ventas? ¿Y la merma de la semana?"),
                         ["¿Cómo van las ventas?", "¿Y la merma de la semana?"])

    def test_no_parte_lo_que_es_una_sola_consulta(self):
        for pregunta in ("¿quién faltó y quién llegó tarde?", "ventas de Rosa y de Juan", "precio del diésel y la gasolina",
                         "ventas por combustible y por medio de pago", "hola y gracias", "¿Cuánto se vendió hoy?",
                         "ventas, tanques, merma y precios"):
            self.assertEqual(seguimiento.partes(pregunta), [], pregunta)

    def test_ninguna_pregunta_del_banco_se_parte(self):
        banco = json.loads((Path(__file__).parent.parent / "evaluacion" / "banco.json").read_text(encoding="utf-8"))
        casos = banco if isinstance(banco, list) else banco["casos"]
        self.assertEqual([c["pregunta"] for c in casos if seguimiento.partes(c["pregunta"])], [])


def _de(nombre: str, total: str):
    def consulta(cliente, per, *_, **__):
        return Resultado(nombre, {"total": Decimal(total)}, f"En {nombre} hay {total}.",
                         bloques=[bloque(f"{nombre} · {per.etiqueta}", [f"Total: {total}"])])
    return consulta


class ServicioTests(unittest.TestCase):

    def setUp(self):
        self.rol = "DUENO"

        def responder(peticion: httpx.Request) -> httpx.Response:
            if peticion.url.path == "/api/v1/auth/yo":
                return httpx.Response(200, json={"rol": self.rol, "username": "manuel"})
            return httpx.Response(404, json={"detail": "no simulado"})
        original, transporte = ClienteGrifo.__init__, httpx.MockTransport(responder)
        for parche in (patch.object(ClienteGrifo, "__init__", lambda s, token, base=None, transporte_=None:
                                    original(s, token, base or "http://api", transporte)),
                       patch.object(config, "SEDES", {}), patch.object(config, "HISTORIAL", ""),
                       patch.object(config, "RETROSPECTIVA", ""),
                       patch.dict(herramientas.HERRAMIENTAS, {"ventas": _de("ventas", "1900"), "tanques": _de("tanques", "350")}),
                       patch.object(modelo, "elegir", side_effect=lambda p, rol="DUENO", h=None: modelo.elegir_por_palabras(p, rol, h))):
            parche.start()
            self.addCleanup(parche.stop)
        self.cliente = TestClient(servicio.app)

    def preguntar(self, texto, ruta="/api/v1/asistente/preguntar"):
        return self.cliente.post(ruta, json={"pregunta": texto}, headers={"Authorization": "Bearer t"})

    @patch.object(modelo, "redactar", return_value=proveedores.Respuesta("Se vendió 1900.", "m"))
    def test_una_respuesta_con_datos_trae_con_que_seguir(self, _):
        r = self.preguntar("¿Cuánto se vendió hoy?").json()
        self.assertEqual((r["herramienta"], r["origen"]), ("ventas", "modelo"))
        self.assertEqual(r["sugerencias"][0], {"texto": "Ventas de ayer", "pregunta": "¿Cuánto se vendió ayer?"})

    def test_lo_que_no_se_entiende_se_aclara_con_opciones(self):
        r = self.preguntar("¿cuánta plata entró?").json()
        self.assertEqual(r["herramienta"], "fuera_de_alcance")
        self.assertIn("No estoy seguro", r["respuesta"])
        self.assertEqual(r["sugerencias"][0]["texto"], "Ventas de hoy")
        self.assertNotIn("sinEntender", r)
        # sin tema reconocible: el texto de siempre, con las consultas de siempre a un toque
        r = self.preguntar("¿va a llover?").json()
        self.assertIn("no lo puedo consultar", r["respuesta"])
        self.assertEqual(len(r["sugerencias"]), 3)

    def test_un_saludo_no_trae_sugerencias(self):
        with patch.object(modelo, "conversar", side_effect=modelo.ModeloNoDisponible("x")):
            self.assertNotIn("sugerencias", self.preguntar("hola").json())

    @patch.object(modelo, "redactar", side_effect=lambda pregunta, hechos, nombre=None:
                  proveedores.Respuesta(f"Hay {hechos['total']}.", "m"))
    def test_una_pregunta_compuesta_responde_cada_parte_con_sus_datos(self, redactar):
        r = self.preguntar("¿Cuánto se vendió hoy y cuánto stock queda?").json()
        self.assertEqual((r["herramienta"], r["eleccion"], r["origen"], r["verificada"]), ("compuesta", "partes", "modelo", True))
        self.assertEqual([b["titulo"].split(" · ")[0] for b in r["bloques"]], ["ventas", "tanques"])
        self.assertEqual(r["resumen"], "Hay 1900. Hay 350.")
        self.assertEqual(set(r["datos"]), {"ventas", "tanques"})
        self.assertEqual(r["contexto"]["herramienta"], "tanques")
        # cada parte se redactó solo con sus propios datos
        self.assertEqual([llamada.args[1] for llamada in redactar.call_args_list], [{"total": Decimal("1900")}, {"total": Decimal("350")}])

    def test_si_una_parte_inventa_una_cifra_esa_parte_sale_con_plantilla(self):
        with patch.object(modelo, "redactar", side_effect=lambda pregunta, hechos, nombre=None: proveedores.Respuesta(
                "Hay 9999." if hechos["total"] == Decimal("350") else "Hay 1900.", "m")):
            r = self.preguntar("¿Cuánto se vendió hoy y cuánto stock queda?").json()
        self.assertEqual(r["resumen"], "Hay 1900.")
        self.assertNotIn("9999", r["respuesta"])
        self.assertIn("En tanques hay 350.", r["respuesta"])

    def test_si_una_parte_no_da_datos_se_responde_la_pregunta_entera(self):
        self.rol = "DUENO"
        with patch.object(seguimiento, "partes", return_value=["¿Cuánto se vendió hoy?", "¿va a llover?"]), \
                patch.object(modelo, "redactar", return_value=proveedores.Respuesta("Se vendió 1900.", "m")):
            r = self.preguntar("¿Cuánto se vendió hoy y va a llover?").json()
        self.assertEqual(r["herramienta"], "ventas")

    @patch.object(modelo, "redactar", return_value=proveedores.Respuesta("Se vendió 1900.", "m"))
    def test_la_respuesta_progresiva_entrega_primero_los_datos_y_luego_la_redaccion(self, _):
        respuesta = self.preguntar("¿Cuánto se vendió hoy?", "/api/v1/asistente/preguntar/progresivo")
        self.assertEqual(respuesta.headers["content-type"], "application/x-ndjson")
        self.assertEqual(respuesta.headers["x-accel-buffering"], "no")
        datos, final = [json.loads(linea) for linea in respuesta.text.splitlines()]
        self.assertEqual((datos["etapa"], datos["parcial"], datos["origen"], datos["respuesta"]),
                         ("datos", True, "plantilla", "En ventas hay 1900."))
        self.assertEqual(datos["bloques"], final["bloques"])
        self.assertEqual((final["etapa"], final["origen"], final["resumen"]), ("final", "modelo", "Se vendió 1900."))
        self.assertNotIn("parcial", final)
        # la final es la misma respuesta de /preguntar
        igual = self.preguntar("¿Cuánto se vendió hoy?").json()
        self.assertEqual({k: v for k, v in final.items() if k not in ("etapa", "generadoEn")},
                         {k: v for k, v in igual.items() if k != "generadoEn"})

    def test_sin_nada_que_redactar_la_progresiva_trae_solo_la_final(self):
        respuesta = self.preguntar("¿va a llover?", "/api/v1/asistente/preguntar/progresivo")
        lineas = [json.loads(linea) for linea in respuesta.text.splitlines()]
        self.assertEqual([linea["etapa"] for linea in lineas], ["final"])

    def test_la_progresiva_sin_sesion_responde_401_como_siempre(self):
        respuesta = self.cliente.post("/api/v1/asistente/preguntar/progresivo", json={"pregunta": "¿Cuánto se vendió hoy?"})
        self.assertEqual(respuesta.status_code, 401)

    def test_si_el_modelo_falla_tras_los_datos_la_final_sale_con_plantilla(self):
        with patch.object(modelo, "redactar", side_effect=modelo.ModeloNoDisponible("x")):
            respuesta = self.preguntar("¿Cuánto se vendió hoy?", "/api/v1/asistente/preguntar/progresivo")
        datos, final = [json.loads(linea) for linea in respuesta.text.splitlines()]
        self.assertEqual((datos["etapa"], final["etapa"], final["origen"]), ("datos", "final", "plantilla"))


if __name__ == "__main__":
    unittest.main()
