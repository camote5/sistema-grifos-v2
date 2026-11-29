"""
Avisos de SUNAT y de ventas parecidas (docs/v2/backend.md 4.28): lo que no se entrega a SUNAT, los rechazos y el
certificado salen de GET /comprobantes/envios de cada sede; la posible venta duplicada llega como hallazgo de la
analítica. Las reglas de cuándo se vuelve a avisar son las de avisos.decidir.
"""
import json
import os
import sqlite3
import tempfile
import unittest
from datetime import date, datetime, timedelta
from decimal import Decimal
from unittest.mock import patch

import httpx

from asistente import avisos, avisos_sunat, config, historial
from asistente.api_grifo import ClienteGrifo
from asistente.herramientas import LIMA
from pruebas.test_avisos import AHORA, HOY, ConArchivo, avisado

VACIO = {"enCola": 0, "colaDesde": None, "enDuda": 0, "sinFirmar": 0, "vencenPronto": [], "vencidos": [],
         "rechazadosRecientes": [], "rechazadosSinResolver": 0, "certificadoVence": None, "faltaCertificado": False,
         "faltanDatosEmpresa": False, "causas": []}
SIN_RESPUESTA = {"causa": "SIN_RESPUESTA", "cantidad": 3, "desde": "2026-11-28T07:00:00-05:00",
                 "mensaje": "Sin respuesta de SUNAT: timeout", "ejemplo": "B001-00000012"}
NO_ATIENDE = {"causa": "SUNAT_NO_ATIENDE", "cantidad": 1, "desde": "2026-11-28T07:30:00-05:00",
              "mensaje": "Sin respuesta de SUNAT: SUNAT respondió HTTP 401 sin SOAP", "ejemplo": "B001-00000015"}


def en_cola(numero="B001-00000012", estado="PENDIENTE", vence="2026-11-29T00:00:00-05:00"):
    return {"id": 1, "numeroCompleto": numero, "tipoDescripcion": "BOLETA", "fechaEmision": "2026-11-27T10:00:00-05:00",
            "venceEn": vence, "estado": estado}


def envios(**mas) -> dict:
    return VACIO | {"enCola": 4, "colaDesde": (AHORA - timedelta(hours=2)).isoformat(),
                    "causas": [SIN_RESPUESTA, NO_ATIENDE]} | mas


def de_sunat(e: dict, sede="E01", ahora=AHORA) -> list[dict]:
    transporte = httpx.MockTransport(lambda p: httpx.Response(200, json=e))
    cliente = ClienteGrifo("t", "http://api", transporte)
    try:
        return avisos_sunat.de_sunat(cliente, sede, ahora.date(), ahora)
    finally:
        cliente.cerrar()


def uno(e: dict, tipo: str, **mas) -> dict | None:
    return next((h for h in de_sunat(e, **mas) if h["tipo"] == tipo), None)


