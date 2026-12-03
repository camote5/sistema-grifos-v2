"""
Aviso de cajas que siguen abiertas de días anteriores (docs/v2/backend.md 4.28): sale de GET /cajas?estado=ABIERTO de
cada sede. Una caja en ABIERTO cuyo día es anterior a hoy (Lima) se avisa con su operador, desde cuándo y cuántos días
lleva; las de hoy no. Las reglas de cuándo se vuelve a avisar son las de avisos.decidir.
"""
import unittest
from datetime import date, datetime, timedelta
from unittest.mock import patch

import httpx
from fastapi.testclient import TestClient

from asistente import app as servicio
from asistente import avisos, avisos_caja_abierta, config, historial, modelo, proveedores
from asistente.api_grifo import ClienteGrifo
from asistente.herramientas import LIMA
from asistente.verificacion import no_respaldados
from pruebas.test_avisos import ConArchivo, hallazgo

HOY = date(2026, 12, 3)
AHORA = datetime(2026, 12, 3, 9, 0, tzinfo=LIMA)
TIPO = "caja_abierta_de_dias_anteriores"
CLAVE = f"{TIPO}:sede"


def caja(numero=41, operador="Jorge Paucar", dia="2026-12-01", hora="07:58", estado="ABIERTO", turno="Mañana") -> dict:
    """Una caja como la entrega la API de la sede (CajaResponse), con lo que este aviso lee."""
    return {"id": numero, "estacionId": 1, "estacionCodigo": "E01", "operadorId": numero, "operador": "jpaucar",
            "operadorNombre": operador, "turno": turno, "fecha": dia, "abiertoEn": f"{dia}T{hora}:00-05:00",
            "cerradoEn": None, "estado": estado, "montoInicial": "100.00"}


ANA = caja(42, "Ana Torres", "2026-12-02", "14:03", turno="Tarde")


def hallazgos(lista, sede=None, hoy=HOY, estado=200) -> list[dict]:
    pedidos = []

    def responder(peticion: httpx.Request) -> httpx.Response:
        pedidos.append((peticion.url.path, dict(peticion.url.params)))
        return httpx.Response(estado, json=lista)
    cliente = ClienteGrifo("t", "http://api", httpx.MockTransport(responder))
    try:
        salida = avisos_caja_abierta.de_cajas_abiertas(cliente, sede, hoy)
    finally:
        cliente.cerrar()
    assert pedidos == [("/api/v1/cajas", {"estado": "ABIERTO"})], pedidos
    return salida


def avisado(gravedad=2, cuenta=1, hace_dias=0, estado=avisos.PROBLEMA) -> dict:
    return {"estado": estado, "gravedad": gravedad, "cuenta": cuenta,
            "cuando": (AHORA - timedelta(days=hace_dias)).isoformat()}


