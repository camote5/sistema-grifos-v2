"""
Avisos por iniciativa (docs/v2/backend.md 4.28): el asistente revisa los hallazgos de la analítica con el token de
quien mira, decide con reglas fijas qué avisar, lo redacta (verificando las cifras) y lo deja en su chat. No repite lo
ya dicho, vuelve cuando algo empeora o se corrige, y propone sin decidir.
"""
import os
import tempfile
import unittest
from datetime import date, datetime, timedelta
from decimal import Decimal
from unittest.mock import patch

import httpx
from fastapi.testclient import TestClient

from asistente import app as servicio
from asistente import avisos, config, historial, modelo, proveedores
from asistente.api_grifo import ClienteGrifo
from asistente.herramientas import LIMA

HOY = date(2026, 11, 28)
AHORA = datetime(2026, 11, 28, 9, 0, tzinfo=LIMA)


def cifras(cierres, descuadres, faltante="0", sobrante="0", operadores=1):
    return {"cierres": cierres, "descuadres": descuadres, "faltante": Decimal(faltante), "sobrante": Decimal(sobrante),
            "neto": Decimal(sobrante) - Decimal(faltante),
            "porcentaje": (Decimal(descuadres) * 100 / cierres).quantize(Decimal("0.1")) if cierres else None,
            "operadoresConDescuadre": operadores if descuadres else 0}


def hallazgo(tipo="caja_descuadre_operador", sujeto=7, nombre="Jorge Huamán", gravedad=2, tendencia="nuevo",
             actual=None, anterior=None, sede="E01"):
    return {"tipo": tipo, "clave": f"{tipo}:1:{sujeto}", "estacionId": 1, "estacionCodigo": sede,
            "sujeto": {"tipo": "turno" if tipo.endswith("turno") else "operador", "id": sujeto, "nombre": nombre},
            "ventana": {"desde": "2026-10-30", "hasta": "2026-11-28"},
            "cifras": actual or cifras(9, 5, "171.00"), "anterior": anterior or cifras(11, 0),
            "tendencia": tendencia, "gravedad": gravedad}


def avisado(estado=avisos.PROBLEMA, gravedad=2, hace_dias=1):
    return {"estado": estado, "gravedad": gravedad, "cuando": (AHORA - timedelta(days=hace_dias)).isoformat()}


class DecidirTests(unittest.TestCase):

    def motivos(self, lista, ya=None):
        return [(h["clave"].split(":")[-1], m) for h, m in avisos.decidir(lista, ya or {}, HOY)]

    def test_lo_nunca_avisado_entra_si_es_problema_o_reconocimiento_y_una_mejora_suelta_no(self):
        lista = [hallazgo(sujeto=7), hallazgo("caja_impecable_operador", 8, gravedad=0),
                 hallazgo(sujeto=9, gravedad=0, tendencia="mejora")]
        self.assertEqual(self.motivos(lista), [("7", "nuevo"), ("8", "reconocimiento")])

    def test_lo_ya_avisado_que_sigue_igual_no_se_repite(self):
        h = hallazgo(sujeto=7)
        self.assertEqual(self.motivos([h], {h["clave"]: avisado()}), [])

    def test_vuelve_si_empeora_si_se_corrige_o_como_recordatorio(self):
        h = hallazgo(sujeto=7, gravedad=3)
        self.assertEqual(self.motivos([h], {h["clave"]: avisado(gravedad=2)}), [("7", "empeoro")])
        mejor = hallazgo(sujeto=7, gravedad=0, tendencia="mejora")
        self.assertEqual(self.motivos([mejor], {mejor["clave"]: avisado()}), [("7", "mejoro")])
        igual = hallazgo(sujeto=7)
        self.assertEqual(self.motivos([igual], {igual["clave"]: avisado(hace_dias=13)}), [])
        self.assertEqual(self.motivos([igual], {igual["clave"]: avisado(hace_dias=14)}), [("7", "sigue")])

    def test_tras_una_mejora_o_un_reconocimiento_solo_vuelve_si_hay_problema(self):
        mejor = hallazgo(sujeto=7, gravedad=0, tendencia="mejora")
        self.assertEqual(self.motivos([mejor], {mejor["clave"]: avisado(avisos.MEJORA, 0, 30)}), [])
        recae = hallazgo(sujeto=7)
        self.assertEqual(self.motivos([recae], {recae["clave"]: avisado(avisos.MEJORA, 0, 30)}), [("7", "nuevo")])
        impecable = hallazgo("caja_impecable_operador", 8, gravedad=0)
        self.assertEqual(self.motivos([impecable], {impecable["clave"]: avisado(avisos.RECONOCIMIENTO, 0, 40)}), [])

    def test_lo_mas_grave_primero_y_con_tope_al_agrupar(self):
        lista = [hallazgo("caja_impecable_operador", 8, "Ana", gravedad=0), hallazgo(sujeto=5, nombre="Beto", gravedad=1),
                 hallazgo(sujeto=6, nombre="Celia", gravedad=3), hallazgo(sujeto=7, nombre="Dora", gravedad=2)]
        self.assertEqual(self.motivos(lista), [("6", "nuevo"), ("7", "nuevo"), ("5", "nuevo"), ("8", "reconocimiento")])
        juntos = avisos.agrupar([avisos.armar(h, m) for h, m in avisos.decidir(lista, {}, HOY)], tope=3)
        self.assertEqual([a.contexto["trabajador"] for a in juntos], ["Celia", "Dora", "Beto"])