class HallazgosDeSunatTests(unittest.TestCase):

    def test_una_cola_de_dos_horas_es_gravedad_1_y_guarda_las_causas(self):
        h = uno(envios(), "sunat_sin_entregar")
        self.assertEqual((h["gravedad"], h["cuenta"], h["clave"], h["tendencia"]), (1, 0, "sunat_sin_entregar:E01", "nuevo"))
        self.assertEqual((h["estacionCodigo"], h["sujeto"], h["ventana"]["hasta"], h["ventana"]["desde"]),
                         ("E01", {"tipo": "sede", "id": "E01", "nombre": "E01"}, "2026-11-28", "2026-11-28"))
        self.assertEqual((h["cifras"]["enCola"], h["cifras"]["causas"]), (4, [SIN_RESPUESTA, NO_ATIENDE]))

    def test_por_vencer_es_2_y_vencido_es_3_y_la_cuenta_suma_los_dos(self):
        pronto = envios(vencenPronto=[en_cola()])
        self.assertEqual(uno(pronto, "sunat_sin_entregar")["gravedad"], 2)
        h = uno(envios(vencenPronto=[en_cola()], vencidos=[en_cola("B001-00000011", "ENVIADO"), en_cola("B001-1")]),
                "sunat_sin_entregar")
        self.assertEqual((h["gravedad"], h["cuenta"], h["cifras"]["porVencer"], h["cifras"]["vencidos"]), (3, 3, 1, 2))

    def test_los_rechazados_en_la_lista_de_vencidos_no_son_cola(self):
        h = uno(envios(vencidos=[en_cola(estado="RECHAZADO")]), "sunat_sin_entregar")
        self.assertEqual((h["gravedad"], h["cuenta"]), (1, 0))

    def test_la_cola_limpia_es_gravedad_0_y_la_de_menos_de_una_hora_no_sale(self):
        h = uno(VACIO, "sunat_sin_entregar")
        self.assertEqual((h["gravedad"], h["tendencia"]), (0, "mejora"))
        # Con comprobantes en cola no se da nada por entregado: un aviso previo no pasa a «ya se entregaron».
        reciente = envios(colaDesde=(AHORA - timedelta(minutes=30)).isoformat())
        self.assertIsNone(uno(reciente, "sunat_sin_entregar"))
        self.assertEqual(avisos.decidir(de_sunat(reciente), {"sunat_sin_entregar:E01": avisado(gravedad=1)}, HOY), [])
        self.assertEqual(uno(reciente | {"vencenPronto": [en_cola()]}, "sunat_sin_entregar")["gravedad"], 2)

    def test_la_cola_limpia_da_mejoro_si_antes_se_avisa_y_la_reciente_sin_aviso_previo_no_dice_nada(self):
        limpia = uno(VACIO, "sunat_sin_entregar")
        self.assertEqual([m for _, m in avisos.decidir([limpia], {limpia["clave"]: avisado(gravedad=1)}, HOY)], ["mejoro"])
        self.assertEqual(avisos.decidir([limpia], {}, HOY), [])

    def test_rechazados_gravedad_2_y_3_si_alguno_esta_vencido(self):
        rechazos = [{"id": 7, "numeroCompleto": "F001-00000310", "fechaEmision": "2026-11-26T09:00:00-05:00",
                     "codigo": "2017", "mensaje": "El numero de RUC del receptor no es valido"},
                    {"id": 8, "numeroCompleto": "F001-00000311", "fechaEmision": "2026-11-27T09:00:00-05:00",
                     "codigo": "2800", "mensaje": "Importe invalido"}]
        h = uno(VACIO | {"rechazadosRecientes": rechazos, "rechazadosSinResolver": 5}, "sunat_rechazados")
        self.assertEqual((h["gravedad"], h["cuenta"], h["cifras"]["cantidad"], h["cifras"]["sinResolver"]), (2, 2, 2, 5))
        self.assertEqual(h["ventana"]["desde"], "2026-11-26")
        self.assertEqual(h["cifras"]["rechazos"][1], {"numeroCompleto": "F001-00000311", "codigo": "2800",
                                                      "mensaje": "Importe invalido"})
        grave = uno(VACIO | {"rechazadosRecientes": rechazos, "vencidos": [en_cola(estado="RECHAZADO")]}, "sunat_rechazados")
        self.assertEqual(grave["gravedad"], 3)
        muchos = [rechazos[0] | {"id": i} for i in range(8)]
        self.assertEqual(len(uno(VACIO | {"rechazadosRecientes": muchos}, "sunat_rechazados")["cifras"]["rechazos"]), 5)
        self.assertIsNone(uno(VACIO, "sunat_rechazados"))

    def test_un_rechazo_sin_numero_o_sin_mensaje_no_anula_los_demas_hallazgos(self):
        rechazos = [{"id": 7, "fechaEmision": "2026-11-26T09:00:00-05:00", "codigo": "2017", "mensaje": "RUC no valido"},
                    {"id": 8, "numeroCompleto": "F001-00000311", "fechaEmision": None, "codigo": None, "mensaje": None}]
        lista = de_sunat(envios(rechazadosRecientes=rechazos))
        self.assertEqual(sorted(h["tipo"] for h in lista), ["sunat_rechazados", "sunat_sin_entregar"])
        a = avisos.armar(next(h for h in lista if h["tipo"] == "sunat_rechazados"), "nuevo")
        self.assertIn("código 2017, «RUC no valido»; F001-00000311: sin mensaje de SUNAT.", a.plantilla)
        self.assertNotIn("None", a.plantilla + " ".join(a.renglones) + str(a.hechos))

    def test_el_certificado_avisa_a_30_dias_urgente_a_7_y_grave_si_falta_o_venció(self):
        def con(dias):
            return uno(VACIO | {"certificadoVence": (AHORA + timedelta(days=dias)).isoformat()}, "sunat_certificado")
        self.assertIsNone(con(31))
        self.assertEqual((con(30)["gravedad"], con(20)["gravedad"], con(8)["gravedad"]), (1, 1, 1))
        self.assertEqual((con(7)["gravedad"], con(5)["gravedad"], con(0)["gravedad"]), (2, 2, 2))
        self.assertEqual((con(-1)["gravedad"], con(-1)["cuenta"]), (3, 0))
        falta = uno(VACIO | {"faltaCertificado": True}, "sunat_certificado")
        self.assertEqual((falta["gravedad"], falta["cifras"]["dias"]), (3, None))
        self.assertIsNone(uno(VACIO, "sunat_certificado"))   # el emisor simulado no trae certificado ni dice que falte

    def test_una_sede_de_version_anterior_sin_causas_sale_sin_desglose(self):
        e = envios()
        del e["causas"]
        h = uno(e, "sunat_sin_entregar")
        self.assertEqual(h["cifras"]["causas"], [])
        a = avisos.armar(h, "nuevo")
        self.assertNotIn("Por causa", a.plantilla)
        self.assertIn("Conviene revisar la cola de envíos en el panel", a.plantilla)

    def test_sin_permiso_o_sin_la_ruta_no_hay_hallazgos_y_otro_error_se_propaga(self):
        for estado in (403, 404):
            cliente = ClienteGrifo("t", "http://api", httpx.MockTransport(lambda p: httpx.Response(estado, json={"detail": "no"})))
            self.assertEqual(avisos_sunat.de_sunat(cliente, "E01", HOY, AHORA), [])
        cliente = ClienteGrifo("t", "http://api", httpx.MockTransport(lambda p: httpx.Response(503, json={"detail": "no"})))
        with self.assertRaises(avisos.ErrorApi):
            avisos_sunat.de_sunat(cliente, "E01", HOY, AHORA)

    def test_sin_sede_se_llama_la_sede(self):
        h = uno(envios(), "sunat_sin_entregar", sede=None)
        self.assertEqual((h["clave"], h["estacionCodigo"], h["sujeto"]["nombre"]), ("sunat_sin_entregar:sede", None, "la sede"))


