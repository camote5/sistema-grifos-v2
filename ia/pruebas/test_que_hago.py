"""
«¿Qué hago ahora?» (docs/v2/backend.md 4.28, consulta `que_hago`): la lista de pendientes por prioridad, como
respuesta del chat. No repite reglas: llama a pendientes.calcular, la misma función que GET /asistente/pendientes. La
respuesta es siempre una plantilla (sin modelo) y lleva el `destino` del primer pendiente para el botón «Ir a …».
"""
import json
import unittest
from unittest.mock import patch

import httpx
from fastapi.testclient import TestClient

from asistente import app as servicio
from asistente import config, modelo, pendientes, seguimiento
from asistente.api_grifo import ErrorApi
from asistente.herramientas import armar_que_hago, herramientas_de, que_hago, texto_de
from evaluacion import puntaje
from pruebas import test_pendientes as tp
from pruebas.test_pendientes import caja, con_todo, equipo, estacion


def pendiente(tipo, titulo, detalle, destino, prioridad, sede=None, nombre=None) -> dict:
    """Un pendiente con la forma de pendientes.calcular (sede y sedeNombre solo en el centro)."""
    p = {"clave": f"{tipo}:{sede or 'sede'}", "prioridad": prioridad, "tipo": tipo, "titulo": titulo,
         "detalle": detalle, "destino": destino, "desde": None, "cuenta": 1}
    return p | ({"sede": sede, "sedeNombre": nombre or sede} if sede else {})


SUNAT = pendiente("sunat_rechazados", "SUNAT · 2 rechazados", "SUNAT rechazó 2 comprobantes en los últimos días.",
                  "comprobantes", 1)
ESTACION = pendiente("estacion_bloqueada", "Estación bloqueada", "Estación principal está bloqueada: Falla en el surtidor 2.",
                     "estaciones", 2)
TANQUE = pendiente("tanque_sin_stock", "Tanque sin stock: T2 (Diésel B5 S-50)",
                   "El tanque T2 (Diésel B5 S-50) está sin stock según el sistema: revisa si falta registrar una recepción.",
                   "tanques", 3)
INGRESO = pendiente("ingreso_pendiente", "Ingreso por aprobar: Walter Huamán",
                    "Walter Huamán pide ingresar en la terminal T2 y espera aprobación.", "solicitudes", 4)
EQUIPO = pendiente("activacion_pendiente", "Equipo por activar: «Tablet de la isla 2»",
                   "El equipo «Tablet de la isla 2» pide activarse como terminal.", "solicitudes", 4)
CAJA = pendiente("caja_abierta_de_dias_anteriores", "Caja abierta hace 2 días: Jorge Paucar",
                 "La caja de Jorge Paucar sigue abierta desde el 01/12/2026 07:58 (lleva 2 días).", "cajas", 5)

NADA = ("No tienes nada pendiente: no hay problemas con SUNAT, estaciones bloqueadas, tanques sin stock, solicitudes en "
        "espera ni cajas abiertas de días anteriores.")
NO_PUDE = "No pude revisar los pendientes ahora. Vuelve a preguntarme en un momento."

PREGUNTAS = ("¿Qué hago ahora?", "¿Qué tengo pendiente?", "¿Hay algo urgente que atender?",
             "¿Qué me recomiendas revisar hoy?", "¿Por dónde empiezo?", "¿Qué falta resolver?")