class ArmarTests(unittest.TestCase):

    def test_el_aviso_de_un_operador_dice_las_cifras_compara_y_propone(self):
        a = avisos.armar(hallazgo(), "nuevo")
        self.assertEqual(a.plantilla,
                         "Jorge Huamán (E01) descuadró 5 de sus 9 cierres entre el 30/10/2026 y el 28/11/2026 (55.60 %), "
                         "con faltante de S/ 171.00. En los 30 días anteriores fueron 0 de 11. Conviene revisar con esa "
                         "persona sus cierres y el conteo del efectivo.")
        self.assertEqual(a.titulo, "Cajas que no cuadran: Jorge Huamán")
        self.assertIn("Cierres descuadrados: 5 de 9 (55.60 %)", a.renglones)
        self.assertEqual(a.contexto, {"herramienta": "cajas", "periodo": "mes", "tipo": "caja_descuadre_operador",
                                      "sede": "E01", "motivo": "nuevo", "trabajador": "Jorge Huamán"})
        self.assertEqual((a.estado, a.gravedad, a.hechos["requiere_aprobacion_del_dueno"]), ("problema", 2, False))
        self.assertEqual(a.partes, [avisos.Parte("caja_descuadre_operador:1:7", "problema", 2)])

    def test_lo_grave_dice_que_la_medida_la_aprueba_el_dueno(self):
        a = avisos.armar(hallazgo(gravedad=3), "empeoro")
        self.assertTrue(a.hechos["requiere_aprobacion_del_dueno"])
        self.assertTrue(a.plantilla.endswith("cualquier medida le corresponde aprobarla al dueño."))

    def test_el_turno_dice_que_son_varias_personas(self):
        a = avisos.armar(hallazgo("caja_descuadre_turno", "Noche", "Noche", 2, actual=cifras(30, 20, "220", "12", 11),
                                  anterior=cifras(30, 0), sede="E02"), "nuevo")
        self.assertIn("En el turno Noche de E02 descuadraron 20 de 30 cierres", a.plantilla)
        self.assertIn("faltante de S/ 220.00 y sobrante de S/ 12.00, entre 11 personas", a.plantilla)
        self.assertEqual(a.hechos["personas_con_descuadre"], 11)
        self.assertEqual(a.contexto["turno"], "Noche")

    def test_la_mejora_y_el_reconocimiento_son_buenas_noticias(self):
        mejora = avisos.armar(hallazgo(gravedad=0, tendencia="mejora", actual=cifras(8, 0), anterior=cifras(11, 6, "189.50")),
                              "mejoro")
        self.assertEqual(mejora.plantilla, "Jorge Huamán (E01) ya no descuadra: 0 de 8 cierres entre el 30/10/2026 y el "
                                           "28/11/2026. En los 30 días anteriores fueron 6 de 11. Conviene decírselo: ya "
                                           "no hay nada que corregir.")
        premio = avisos.armar(hallazgo("caja_impecable_operador", gravedad=0, actual=cifras(12, 0)), "reconocimiento")
        self.assertIn("cerró 12 cajas", premio.plantilla)
        self.assertIn("Conviene reconocer su trabajo; el incentivo lo decides tú.", premio.plantilla)
        self.assertEqual(premio.estado, "reconocimiento")


def resumen(trabajador=3, nombre="Luis Pari", programados=20, faltas=0, tardanzas=0, minutos=0):
    return {"trabajadorId": trabajador, "nombre": nombre, "diasProgramados": programados,
            "diasTrabajados": programados - faltas, "diasFaltados": faltas, "tardanzas": tardanzas,
            "minutosTardanza": minutos}


VENTANA = (date(2026, 10, 29), date(2026, 11, 27))


class AsistenciaTests(unittest.TestCase):

    def tipos(self, actual, antes=None):
        return [(h["tipo"], h["gravedad"], h["tendencia"]) for h in avisos._de_asistencia(actual, antes, VENTANA)]

    def test_faltas_y_tardanzas_repetidas_son_hallazgos_y_pocas_no(self):
        self.assertEqual(self.tipos(resumen(faltas=2, tardanzas=3)), [])
        self.assertEqual(self.tipos(resumen(faltas=3)), [("asistencia_faltas", 1, "nuevo")])
        self.assertEqual(self.tipos(resumen(faltas=4, tardanzas=6, minutos=95), resumen(faltas=3, tardanzas=6)),
                         [("asistencia_faltas", 2, "empeora"), ("asistencia_tardanzas", 2, "igual")])
        self.assertEqual(self.tipos(resumen(faltas=6))[0][1], 3)
        # las tardanzas no llegan a requerir al dueño
        self.assertEqual(self.tipos(resumen(tardanzas=15))[0][1], 2)

    def test_quien_dejo_de_faltar_sale_como_mejora_si_trabajo_lo_suficiente(self):
        self.assertEqual(self.tipos(resumen(faltas=1), resumen(faltas=4)), [("asistencia_faltas", 0, "mejora")])
        self.assertEqual(self.tipos(resumen(programados=3, faltas=0), resumen(faltas=4)), [])

    def test_sin_faltas_ni_tardanzas_y_con_dias_suficientes_es_puntual(self):
        self.assertEqual(self.tipos(resumen(programados=12)), [("asistencia_puntual", 0, "igual")])
        self.assertEqual(self.tipos(resumen(programados=11)), [])
        self.assertEqual(self.tipos(resumen(programados=20, tardanzas=1)), [])

    def test_el_aviso_de_faltas_propone_tenerlo_en_cuenta_en_el_pago(self):
        h = avisos._de_asistencia(resumen(faltas=4), resumen(faltas=1), VENTANA)[0]
        a = avisos.armar(h, "nuevo")
        self.assertEqual(a.plantilla, "Luis Pari faltó 4 de sus 20 días programados entre el 29/10/2026 y el 27/11/2026. "
                                      "En los 30 días anteriores fueron 1 de 20. Conviene conversarlo con esa persona y "
                                      "tenerlo en cuenta al calcular su pago y sus bonos.")
        self.assertEqual(a.titulo, "Faltas repetidas: Luis Pari")
        self.assertNotIn("sede", a.hechos)

    def test_el_aviso_de_tardanzas_dice_el_tiempo_y_habla_de_los_bonos(self):
        h = avisos._de_asistencia(resumen(tardanzas=5, minutos=95), None, VENTANA)[0]
        a = avisos.armar(h, "nuevo")
        self.assertIn("llegó tarde 5 veces entre el 29/10/2026 y el 27/11/2026, 1 h 35 min en total", a.plantilla)
        self.assertTrue(a.plantilla.endswith("tenerlo en cuenta en los bonos de puntualidad."))

    def test_muchas_faltas_piden_la_aprobacion_del_dueno(self):
        a = avisos.armar(avisos._de_asistencia(resumen(faltas=6), None, VENTANA)[0], "nuevo")
        self.assertTrue(a.hechos["requiere_aprobacion_del_dueno"])