class AvisoDeSunatTests(unittest.TestCase):

    def aviso(self, e, tipo="sunat_sin_entregar", motivo="nuevo", **mas):
        return avisos.armar(uno(e, tipo, **mas), motivo)

    def test_sin_entregar_dice_cuantos_desde_cuando_el_desglose_la_cita_y_la_propuesta(self):
        a = self.aviso(envios())
        self.assertEqual(a.titulo, "Comprobantes sin entregar a SUNAT")
        self.assertEqual(
            a.plantilla,
            "Hay 4 comprobantes sin entregar a SUNAT en E01, desde el 28/11/2026 07:00. Por causa: 3 porque SUNAT no "
            "respondió; 1 porque SUNAT respondió que no puede atender ahora. El mensaje recibido fue "
            "«Sin respuesta de SUNAT: timeout». Conviene revisar la conexión a internet de la sede; se reenvían solos "
            "al volver.")
        self.assertEqual(a.contexto["herramienta"], "envios_sunat")
        self.assertEqual((a.partes[0].clave, a.partes[0].cuenta, a.contexto["sede"]), ("sunat_sin_entregar:E01", 0, "E01"))
        self.assertEqual(avisos.reparos(a.plantilla, a), [])

    def test_la_plantilla_de_cada_causa_y_su_propuesta(self):
        casos = {"SIN_RESPUESTA": ("SUNAT no respondió", "revisar la conexión a internet de la sede"),
                 "SUNAT_NO_ATIENDE": ("SUNAT respondió que no puede atender ahora", "esperar: se reintentan solos"),
                 "SIN_FIRMAR": ("no se pudieron firmar: revisa el certificado digital",
                                "cargar o renovar el certificado digital"),
                 "FALTAN_DATOS_EMPRESA": ("faltan los datos de la empresa", "registrar los datos de la empresa"),
                 "EN_DUDA": ("SUNAT dice que ya los tiene y falta confirmarlo",
                             "consultar esos comprobantes en SUNAT antes de reenviarlos"),
                 "SIN_INTENTAR": ("todavía no se intentó enviarlos", "revisar la cola de envíos en el panel")}
        for causa, (frase, propuesta) in casos.items():
            a = self.aviso(envios(causas=[{"causa": causa, "cantidad": 4, "desde": None, "mensaje": None, "ejemplo": None}]))
            self.assertIn(f"4 porque {frase}", a.plantilla, causa)
            self.assertIn(f"Conviene {propuesta}", a.plantilla, causa)
        otra = self.aviso(envios(causas=[{"causa": "OTRA", "cantidad": 4, "desde": None, "mensaje": "Error raro 77",
                                          "ejemplo": None}]))
        self.assertIn("4: Error raro 77", otra.plantilla)
        self.assertEqual(otra.plantilla.count("Error raro 77"), 1)

    def test_el_mensaje_real_de_sunat_va_entre_comillas(self):
        a = self.aviso(envios(causas=[NO_ATIENDE | {"cantidad": 4}]))
        self.assertIn("«Sin respuesta de SUNAT: SUNAT respondió HTTP 401 sin SOAP»", a.plantilla)
        self.assertIn("si pasa de un día, revisar el usuario SOL", a.plantilla)

    def test_los_vencimientos_se_dicen_y_la_gravedad_3_remite_al_dueno(self):
        a = self.aviso(envios(vencenPronto=[en_cola()], vencidos=[en_cola("B001-1"), en_cola("B001-2", "ENVIADO")]))
        self.assertIn("Plazo de envío, vencen en menos de un día: 1; ya vencieron: 2.", a.plantilla)
        self.assertTrue(a.hechos["requiere_aprobacion_del_dueno"])
        # Un plazo vencido no es cosa de frecuencia ni de monto.
        self.assertIn("Por su gravedad, cualquier medida le corresponde aprobarla al dueño.", a.plantilla)
        self.assertNotIn("frecuencia o el monto", a.plantilla)
        self.assertIn("Cualquier medida le corresponde aprobarla al dueño.", a.renglones)
        self.assertEqual(a.partes[0].cuenta, 3)
        self.assertEqual(avisos.reparos("Hay 4 comprobantes sin entregar; lo decide el dueño.", a), [])

    def test_el_mas_proximo_a_vencer_o_el_mas_antiguo_vencido(self):
        a = self.aviso(envios(vencenPronto=[en_cola("B001-00000014", vence="2026-11-29T08:30:00-05:00"), en_cola()],
                              vencidos=[en_cola("B001-1")]))
        self.assertIn("El más próximo a vencer es B001-00000012: vence el 29/11/26 a las 00:00.", a.plantilla)
        self.assertIn("Más próximo a vencer: B001-00000012, el 29/11/26 a las 00:00", a.renglones)
        self.assertEqual(a.hechos["mas_proximo_a_vencer"], {"comprobante": "B001-00000012", "vence": "29/11/26 a las 00:00"})
        b = self.aviso(envios(vencidos=[en_cola("B001-2", vence="2026-11-27T00:00:00-05:00"),
                                        en_cola("B001-1", vence="2026-11-26T00:00:00-05:00")]))
        self.assertIn("El más antiguo es B001-1: venció el 26/11/26 a las 00:00.", b.plantilla)
        self.assertNotIn("más próximo", b.plantilla)
        self.assertEqual(b.hechos["mas_antiguo_vencido"], {"comprobante": "B001-1", "vence": "26/11/26 a las 00:00"})
        from asistente.verificacion import no_respaldados
        for x in (a, b):
            self.assertEqual(no_respaldados(x.plantilla, x.hechos), set(), x.plantilla)
        self.assertNotIn("más próximo", self.aviso(envios()).plantilla)

    def test_la_mejora_es_un_seguimiento(self):
        a = self.aviso(VACIO, motivo="mejoro")
        self.assertEqual(a.estado, avisos.MEJORA)
        self.assertEqual(a.titulo, "Seguimiento: Comprobantes entregados a SUNAT")
        # Sin nada que proponer: ni «Conviene …» ni renglón de propuesta.
        self.assertEqual(a.plantilla, "Seguimiento: los comprobantes pendientes ya se entregaron a SUNAT en E01.")
        self.assertFalse(any(r.startswith("Propuesta") for r in a.renglones), a.renglones)
        self.assertNotIn("propuesta", a.hechos)

    def test_los_hechos_traen_cada_cifra_del_texto(self):
        from asistente.verificacion import no_respaldados
        for e in (envios(vencenPronto=[en_cola()], vencidos=[en_cola("B001-1")]), VACIO):
            a = self.aviso(e, motivo="nuevo" if e["enCola"] else "mejoro")
            self.assertEqual(no_respaldados(a.plantilla, a.hechos), set(), a.plantilla)
        # Las duraciones fijas van en letras: un «24 horas» del modelo ya no se respalda con los hechos.
        a = self.aviso(envios(vencenPronto=[en_cola()]))
        self.assertNotIn("24", str(a.hechos))
        self.assertNotEqual(no_respaldados("Vencen en menos de 24 horas", a.hechos), set())

    def test_rechazados_cita_numero_codigo_y_mensaje_de_cada_uno(self):
        rechazos = [{"id": 7, "numeroCompleto": "F001-00000310", "fechaEmision": "2026-11-26T09:00:00-05:00",
                     "codigo": "2017", "mensaje": "El numero de RUC del receptor no es valido"},
                    {"id": 8, "numeroCompleto": "F001-00000311", "fechaEmision": "2026-11-27T09:00:00-05:00",
                     "codigo": "2800", "mensaje": "Importe invalido"}]
        a = self.aviso(VACIO | {"rechazadosRecientes": rechazos, "rechazadosSinResolver": 2}, "sunat_rechazados")
        self.assertEqual(a.titulo, "Comprobantes rechazados por SUNAT")
        for texto in ("F001-00000310: código 2017, «El numero de RUC del receptor no es valido»",
                      "F001-00000311: código 2800, «Importe invalido»"):
            self.assertIn(texto, a.plantilla)
        self.assertIn("emitir un comprobante nuevo para esas ventas (el sistema aún no reemite un rechazado)", a.plantilla)
        self.assertEqual(a.partes[0].cuenta, 2)
        self.assertEqual(a.partes[0].gravedad, 2)
        from asistente.verificacion import no_respaldados
        self.assertEqual(no_respaldados(a.plantilla, a.hechos), set())

    def test_certificado_dice_dias_fecha_y_propone_renovarlo(self):
        def a(dias=None, **mas):
            vence = {"certificadoVence": (AHORA + timedelta(days=dias)).isoformat()} if dias is not None else {}
            return self.aviso(VACIO | vence | mas, "sunat_certificado")
        veinte = a(20)
        self.assertIn("El certificado digital en E01 vence en 20 días (el 18/12/26).", veinte.plantilla)
        self.assertIn("renovar el certificado digital antes del 18/12/26", veinte.plantilla)
        self.assertIn("vence en 1 día (el 29/11/26)", a(1).plantilla)
        self.assertIn("ya venció", a(-2).plantilla)
        self.assertIn("no está cargado: los comprobantes no se pueden firmar", a(faltaCertificado=True).plantilla)
        self.assertTrue(a(faltaCertificado=True).hechos["requiere_aprobacion_del_dueno"])
        from asistente.verificacion import no_respaldados
        self.assertEqual(no_respaldados(veinte.plantilla, veinte.hechos), set())

    def test_los_avisos_de_sunat_no_se_agrupan_por_persona(self):
        a = self.aviso(envios())
        self.assertIsNone(avisos._persona(a))
        b = self.aviso(envios(), "sunat_sin_entregar", sede="E02")
        self.assertEqual(len(avisos.agrupar([a, b])), 2)


