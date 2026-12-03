"""
El tutorial del panel (docs/v2/backend.md 4.31): el administrador pregunta cómo se hace algo y el asistente responde con
una guía escrita en código (nunca redactada por el modelo), con el botón para ir a esa sección y otras guías a un toque.
"""
import unittest
from unittest.mock import patch

import httpx
from fastapi.testclient import TestClient

from asistente import app as servicio
from asistente import config, modelo, novedades, tutorial
from asistente.api_grifo import ClienteGrifo

FUERA = {"herramienta": "fuera_de_alcance", "periodo": "hoy", "fecha": None, "por": "modelo"}


class GuiasTests(unittest.TestCase):

    def test_reconoce_cada_guia_por_como_se_pregunta(self):
        casos = {"¿Cómo cierro una caja?": "cerrar_caja", "como hago para contar la caja de un operador": "cerrar_caja",
                 "¿Dónde cambio el precio del diésel?": "cambiar_precio", "cómo se cambia un precio": "cambiar_precio",
                 "¿Cómo apruebo el ingreso de un operador?": "aprobar_ingreso",
                 "como activo un equipo nuevo": "activar_equipo", "¿cómo registro una tablet para la terminal?": "activar_equipo",
                 "¿Cómo programo los turnos de la semana?": "programar_turnos",
                 "necesito registrar a un trabajador nuevo, ¿cómo lo hago?": "nuevo_trabajador",
                 "¿Cómo bloqueo la estación por una fuga?": "bloquear_estacion",
                 "como saco a un operador de la terminal": "sacar_operador",
                 "¿Cómo descargo el reporte del mes?": "descargar_reporte"}
        self.assertEqual({p: tutorial.guia_de(p).clave for p in casos}, casos)

    def test_una_pregunta_de_datos_no_es_del_tutorial(self):
        for pregunta in ("¿Cuánto se vendió hoy?", "¿Cómo van las ventas?", "¿Cómo se cerró la caja de Rosa ayer?",
                         "¿Qué cajas no cuadraron este mes?", "¿Cómo va la merma?", "precio del diésel",
                         "¿Quién trabaja mañana?", "hola, ¿cómo estás?"):
            self.assertIsNone(tutorial.responder(pregunta), pregunta)

    def test_pedir_las_guias_lista_a_un_toque_las_del_rol_de_quien_pregunta(self):
        del_admin = tutorial.guias_de("ADMIN")
        for pregunta in ("¿Qué guías tienes?", "tutorial", "¿Cómo uso el sistema?", "enséñame a usar el panel"):
            r = tutorial.responder(pregunta, "ADMIN")
            self.assertEqual([s["texto"] for s in r["sugerencias"]], [g.titulo for g in del_admin], pregunta)
            self.assertNotIn("destino", r)
        # cada sugerencia, al tocarla, abre su guía
        self.assertEqual([tutorial.guia_de(s["pregunta"]).clave for s in r["sugerencias"]], [g.clave for g in del_admin])

    def test_cambiar_un_precio_y_bloquear_una_estacion_son_del_dueno_y_no_se_le_ofrecen_al_administrador(self):
        self.assertEqual({g.clave for g in tutorial.GUIAS if g.roles == ("DUENO",)}, {"cambiar_precio", "bloquear_estacion"})
        ofrecidas = [s["texto"] for s in tutorial.responder("¿Qué guías tienes?", "ADMIN")["sugerencias"]]
        self.assertNotIn("Cambiar el precio de un combustible", ofrecidas)
        self.assertNotIn("Bloquear una estación por una emergencia", ofrecidas)
        self.assertIn("Contar y cerrar una caja", ofrecidas)
        self.assertEqual({g.clave for g in tutorial.guias_de("DUENO")}, {"cambiar_precio", "bloquear_estacion"})

    def test_si_el_administrador_pide_una_guia_del_dueno_no_recibe_los_pasos_ni_el_boton(self):
        for pregunta, titulo in (("¿Cómo cambio el precio de un combustible?", "Cambiar el precio de un combustible"),
                                 ("¿Cómo bloqueo una estación?", "Bloquear una estación por una emergencia")):
            r = tutorial.responder(pregunta, "ADMIN")
            self.assertNotIn("destino", r, pregunta)
            self.assertIn(titulo, r["respuesta"])
            self.assertIn("le corresponde al dueño", r["respuesta"])
            self.assertNotIn("a el ", r["respuesta"])
            self.assertNotIn("1. ", r["respuesta"])
            self.assertEqual(r["bloques"][0]["grupos"], [])
            self.assertEqual(r["sugerencias"], [{"texto": "Ver otras guías", "pregunta": "¿Qué guías tienes?"}])
        # al dueño sí le corresponde
        self.assertEqual(tutorial.responder("¿Cómo bloqueo una estación?", "DUENO")["destino"], "estaciones")

    def test_una_guia_trae_sus_pasos_numerados_su_seccion_y_como_volver(self):
        r = tutorial.responder("¿Cómo cierro una caja?")
        self.assertEqual((r["origen"], r["verificada"], r["datos"], r["destino"]), ("plantilla", True, None, "cajas"))
        bloque = r["bloques"][0]
        self.assertEqual(bloque["titulo"], "Contar y cerrar una caja")
        pasos = bloque["grupos"][0]["renglones"]
        self.assertTrue(all(p.startswith(f"{n}. ") for n, p in enumerate(pasos, start=1)))
        self.assertIn("«Cerrar caja»", pasos[-1])
        self.assertIn("Contar y cerrar una caja", r["respuesta"])
        self.assertEqual(r["sugerencias"], [{"texto": "Ver otras guías", "pregunta": "¿Qué guías tienes?"}])
        self.assertEqual(r["guia"], "cerrar_caja")   # el panel sabe que es una guía y cuál

    def test_la_lista_dice_de_cada_guia_su_seccion_y_cuantos_pasos_tiene(self):
        lista = tutorial.responder("¿Qué guías tienes?", "ADMIN")
        self.assertNotIn("guia", lista)
        caja = lista["sugerencias"][0]
        self.assertEqual(caja, {"texto": "Contar y cerrar una caja", "pregunta": "¿Cómo cierro una caja?",
                                "guia": "cerrar_caja", "destino": "cajas", "pasos": 4})
        self.assertTrue(all(s["pasos"] >= 2 and s["destino"] and s["guia"] for s in lista["sugerencias"]))

    def test_cada_guia_lleva_a_una_seccion_y_tiene_pasos(self):
        for guia in tutorial.GUIAS:
            self.assertGreaterEqual(len(guia.pasos), 2, guia.clave)
            self.assertTrue(guia.destino and guia.pregunta and guia.titulo, guia.clave)
        self.assertEqual(len({g.clave for g in tutorial.GUIAS}), len(tutorial.GUIAS))