class HallazgoTests(unittest.TestCase):

    def test_una_caja_abierta_de_anteayer_sale_con_su_operador_su_fecha_y_sus_dias(self):
        [h] = hallazgos([caja()])
        self.assertEqual((h["tipo"], h["clave"], h["gravedad"], h["cuenta"], h["tendencia"]), (TIPO, CLAVE, 2, 1, "nuevo"))
        self.assertEqual(h["ventana"], {"desde": "2026-12-01", "hasta": "2026-12-03"})
        self.assertEqual(h["cifras"], {"cantidad": 1, "cajas": [
            {"cajaId": 41, "operador": "Jorge Paucar", "turno": "Mañana", "dia": "2026-12-01",
             "abiertoEn": "2026-12-01T07:58:00-05:00", "dias": 2}]})
        self.assertIn(TIPO, avisos.TIPOS)   # sin estar entre los conocidos, la revisión lo descartaría

    def test_la_de_ayer_es_gravedad_1_y_la_de_hoy_no_cuenta(self):
        [ayer] = hallazgos([caja(dia="2026-12-02")])
        self.assertEqual((ayer["gravedad"], ayer["cifras"]["cajas"][0]["dias"]), (1, 1))
        [hoy] = hallazgos([caja(dia="2026-12-03", hora="06:01")])
        self.assertEqual((hoy["gravedad"], hoy["cuenta"], hoy["cifras"]["cajas"], hoy["tendencia"]), (0, 0, [], "mejora"))
        self.assertEqual(avisos.decidir([hoy], {}, HOY), [])   # una caja abierta hoy no avisa

    def test_sin_cajas_abiertas_no_avisa(self):
        [h] = hallazgos([])
        self.assertEqual((h["gravedad"], h["cuenta"]), (0, 0))
        self.assertEqual(avisos.decidir([h], {}, HOY), [])

    def test_solo_cuentan_las_abiertas_aunque_la_sede_devuelva_otras(self):
        [h] = hallazgos([caja(estado="ENTREGADO"), caja(43, estado="CERRADO"), caja(44, "Ana Torres")])
        self.assertEqual([c["operador"] for c in h["cifras"]["cajas"]], ["Ana Torres"])

    def test_el_dia_es_el_de_la_caja_en_lima_y_sin_fecha_se_toma_de_la_apertura(self):
        # abierta el 02/12 a las 23:30 de Lima, que en UTC ya es 03/12: sigue siendo de ayer
        sin_fecha = caja() | {"fecha": None, "abiertoEn": "2026-12-03T04:30:00+00:00"}
        [h] = hallazgos([sin_fecha])
        self.assertEqual((h["cifras"]["cajas"][0]["dia"], h["cifras"]["cajas"][0]["dias"]), ("2026-12-02", 1))
        self.assertEqual(avisos.armar(h, "nuevo").hechos["cajas"][0]["abierta_desde"], "02/12/2026 23:30")
        # sin ninguna de las dos fechas no se afirma nada de esa caja
        [nada] = hallazgos([caja() | {"fecha": None, "abiertoEn": None}])
        self.assertEqual(nada["cuenta"], 0)

    def test_en_el_centro_la_clave_y_el_texto_llevan_la_sede(self):
        [h] = hallazgos([caja()], sede="E02")
        self.assertEqual((h["clave"], h["estacionCodigo"]), (f"{TIPO}:E02", "E02"))
        a = avisos.armar(h, "nuevo")
        self.assertIn("desde un día anterior en E02:", a.plantilla)
        self.assertEqual(a.hechos["sede"], "E02")

    def test_sin_permiso_o_sin_la_ruta_no_hay_hallazgo_y_otro_error_se_propaga(self):
        for estado in (403, 404):
            self.assertEqual(hallazgos({"detail": "no"}, estado=estado), [])
        with self.assertRaises(avisos.ErrorApi):
            hallazgos({"detail": "no"}, estado=503)
        self.assertEqual(hallazgos({"detail": "esto no es una lista"}), [])