def duplicada(**cifras):
    detalle = [{"primera": "B001-00000020", "segunda": "B001-00000021", "hora": "14:32", "segundos": 45,
                "manguera": "S1-M2", "importe": "50.00", "medios": ["EFECTIVO"], "segundaEnCola": False,
                "confirmada": False}]
    base = {"fecha": "2026-11-27", "pares": 1, "corregidos": 0, "confirmadas": 0, "montoRepetido": "50.00",
            "efectivoRepetido": "50.00", "cajaEstado": "CERRADO", "faltanteDeCaja": "0.00", "respaldoDeCaja": False,
            "detalle": detalle}
    return {"tipo": "venta_posible_duplicada", "clave": "venta_posible_duplicada:1:7:2026-11-27", "estacionId": 1,
            "estacionCodigo": "E01", "sujeto": {"tipo": "operador", "id": 7, "nombre": "Jorge Huamán"}, "gravedad": 1,
            "cuenta": 1, "tendencia": "nuevo", "ventana": {"desde": "2026-11-22", "hasta": "2026-11-28"},
            "cifras": base | cifras, "anterior": {}}


def caja_de_jorge() -> dict:
    return {"tipo": "caja_descuadre_operador", "clave": "caja_descuadre_operador:1:7", "estacionId": 1,
            "estacionCodigo": "E01", "sujeto": {"tipo": "operador", "id": 7, "nombre": "Jorge Huamán"},
            "ventana": {"desde": "2026-10-30", "hasta": "2026-11-28"}, "gravedad": 2,
            "cifras": {"cierres": 9, "descuadres": 5, "faltante": 171, "sobrante": 0, "neto": -171,
                       "porcentaje": 55.6, "operadoresConDescuadre": 1},
            "anterior": {"cierres": 11, "descuadres": 0, "faltante": 0, "sobrante": 0, "neto": 0,
                         "porcentaje": 0, "operadoresConDescuadre": 0}, "tendencia": "nuevo"}