class CruceTests(unittest.TestCase):

    def test_los_puntos_de_una_misma_persona_salen_en_un_solo_aviso(self):
        caja = avisos.armar(hallazgo(nombre="Luis Pari"), "nuevo")
        tarde = avisos.armar(avisos._de_asistencia(resumen(tardanzas=5, minutos=95), None, VENTANA)[0], "nuevo")
        otro = avisos.armar(hallazgo(sujeto=9, nombre="Rosa Quispe"), "nuevo")
        juntos = avisos.agrupar([caja, tarde, otro])
        self.assertEqual(len(juntos), 2)
        uno = juntos[0]
        self.assertEqual(uno.titulo, "Varios puntos sobre Luis Pari")
        self.assertEqual([p.clave for p in uno.partes], ["caja_descuadre_operador:1:7", "asistencia_tardanzas:3"])
        self.assertIn("descuadró 5 de sus 9 cierres", uno.plantilla)
        self.assertIn("llegó tarde 5 veces", uno.plantilla)
        self.assertEqual((uno.hechos["trabajador"], uno.hechos["sede"], len(uno.hechos["puntos"])), ("Luis Pari", "E01", 2))
        self.assertEqual(uno.contexto["tipos"], ["caja_descuadre_operador", "asistencia_tardanzas"])

    def test_puntual_y_con_cajas_cuadradas_es_un_solo_reconocimiento(self):
        caja = avisos.armar(hallazgo("caja_impecable_operador", nombre="Luis Pari", gravedad=0, actual=cifras(12, 0)),
                            "reconocimiento")
        puntual = avisos.armar(avisos._de_asistencia(resumen(), None, VENTANA)[0], "reconocimiento")
        uno, = avisos.agrupar([caja, puntual])
        self.assertEqual(uno.titulo, "Reconocimiento: Luis Pari, puntual y con sus cajas cuadradas")
        self.assertEqual(uno.estado, "reconocimiento")
        self.assertIn("sin faltas ni tardanzas", uno.plantilla)
        self.assertIn("sin un solo descuadre", uno.plantilla)

    def test_un_aviso_nuevo_recuerda_lo_ya_avisado_de_la_misma_persona_que_sigue(self):
        # El descuadre de Jorge ya se avisó ayer; hoy aparecen sus tardanzas: un solo aviso que dice las dos cosas.
        caja = hallazgo(nombre="Jorge Huamán Soto")
        tarde = avisos._de_asistencia(resumen(nombre="Jorge Huamán Soto", tardanzas=6, minutos=168), None, VENTANA)[0]
        otro = hallazgo(sujeto=9, nombre="Rosa Quispe")
        lista, ya = [caja, tarde, otro], {caja["clave"]: avisado(), otro["clave"]: avisado()}
        elegidos = avisos.decidir(lista, ya, HOY)
        self.assertEqual([h["clave"] for h, _ in elegidos], [tarde["clave"]])
        uno, = avisos.agrupar([avisos.armar(h, m) for h, m in elegidos], ya_avisado=avisos.vigentes(lista, ya, elegidos))
        self.assertEqual(uno.titulo, "Varios puntos sobre Jorge Huamán Soto")
        self.assertIn("llegó tarde 6 veces", uno.plantilla)
        self.assertIn("Ya te había avisado y sigue: Jorge Huamán Soto (E01) descuadró 5 de sus 9 cierres", uno.plantilla)
        self.assertIn("Ya avisado y sigue — Cajas que no cuadran: Jorge Huamán Soto:", uno.renglones)
        self.assertIn("Cierres descuadrados: 5 de 9 (55.60 %)", uno.renglones)
        self.assertEqual(uno.hechos["ya_avisado_y_sigue"][0]["tipo"], "caja_descuadre_operador")
        # solo lo nuevo se anota como avisado: el descuadre conserva su fecha para el recordatorio
        self.assertEqual([p.clave for p in uno.partes], [tarde["clave"]])

    def test_lo_ya_avisado_de_otra_persona_o_ya_corregido_no_se_recuerda(self):
        tarde = avisos._de_asistencia(resumen(nombre="Jorge Huamán Soto", tardanzas=6, minutos=168), None, VENTANA)[0]
        de_otra = hallazgo(sujeto=9, nombre="Rosa Quispe")
        corregido = hallazgo(nombre="Jorge Huamán Soto", gravedad=0, tendencia="mejora", actual=cifras(8, 0))
        for lista, ya in (([tarde, de_otra], {de_otra["clave"]: avisado()}),
                          ([tarde, corregido], {corregido["clave"]: avisado(avisos.MEJORA, 0)})):
            elegidos = avisos.decidir(lista, ya, HOY)
            juntos = avisos.agrupar([avisos.armar(h, m) for h, m in elegidos if h is tarde],
                                    ya_avisado=avisos.vigentes(lista, ya, elegidos))
            self.assertEqual(juntos[0].titulo, "Tardanzas repetidas: Jorge Huamán Soto")
            self.assertNotIn("ya_avisado_y_sigue", juntos[0].hechos)

    def test_el_modelo_recibe_solo_las_cifras_del_tema_del_aviso(self):
        fila = resumen(faltas=3, tardanzas=1, minutos=36)
        faltas = avisos.armar(avisos._de_asistencia(fila, None, VENTANA)[0], "nuevo")
        self.assertEqual(faltas.hechos["periodo"], {"dias_programados": 20, "faltas": 3})
        tarde = avisos.armar(avisos._de_asistencia(resumen(tardanzas=5, minutos=95), None, VENTANA)[0], "nuevo")
        self.assertEqual(tarde.hechos["periodo"], {"dias_trabajados": 20, "tardanzas": 5, "tiempo_de_tardanza": "1 h 35 min"})

    def test_el_nombre_se_reconoce_aunque_cambien_tildes_o_el_orden(self):
        caja = avisos.armar(hallazgo(nombre="Jorge Huamán Soto"), "nuevo")
        tarde = avisos.armar(avisos._de_asistencia(resumen(nombre="jorge huaman soto", tardanzas=5), None, VENTANA)[0],
                             "nuevo")
        self.assertEqual(len(avisos.agrupar([caja, tarde])), 1)


