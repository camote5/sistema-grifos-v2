"""
La retrospectiva del asistente (docs/v2/backend.md 4.30): cada tropiezo que el código ya detecta (una elección que no
vale, una cifra sin respaldo, un periodo que hubo que corregir…) queda guardado y clasificado, sin el usuario ni los
datos de la consulta, y nunca tumba una respuesta. Solo lo lee el dueño.
"""
import json
import os
import sqlite3
import tempfile
import unittest
from contextlib import closing
from types import SimpleNamespace
from unittest.mock import patch

import httpx
from fastapi.testclient import TestClient

from asistente import app as servicio
from asistente import config, modelo, proveedores, retrospectiva
from asistente.api_grifo import ClienteGrifo
from asistente.proveedores import Respuesta

REPORTE = {"ventas": {"total": 1250.5, "cantidad": 12, "anuladas": 1, "porMedioDePago": {"EFECTIVO": 1000.5, "TARJETA": 250}},
           "comparacion": {"variacionTotal": 8.4, "periodoAnterior": "2026-10-22"},
           "combustible": {"volumenes": [{"unidad": "GAL", "cantidad": 75.8}],
                           "porProducto": [{"nombre": "Regular", "galones": 75.8, "importe": 1250.5, "unidad": "GAL"}]},
           "operadores": [{"nombre": "Rosa Quispe", "total": 1250.5}]}
VENTAS = {"herramienta": "ventas", "periodo": "hoy", "fecha": None, "por": "modelo"}
BUENA = Respuesta("Hoy se vendió S/ 1,250.50 en 12 ventas.", "prueba")


class ConArchivo(unittest.TestCase):

    def setUp(self):
        carpeta = tempfile.TemporaryDirectory()
        self.addCleanup(carpeta.cleanup)
        self.ruta = os.path.join(carpeta.name, "retrospectiva.db")
        for parche in (patch.object(config, "RETROSPECTIVA", self.ruta), patch.object(config, "HISTORIAL", "")):
            parche.start()
            self.addCleanup(parche.stop)

    def filas(self) -> list[dict]:
        if not os.path.exists(self.ruta):
            return []
        with closing(sqlite3.connect(self.ruta)) as conexion:
            conexion.row_factory = sqlite3.Row
            return [dict(f) | {"detalle": json.loads(f["detalle"])}
                    for f in conexion.execute("SELECT * FROM tropiezo ORDER BY id")]