class ArmarTests(unittest.TestCase):

    def test_el_aviso_dice_de_quien_es_desde_cuando_cuantos_dias_y_propone(self):
        a = avisos.armar(hallazgos([caja()])[0], "nuevo")
        self.assertEqual(a.titulo, "Caja que sigue abierta: Jorge Paucar")
        self.assertEqual(a.plantilla, (
            "Hay 1 caja que sigue abierta desde un día anterior: la de Jorge Paucar, abierta desde el 01/12/2026 07:58 "
            "(lleva 2 días). Mientras siga abierta, a ese operador no se le pide el monto inicial al ingresar y sus "
            "ventas se suman a esa misma caja. Conviene que el operador la entregue y que el administrador la cuente y "
            "la cierre."))
        self.assertEqual(a.renglones, [
            "Periodo: del 01/12/2026 al 03/12/2026", "Cajas abiertas de días anteriores: 1",
            "Jorge Paucar (turno Mañana): abierta desde el 01/12/2026 07:58, lleva 2 días",
            "Propuesta: que el operador la entregue y que el administrador la cuente y la cierre."])
        self.assertEqual(a.hechos["cajas"], [{"operador": "Jorge Paucar", "turno": "Mañana",
                                              "abierta_desde": "01/12/2026 07:58", "dias_abierta": 2}])
        self.assertEqual((a.hechos["cajas_abiertas_de_dias_anteriores"], a.hechos["requiere_aprobacion_del_dueno"]),
                         (1, False))
        self.assertEqual((a.estado, a.gravedad, a.partes[0].cuenta), (avisos.PROBLEMA, 2, 1))
        self.assertEqual(avisos.destino(a.contexto["tipo"]), "cajas")
        # no sigue con la consulta «cajas», que habla de cierres y descuadres
        self.assertNotIn("herramienta", a.contexto)
        self.assertIsNone(avisos.PROHIBIDO.search(a.plantilla))

    def test_varias_cajas_salen_en_un_solo_aviso_la_mas_antigua_primero(self):
        [h] = hallazgos([ANA, caja()])
        self.assertEqual((h["cuenta"], h["gravedad"]), (2, 2))
        elegidos = avisos.decidir([h], {}, HOY)
        [a] = avisos.agrupar([avisos.armar(x, motivo) for x, motivo in elegidos])
        self.assertEqual(a.titulo, "2 cajas que siguen abiertas de días anteriores")
        self.assertIn("Hay 2 cajas que siguen abiertas desde un día anterior: la de Jorge Paucar, abierta desde el "
                      "01/12/2026 07:58 (lleva 2 días); la de Ana Torres, abierta desde el 02/12/2026 14:03 (lleva 1 día).",
                      a.plantilla)
        self.assertIn("Conviene que cada operador entregue la suya y que el administrador las cuente y las cierre.",
                      a.plantilla)
        self.assertEqual([p.clave for p in a.partes], [CLAVE])

    def test_cada_cifra_de_la_plantilla_y_de_los_renglones_esta_en_los_hechos(self):
        muchas = [caja(50 + i, f"Operador {chr(65 + i)}", f"2026-11-{20 + i:02d}", f"0{i}:1{i}") for i in range(7)]
        for lista in ([caja()], [ANA, caja()], muchas, []):
            h = hallazgos(lista)[0]
            a = avisos.armar(h, "nuevo" if lista else "mejoro")
            self.assertEqual(no_respaldados(a.plantilla + " " + " ".join(a.renglones), a.hechos), set(), a.plantilla)
        # una redacción con otros días o con otra cantidad no pasa
        a = avisos.armar(hallazgos([caja()])[0], "nuevo")
        self.assertTrue(no_respaldados("La caja de Jorge Paucar lleva 5 días abierta.", a.hechos))
        self.assertTrue(no_respaldados("Hay 4 cajas abiertas desde el 01/12/2026.", a.hechos))

    def test_con_muchas_cajas_se_detallan_las_cinco_mas_antiguas_y_se_dice_cuantas_mas(self):
        muchas = [caja(50 + i, f"Operador {chr(65 + i)}", f"2026-11-{20 + i:02d}") for i in range(7)]
        a = avisos.armar(hallazgos(muchas)[0], "nuevo")
        self.assertEqual((a.hechos["cajas_abiertas_de_dias_anteriores"], len(a.hechos["cajas"]),
                          a.hechos["cajas_sin_detallar"]), (7, 5, 2))
        self.assertIn("Hay 7 cajas que siguen abiertas", a.plantilla)
        self.assertIn("la de Operador E, abierta desde el 24/11/2026 07:58 (lleva 9 días); y 2 más.", a.plantilla)
        self.assertNotIn("Operador F", a.plantilla)
        self.assertEqual(a.renglones[-2], "Sin detallar: 2 más")

    def test_el_seguimiento_dice_que_ya_no_quedan_y_no_propone_nada(self):
        a = avisos.armar(hallazgos([])[0], "mejoro")
        self.assertEqual(a.titulo, "Seguimiento: Ya no quedan cajas abiertas de días anteriores")
        self.assertEqual(a.plantilla, "Seguimiento: ya no quedan cajas abiertas de días anteriores.")
        self.assertNotIn("propuesta", a.hechos)
        self.assertFalse(any(r.startswith("Propuesta") for r in a.renglones))

    def test_una_redaccion_que_no_nombra_a_cada_operador_no_se_acepta(self):
        a = avisos.armar(hallazgos([ANA, caja()])[0], "nuevo")
        self.assertEqual(avisos.reparos(a.plantilla, a), [])
        self.assertEqual(avisos.reparos("Hay 2 cajas abiertas; la de Jorge Paucar lleva 2 días.", a),
                         ["no dice de quién es una caja abierta: Ana Torres"])
        # la plantilla de cada caso pasa su propio reparo
        muchas = [caja(50 + i, f"Operador {chr(65 + i)}", f"2026-11-{20 + i:02d}") for i in range(7)]
        for lista, motivo in (([caja()], "nuevo"), (muchas, "nuevo"), ([], "mejoro")):
            otro = avisos.armar(hallazgos(lista)[0], motivo)
            self.assertEqual(avisos.reparos(otro.plantilla, otro), [], otro.plantilla)
        # a los demás avisos no les pide nada
        self.assertIsNone(avisos_caja_abierta.reparo("texto", {"tipo": "sunat_rechazados"}))


    def test_los_dias_y_la_cantidad_de_cajas_no_se_respaldan_con_los_numeros_de_una_fecha(self):
        # «01/12/2026 07:58» y «03/12/2026» traen 1, 12, 3, 7 y 58: la verificación general los daría por buenos
        a = avisos.armar(hallazgos([caja()])[0], "nuevo")
        for mala, reparo in (("La caja de Jorge Paucar lleva 1 día abierta.", "dice 1 día(s) y ninguna caja lleva eso"),
                             ("La caja de Jorge Paucar lleva 3 días abierta.", "dice 3 día(s) y ninguna caja lleva eso"),
                             ("La caja de Jorge Paucar lleva tres días abierta.", "dice 3 día(s) y ninguna caja lleva eso"),
                             ("Hay 12 cajas abiertas; la de Jorge Paucar lleva 2 días.", "dice 12 caja(s) y no son esas"),
                             ("Hay dos cajas abiertas, como la de Jorge Paucar.", "dice 2 caja(s) y no son esas")):
            self.assertEqual(no_respaldados(mala, a.hechos), set(), mala)   # por eso hace falta el reparo
            self.assertEqual(avisos.reparos(mala, a), [reparo], mala)
        buena = "La caja de Jorge Paucar sigue abierta desde un día anterior: lleva 2 días. Es 1 caja; conviene cerrarla."
        self.assertEqual(avisos.reparos(buena, a), [])