def precio(dia: str, valor: str) -> dict:
    return {"precio": float(valor), "vigenteDesde": f"{dia}T08:00:00-05:00"}


class PreciosTests(unittest.TestCase):
    DESDE, HASTA = date(2026, 10, 29), date(2026, 11, 27)

    def test_cuenta_los_cambios_de_la_ventana_su_rango_y_los_cambios_de_sentido(self):
        historia = [precio("2026-10-01", "16.00"), precio("2026-11-02", "16.50"), precio("2026-11-09", "16.20"),
                    precio("2026-11-15", "16.80"), precio("2026-11-20", "16.40"), precio("2026-11-28", "17.00")]
        self.assertEqual(avisos._cambios(historia, self.DESDE, self.HASTA),
                         {"cambios": 4, "vaivenes": 3, "minimo": Decimal("16.20"), "maximo": Decimal("16.80")})
        self.assertEqual(avisos._cambios(historia, date(2026, 9, 29), date(2026, 10, 28))["cambios"], 1)
        self.assertEqual(avisos._cambios([], self.DESDE, self.HASTA),
                         {"cambios": 0, "vaivenes": 0, "minimo": None, "maximo": None})

    def hallazgo(self, cambios, vaivenes, antes=1, sede="E01"):
        return {"tipo": "precio_irregular", "clave": f"precio_irregular:{sede}:5", "estacionCodigo": sede,
                "sujeto": {"tipo": "combustible", "id": 5, "nombre": "Regular"},
                "ventana": {"desde": "2026-10-29", "hasta": "2026-11-27"},
                "cifras": {"cambios": cambios, "vaivenes": vaivenes, "minimo": Decimal("16.20"), "maximo": Decimal("16.80")},
                "anterior": {"cambios": antes, "vaivenes": 0, "minimo": None, "maximo": None},
                "gravedad": 2, "tendencia": "nuevo"}

    def test_el_aviso_de_precio_irregular_siempre_remite_al_dueno(self):
        a = avisos.armar(self.hallazgo(4, 3), "nuevo")
        self.assertEqual(a.plantilla,
                         "El precio de Regular en E01 cambió 4 veces entre el 29/10/2026 y el 27/11/2026, entre S/ 16.20 y "
                         "S/ 16.80, cambiando de sentido 3 veces. En los 30 días anteriores cambió 1 veces. Conviene "
                         "revisar quién cambia el precio y por qué, y compararlo con la lista de Petroperú. Por la "
                         "frecuencia o el monto, cualquier medida le corresponde aprobarla al dueño.")
        self.assertTrue(a.hechos["requiere_aprobacion_del_dueno"])
        self.assertEqual((a.contexto["combustible"], a.titulo), ("Regular", "El precio de Regular cambia de forma irregular"))
        self.assertEqual(avisos.reparos("El precio de Regular cambió 4 veces; decide el dueño.", a), [])