class ArmarTests(unittest.TestCase):
    """El texto, los bloques y el destino, con listas ya calculadas."""

    def test_en_una_sede_con_dos_pendientes(self):
        r = armar_que_hago([SUNAT, CAJA])
        self.assertEqual(r.herramienta, "que_hago")
        self.assertTrue(r.solo_plantilla)
        self.assertEqual(r.plantilla,
                         "Tienes 2 pendientes. Empieza por: SUNAT · 2 rechazados — SUNAT rechazó 2 comprobantes en los "
                         "últimos días. Después: Caja abierta hace 2 días: Jorge Paucar.")
        self.assertEqual(r.destino, "comprobantes")
        self.assertEqual(texto_de(r.bloques),
                         "Qué atender primero\n- SUNAT · 2 rechazados — SUNAT rechazó 2 comprobantes en los últimos días.\n"
                         "Después\n- Caja abierta hace 2 días: Jorge Paucar — La caja de Jorge Paucar sigue abierta "
                         "desde el 01/12/2026 07:58 (lleva 2 días).")
        self.assertEqual(r.hechos["total"], 2)
        self.assertEqual([p["titulo"] for p in r.hechos["pendientes"]], [SUNAT["titulo"], CAJA["titulo"]])

    def test_respeta_el_orden_que_trae_la_lista_y_el_destino_es_el_del_primero(self):
        r = armar_que_hago([ESTACION, TANQUE, EQUIPO])
        self.assertTrue(r.plantilla.startswith("Tienes 3 pendientes. Empieza por: Estación bloqueada — Estación "
                                               "principal está bloqueada: Falla en el surtidor 2. Después: "))
        self.assertTrue(r.plantilla.endswith("Después: Tanque sin stock: T2 (Diésel B5 S-50); Equipo por activar: "
                                             "«Tablet de la isla 2»."))
        self.assertEqual(r.destino, "estaciones")
        for primero, destino in ((TANQUE, "tanques"), (INGRESO, "solicitudes"), (CAJA, "cajas")):
            self.assertEqual(armar_que_hago([primero, SUNAT]).destino, destino)

    def test_con_uno_solo_va_en_singular_y_sin_despues(self):
        r = armar_que_hago([TANQUE])
        self.assertEqual(r.plantilla, "Tienes 1 pendiente. Empieza por: Tanque sin stock: T2 (Diésel B5 S-50) — El "
                                      "tanque T2 (Diésel B5 S-50) está sin stock según el sistema: revisa si falta "
                                      "registrar una recepción.")
        self.assertEqual([b["titulo"] for b in r.bloques], ["Qué atender primero"])
        self.assertNotIn("..", r.plantilla)

    def test_despues_del_primero_nombra_hasta_cinco_y_de_los_demas_dice_cuantos(self):
        lista = [SUNAT, ESTACION, TANQUE, INGRESO, EQUIPO, CAJA]           # el primero y cinco más: se nombran todos
        r = armar_que_hago(lista)
        self.assertTrue(r.plantilla.startswith("Tienes 6 pendientes. "))
        self.assertTrue(r.plantilla.endswith("Después: Estación bloqueada; Tanque sin stock: T2 (Diésel B5 S-50); "
                                             "Ingreso por aprobar: Walter Huamán; Equipo por activar: «Tablet de la "
                                             "isla 2»; Caja abierta hace 2 días: Jorge Paucar."))
        self.assertIsNone(r.bloques[1]["nota"])
        self.assertEqual(len(r.bloques[1]["grupos"][0]["renglones"]), 5)

        mas = dict(CAJA, titulo="Caja abierta hace 3 días: Rosa Quispe", detalle="La caja de Rosa Quispe sigue abierta.")
        r = armar_que_hago([*lista, mas])                                  # siete: el último no se nombra
        self.assertTrue(r.plantilla.endswith("Caja abierta hace 2 días: Jorge Paucar; y 1 pendiente más."))
        self.assertNotIn("Rosa Quispe", r.plantilla)
        self.assertEqual(r.bloques[1]["nota"], "Y 1 pendiente más.")
        r = armar_que_hago([*lista, mas, mas])
        self.assertTrue(r.plantilla.endswith("; y 2 pendientes más."))
        self.assertEqual(r.bloques[1]["nota"], "Y 2 pendientes más.")
        self.assertEqual(r.hechos["total"], 8)

    def test_en_el_centro_cada_pendiente_lleva_su_sede_delante(self):
        norte = pendiente("estacion_bloqueada", "Estación bloqueada", "Estación principal está bloqueada en Sede Norte: "
                          "Inventario.", "estaciones", 2, "N01", "Sede Norte")
        sur = pendiente("activacion_pendiente", "Equipo por activar: «Tablet de la isla 2»",
                        "El equipo «Tablet de la isla 2» pide activarse como terminal en Sede Sur.", "solicitudes", 4,
                        "S01", "Sede Sur")
        r = armar_que_hago([norte, sur])
        self.assertEqual(r.plantilla,
                         "Tienes 2 pendientes. Empieza por: Sede Norte · Estación bloqueada — Estación principal está "
                         "bloqueada en Sede Norte: Inventario. Después: Sede Sur · Equipo por activar: «Tablet de la "
                         "isla 2».")
        self.assertEqual(r.bloques[0]["grupos"][0]["renglones"],
                         ["Sede Norte · Estación bloqueada — Estación principal está bloqueada en Sede Norte: Inventario."])
        self.assertEqual(r.destino, "estaciones")

    def test_sin_pendientes(self):
        r = armar_que_hago([])
        self.assertEqual(r.plantilla, NADA)
        self.assertIsNone(r.destino)
        self.assertEqual(r.bloques, [])
        self.assertEqual(r.hechos, {"total": 0, "pendientes": []})
        self.assertTrue(r.solo_plantilla)