class DecidirTests(unittest.TestCase):

    def motivos(self, lista, ya, hoy=HOY):
        return [m for _, m in avisos.decidir(hallazgos(lista, hoy=hoy), ya, hoy)]

    def test_lo_nuevo_se_avisa_y_lo_ya_avisado_ese_dia_no_se_repite(self):
        self.assertEqual(self.motivos([caja()], {}), ["nuevo"])
        self.assertEqual(self.motivos([caja()], {CLAVE: avisado()}), [])

    def test_vuelve_si_hay_mas_cajas_o_llevan_mas_dias(self):
        self.assertEqual(self.motivos([caja(), ANA], {CLAVE: avisado()}), ["empeoro"])                  # otra caja
        self.assertEqual(self.motivos([caja(dia="2026-12-01")], {CLAVE: avisado(gravedad=1)}), ["empeoro"])   # ya son 2 días

    def test_se_recuerda_cada_dia_mientras_siga_y_no_cada_dos_semanas(self):
        self.assertEqual(self.motivos([caja()], {CLAVE: avisado(hace_dias=1)}), ["sigue"])
        self.assertTrue(avisos_caja_abierta.es_urgente(hallazgos([caja()])[0]))
        self.assertFalse(avisos_caja_abierta.es_urgente({"tipo": "caja_descuadre_operador"}))

    def test_al_cerrarse_llega_el_seguimiento_una_vez_y_una_caja_posterior_vuelve_a_ser_nueva(self):
        self.assertEqual(self.motivos([], {CLAVE: avisado(hace_dias=1)}), ["mejoro"])
        ya_mejoro = {CLAVE: avisado(gravedad=0, cuenta=0, estado=avisos.MEJORA)}
        self.assertEqual(self.motivos([], ya_mejoro), [])
        self.assertEqual(self.motivos([caja()], ya_mejoro), ["nuevo"])