class VentaDuplicadaTests(unittest.TestCase):

    def test_dice_posible_trae_los_dos_comprobantes_la_hora_el_importe_y_propone_anular_si_se_confirma(self):
        a = avisos.armar(duplicada(), "nuevo")
        self.assertEqual(a.titulo, "Posible venta duplicada de Jorge Huamán")
        self.assertIn("Jorge Huamán (E01) registró el 27/11/2026 1 par de ventas iguales con menos de dos minutos entre "
                      "una y otra, por S/ 50.00 en total (posible venta duplicada).", a.plantilla)
        self.assertIn("B001-00000020 y B001-00000021, a las 14:32, manguera S1-M2, por S/ 50.00, pagado con efectivo",
                      a.plantilla)
        self.assertIn("Conviene revisarlo con Jorge Huamán y, si se confirma, anular la segunda venta con una nota de "
                      "crédito.", a.plantilla)
        self.assertNotIn("cuando SUNAT", a.plantilla)
        self.assertEqual(avisos.reparos(a.plantilla, a), [])
        self.assertNotIn("herramienta", a.contexto)
        self.assertEqual((a.contexto["trabajador"], a.partes[0].cuenta), ("Jorge Huamán", 1))
        self.assertFalse(a.hechos["requiere_aprobacion_del_dueno"])
        from asistente.verificacion import no_respaldados
        self.assertEqual(no_respaldados(a.plantilla, a.hechos), set())

    def test_con_respaldo_de_caja_cita_el_faltante_y_con_caja_abierta_lo_dice(self):
        a = avisos.armar(duplicada(respaldoDeCaja=True, faltanteDeCaja="50.00"), "nuevo")
        self.assertIn("Su caja cerró con un faltante de S/ 50.00; lo repetido en efectivo suma S/ 50.00.", a.plantilla)
        mayor = avisos.armar(duplicada(respaldoDeCaja=True, faltanteDeCaja="200.00"), "nuevo")
        self.assertIn("Su caja cerró con un faltante de S/ 200.00; lo repetido en efectivo suma S/ 50.00.", mayor.plantilla)
        self.assertNotIn("coincide", mayor.plantilla)
        from asistente.verificacion import no_respaldados
        self.assertEqual(no_respaldados(mayor.plantilla, mayor.hechos), set())
        abierta = avisos.armar(duplicada(cajaEstado="ABIERTO"), "nuevo")
        self.assertIn("La caja de ese turno sigue abierta.", abierta.plantilla)
        self.assertNotIn("faltante", abierta.plantilla)

    def test_confirmadas_y_segunda_en_cola(self):
        d = duplicada(confirmadas=1)
        d["cifras"]["detalle"][0]["segundaEnCola"] = True
        a = avisos.armar(d, "nuevo")
        self.assertIn("En 1 de ellas confirmó en la terminal que era otra venta.", a.plantilla)
        self.assertIn("nota de crédito cuando SUNAT acepte su comprobante.", a.plantilla)

    def test_un_numero_que_no_esta_en_los_hechos_no_pasa_aunque_sea_el_de_la_duracion(self):
        from asistente.verificacion import no_respaldados
        d = duplicada()
        d["cifras"]["detalle"][0]["manguera"] = "S1-M1"   # que ningún código traiga un 2 suelto
        a = avisos.armar(d, "nuevo")
        self.assertEqual(no_respaldados(a.plantilla, a.hechos), set())
        self.assertEqual(no_respaldados("Jorge Huamán registró 2 pares de ventas iguales.", a.hechos), {Decimal(2)})
        self.assertEqual(no_respaldados("Jorge Huamán registró 1 par en menos de 2 minutos.", a.hechos), {Decimal(2)})

    def test_la_redaccion_que_afirma_que_es_duplicada_tiene_reparo_y_la_plantilla_no(self):
        for d in (duplicada(), duplicada(respaldoDeCaja=True, faltanteDeCaja="50.00"), duplicada(confirmadas=1)):
            a = avisos.armar(d, "nuevo")
            self.assertEqual(avisos.reparos(a.plantilla, a), [], a.plantilla)
        a = avisos.armar(duplicada(), "nuevo")
        self.assertTrue(avisos.reparos("Jorge Huamán registró una venta duplicada en E01. Conviene anularla.", a))
        self.assertTrue(avisos.reparos("Jorge Huamán tiene dos ventas iguales. Es una posible venta duplicada. "
                                       "La segunda está duplicada.", a))
        self.assertTrue(avisos.reparos("Jorge Huamán registró dos ventas iguales a las 14:32.", a))
        self.assertEqual(avisos.reparos("Jorge Huamán registró dos ventas iguales por S/ 50.00: es una posible venta "
                                        "duplicada y conviene confirmarlo con él.", a), [])
        juntos = avisos.agrupar([avisos.armar(caja_de_jorge(), "nuevo"), a])[0]
        self.assertEqual(avisos.reparos(juntos.plantilla, juntos), [])
        self.assertTrue(avisos.reparos("Jorge Huamán descuadró sus cajas y registró una venta duplicada.", juntos))
        sigue = avisos.armar(duplicada() | {"gravedad": 0, "cuenta": 0, "tendencia": "mejora"}, "mejoro")
        self.assertEqual(avisos.reparos("Las ventas repetidas de Jorge Huamán ya se corrigieron.", sigue), [])

    def test_nunca_afirma_que_es_duplicada_ni_usa_palabras_prohibidas(self):
        for d in (duplicada(), duplicada(respaldoDeCaja=True, faltanteDeCaja="50.00", confirmadas=1)):
            a = avisos.armar(d, "nuevo")
            self.assertIsNone(avisos.PROHIBIDO.search(a.plantilla + a.titulo + " ".join(a.renglones)))

    def test_la_mejora_es_un_seguimiento(self):
        a = avisos.armar(duplicada() | {"gravedad": 0, "cuenta": 0, "tendencia": "mejora"}, "mejoro")
        self.assertEqual(a.estado, avisos.MEJORA)
        self.assertEqual(a.plantilla, "Seguimiento: las ventas repetidas de Jorge Huamán del 27/11/2026 ya se corrigieron.")
        self.assertFalse(any(r.startswith("Propuesta") for r in a.renglones), a.renglones)
        self.assertNotIn("propuesta", a.hechos)

    def test_se_agrupa_con_los_demas_avisos_de_esa_persona(self):
        caja = avisos.armar(caja_de_jorge(), "nuevo")
        otra = avisos.armar(duplicada(), "nuevo")
        juntos = avisos.agrupar([caja, otra])
        self.assertEqual(len(juntos), 1)
        self.assertEqual(juntos[0].titulo, "Varios puntos sobre Jorge Huamán")
        self.assertEqual([p.clave for p in juntos[0].partes],
                         ["caja_descuadre_operador:1:7", "venta_posible_duplicada:1:7:2026-11-27"])