class MermaTests(unittest.TestCase):

    def hallazgo(self, nivel="FUGA", **mas):
        from asistente import formato
        tanque = {"tanque": "T-REG", "combustible": "Gasohol Regular", "nivel": avisos.NIVEL_EN_AVISO[nivel],
                  "nivel_codigo": nivel, "motivo": "",
                  "despachado": "5,200.00 gal", "merma": "61.00 gal", "merma_porcentaje": "1.17 %"} | mas
        return {"tipo": "merma_tanque", "clave": "merma_tanque::T-REG", "estacionCodigo": None,
                "sujeto": {"tipo": "tanque", "id": "T-REG", "nombre": "Gasohol Regular"},
                "ventana": {"desde": "2026-11-21", "hasta": "2026-11-27"}, "cifras": tanque, "anterior": {},
                "gravedad": avisos.GRAVEDAD_DE_MERMA[nivel], "tendencia": "nuevo"}

    def test_una_posible_fuga_dice_lo_perdido_sin_ventas_y_va_al_dueno(self):
        h = self.hallazgo(perdida_sin_ventas={"cantidad": "38.00 gal", "desde": "01:10", "hasta": "04:40"})
        a = avisos.armar(h, "nuevo")
        self.assertEqual(a.titulo, "Posible fuga en Gasohol Regular (tanque T-REG)")
        # un aviso no habla de hurto por su cuenta: así el modelo puede redactarlo sin que se descarte
        self.assertNotIn("hurto", a.plantilla + str(a.hechos))
        self.assertEqual(avisos.reparos("Gasohol Regular: posible fuga (alerta roja); decide el dueño.", a), [])
        self.assertIn("con merma de 61.00 gal (1.17 %) sobre 5,200.00 gal despachados. Sin ventas perdió 38.00 gal "
                      "entre 01:10 y 04:40.", a.plantilla)
        self.assertIn("Conviene revisar el tanque y sus tuberías", a.plantilla)
        self.assertTrue(a.hechos["requiere_aprobacion_del_dueno"])
        self.assertEqual(a.hechos["tanque"], "T-REG")

    def test_la_merma_operativa_senala_que_revisar_y_la_tolerable_solo_sirve_de_seguimiento(self):
        operativa = avisos.armar(self.hallazgo("OPERATIVA", sospechosos=[
            {"tipo": "manguera", "nombre": "manguera 3 del surtidor S2", "merma": "0.90 %", "veces": 4}]), "nuevo")
        self.assertIn("Revisar manguera 3 del surtidor S2: 0.90 % en 4 intervalos", operativa.renglones)
        self.assertFalse(operativa.hechos["requiere_aprobacion_del_dueno"])
        tolerable = self.hallazgo("TOLERABLE")
        self.assertEqual(avisos.decidir([tolerable], {}, HOY), [])
        self.assertEqual([m for _, m in avisos.decidir([tolerable], {tolerable["clave"]: avisado(gravedad=3)}, HOY)],
                         ["mejoro"])


class CajasTests(unittest.TestCase):
    """La consulta con la que sigue la conversación tras un aviso de caja."""

    def consultar(self, cierres):
        from asistente.herramientas import cajas, periodo
        reporte = {"cajas": {"cerradas": len(cierres), "abiertas": 1, "cierres": cierres,
                             "diferenciaTotal": sum(c["diferencia"] for c in cierres)},
                   "operadores": [{"operador": "jorge.huaman", "nombre": "Jorge Huamán"},
                                  {"operador": "ana.torres", "nombre": "Ana Torres"}]}
        transporte = httpx.MockTransport(lambda peticion: httpx.Response(200, json=reporte))
        cliente = ClienteGrifo("t", "http://api", transporte)
        try:
            return cajas(cliente, periodo("mes", hoy=HOY))
        finally:
            cliente.cerrar()

    def cierre(self, operador, dia, diferencia, turno="Mañana"):
        return {"cajaId": 1, "operador": operador, "fecha": f"2026-11-{dia:02d}", "turno": turno, "esperado": 500,
                "contado": 500 + diferencia, "diferencia": diferencia}

    def test_dice_cuantos_cierres_descuadran_y_de_quien_es_cada_uno(self):
        r = self.consultar([self.cierre("jorge.huaman", 3, -35.0), self.cierre("jorge.huaman", 5, 0.5),
                            self.cierre("jorge.huaman", 9, -18.5, "Noche"), self.cierre("ana.torres", 4, 0)])
        self.assertEqual(r.plantilla, "Cajas del mes de 11/2026: 2 de 4 cierres descuadraron (diferencia total "
                                      "S/ -53.00). Jorge Huamán: 2 de 3, faltante S/ 53.50.")
        self.assertFalse(r.solo_plantilla)
        self.assertEqual(r.bloques[0]["grupos"][0]["renglones"],
                         ["Cierres descuadrados: 2 de 3", "Faltante: S/ 53.50 · Sobrante: S/ 0.00",
                          "03/11/2026 (Mañana): S/ -35.00", "09/11/2026 (Noche): S/ -18.50"])

    def test_sin_descuadres_o_sin_cierres_lo_dice_en_una_linea(self):
        self.assertEqual(self.consultar([self.cierre("ana.torres", 4, 0.8)]).plantilla,
                         "Las 1 cajas cerradas el mes de 11/2026 cuadraron.")
        self.assertEqual(self.consultar([]).plantilla, "No se cerró ninguna caja el mes de 11/2026.")

    def test_las_preguntas_de_cajas_eligen_esta_consulta_y_las_de_merma_no(self):
        for pregunta in ("¿qué cajas no cuadraron este mes?", "descuadres de la semana", "¿hubo sobrantes ayer?"):
            self.assertEqual(modelo.elegir_por_palabras(pregunta)["herramienta"], "cajas", pregunta)
        self.assertEqual(modelo.elegir_por_palabras("¿hay merma en el tanque?")["herramienta"], "merma")