class RevisarTests(ConArchivo):

    def setUp(self):
        super().setUp()
        self.lista = []   # sin hallazgos de la analítica: solo lo de las cajas abiertas
        self.abiertas = [caja()]
        self.cajas = lambda peticion: httpx.Response(200, json=self.abiertas)

    def titulos(self, **mas):
        return [n["respuesta"]["bloques"][0]["titulo"] for n in self.revisar(**({"ahora": AHORA} | mas))]

    def test_el_administrador_recibe_el_aviso_en_su_chat_y_lo_lleva_a_cajas(self):
        [nuevo] = self.revisar(ahora=AHORA)
        r = nuevo["respuesta"]
        self.assertEqual(r["bloques"][0]["titulo"], "Caja que sigue abierta: Jorge Paucar")
        self.assertIn("la de Jorge Paucar, abierta desde el 01/12/2026 07:58 (lleva 2 días)", r["respuesta"])
        self.assertEqual((r["destino"], r["gesto"], r["origen"], r["contexto"]["tipo"]), ("cajas", "alerta", "plantilla", TIPO))
        self.assertIn(("api", "/api/v1/cajas"), self.pedidos)
        self.assertEqual(avisos.avisados("ADMIN:manuel")[CLAVE]["cuenta"], 1)

    def test_no_se_repite_en_la_siguiente_revision_y_vuelve_al_dia_siguiente_como_recordatorio(self):
        self.assertEqual(len(self.titulos()), 1)
        self.assertEqual(self.titulos(ahora=AHORA + timedelta(hours=7)), [])   # misma caja, mismo día
        [recordatorio] = self.revisar(ahora=AHORA + timedelta(days=1))
        self.assertEqual(recordatorio["respuesta"]["contexto"]["motivo"], "sigue")
        self.assertIn("(lleva 3 días)", recordatorio["respuesta"]["respuesta"])

    def test_si_aparece_otra_caja_vuelve_a_avisar_y_al_cerrarlas_llega_el_seguimiento(self):
        self.titulos()
        self.abiertas = [caja(), ANA]
        [otra] = self.revisar(ahora=AHORA + timedelta(hours=7))
        self.assertEqual((otra["respuesta"]["contexto"]["motivo"], otra["respuesta"]["bloques"][0]["titulo"]),
                         ("empeoro", "2 cajas que siguen abiertas de días anteriores"))
        self.abiertas = []
        [cierre] = self.revisar(ahora=AHORA + timedelta(hours=14))
        self.assertEqual((cierre["respuesta"]["contexto"]["motivo"], cierre["respuesta"]["gesto"]), ("mejoro", "contento"))
        self.assertEqual(self.titulos(ahora=AHORA + timedelta(hours=21)), [])

    def test_una_caja_abierta_hoy_o_ninguna_no_avisan(self):
        self.abiertas = [caja(dia="2026-12-03", hora="06:01")]
        self.assertEqual(self.titulos(), [])
        self.abiertas = []
        self.assertEqual(self.titulos(de="ADMIN:rosa"), [])

    def test_no_se_mezcla_con_los_avisos_de_esa_persona_ni_los_tapa(self):
        self.lista = [hallazgo(nombre="Jorge Paucar")]
        self.assertEqual(sorted(self.titulos()), ["Caja que sigue abierta: Jorge Paucar",
                                                  "Cajas que no cuadran: Jorge Paucar"])

    def test_el_dueno_lo_recibe_en_el_centro_sede_por_sede(self):
        self.cajas = lambda peticion: httpx.Response(200, json=[caja()] if peticion.url.host == "sede-e02" else [])
        with patch.object(config, "SEDES", {"E01": "http://sede-e01", "E02": "http://sede-e02"}):
            titulos = self.titulos(de="DUENO:ana")
        self.assertEqual(titulos, ["Caja que sigue abierta: Jorge Paucar"])
        turno = historial.leer("DUENO:ana")["turnos"][0]["respuesta"]
        self.assertIn("desde un día anterior en E02:", turno["respuesta"])
        self.assertEqual(sorted(avisos.avisados("DUENO:ana")), [f"{TIPO}:E02"])

    def test_si_la_sede_no_le_da_las_cajas_no_hay_aviso_y_lo_demas_sigue(self):
        self.lista = [hallazgo()]
        for estado in (403, 503):
            self.cajas = lambda peticion, estado=estado: httpx.Response(estado, json={"detail": "no"})
            self.assertEqual(self.titulos(de=f"ADMIN:persona{estado}"), ["Cajas que no cuadran: Jorge Huamán"])