class DecidirConCuentaTests(unittest.TestCase):

    def motivos(self, lista, ya):
        return [m for _, m in avisos.decidir(lista, ya, HOY)]

    def test_mas_casos_que_lo_avisado_es_empeorar_aunque_la_gravedad_no_suba(self):
        h = duplicada() | {"cuenta": 2}
        self.assertEqual(self.motivos([h], {h["clave"]: avisado(gravedad=1) | {"cuenta": 1}}), ["empeoro"])
        self.assertEqual(self.motivos([h], {h["clave"]: avisado(gravedad=1, hace_dias=0) | {"cuenta": 2}}), [])
        self.assertEqual(self.motivos([h], {h["clave"]: avisado(gravedad=1, hace_dias=0) | {"cuenta": 3}}), [])

    def test_una_fila_antigua_sin_cuenta_cuenta_como_cero(self):
        h = duplicada() | {"cuenta": 1}
        self.assertEqual(self.motivos([h], {h["clave"]: avisado(gravedad=1)}), ["empeoro"])

    def test_los_hallazgos_que_no_traen_cuenta_no_cambian(self):
        from pruebas.test_avisos import hallazgo
        h = hallazgo()
        self.assertEqual(self.motivos([h], {h["clave"]: avisado() | {"cuenta": 5}}), [])

    def test_sunat_y_ventas_parecidas_se_recuerdan_a_los_urgentes_y_lo_demas_a_los_14_dias(self):
        sunat = uno(envios(), "sunat_sin_entregar")
        self.assertEqual(self.motivos([sunat], {sunat["clave"]: avisado(gravedad=1, hace_dias=1)}), ["sigue"])
        self.assertEqual(self.motivos([sunat], {sunat["clave"]: avisado(gravedad=1, hace_dias=0)}), [])
        rechazo = uno(VACIO | {"rechazadosRecientes": [{"id": 1, "numeroCompleto": "F1", "fechaEmision": None,
                                                       "codigo": "1", "mensaje": "x"}]}, "sunat_rechazados")
        self.assertEqual(self.motivos([rechazo], {rechazo["clave"]: avisado(gravedad=2, hace_dias=1) | {"cuenta": 1}}),
                         ["sigue"])
        d = duplicada()   # una analítica anterior no trae «sospechosos»: cuentan los pares
        self.assertEqual(self.motivos([d], {d["clave"]: avisado(gravedad=1, hace_dias=1) | {"cuenta": 1}}), ["sigue"])
        from pruebas.test_avisos import hallazgo
        caja = hallazgo()
        self.assertEqual(self.motivos([caja], {caja["clave"]: avisado(hace_dias=1)}), [])
        self.assertEqual(self.motivos([caja], {caja["clave"]: avisado(hace_dias=14)}), ["sigue"])


    def test_la_venta_parecida_confirmada_y_sin_respaldo_se_recuerda_a_los_14_dias(self):
        sospechosa = duplicada(sospechosos=1)
        ya = {sospechosa["clave"]: avisado(gravedad=1, hace_dias=1) | {"cuenta": 1}}
        self.assertEqual(self.motivos([sospechosa], ya), ["sigue"])
        confirmada = duplicada(sospechosos=0, confirmadas=1)
        self.assertEqual(self.motivos([confirmada], ya), [])
        self.assertEqual(self.motivos([confirmada], {confirmada["clave"]: avisado(gravedad=1, hace_dias=13) | {"cuenta": 1}}), [])
        self.assertEqual(self.motivos([confirmada], {confirmada["clave"]: avisado(gravedad=1, hace_dias=14) | {"cuenta": 1}}),
                         ["sigue"])
        # Los de SUNAT, cada día siempre.
        sunat = uno(envios(), "sunat_sin_entregar")
        self.assertEqual(self.motivos([sunat], {sunat["clave"]: avisado(gravedad=1, hace_dias=1)}), ["sigue"])