class CalcularTests(unittest.TestCase):
    """que_hago llama a pendientes.calcular, la misma función de la ruta, con el cliente y los nombres de las sedes."""

    def test_usa_la_funcion_de_la_ruta(self):
        with patch.object(pendientes, "calcular", return_value={"pendientes": [SUNAT], "total": 1}) as calcular:
            r = que_hago("cliente", {"N01": "Sede Norte"})
        calcular.assert_called_once_with("cliente", {"N01": "Sede Norte"}, None)
        self.assertEqual(r.destino, "comprobantes")

    def test_si_el_calculo_falla_lo_dice_sin_romper(self):
        for error in (ErrorApi("no", 503), httpx.ConnectError("sin red"), httpx.ReadTimeout("tarda")):
            with patch.object(pendientes, "calcular", side_effect=error):
                r = que_hago("cliente")
            self.assertEqual(r.plantilla, NO_PUDE)
            self.assertIsNone(r.hechos)
            self.assertIsNone(r.destino)
            self.assertTrue(r.solo_plantilla)


class EleccionTests(unittest.TestCase):

    def test_las_seis_preguntas_por_palabras_en_los_dos_roles(self):
        for rol in ("DUENO", "ADMIN"):
            for pregunta in PREGUNTAS:
                eleccion = modelo.elegir_por_palabras(pregunta, rol)
                self.assertEqual(eleccion["herramienta"], "que_hago", (rol, pregunta))
                self.assertEqual(eleccion["periodo"], "hoy")
                self.assertEqual("trabajador" in eleccion, rol == "ADMIN")

    def test_otras_formas_de_preguntarlo(self):
        for pregunta in ("¿Cuáles son mis pendientes?", "¿qué hay que atender?", "hola, ¿qué hago ahora?",
                         "¿Hay algo urgente?", "¿por dónde comienzo hoy?", "¿cuáles son mis prioridades?"):
            self.assertEqual(modelo.elegir_por_palabras(pregunta, "ADMIN")["herramienta"], "que_hago", pregunta)

    def test_no_le_roba_preguntas_a_otras_consultas(self):
        casos = {"¿cuánto se vendió hoy?": "ventas", "¿cómo están los tanques?": "tanques",
                 "¿hay comprobantes pendientes de enviar a SUNAT?": "envios_sunat",
                 "¿qué comprobantes están pendientes?": "fuera_de_alcance",   # como antes: no la toma
                 "¿qué cajas tengo pendientes de cuadrar?": "cajas",
                 "hola": "conversacion", "buenos días": "conversacion", "¿qué puedes hacer?": "conversacion",
                 "gracias": "conversacion", "¿quién faltó hoy?": "asistencia"}
        for pregunta, herramienta in casos.items():
            self.assertEqual(modelo.elegir_por_palabras(pregunta, "ADMIN")["herramienta"], herramienta, pregunta)
        self.assertEqual(modelo.elegir_por_palabras("¿hay alguna terminal abierta?", "ADMIN")["herramienta"], "terminales")
        for pregunta in ("¿Qué ingresos esperan aprobación?", "¿qué hago si la caja no cuadra?", "¿qué hago si se cae el sistema?",
                         "¿qué ingresos tengo pendientes?", "¿qué hago mañana?", "¿qué falta en los tanques?"):
            self.assertNotEqual(modelo.elegir_por_palabras(pregunta, "ADMIN")["herramienta"], "que_hago", pregunta)

    def test_una_palabra_suelta_no_le_quita_la_pregunta_a_una_consulta_con_datos(self):
        for pregunta, herramienta in (("¿El B001-45 está pendiente?", "envios_sunat"),
                                      ("¿Es urgente renovar el certificado digital?", "envios_sunat"),
                                      ("¿Hay anomalías pendientes?", "merma")):
            self.assertEqual(modelo.elegir_por_palabras(pregunta, "ADMIN")["herramienta"], herramienta, pregunta)
        # cada pregunta con datos del banco, con «urgente» o «pendiente» al final, sigue en su consulta
        for caso in puntaje.cargar_banco(puntaje.BANCO):
            if caso["herramienta"] in ("conversacion", "fuera_de_alcance", "que_hago") or caso.get("historial"):
                continue
            with puntaje._como_el_centro(caso):
                antes = modelo.elegir_por_palabras(caso["pregunta"], caso["rol"])["herramienta"]
                if antes in ("conversacion", "fuera_de_alcance"):
                    continue   # sin modelo ya no se reconocía: ahí no hay consulta que perder
                for palabra in (" urgente", " pendiente", " prioridad"):
                    texto = caso["pregunta"].rstrip("?") + palabra + "?"
                    self.assertEqual(modelo.elegir_por_palabras(texto, caso["rol"])["herramienta"], antes, texto)

    def test_las_guias_del_tutorial_no_cambian(self):
        from asistente import tutorial
        self.assertIsNotNone(tutorial.responder("tutorial", "ADMIN"))
        for pregunta in PREGUNTAS:
            self.assertIsNone(tutorial.responder(pregunta, "ADMIN"), pregunta)

    def test_los_dos_roles_la_tienen_y_entra_al_esquema(self):
        for rol in ("DUENO", "ADMIN"):
            self.assertIn("que_hago", herramientas_de(rol))
            self.assertIn("que_hago", modelo.esquema_de_eleccion(rol)["properties"]["herramienta"]["enum"])
        self.assertIn('"que_hago"', (modelo.PROMPTS / "elegir.md").read_text(encoding="utf-8"))

    def test_un_centro_que_no_puede_comprobar_quien_mira_no_la_ofrece(self):
        # como la ruta de pendientes: con IA_SEDES y sin IA_CENTRO_URL no se entrega nada
        with patch.object(config, "SEDES", {"N01": "http://n01"}), patch.object(config, "CENTRO_URL", ""):
            self.assertNotIn("que_hago", herramientas_de("DUENO"))
            self.assertNotEqual(modelo.elegir_por_palabras("¿Qué hago ahora?", "DUENO")["herramienta"], "que_hago")
        with patch.object(config, "SEDES", {"N01": "http://n01"}), patch.object(config, "CENTRO_URL", "http://centro"):
            self.assertIn("que_hago", herramientas_de("DUENO"))

    def test_si_el_modelo_dice_charla_o_fuera_de_alcance_ganan_las_palabras(self):
        for elegida in ("conversacion", "fuera_de_alcance"):
            respuesta = modelo.proveedores.Respuesta(json.dumps(
                {"herramienta": elegida, "periodo": "hoy", "fecha": None, "comprobante": None, "elemento": None}),
                "modelo-de-prueba")
            with patch.object(modelo, "_chat", return_value=respuesta):
                self.assertEqual(modelo.elegir("¿Qué tengo pendiente?", "DUENO")["herramienta"], "que_hago")
                # una charla de verdad sigue siendo charla
                self.assertEqual(modelo.elegir("hola", "DUENO")["herramienta"], elegida)

    def test_lo_que_elige_el_modelo_con_datos_no_se_toca(self):
        respuesta = modelo.proveedores.Respuesta(json.dumps(
            {"herramienta": "envios_sunat", "periodo": "hoy", "fecha": None, "comprobante": None, "elemento": None}),
            "modelo-de-prueba")
        with patch.object(modelo, "_chat", return_value=respuesta):
            self.assertEqual(modelo.elegir("¿Qué tengo pendiente?", "DUENO")["herramienta"], "envios_sunat")

    def test_sugerencias_de_despues(self):
        for rol in ("DUENO", "ADMIN"):
            sugerencias = seguimiento.despues_de("que_hago", "hoy", rol)
            self.assertTrue(sugerencias)
            for s in sugerencias:
                self.assertIn(modelo.elegir_por_palabras(s["pregunta"], rol)["herramienta"], herramientas_de(rol))

    def test_el_banco_tiene_casos_de_los_dos_roles_y_del_centro(self):
        casos = [c for c in puntaje.cargar_banco(puntaje.BANCO) if c["herramienta"] == "que_hago"]
        self.assertGreaterEqual(len(casos), 6)
        self.assertEqual({c["rol"] for c in casos}, {"DUENO", "ADMIN"})
        self.assertTrue(any(c.get("centro") for c in casos))
        for caso in casos:
            with puntaje._como_el_centro(caso):
                self.assertEqual(modelo.elegir_por_palabras(caso["pregunta"], caso["rol"])["herramienta"], "que_hago",
                                 caso["pregunta"])