class ConArchivo(unittest.TestCase):

    def setUp(self):
        carpeta = tempfile.TemporaryDirectory()
        self.addCleanup(carpeta.cleanup)
        self.lista = [hallazgo()]
        self.pedidos = []
        self.usuarios = {"t-manuel": {"rol": "ADMIN", "username": "manuel", "nombre": "Manuel Paz"},
                         "t-rosa": {"rol": "ADMIN", "username": "rosa", "nombre": "Rosa Díaz"},
                         "t-operador": {"rol": "OPERADOR", "username": "luis"}}
        self.estado_de_analitica = 200
        self.personal, self.personal_antes = [], []
        self.productos, self.precios = [], []
        self.envios = lambda peticion: httpx.Response(404, json={"detail": "no simulado"})   # GET /comprobantes/envios
        self.cajas = lambda peticion: httpx.Response(404, json={"detail": "no simulado"})    # GET /cajas

        def responder(peticion: httpx.Request) -> httpx.Response:
            self.pedidos.append((peticion.url.host, peticion.url.path))
            yo = self.usuarios.get(peticion.headers["Authorization"].removeprefix("Bearer "))
            if peticion.url.path == "/api/v1/auth/yo":
                return httpx.Response(200, json=yo) if yo else httpx.Response(401, json={"detail": "Sesión vencida"})
            if peticion.url.path in ("/api/v1/tanques", "/api/v1/islas", "/api/v1/despachos", "/api/v1/mediciones",
                                     "/api/v1/recepciones"):
                return httpx.Response(200, json=[])
            if peticion.url.path == "/api/v1/comprobantes/envios":
                return self.envios(peticion)
            if peticion.url.path == "/api/v1/cajas":
                return self.cajas(peticion)
            if peticion.url.path == "/api/v1/productos":
                return httpx.Response(200, json=self.productos)
            if peticion.url.path.endswith("/precios"):
                return httpx.Response(200, json=self.precios)
            if peticion.url.path == "/api/v1/personal/resumen":
                actual = peticion.url.params["hasta"] >= "2026-11-01"
                return httpx.Response(200, json=self.personal if actual else self.personal_antes)
            if peticion.url.path == "/analitica/v1/hallazgos":
                if self.estado_de_analitica != 200:
                    return httpx.Response(self.estado_de_analitica, json={"detail": "no"})
                return httpx.Response(200, content=__import__("json").dumps(self.lista, default=str))
            return httpx.Response(404, json={"detail": "no simulado"})
        self.transporte = httpx.MockTransport(responder)
        original = ClienteGrifo.__init__
        for parche in (patch.object(config, "HISTORIAL", os.path.join(carpeta.name, "historial.db")),
                       patch.object(config, "ANALITICA_URL", "http://analitica"),
                       patch.object(config, "SEDES", {}),
                       patch.object(ClienteGrifo, "__init__", lambda s, token, base=None, transporte_=None:
                                    original(s, token, base or "http://api", self.transporte))):
            parche.start()
            self.addCleanup(parche.stop)

    def revisar(self, de="ADMIN:manuel", ahora=AHORA, redactar=lambda aviso: None, **mas):
        cliente = ClienteGrifo("t-manuel")
        try:
            return avisos.revisar(de, cliente, redactar, ahora, **mas)
        finally:
            cliente.cerrar()


class DestinoTests(unittest.TestCase):

    def test_cada_tipo_de_hallazgo_lleva_a_su_seccion_del_panel(self):
        self.assertEqual({tipo: avisos.destino(tipo) for tipo in (
            "caja_descuadre_operador", "caja_descuadre_turno", "caja_impecable_operador", "asistencia_faltas",
            "asistencia_tardanzas", "asistencia_puntual", "merma_tanque", "precio_irregular", "sunat_sin_entregar",
            "sunat_rechazados", "sunat_certificado", "venta_posible_duplicada", "caja_abierta_de_dias_anteriores",
            "varios")},
            {"caja_descuadre_operador": "cajas", "caja_descuadre_turno": "cajas", "caja_impecable_operador": "cajas",
             "caja_abierta_de_dias_anteriores": "cajas",
             "asistencia_faltas": "personal", "asistencia_tardanzas": "personal", "asistencia_puntual": "personal",
             "merma_tanque": "tanques", "precio_irregular": "combustibles", "sunat_sin_entregar": "comprobantes",
             "sunat_rechazados": "comprobantes", "sunat_certificado": "comprobantes",
             "venta_posible_duplicada": "comprobantes", "varios": "personal"})
        self.assertIsNone(avisos.destino("algo_nuevo"))