class TopeConRecordatoriosTests(unittest.TestCase):

    def sigue(self, sede: str):
        return avisos.armar(uno(envios(vencidos=[en_cola()]), "sunat_sin_entregar", sede=sede), "sigue")

    def test_los_recordatorios_ocupan_un_cupo_mientras_haya_otros_esperando(self):
        from pruebas.test_avisos import hallazgo
        recordatorios = [self.sigue(f"E0{i}") for i in range(1, 5)]
        nuevos = [avisos.armar(hallazgo(sujeto=s, nombre=n, gravedad=1), "nuevo") for s, n in ((5, "Beto"), (6, "Celia"))]
        self.assertEqual({a.gravedad for a in recordatorios}, {3})
        salen = avisos.agrupar(recordatorios + nuevos, tope=3)
        self.assertEqual([(a.motivo, a.contexto.get("sede"), a.contexto.get("trabajador")) for a in salen],
                         [("sigue", "E01", None), ("nuevo", "E01", "Beto"), ("nuevo", "E01", "Celia")])

    def test_sin_otros_esperando_los_recordatorios_llenan_los_cupos(self):
        salen = avisos.agrupar([self.sigue(f"E0{i}") for i in range(1, 5)], tope=3)
        self.assertEqual([(a.motivo, a.contexto["sede"]) for a in salen], [("sigue", "E01"), ("sigue", "E02"), ("sigue", "E03")])
        from pruebas.test_avisos import hallazgo
        uno_nuevo = [avisos.armar(hallazgo(sujeto=5, nombre="Beto", gravedad=1), "nuevo")]
        salen = avisos.agrupar([self.sigue(f"E0{i}") for i in range(1, 5)] + uno_nuevo, tope=3)
        self.assertEqual([a.motivo for a in salen], ["sigue", "sigue", "nuevo"])