def sin_modelo():
    return patch.object(modelo, "_chat", side_effect=modelo.ModeloNoDisponible("sin modelo"))


class ServicioTests(tp.ConRuta):
    """Por /preguntar, en una sede, con las fuentes simuladas de test_pendientes y sin modelo."""

    def setUp(self):
        super().setUp()
        parche = sin_modelo()
        parche.start()
        self.addCleanup(parche.stop)

    def preguntar(self, texto="¿Qué hago ahora?", token="t-admin", **mas):
        return self.cliente.post("/api/v1/asistente/preguntar", json={"pregunta": texto} | mas,
                                 headers={"Authorization": f"Bearer {token}"})

    def test_responde_la_lista_con_el_destino_del_primero(self):
        self.estado["api"] = con_todo()
        for token in ("t-admin", "t-dueno"):
            r = self.preguntar(token=token)
            self.assertEqual(r.status_code, 200)
            cuerpo = r.json()
            self.assertEqual((cuerpo["herramienta"], cuerpo["origen"], cuerpo["modelo"]), ("que_hago", "plantilla", None))
            self.assertEqual(cuerpo["destino"], "comprobantes")
            self.assertTrue(cuerpo["respuesta"].startswith(
                "Tienes 8 pendientes. Empieza por: SUNAT · 1 rechazado — SUNAT rechazó 1 comprobante en los últimos días. "
                "Después: SUNAT · 2 sin entregar; SUNAT · falta el certificado digital; Estación bloqueada; "))
            self.assertTrue(cuerpo["respuesta"].endswith("; y 2 pendientes más."))
            self.assertEqual([b["titulo"] for b in cuerpo["bloques"]], ["Qué atender primero", "Después"])
            self.assertTrue(cuerpo["sugerencias"])

    def test_el_mismo_calculo_que_la_ruta(self):
        self.estado["api"] = con_todo()
        lista = self.cliente.get("/api/v1/asistente/pendientes", headers={"Authorization": "Bearer t-admin"}).json()
        datos = self.preguntar().json()["datos"]
        self.assertEqual(datos["pendientes"], lista["pendientes"])
        self.assertEqual(datos["total"], lista["total"])

    def test_con_una_caja_abierta_de_ayer_lleva_a_cajas(self):
        self.estado["api"] |= {"/api/v1/cajas": [caja()]}
        cuerpo = self.preguntar("¿Qué tengo pendiente?").json()
        self.assertEqual(cuerpo["respuesta"], "Tienes 1 pendiente. Empieza por: Caja abierta hace 2 días: Jorge Paucar — "
                                              "La caja de Jorge Paucar sigue abierta desde el 01/12/2026 07:58 (lleva 2 días).")
        self.assertEqual(cuerpo["destino"], "cajas")

    def test_sin_pendientes_no_lleva_destino(self):
        cuerpo = self.preguntar("¿Hay algo urgente que atender?").json()
        self.assertEqual(cuerpo["respuesta"], NADA)
        self.assertNotIn("destino", cuerpo)

    def test_si_el_calculo_falla_responde_200_con_un_mensaje(self):
        with patch.object(pendientes, "calcular", side_effect=ErrorApi("no", 502)):
            r = self.preguntar()
        self.assertEqual(r.status_code, 200)
        self.assertEqual(r.json()["respuesta"], NO_PUDE)
        self.assertIsNone(r.json()["datos"])
        self.assertNotIn("destino", r.json())

    def test_limite_conocido_con_todas_las_fuentes_caidas_dice_lo_mismo_que_la_lista(self):
        # pendientes.calcular omite en silencio cada fuente que falla (la lista del panel sale vacía): la respuesta no
        # puede distinguirlo de «no hay nada». Si se cambia en pendientes.py, esta prueba debe cambiar con él.
        self.fallas = {("api", ruta): 500 for ruta in tp.RUTAS}
        self.assertEqual(self.preguntar().json()["respuesta"], NADA)

    def test_el_operador_no_llega(self):
        self.assertEqual(self.preguntar(token="t-operador").status_code, 403)