class ServicioTests(ConArchivo):
    """Por la ruta del servicio: quién lo recibe y qué redacción se acepta."""

    def setUp(self):
        super().setUp()
        self.lista = []
        self.cajas = lambda peticion: httpx.Response(200, json=[caja()])
        self.cliente = TestClient(servicio.app)
        self.redaccion = ("La caja de Jorge Paucar sigue abierta desde el 01/12/2026 07:58 y ya lleva 2 días; conviene "
                          "que la entregue y que el administrador la cuente y la cierre.")
        self.hechos = []
        parche = patch.object(modelo, "avisar", side_effect=lambda hechos: (
            self.hechos.append(hechos), proveedores.Respuesta(self.redaccion, "deepseek-chat"))[1])
        parche.start()
        self.addCleanup(parche.stop)
        # la ruta no recibe la hora: se fija el reloj de la revisión en el 03/12/2026
        parche = patch.object(avisos, "datetime", wraps=datetime)
        parche.start().now.return_value = AHORA
        self.addCleanup(parche.stop)

    def revisar_por_http(self, token="t-manuel"):
        return self.cliente.post("/api/v1/asistente/avisos/revisar", headers={"Authorization": f"Bearer {token}"})

    def test_la_redaccion_del_modelo_se_acepta_si_sus_cifras_estan_en_los_hechos(self):
        r = self.revisar_por_http().json()
        self.assertEqual(r["sinLeer"], 1)
        self.assertEqual((r["nuevos"][0]["respuesta"]["respuesta"], r["nuevos"][0]["respuesta"]["origen"]),
                         (self.redaccion, "modelo"))
        # el modelo recibe solo los hechos del aviso
        self.assertEqual(self.hechos[0]["cajas"], [{"operador": "Jorge Paucar", "turno": "Mañana",
                                                    "abierta_desde": "01/12/2026 07:58", "dias_abierta": 2}])

    def test_con_otros_dias_o_sin_el_operador_sale_la_plantilla(self):
        for i, mala in enumerate(("La caja de Jorge Paucar sigue abierta y ya lleva 4 días; conviene cerrarla.",
                                  "Hay 1 caja que sigue abierta desde el 01/12/2026 07:58; conviene cerrarla.")):
            self.redaccion = mala
            self.usuarios[f"t-{i}"] = {"rol": "ADMIN", "username": f"admin{i}", "nombre": "Otro"}
            r = self.revisar_por_http(f"t-{i}").json()["nuevos"][0]["respuesta"]
            self.assertEqual(r["origen"], "plantilla", mala)
            self.assertIn("la de Jorge Paucar, abierta desde el 01/12/2026 07:58 (lleva 2 días)", r["respuesta"])

    def test_el_operador_no_lo_recibe(self):
        self.assertEqual(self.revisar_por_http("t-operador").status_code, 403)
        self.assertNotIn(("api", "/api/v1/cajas"), self.pedidos)
        self.assertEqual(historial.leer("OPERADOR:luis")["turnos"], [])

    def test_en_el_centro_el_administrador_no_lo_recibe(self):
        with patch.object(config, "SEDES", {"E01": "http://sede-e01"}), patch.object(config, "CENTRO_URL", "http://centro"):
            self.assertEqual(self.revisar_por_http("t-manuel").status_code, 403)
        self.assertNotIn("/api/v1/cajas", [ruta for _, ruta in self.pedidos])


if __name__ == "__main__":
    unittest.main()