class RevisarSunatTests(ConArchivo):

    def setUp(self):
        super().setUp()
        self.lista = []
        self.envios = lambda p: httpx.Response(200, json=envios(vencenPronto=[en_cola()]))

    def test_el_aviso_de_sunat_queda_en_el_chat_con_su_consulta_y_no_se_repite_el_mismo_dia(self):
        nuevos = self.revisar()
        self.assertEqual([n["respuesta"]["bloques"][0]["titulo"] for n in nuevos], ["Comprobantes sin entregar a SUNAT"])
        r = nuevos[0]["respuesta"]
        self.assertEqual((r["contexto"]["herramienta"], r["contexto"]["tipo"]), ("envios_sunat", "sunat_sin_entregar"))
        self.assertEqual(self.revisar(ahora=AHORA + timedelta(hours=7)), [])

    def test_vuelve_al_dia_siguiente_con_mas_comprobantes_y_se_anota_la_cuenta(self):
        self.revisar()
        self.assertEqual(avisos.avisados("ADMIN:manuel")["sunat_sin_entregar:sede"]["cuenta"], 1)
        self.envios = lambda p: httpx.Response(200, json=envios(vencenPronto=[en_cola(), en_cola("B001-9")]))
        nuevos = self.revisar(ahora=AHORA + timedelta(hours=7))
        self.assertEqual(len(nuevos), 1)
        self.assertEqual(nuevos[0]["respuesta"]["contexto"]["motivo"], "empeoro")

    def test_al_entregarse_todo_sale_el_seguimiento(self):
        self.revisar()
        self.envios = lambda p: httpx.Response(200, json=VACIO)
        nuevos = self.revisar(ahora=AHORA + timedelta(hours=7))
        self.assertEqual(len(nuevos), 1)
        self.assertIn("ya se entregaron a SUNAT", nuevos[0]["respuesta"]["respuesta"])

    def test_la_venta_duplicada_del_analitica_llega_al_chat_sin_consulta_de_seguimiento(self):
        self.envios = lambda p: httpx.Response(404, json={})
        self.lista = [duplicada()]
        nuevos = self.revisar()
        r = nuevos[0]["respuesta"]
        self.assertEqual(r["bloques"][0]["titulo"], "Posible venta duplicada de Jorge Huamán")
        self.assertNotIn("herramienta", r["contexto"])
        self.assertEqual(r["herramienta"], "aviso")

    def test_un_tipo_que_esta_version_no_conoce_se_ignora_sin_tumbar_la_revision(self):
        self.envios = lambda p: httpx.Response(404, json={})
        self.lista = [duplicada() | {"tipo": "caja_algo_que_aun_no_existe", "clave": "caja_algo_que_aun_no_existe:1:7",
                                     "gravedad": 3, "cifras": {}}, duplicada()]
        with self.assertLogs("asistente", "WARNING") as registro:
            nuevos = self.revisar()
        self.assertEqual([n["respuesta"]["contexto"]["tipo"] for n in nuevos], ["venta_posible_duplicada"])
        self.assertTrue(any("caja_algo_que_aun_no_existe" in linea for linea in registro.output), registro.output)

    def test_sin_la_ruta_de_envios_no_hay_error_ni_aviso_de_sunat(self):
        self.envios = lambda p: httpx.Response(403, json={"detail": "no"})
        self.lista = []
        self.assertEqual(self.revisar(), [])

    def test_en_el_centro_una_sede_que_responde_503_no_quita_los_avisos_de_las_otras(self):
        def por_sede(peticion):
            if peticion.url.host == "sede-e01":
                return httpx.Response(503, json={"detail": "caída"})
            return httpx.Response(200, json=envios(vencenPronto=[en_cola()]))
        self.envios = por_sede
        with patch.object(config, "SEDES", {"E01": "http://sede-e01", "E02": "http://sede-e02"}):
            lista = avisos.hallazgos(ClienteGrifo("t-manuel"), "DUENO", HOY, AHORA)
        tipos = [(h["tipo"], h["estacionCodigo"]) for h in lista]
        self.assertIn(("sunat_sin_entregar", "E02"), tipos)
        self.assertNotIn(("sunat_sin_entregar", "E01"), tipos)


class MigracionTests(unittest.TestCase):

    def test_una_instalacion_con_la_tabla_aviso_anterior_gana_la_columna_cuenta_y_conserva_sus_filas(self):
        with tempfile.TemporaryDirectory() as carpeta:
            archivo = os.path.join(carpeta, "historial.db")
            with sqlite3.connect(archivo) as conexion:
                conexion.executescript(
                    "CREATE TABLE aviso (quien TEXT NOT NULL, clave TEXT NOT NULL, estado TEXT NOT NULL, "
                    "gravedad INTEGER NOT NULL, cuando TEXT NOT NULL, PRIMARY KEY (quien, clave));"
                    "INSERT INTO aviso VALUES ('ADMIN:a', 'caja_descuadre_operador:1:7', 'problema', 2, "
                    "'2026-11-20T09:00:00-05:00');")
            conexion.close()
            with patch.object(config, "HISTORIAL", archivo):
                self.assertEqual(avisos.avisados("ADMIN:a")["caja_descuadre_operador:1:7"],
                                 {"estado": "problema", "gravedad": 2, "cuenta": 0, "cuando": "2026-11-20T09:00:00-05:00"})
                avisos.avisados("ADMIN:a")   # una segunda apertura no vuelve a alterar la tabla
                parte = avisos.Parte("sunat_sin_entregar:E01", "problema", 2, 3)
                aviso = avisos.Aviso([parte], "nuevo", {}, "", "t", [], {})
                avisos._anotar("ADMIN:a", aviso, AHORA)
                self.assertEqual(avisos.avisados("ADMIN:a")["sunat_sin_entregar:E01"]["cuenta"], 3)


if __name__ == "__main__":
    unittest.main()