class ArchivoTests(ConArchivo):

    def anotado(self, tipo="cifra_sin_respaldo", pregunta="¿cuánto vendí hoy?", **detalle):
        retrospectiva.empezar()
        retrospectiva.anotar(tipo, **detalle)
        return retrospectiva.cerrar(pregunta, "DUENO", {"contexto": {"herramienta": "ventas", "periodo": "hoy"},
                                                        "eleccion": "modelo", "modelo": None})

    def test_un_tropiezo_queda_con_su_rama_y_su_contexto(self):
        self.assertEqual(self.anotado(cifras=["1900"]), 1)
        fila = self.filas()[0]
        self.assertEqual((fila["rama"], fila["tipo"], fila["rol"], fila["pregunta"], fila["herramienta"], fila["periodo"],
                          fila["por"]), ("redaccion", "cifra_sin_respaldo", "DUENO", "¿cuánto vendí hoy?", "ventas", "hoy",
                                         "modelo"))
        self.assertEqual(fila["detalle"], {"cifras": ["1900"]})
        self.assertRegex(fila["cuando"], r"^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}[-+]\d{2}:\d{2}$")

    def test_sin_tropiezos_no_se_guarda_nada(self):
        retrospectiva.empezar()
        self.assertEqual(retrospectiva.cerrar("hola", "DUENO", {}), 0)
        self.assertEqual(self.filas(), [])

    def test_fuera_de_una_peticion_anotar_no_hace_nada(self):
        retrospectiva.anotar("cifra_sin_respaldo", cifras=["1"])
        self.assertEqual(retrospectiva.cerrar("x", "DUENO", {}), 0)

    def test_un_tipo_que_no_esta_en_el_arbol_no_se_anota(self):
        self.assertEqual(self.anotado("inventado"), 0)

    def test_el_texto_descartado_se_recorta(self):
        self.anotado(texto="a" * 5000)
        self.assertEqual(len(self.filas()[0]["detalle"]["texto"]), retrospectiva.LARGO_DEL_TEXTO)

    def test_solo_se_conservan_los_ultimos(self):
        with patch.object(retrospectiva, "MAXIMO", 3):
            for i in range(5):
                self.anotado(pregunta=f"pregunta {i}")
        self.assertEqual([f["pregunta"] for f in self.filas()], ["pregunta 2", "pregunta 3", "pregunta 4"])

    def test_sin_archivo_configurado_no_guarda_ni_falla(self):
        with patch.object(config, "RETROSPECTIVA", ""):
            self.assertEqual(self.anotado(), 0)
            self.assertEqual(retrospectiva.resumen()["total"], 0)
            self.assertEqual(retrospectiva.candidatos(), [])

    def test_si_el_archivo_no_se_puede_escribir_no_lanza(self):
        with patch.object(config, "RETROSPECTIVA", "/carpeta/que/no/existe/retrospectiva.db"):
            self.assertEqual(self.anotado(), 0)
            self.assertEqual(retrospectiva.resumen()["total"], 0)

    def test_el_resumen_es_el_arbol_con_sus_cuentas_y_ejemplos(self):
        self.anotado(cifras=["1900"])
        self.anotado(cifras=["7"])
        self.anotado("por_palabras", pregunta="bentas")
        r = retrospectiva.resumen()
        self.assertEqual((r["activo"], r["total"]), (True, 3))
        self.assertEqual(r["ramas"]["redaccion"], {"total": 2, "tipos": {"cifra_sin_respaldo": 2}})
        self.assertEqual(r["ramas"]["eleccion"], {"total": 1, "tipos": {"por_palabras": 1}})
        self.assertEqual(r["ramas"]["disponibilidad"], {"total": 0, "tipos": {}})
        self.assertEqual(r["porConsulta"], {"ventas": 3})
        ejemplo = r["ejemplos"]["cifra_sin_respaldo"][0]
        self.assertEqual((ejemplo["pregunta"], ejemplo["detalle"]), ("¿cuánto vendí hoy?", {"cifras": ["7"]}))