class RevisarTests(ConArchivo):

    def test_el_aviso_queda_en_el_chat_de_la_persona_con_su_estructura(self):
        nuevos = self.revisar()
        self.assertEqual(len(nuevos), 1)
        turno = historial.leer("ADMIN:manuel")["turnos"][0]
        self.assertEqual(turno["id"], nuevos[0]["id"])
        self.assertEqual(turno["pregunta"], "")
        r = turno["respuesta"]
        self.assertEqual((r["herramienta"], r["origen"], r["aviso"], r["eleccion"]), ("aviso", "plantilla", True, "iniciativa"))
        self.assertIn("descuadró 5 de sus 9 cierres", r["respuesta"])
        self.assertEqual(r["bloques"][0]["titulo"], "Cajas que no cuadran: Jorge Huamán")
        self.assertEqual(r["contexto"]["trabajador"], "Jorge Huamán")
        self.assertEqual(r["destino"], "cajas")   # a un clic de la sección del problema
        self.assertEqual(historial.leer("ADMIN:rosa")["turnos"], [])
        self.assertIn(("analitica", "/analitica/v1/hallazgos"), self.pedidos)

    def test_no_repite_y_no_vuelve_a_la_analitica_antes_de_tiempo(self):
        self.revisar()
        self.pedidos.clear()
        self.assertEqual(self.revisar(ahora=AHORA + timedelta(hours=5)), [])
        self.assertEqual(self.pedidos, [])
        # pasado el plazo sí consulta, pero lo ya avisado que sigue igual no se repite
        self.assertEqual(self.revisar(ahora=AHORA + timedelta(hours=7)), [])
        self.assertEqual([ruta for _, ruta in self.pedidos].count("/analitica/v1/hallazgos"), 1)
        self.assertEqual(len(historial.leer("ADMIN:manuel")["turnos"]), 1)

    def test_vuelve_con_el_seguimiento_cuando_se_corrige(self):
        self.revisar()
        self.lista = [hallazgo(gravedad=0, tendencia="mejora", actual=cifras(8, 0), anterior=cifras(11, 6, "189.50"))]
        nuevos = self.revisar(ahora=AHORA + timedelta(days=20))
        self.assertEqual(nuevos[0]["respuesta"]["contexto"]["motivo"], "mejoro")
        self.assertEqual(self.revisar(ahora=AHORA + timedelta(days=40)), [])

    def test_cada_persona_tiene_su_propia_memoria_de_avisos(self):
        self.revisar()
        self.assertEqual(len(self.revisar(de="ADMIN:rosa")), 1)

    def test_sin_analitica_no_avisa_y_lo_reintenta_en_la_siguiente(self):
        self.estado_de_analitica = 503
        self.assertEqual(self.revisar(), [])
        self.estado_de_analitica = 200
        self.assertEqual(len(self.revisar(ahora=AHORA + timedelta(minutes=10))), 1)

    def test_si_la_analitica_no_le_da_permiso_no_hay_avisos(self):
        self.estado_de_analitica = 403
        self.assertEqual(self.revisar(), [])

    def test_la_redaccion_del_modelo_se_usa_si_la_entregan(self):
        nuevos = self.revisar(redactar=lambda aviso: ("Jorge descuadró 5 de 9 cierres.", "deepseek-chat"))
        r = nuevos[0]["respuesta"]
        self.assertEqual((r["respuesta"], r["origen"], r["modelo"]), ("Jorge descuadró 5 de 9 cierres.", "modelo",
                                                                      "deepseek-chat"))

    def test_los_avisos_sin_leer_se_cuentan_hasta_marcarlos(self):
        self.assertEqual(avisos.sin_leer("ADMIN:manuel"), 0)
        self.revisar()
        historial.guardar("ADMIN:manuel", "¿y ayer?", {"respuesta": "nada"})   # una pregunta no es un aviso
        self.assertEqual(avisos.sin_leer("ADMIN:manuel"), 1)
        avisos.marcar_leidos("ADMIN:manuel")
        self.assertEqual(avisos.sin_leer("ADMIN:manuel"), 0)
        # marcar como leído no adelanta ni atrasa la siguiente revisión
        self.assertEqual(self.revisar(ahora=AHORA + timedelta(hours=1)), [])

    def test_el_administrador_recibe_tambien_lo_del_personal_cruzado_con_las_cajas(self):
        self.personal = [resumen(nombre="Jorge Huamán", tardanzas=5, minutos=95), resumen(8, "Ana Torres")]
        nuevos = self.revisar()
        self.assertEqual([n["respuesta"]["bloques"][0]["titulo"] for n in nuevos],
                         ["Varios puntos sobre Jorge Huamán", "Reconocimiento: Ana Torres, sin faltas ni tardanzas"])
        self.assertEqual(sorted(avisos.avisados("ADMIN:manuel")),
                         ["asistencia_puntual:8", "asistencia_tardanzas:3", "caja_descuadre_operador:1:7"])
        pedidos = [ruta for _, ruta in self.pedidos]
        self.assertEqual(pedidos.count("/api/v1/personal/resumen"), 2)

    def test_el_dueno_no_recibe_lo_del_personal(self):
        self.personal = [resumen(nombre="Jorge Huamán", tardanzas=5, minutos=95)]
        nuevos = self.revisar(de="DUENO:ana")
        self.assertEqual([n["respuesta"]["bloques"][0]["titulo"] for n in nuevos], ["Cajas que no cuadran: Jorge Huamán"])
        self.assertNotIn("/api/v1/personal/resumen", [ruta for _, ruta in self.pedidos])

    def test_los_precios_irregulares_de_la_sede_tambien_se_avisan(self):
        self.lista = []
        self.productos = [{"id": 5, "nombre": "Gasohol Regular", "nombreCorto": "Regular"}]
        self.precios = [precio("2026-10-01", "16.00"), precio("2026-11-02", "16.50"), precio("2026-11-09", "16.20"),
                        precio("2026-11-15", "16.80"), precio("2026-11-20", "16.40")]
        nuevos = self.revisar(de="DUENO:ana")
        self.assertEqual([n["respuesta"]["bloques"][0]["titulo"] for n in nuevos],
                         ["El precio de Regular cambia de forma irregular"])
        self.assertIn("aprobarla al dueño", nuevos[0]["respuesta"]["respuesta"])

    def test_si_una_fuente_secundaria_falla_lo_demas_se_avisa_igual(self):
        self.productos = {"detail": "esto no es una lista"}
        self.assertEqual(len(self.revisar()), 1)

    def test_si_falta_casi_todo_el_personal_es_el_registro_y_no_se_avisa_de_faltas(self):
        self.lista = []
        self.personal = [resumen(i, f"Persona {i}", faltas=4) for i in range(1, 7)] + [resumen(9, "Tardón", tardanzas=5)]
        titulos = [n["respuesta"]["bloques"][0]["titulo"] for n in self.revisar()]
        self.assertEqual(titulos, ["Tardanzas repetidas: Tardón"])
        # con pocas personas faltando sí se avisa de cada una
        self.personal = [resumen(1, "Persona 1", faltas=4)] + [resumen(i, f"Persona {i}", tardanzas=1) for i in range(2, 8)]
        titulos = [n["respuesta"]["bloques"][0]["titulo"] for n in self.revisar(de="ADMIN:rosa")]
        self.assertEqual(titulos, ["Faltas repetidas: Persona 1"])

    def test_dos_revisiones_a_la_vez_no_escriben_el_aviso_dos_veces(self):
        # la segunda llega mientras la primera aún consulta: ya está reclamada y no hace nada
        dentro = []
        original = avisos.hallazgos

        def lenta(cliente, rol=None, hoy=None, ahora=None):
            dentro.append(self.revisar())
            return original(cliente, rol, hoy, ahora)
        with patch.object(avisos, "hallazgos", side_effect=lenta):
            primera = self.revisar()
        self.assertEqual((len(primera), dentro), (1, [[]]))
        self.assertEqual(len(historial.leer("ADMIN:manuel")["turnos"]), 1)

    def test_al_revisar_lo_nuevo_de_alguien_ya_avisado_sale_junto_con_lo_que_sigue(self):
        self.revisar()   # se avisa el descuadre de Jorge
        self.personal = [resumen(nombre="Jorge Huamán", tardanzas=6, minutos=168)]
        nuevos = self.revisar(ahora=AHORA + timedelta(hours=7))
        self.assertEqual([n["respuesta"]["bloques"][0]["titulo"] for n in nuevos], ["Varios puntos sobre Jorge Huamán"])
        self.assertIn("Ya te había avisado y sigue", nuevos[0]["respuesta"]["respuesta"])
        self.assertEqual(sorted(avisos.avisados("ADMIN:manuel")), ["asistencia_tardanzas:3", "caja_descuadre_operador:1:7"])
        self.assertTrue(avisos.avisados("ADMIN:manuel")["caja_descuadre_operador:1:7"]["cuando"].startswith("2026-11-28T09:00"))

    def test_sin_historial_configurado_no_se_avisa(self):
        with patch.object(config, "HISTORIAL", ""):
            self.assertEqual(self.revisar(), [])
            self.assertEqual(avisos.sin_leer("ADMIN:manuel"), 0)