class ServicioTests(unittest.TestCase):

    def setUp(self):
        self.rol = "ADMIN"

        def responder(peticion: httpx.Request) -> httpx.Response:
            if peticion.url.path == "/api/v1/auth/yo":
                return httpx.Response(200, json={"rol": self.rol, "username": "manuel"})
            return httpx.Response(404, json={"detail": "no simulado"})
        original, transporte = ClienteGrifo.__init__, httpx.MockTransport(responder)
        for parche in (patch.object(ClienteGrifo, "__init__", lambda s, token, base=None, transporte_=None:
                                    original(s, token, base or "http://api", transporte)),
                       patch.object(config, "SEDES", {}), patch.object(config, "HISTORIAL", ""),
                       patch.object(config, "RETROSPECTIVA", "")):
            parche.start()
            self.addCleanup(parche.stop)
        self.cliente = TestClient(servicio.app)

    def preguntar(self, texto):
        return self.cliente.post("/api/v1/asistente/preguntar", json={"pregunta": texto},
                                 headers={"Authorization": "Bearer t"}).json()

    def test_el_administrador_recibe_la_guia_sin_que_intervenga_el_modelo(self):
        with patch.object(modelo, "elegir", side_effect=AssertionError("no se llama al modelo")):
            r = self.preguntar("¿Cómo cierro una caja?")
        self.assertEqual((r["herramienta"], r["origen"], r["destino"], r["modelo"], r["eleccion"]),
                         ("tutorial", "plantilla", "cajas", None, "palabras"))
        self.assertEqual(r["bloques"][0]["titulo"], "Contar y cerrar una caja")
        self.assertEqual(r["sugerencias"][0]["texto"], "Ver otras guías")

    def test_al_administrador_no_se_le_dan_los_pasos_de_lo_que_decide_el_dueno(self):
        with patch.object(modelo, "elegir", side_effect=AssertionError("no se llama al modelo")):
            precio = self.preguntar("¿Cómo cambio el precio de un combustible?")
            bloqueo = self.preguntar("¿Cómo bloqueo una estación?")
            lista = self.preguntar("¿Qué guías tienes?")
        for r in (precio, bloqueo):
            self.assertEqual((r["herramienta"], r["origen"]), ("tutorial", "plantilla"))
            self.assertIsNone(r.get("destino"))
            self.assertIn("al dueño", r["respuesta"])
        self.assertEqual([s["texto"] for s in lista["sugerencias"]], [g.titulo for g in tutorial.guias_de("ADMIN")])

    def test_el_dueno_no_recibe_las_guias_del_panel(self):
        self.rol = "DUENO"
        with patch.object(modelo, "elegir", return_value=dict(FUERA)):
            r = self.preguntar("¿Cómo cambio el precio de un combustible?")
        self.assertEqual(r["herramienta"], "fuera_de_alcance")

    def test_una_pregunta_de_datos_sigue_su_camino(self):
        with patch.object(modelo, "elegir", return_value=dict(FUERA)) as elegir:
            self.preguntar("¿Cómo van las ventas?")
        elegir.assert_called_once()

    def test_las_secciones_de_las_guias_y_de_los_avisos_son_nombres_de_seccion(self):
        from asistente import avisos
        conocidas = {"cajas", "comprobantes", "tanques", "combustibles", "estaciones", "solicitudes", "personal",
                     "programacion", "terminales", "reportes"}
        usadas = {g.destino for g in tutorial.GUIAS} | set(avisos.DESTINOS.values()) | set(novedades.DESTINOS.values())
        self.assertLessEqual(usadas, conocidas)   # las que el panel sabe abrir (Conversacion.tsx)


if __name__ == "__main__":
    unittest.main()