class ServicioTests(ConArchivo):

    def setUp(self):
        super().setUp()
        self.usuarios = {"t-dueno": {"rol": "DUENO", "username": "ana"}, "t-admin": {"rol": "ADMIN", "username": "manuel"},
                         "t-operador": {"rol": "OPERADOR", "username": "luis"}}

        def responder(peticion: httpx.Request) -> httpx.Response:
            yo = self.usuarios.get(peticion.headers["Authorization"].removeprefix("Bearer "))
            if peticion.url.path == "/api/v1/auth/yo":
                return httpx.Response(200, json=yo) if yo else httpx.Response(401, json={"detail": "Sesión vencida"})
            if peticion.url.path.startswith("/api/v1/reportes/"):
                return httpx.Response(200, json=REPORTE)
            return httpx.Response(404, json={"detail": "no simulado"})
        original, transporte = ClienteGrifo.__init__, httpx.MockTransport(responder)
        for parche in (patch.object(ClienteGrifo, "__init__", lambda s, token, base=None, transporte_=None:
                                    original(s, token, base or "http://api", transporte)),
                       patch.object(config, "SEDES", {})):
            parche.start()
            self.addCleanup(parche.stop)
        self.cliente = TestClient(servicio.app)

    def preguntar(self, texto, token="t-dueno", **mas):
        return self.cliente.post("/api/v1/asistente/preguntar", json={"pregunta": texto} | mas,
                                 headers={"Authorization": f"Bearer {token}"})

    def tipos(self) -> list[str]:
        return [f["tipo"] for f in self.filas()]

    @patch.object(modelo, "redactar", return_value=BUENA)
    @patch.object(modelo, "elegir", return_value=dict(VENTAS))
    def test_una_respuesta_sin_tropiezos_no_deja_nada(self, *_):
        self.assertEqual(self.preguntar("¿cuánto vendí hoy?").json()["origen"], "modelo")
        self.assertEqual(self.filas(), [])

    @patch.object(modelo, "redactar", return_value=Respuesta("Hoy se vendió S/ 1,900.00, un récord.", "prueba"))
    @patch.object(modelo, "elegir", return_value=dict(VENTAS))
    def test_una_cifra_inventada_queda_anotada_sin_el_usuario_ni_los_datos(self, *_):
        self.assertEqual(self.preguntar("¿cuánto vendí hoy?").json()["origen"], "plantilla")
        fila = self.filas()[0]
        self.assertEqual((fila["tipo"], fila["rol"], fila["herramienta"], fila["periodo"]),
                         ("cifra_sin_respaldo", "DUENO", "ventas", "hoy"))
        self.assertEqual(fila["detalle"]["cifras"], ["1900"])
        self.assertEqual((fila["detalle"]["texto"], fila["detalle"]["modelo"]),
                         ("Hoy se vendió S/ 1,900.00, un récord.", "prueba"))
        guardado = json.dumps(fila, ensure_ascii=False)
        self.assertNotIn("ana", guardado)
        self.assertNotIn("Rosa Quispe", guardado)   # los datos de la consulta no se guardan

    @patch.object(modelo, "redactar", return_value=Respuesta("", "prueba"))
    @patch.object(modelo, "elegir", return_value=dict(VENTAS))
    def test_una_redaccion_vacia(self, *_):
        self.preguntar("¿cuánto vendí hoy?")
        self.assertEqual(self.tipos(), ["texto_vacio"])

    @patch.object(modelo, "redactar", side_effect=modelo.ModeloNoDisponible("caído"))
    @patch.object(modelo, "elegir", return_value=dict(VENTAS))
    def test_el_modelo_no_disponible_al_redactar(self, *_):
        self.preguntar("¿cuánto vendí hoy?")
        self.assertEqual([(f["tipo"], f["rama"], f["detalle"]) for f in self.filas()],
                         [("modelo_no_disponible", "disponibilidad", {"paso": "redactar"})])

    @patch.object(modelo, "elegir", return_value={"herramienta": "fuera_de_alcance", "periodo": "hoy", "fecha": None,
                                                  "por": "modelo"})
    def test_una_pregunta_sin_respuesta(self, *_):
        self.preguntar("¿quién ganó el partido?")
        self.assertEqual([(f["tipo"], f["herramienta"]) for f in self.filas()], [("sin_respuesta", "fuera_de_alcance")])

    @patch.object(modelo, "elegir", return_value={"herramienta": "asistencia", "periodo": "hoy", "fecha": None,
                                                  "por": "modelo"})
    def test_una_consulta_que_ese_rol_no_tiene(self, *_):
        self.preguntar("¿quién faltó hoy?")   # la asistencia es del administrador, no del dueño
        self.assertEqual(self.tipos(), ["consulta_no_permitida", "sin_respuesta"])
        self.assertEqual(self.filas()[0]["detalle"], {"elegida": "asistencia"})

    @patch.object(modelo, "elegir", return_value=dict(VENTAS))
    def test_un_periodo_que_corrigio_el_codigo(self, *_):
        self.preguntar("¿cuánto se venderá mañana?")   # «mañana» lo calcula el código: el modelo dijo «hoy»
        fila = self.filas()[0]
        self.assertEqual((fila["tipo"], fila["rama"], fila["periodo"]), ("periodo_corregido", "eleccion", "fecha"))
        self.assertEqual((fila["detalle"]["antes"]["periodo"], fila["detalle"]["despues"]["periodo"]), ("hoy", "fecha"))
        self.assertEqual(len(self.filas()), 1)

    @patch.object(modelo, "conversar", return_value=Respuesta("¡Hola! Hoy vendiste S/ 500.", "prueba"))
    @patch.object(modelo, "elegir", return_value={"herramienta": "conversacion", "periodo": "hoy", "fecha": None,
                                                  "por": "modelo"})
    def test_un_saludo_que_traia_cifras(self, *_):
        self.preguntar("hola")
        self.assertEqual(self.tipos(), ["conversacion_no_aceptable"])

    def test_una_eleccion_que_no_vale_y_se_decide_por_palabras(self):
        with patch.object(modelo, "_chat", return_value=Respuesta("no es json", "prueba")), \
                patch.object(config, "NUBE_URL", ""), \
                patch.object(modelo, "redactar", return_value=BUENA):
            self.preguntar("¿cuánto vendí hoy?")
        self.assertEqual(self.tipos(), ["eleccion_invalida", "por_palabras"])
        self.assertEqual(self.filas()[0]["detalle"], {"modelo": "prueba", "texto": "no es json"})
        self.assertEqual(self.filas()[1]["por"], "palabras")

    def test_sin_ningun_modelo_al_elegir(self):
        with patch.object(modelo, "_chat", side_effect=modelo.ModeloNoDisponible("caído")), \
                patch.object(modelo, "redactar", return_value=BUENA):
            self.preguntar("¿cuánto vendí hoy?")
        self.assertEqual(self.tipos(), ["modelo_no_disponible", "por_palabras"])
        self.assertEqual(self.filas()[0]["detalle"], {"paso": "elegir"})

    @patch.object(modelo, "redactar", return_value=Respuesta("Ayer se vendió S/ 1,900.00.", "prueba"))
    @patch.object(modelo, "elegir", return_value=dict(VENTAS) | {"periodo": "ayer"})
    def test_una_pregunta_de_seguimiento_queda_marcada(self, *_):
        self.preguntar("¿y ayer?", historial=[{"pregunta": "¿cuánto vendí hoy?", "herramienta": "ventas", "periodo": "hoy"}])
        self.assertEqual(self.filas()[0]["seguimiento"], 1)

    @patch.object(modelo, "redactar", return_value=Respuesta("Hoy se vendió S/ 1,900.00.", "prueba"))
    @patch.object(modelo, "elegir", return_value=dict(VENTAS))
    def test_si_la_retrospectiva_falla_la_pregunta_se_responde_igual(self, *_):
        with patch.object(retrospectiva, "cerrar", side_effect=RuntimeError("disco lleno")):
            r = self.preguntar("¿cuánto vendí hoy?")
        self.assertEqual((r.status_code, r.json()["origen"]), (200, "plantilla"))

    @patch.object(modelo, "redactar", return_value=Respuesta("Hoy se vendió S/ 1,900.00.", "prueba"))
    @patch.object(modelo, "elegir", return_value=dict(VENTAS))
    def test_una_pregunta_que_falla_no_deja_tropiezos_para_la_siguiente(self, *_):
        self.assertEqual(self.preguntar("¿cuánto vendí hoy?", token="t-operador").status_code, 403)
        self.assertEqual(self.filas(), [])

    @patch.object(modelo, "redactar", return_value=Respuesta("Hoy se vendió S/ 1,900.00.", "prueba"))
    @patch.object(modelo, "elegir", return_value=dict(VENTAS))
    def test_el_resumen_solo_lo_lee_el_dueno(self, *_):
        self.preguntar("¿cuánto vendí hoy?")
        ruta = "/api/v1/asistente/retrospectiva"
        self.assertEqual(self.cliente.get(ruta).status_code, 401)
        self.assertEqual(self.cliente.get(ruta, headers={"Authorization": "Bearer t-vencido"}).status_code, 401)
        self.assertEqual(self.cliente.get(ruta, headers={"Authorization": "Bearer t-admin"}).status_code, 403)
        self.assertEqual(self.cliente.get(ruta, headers={"Authorization": "Bearer t-operador"}).status_code, 403)
        r = self.cliente.get(ruta, params={"dias": 7}, headers={"Authorization": "Bearer t-dueno"})
        self.assertEqual((r.status_code, r.json()["total"], r.json()["dias"]), (200, 1, 7))
        self.assertEqual(r.json()["ramas"]["redaccion"]["tipos"], {"cifra_sin_respaldo": 1})

    def test_un_aviso_descartado_queda_anotado(self):
        from asistente import avisos
        aviso = SimpleNamespace(hechos={"total": "S/ 10.00"})
        with patch.object(modelo, "avisar", return_value=Respuesta("Faltan S/ 999.00.", "prueba")), \
                patch.object(avisos, "reparos", return_value=[]):
            retrospectiva.empezar()
            self.assertIsNone(servicio._redactor_de_avisos()(aviso))
            retrospectiva.cerrar(None, "DUENO", None)
        self.assertEqual([(f["tipo"], f["pregunta"], f["detalle"]["cifras"]) for f in self.filas()],
                         [("aviso_descartado", "", ["999"])])