class ServicioTests(ConArchivo):

    def setUp(self):
        super().setUp()
        self.cliente = TestClient(servicio.app)
        self.redaccion = "Jorge Huamán descuadró 5 de sus 9 cierres, con un faltante de S/ 171.00; conviene revisarlo."
        parche = patch.object(modelo, "avisar", side_effect=lambda hechos:
                              proveedores.Respuesta(self.redaccion, "deepseek-chat"))
        self.avisar = parche.start()
        self.addCleanup(parche.stop)

    def pedir(self, metodo, ruta, token="t-manuel"):
        return self.cliente.request(metodo, "/api/v1/asistente/avisos" + ruta, headers={"Authorization": f"Bearer {token}"})

    def test_revisar_devuelve_el_aviso_redactado_y_el_contador(self):
        r = self.pedir("POST", "/revisar").json()
        self.assertEqual(r["sinLeer"], 1)
        self.assertEqual((r["nuevos"][0]["respuesta"]["respuesta"], r["nuevos"][0]["respuesta"]["modelo"]),
                         (self.redaccion, "deepseek-chat"))
        self.assertEqual(self.pedir("GET", "").json(), {"sinLeer": 1})
        self.assertEqual(self.pedir("POST", "/leidos").json(), {"sinLeer": 0})
        self.assertEqual(self.pedir("GET", "").json(), {"sinLeer": 0})
        self.assertEqual(self.pedir("GET", "", "t-rosa").json(), {"sinLeer": 0})

    def test_una_cifra_que_no_esta_en_los_hechos_descarta_la_redaccion(self):
        self.redaccion = "Jorge Huamán descuadró 6 de sus 9 cierres y debe S/ 500.00."
        r = self.pedir("POST", "/revisar").json()["nuevos"][0]["respuesta"]
        self.assertEqual(r["origen"], "plantilla")
        self.assertIn("descuadró 5 de sus 9 cierres", r["respuesta"])

    def test_una_redaccion_que_acusa_o_no_nombra_a_la_persona_se_descarta(self):
        for mala in ("Jorge Huamán descuadró 5 de sus 9 cierres: conviene investigar un posible robo.",
                     "Manuel descuadró 5 de sus 9 cierres; conviene revisarlo."):
            self.redaccion = mala
            cliente = TestClient(servicio.app)
            with patch.object(config, "AVISOS_CADA_HORAS", 0), patch.object(avisos, "avisados", return_value={}):
                r = cliente.post("/api/v1/asistente/avisos/revisar", headers={"Authorization": "Bearer t-manuel"})
            self.assertEqual(r.json()["nuevos"][0]["respuesta"]["origen"], "plantilla", mala)

    def test_lo_grave_sin_decir_que_decide_el_dueno_se_descarta(self):
        self.lista = [hallazgo(gravedad=3)]
        self.assertEqual(self.pedir("POST", "/revisar").json()["nuevos"][0]["respuesta"]["origen"], "plantilla")

    def test_sin_modelo_sale_la_plantilla(self):
        self.avisar.side_effect = modelo.ModeloNoDisponible("sin modelo")
        self.assertEqual(self.pedir("POST", "/revisar").json()["nuevos"][0]["respuesta"]["origen"], "plantilla")

    def test_un_fallo_de_otro_servicio_no_llega_como_error_ni_cierra_la_sesion(self):
        self.estado_de_analitica = 401
        r = self.pedir("POST", "/revisar")
        self.assertEqual((r.status_code, r.json()), (200, {"nuevos": [], "sinLeer": 0}))

    def test_solo_el_dueno_y_el_administrador_con_sesion(self):
        self.assertEqual(self.cliente.post("/api/v1/asistente/avisos/revisar").status_code, 401)
        self.assertEqual(self.pedir("POST", "/revisar", "t-vencido").status_code, 401)
        self.assertEqual(self.pedir("POST", "/revisar", "t-operador").status_code, 403)
        self.assertEqual(self.pedir("GET", "", "t-operador").status_code, 403)