class ServicioDelCentroTests(tp.ConRuta):
    """En el centro, el dueño la recibe de todas las sedes sin que se le pida elegir una."""

    def setUp(self):
        super().setUp()
        for parche in (patch.object(config, "SEDES", {"N01": "http://n01", "S01": "http://s01"}),
                       patch.object(config, "CENTRO_URL", "http://centro")):
            parche.start()
            self.addCleanup(parche.stop)
        self.estado = {"n01": tp.sin_problemas(), "s01": tp.sin_problemas()}
        parche = sin_modelo()
        parche.start()
        self.addCleanup(parche.stop)

    def preguntar(self, texto="¿Qué hago ahora?", token="t-dueno", **mas):
        return self.cliente.post("/api/v1/asistente/preguntar", json={"pregunta": texto} | mas,
                                 headers={"Authorization": f"Bearer {token}"})

    def test_sin_sede_responde_de_todas_con_la_sede_delante(self):
        self.estado["n01"] |= {"/api/v1/estaciones": [estacion(True, "Inventario", "2026-12-03T07:15:00-05:00")]}
        self.estado["s01"] |= {"/api/v1/terminales/activaciones": [equipo()]}
        r = self.preguntar()
        self.assertEqual(r.status_code, 200)
        cuerpo = r.json()
        self.assertEqual(cuerpo["herramienta"], "que_hago")
        self.assertEqual(cuerpo["respuesta"],
                         "Tienes 2 pendientes. Empieza por: Sede Norte · Estación bloqueada — Estación principal está "
                         "bloqueada en Sede Norte: Inventario. Después: Sede Sur · Equipo por activar: «Tablet de la "
                         "isla 2».")
        self.assertEqual(cuerpo["destino"], "estaciones")
        self.assertNotIn("sede", cuerpo)

    def test_aunque_la_peticion_traiga_una_sede_responde_de_todas(self):
        self.estado["s01"] |= {"/api/v1/terminales/activaciones": [equipo()]}
        cuerpo = self.preguntar(sede="N01").json()
        self.assertEqual(cuerpo["herramienta"], "que_hago")
        self.assertIn("Sede Sur · Equipo por activar", cuerpo["respuesta"])
        self.assertNotIn("sede", cuerpo)
        self.assertIsNone(cuerpo["contexto"]["sede"])

    def test_el_administrador_no_llega_al_centro(self):
        self.assertEqual(self.preguntar(token="t-admin").status_code, 403)


if __name__ == "__main__":
    unittest.main()