class CandidatosTests(ConArchivo):

    def tropiezo(self, tipo, pregunta, herramienta="ventas", periodo="hoy", rol="DUENO", seguimiento=False):
        retrospectiva.empezar()
        retrospectiva.anotar(tipo)
        retrospectiva.cerrar(pregunta, rol, {"contexto": {"herramienta": herramienta, "periodo": periodo}}, seguimiento)

    def test_una_entrada_por_pregunta_con_lo_que_se_respondio_la_ultima_vez(self):
        self.tropiezo("cifra_sin_respaldo", "¿Cuánto vendí hoy?")
        self.tropiezo("cifra_sin_respaldo", "cuanto vendi hoy")      # la misma, escrita de otro modo
        self.tropiezo("periodo_corregido", "¿quién trabaja mañana?", "horario", "fecha", rol="ADMIN")
        casos = retrospectiva.candidatos()
        self.assertEqual([(c["pregunta"], c["rol"], c["herramienta"], c["periodo"], c["confianza"], c["veces"]) for c in casos],
                         [("cuanto vendi hoy", "DUENO", "ventas", "hoy", "alta", 2),
                          ("¿quién trabaja mañana?", "ADMIN", "horario", "fecha", "alta", 1)])
        self.assertEqual(casos[0]["motivo"], "cifra_sin_respaldo")

    def test_la_confianza_es_la_mas_baja_de_sus_motivos(self):
        self.tropiezo("por_palabras", "bentas de oy")
        self.tropiezo("cifra_sin_respaldo", "bentas de oy")
        self.tropiezo("sin_respuesta", "¿quién ganó el partido?", "fuera_de_alcance", None)
        casos = {c["pregunta"]: c for c in retrospectiva.candidatos()}
        self.assertEqual((casos["bentas de oy"]["confianza"], casos["bentas de oy"]["motivo"]),
                         ("media", "por_palabras, cifra_sin_respaldo"))
        self.assertEqual((casos["¿quién ganó el partido?"]["confianza"], casos["¿quién ganó el partido?"]["herramienta"],
                          casos["¿quién ganó el partido?"]["periodo"]), ("baja", "fuera_de_alcance", "hoy"))

    def test_una_pregunta_de_seguimiento_siempre_es_de_confianza_baja(self):
        self.tropiezo("cifra_sin_respaldo", "¿y ayer?", periodo="ayer", seguimiento=True)
        caso = retrospectiva.candidatos()[0]
        self.assertEqual((caso["confianza"], caso["seguimiento"]), ("baja", True))

    def test_no_son_candidatos_los_avisos_ni_el_modelo_caido(self):
        retrospectiva.empezar()
        retrospectiva.anotar("aviso_descartado")
        retrospectiva.cerrar(None, "DUENO", None)
        self.tropiezo("modelo_no_disponible", "¿cuánto vendí hoy?")
        self.assertEqual(retrospectiva.candidatos(), [])


class RutaDeCandidatosTests(ServicioTests):

    @patch.object(modelo, "redactar", return_value=Respuesta("Hoy se vendió S/ 1,900.00.", "prueba"))
    @patch.object(modelo, "elegir", return_value=dict(VENTAS))
    def test_los_candidatos_solo_los_lee_el_dueno(self, *_):
        self.preguntar("¿cuánto vendí hoy?")
        ruta = "/api/v1/asistente/retrospectiva/candidatos"
        self.assertEqual(self.cliente.get(ruta).status_code, 401)
        self.assertEqual(self.cliente.get(ruta, headers={"Authorization": "Bearer t-admin"}).status_code, 403)
        r = self.cliente.get(ruta, headers={"Authorization": "Bearer t-dueno"})
        self.assertEqual(r.status_code, 200)
        self.assertEqual([(c["pregunta"], c["herramienta"], c["motivo"]) for c in r.json()["candidatos"]],
                         [("¿cuánto vendí hoy?", "ventas", "cifra_sin_respaldo")])


if __name__ == "__main__":
    unittest.main()
