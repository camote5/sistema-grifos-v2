"""
Pendientes (docs/v2/backend.md 4.28, «Pendientes»): GET /asistente/pendientes entrega lo que sigue sin resolver, por
prioridad (SUNAT, estación bloqueada, tanque sin stock, solicitudes que esperan, cajas abiertas de días anteriores) y,
dentro de cada una, lo más antiguo primero. No guarda nada: se calcula del estado de la API cada vez, así que un
pendiente desaparece cuando el problema se resuelve. Una fuente que falla no tumba las demás.
"""
import json
import unittest
from datetime import datetime, timedelta
from decimal import Decimal
from unittest.mock import patch

import httpx
from fastapi.testclient import TestClient

from asistente import app as servicio
from asistente import config, modelo, pendientes, sedes
from asistente.api_grifo import ClienteGrifo
from asistente.herramientas import LIMA
from pruebas.test_avisos_sunat import VACIO as SUNAT_VACIO

AHORA = datetime(2026, 12, 3, 9, 0, tzinfo=LIMA)
RUTAS = ("/api/v1/comprobantes/envios", "/api/v1/estaciones", "/api/v1/tanques/stock", "/api/v1/terminales",
         "/api/v1/terminales/activaciones", "/api/v1/cajas")
USUARIOS = {"t-admin": {"rol": "ADMIN", "username": "manuel"}, "t-dueno": {"rol": "DUENO", "username": "ana"},
            "t-operador": {"rol": "OPERADOR", "username": "luis"}}


def estacion(bloqueada=False, motivo=None, desde=None, id_=1, codigo="E01", nombre="Estación principal") -> dict:
    return {"id": id_, "codigo": codigo, "nombre": nombre, "direccion": "Av. Uno 123", "codigoSunat": "0000",
            "activo": True, "bloqueada": bloqueada, "bloqueoMotivo": motivo, "bloqueadaEn": desde}


def tanque(codigo="T1", producto="Gasohol Regular", stock="1180.25", id_=1, activo=True) -> dict:
    return {"tanqueId": id_, "estacionId": 1, "tanque": codigo, "producto": producto, "activo": activo,
            "capacidadGal": 6000, "recibidoGal": 5000, "despachadoGal": 3819.75, "stockGal": float(stock),
            "espacioLibreGal": 4819.75, "porcentaje": 19.7, "nivel": "CRITICO", "unidad": "GAL"}


def terminal(codigo="T2", operador=None, desde="2026-12-03T08:40:00-05:00", pendiente=True, id_=2) -> dict:
    ocupante = operador and {"sesionId": 70 + id_, "usuarioId": 9, "username": "whuaman", "nombre": operador,
                             "desde": desde, "pendiente": pendiente}
    return {"id": id_, "estacionId": 1, "estacionCodigo": "E01", "islaId": 1, "islaCodigo": "I-01", "codigo": codigo,
            "nombre": f"Terminal {codigo}", "activada": True, "activadaEn": "2026-11-01T08:00:00-05:00", "activo": True,
            "ocupante": ocupante or None, "numero": id_}


def equipo(referencia="Tablet de la isla 2", creada="2026-12-03T08:10:00-05:00", id_=79) -> dict:
    return {"id": id_, "referencia": referencia, "creadaEn": creada, "venceEn": "2026-12-03T10:00:00-05:00"}


def caja(numero=41, operador="Jorge Paucar", dia="2026-12-01", hora="07:58") -> dict:
    return {"id": numero, "estacionId": 1, "estacionCodigo": "E01", "operadorId": numero, "operador": "jpaucar",
            "operadorNombre": operador, "turno": "Mañana", "fecha": dia, "abiertoEn": f"{dia}T{hora}:00-05:00",
            "cerradoEn": None, "estado": "ABIERTO", "montoInicial": "100.00"}


def sin_problemas() -> dict:
    """Lo que responde una sede donde no hay nada pendiente, ruta por ruta."""
    return {"/api/v1/comprobantes/envios": dict(SUNAT_VACIO), "/api/v1/estaciones": [estacion()],
            "/api/v1/tanques/stock": [tanque()], "/api/v1/terminales": [terminal("T1", id_=1), terminal("T2")],
            "/api/v1/terminales/activaciones": [], "/api/v1/cajas": [caja(50, "Ana Torres", "2026-12-03", "06:01")]}


def con_todo() -> dict:
    """Una sede con los cinco grupos a la vez (y los tres de SUNAT)."""
    return sin_problemas() | {
        "/api/v1/comprobantes/envios": SUNAT_VACIO | {
            "enCola": 2, "colaDesde": "2026-12-02T08:10:00-05:00", "faltaCertificado": True,
            "rechazadosRecientes": [{"id": 5, "numeroCompleto": "B003-00047075", "fechaEmision": "2026-12-01T10:00:00-05:00",
                                     "codigo": "2017", "mensaje": "El RUC del receptor no existe"}],
            "rechazadosSinResolver": 1},
        "/api/v1/estaciones": [estacion(True, "Falla en el surtidor 2.", "2026-12-03T07:15:00-05:00")],
        "/api/v1/tanques/stock": [tanque(), tanque("T2", "Diésel B5 S-50", "-12.5", 2), tanque("T9", "GLP", "0", 9, False)],
        "/api/v1/terminales": [terminal("T1", id_=1), terminal("T2", "Walter Huamán")],
        "/api/v1/terminales/activaciones": [equipo()],
        "/api/v1/cajas": [caja(), caja(50, "Ana Torres", "2026-12-03", "06:01")]}


class ConSedes(unittest.TestCase):
    """Una API simulada por máquina («api» es la de una sede sola; «centro», ms-central; las demás, cada sede)."""

    def setUp(self):
        self.estado: dict[str, dict] = {"api": sin_problemas()}
        self.fallas: dict[tuple[str, str], int] = {}      # (máquina, ruta) → estado HTTP con que falla
        self.caidas: set[str] = set()                    # máquinas que no responden
        self.lentas: set[tuple[str, str]] = set()        # (máquina, ruta) que no termina de responder
        self.pedidos: list[tuple[str, str, dict]] = []

        def responder(peticion: httpx.Request) -> httpx.Response:
            maquina, ruta = peticion.url.host, peticion.url.path
            self.pedidos.append((maquina, ruta, dict(peticion.url.params)))
            if maquina in self.caidas:
                raise httpx.ConnectError("sin red")
            if ruta == "/api/v1/auth/yo":
                yo = USUARIOS.get(peticion.headers["Authorization"].removeprefix("Bearer "))
                return httpx.Response(200, json=yo) if yo else httpx.Response(401, json={"detail": "Sesión vencida"})
            if (maquina, ruta) in self.lentas:
                raise httpx.ReadTimeout("tarda de más")
            if (maquina, ruta) in self.fallas:
                return httpx.Response(self.fallas[(maquina, ruta)], json={"detail": "no"})
            if maquina == "centro" and ruta == "/api/v1/sedes":
                return httpx.Response(200, json=[{"codigo": "N01", "nombre": "Sede Norte"},
                                                 {"codigo": "S01", "nombre": "Sede Sur"}])
            datos = self.estado.get(maquina, {})
            return httpx.Response(200, json=datos[ruta]) if ruta in datos else httpx.Response(404, json={"detail": "no hay"})

        transporte = httpx.MockTransport(responder)
        original = ClienteGrifo.__init__
        self.advertencias = patch.object(pendientes.registro, "warning").start()   # lo que queda en el log
        self.addCleanup(patch.stopall)
        for parche in (patch.object(config, "SEDES", {}), patch.object(config, "CENTRO_URL", ""),
                       patch.object(config, "API_URL", "http://api"),
                       patch.object(ClienteGrifo, "__init__", lambda s, token, base=None, transporte_=None:
                                    original(s, token, base, transporte))):
            parche.start()
            self.addCleanup(parche.stop)
        sedes.olvidar()
        self.addCleanup(sedes.olvidar)

    def calcular(self, token="t-admin") -> list[dict]:
        cliente = ClienteGrifo(token)
        try:
            respuesta = pendientes.calcular(cliente, ahora=AHORA)
        finally:
            cliente.cerrar()
        self.assertEqual(respuesta["total"], len(respuesta["pendientes"]))
        return respuesta["pendientes"]

    def tipos(self, **mas) -> list[str]:
        return [p["tipo"] for p in self.calcular(**mas)]


class OrdenTests(ConSedes):

    def test_sin_problemas_la_lista_sale_vacia(self):
        self.assertEqual(self.calcular(), [])
        # una consulta son seis lecturas, una por fuente
        self.assertEqual([ruta for _, ruta, _ in self.pedidos], list(RUTAS))
        self.assertEqual([p for _, ruta, p in self.pedidos if p], [{"soloActivos": "true"}, {"estado": "ABIERTO"}])

    def test_con_los_cinco_grupos_el_orden_de_prioridad_es_el_aprobado(self):
        self.estado["api"] = con_todo()
        lista = self.calcular()
        self.assertEqual([(p["prioridad"], p["tipo"]) for p in lista], [
            (1, "sunat_rechazados"), (1, "sunat_sin_entregar"), (1, "sunat_certificado"),
            (2, "estacion_bloqueada"), (3, "tanque_sin_stock"),
            (4, "activacion_pendiente"), (4, "ingreso_pendiente"),
            (5, "caja_abierta_de_dias_anteriores")])
        self.assertEqual([p["destino"] for p in lista], [
            "comprobantes", "comprobantes", "comprobantes", "estaciones", "tanques", "solicitudes", "solicitudes", "cajas"])
        self.assertEqual([p["titulo"] for p in lista], [
            "SUNAT · 1 rechazado", "SUNAT · 2 sin entregar", "SUNAT · falta el certificado digital",
            "Estación bloqueada", "Tanque sin stock: T2 (Diésel B5 S-50)", "Equipo por activar: «Tablet de la isla 2»",
            "Ingreso por aprobar: Walter Huamán", "Caja abierta hace 2 días: Jorge Paucar"])
        self.assertEqual([p["detalle"] for p in lista], [
            "SUNAT rechazó 1 comprobante en los últimos días.",
            "Hay 2 comprobantes sin entregar a SUNAT desde el 02/12/2026 08:10.",
            "El certificado digital no está cargado: los comprobantes no se pueden firmar.",
            "Estación principal está bloqueada: Falla en el surtidor 2.",
            "El tanque T2 (Diésel B5 S-50) está sin stock según el sistema: revisa si falta registrar una recepción.",
            "El equipo «Tablet de la isla 2» pide activarse como terminal.",
            "Walter Huamán pide ingresar en la terminal T2 y espera aprobación.",
            "La caja de Jorge Paucar sigue abierta desde el 01/12/2026 07:58 (lleva 2 días)."])
        self.assertEqual([p["desde"] for p in lista], [
            "2026-12-01T00:00:00-05:00", "2026-12-02T08:10:00-05:00", None, "2026-12-03T07:15:00-05:00", None,
            "2026-12-03T08:10:00-05:00", "2026-12-03T08:40:00-05:00", "2026-12-01T07:58:00-05:00"])
        self.assertEqual([p["cuenta"] for p in lista], [1, 2, 1, 1, 1, 1, 1, 1])
        claves = [p["clave"] for p in lista]
        self.assertEqual(claves, ["sunat_rechazados:sede", "sunat_sin_entregar:sede", "sunat_certificado:sede",
                                  "estacion_bloqueada:sede:1", "tanque_sin_stock:sede", "activacion_pendiente:sede",
                                  "ingreso_pendiente:sede", "caja_abierta_de_dias_anteriores:sede"])
        # en una sede no se nombra la sede
        self.assertTrue(all("sede" not in p and "sedeNombre" not in p for p in lista))
        self.assertEqual(set(lista[0]), {"clave", "prioridad", "tipo", "titulo", "detalle", "destino", "desde", "cuenta"})

    def test_dentro_de_una_prioridad_lo_mas_antiguo_va_primero(self):
        # el ingreso espera desde antes que el equipo: pasa adelante, aunque los desfases horarios vengan distintos
        self.estado["api"] |= {
            "/api/v1/terminales": [terminal("T2", "Walter Huamán", "2026-12-03T12:50:00+00:00")],   # 07:50 de Lima
            "/api/v1/terminales/activaciones": [equipo(creada="2026-12-03T08:10:00-05:00")]}
        lista = self.calcular()
        self.assertEqual([p["tipo"] for p in lista], ["ingreso_pendiente", "activacion_pendiente"])
        self.assertEqual(lista[0]["desde"], "2026-12-03T07:50:00-05:00")
        # y al revés, con las mismas dos fuentes
        self.estado["api"]["/api/v1/terminales"] = [terminal("T2", "Walter Huamán", "2026-12-03T08:40:00-05:00")]
        self.assertEqual(self.tipos(), ["activacion_pendiente", "ingreso_pendiente"])

    def test_varios_del_mismo_tipo_se_juntan_y_se_cuenta_desde_el_mas_antiguo(self):
        self.estado["api"] |= {
            "/api/v1/tanques/stock": [tanque("T3", "GLP", "0", 3), tanque("T2", "Diésel B5 S-50", "-12.5", 2)],
            "/api/v1/terminales": [terminal("T2", "Walter Huamán", "2026-12-03T08:40:00-05:00"),
                                   terminal("T1", "Ana Torres", "2026-12-03T08:05:00-05:00", id_=1),
                                   terminal("T3", "Luis Pari", pendiente=False, id_=3)],
            "/api/v1/terminales/activaciones": [equipo("PC caja", "2026-12-03T08:30:00-05:00", 80), equipo(),
                                                equipo("Tablet 3", "2026-12-03T08:31:00-05:00", 81),
                                                equipo("Tablet 4", "2026-12-03T08:32:00-05:00", 82)],
            "/api/v1/cajas": [caja(42, "Ana Torres", "2026-12-02", "14:03"), caja()]}
        tanques, ingresos, equipos, cajas = self.calcular()
        self.assertEqual((tanques["titulo"], tanques["cuenta"], tanques["detalle"]), (
            "2 tanques sin stock", 2, "Hay 2 tanques sin stock según el sistema: T2 (Diésel B5 S-50) y T3 (GLP)."))
        self.assertEqual((ingresos["titulo"], ingresos["cuenta"], ingresos["desde"], ingresos["detalle"]), (
            "2 ingresos por aprobar", 2, "2026-12-03T08:05:00-05:00",
            "2 operadores esperan que se apruebe su ingreso: Ana Torres y Walter Huamán."))
        self.assertEqual((equipos["titulo"], equipos["cuenta"], equipos["desde"], equipos["detalle"]), (
            "4 equipos por activar", 4, "2026-12-03T08:10:00-05:00",
            "4 equipos piden activarse como terminal: «Tablet de la isla 2», «PC caja», «Tablet 3» y 1 más."))
        self.assertEqual((cajas["titulo"], cajas["cuenta"], cajas["desde"], cajas["detalle"]), (
            "2 cajas abiertas de días anteriores", 2, "2026-12-01T07:58:00-05:00",
            "Hay 2 cajas que siguen abiertas de días anteriores; la más antigua es la de Jorge Paucar, desde el "
            "01/12/2026 07:58 (lleva 2 días)."))

    def test_el_certificado_y_los_plazos_de_sunat_usan_las_reglas_de_los_avisos(self):
        def sunat(**mas) -> list[tuple[str, str]]:
            self.estado["api"]["/api/v1/comprobantes/envios"] = SUNAT_VACIO | mas
            return [(p["titulo"], p["detalle"]) for p in self.calcular()]
        # vence dentro de los 30 días de aviso; a más de 30 no es un pendiente
        self.assertEqual(sunat(certificadoVence="2026-12-08T00:00:00-05:00"), [
            ("SUNAT · el certificado vence en 5 días", "El certificado digital vence en 5 días (el 08/12/26).")])
        self.assertEqual(sunat(certificadoVence="2026-12-01T00:00:00-05:00"), [
            ("SUNAT · certificado digital vencido", "El certificado digital ya venció (el 01/12/26).")])
        self.assertEqual(sunat(certificadoVence="2027-03-01T00:00:00-05:00"), [])
        # una cola de menos de una hora y sin plazos por vencer todavía no es un problema (la regla del aviso)
        self.assertEqual(sunat(enCola=3, colaDesde=(AHORA - timedelta(minutes=20)).isoformat()), [])
        vencido = {"id": 1, "numeroCompleto": "B001-00000012", "tipoDescripcion": "BOLETA", "estado": "PENDIENTE",
                   "fechaEmision": "2026-11-27T10:00:00-05:00", "venceEn": "2026-12-01T00:00:00-05:00"}
        self.assertEqual(sunat(enCola=3, colaDesde="2026-11-27T10:00:00-05:00", vencidos=[vencido]), [
            ("SUNAT · 3 sin entregar",
             "Hay 3 comprobantes sin entregar a SUNAT desde el 27/11/2026 10:00; 1 ya venció su plazo de envío.")])

    def test_un_tanque_con_stock_o_desactivado_no_es_un_pendiente(self):
        self.estado["api"]["/api/v1/tanques/stock"] = [tanque(stock="0.01"), tanque("T9", "GLP", "-3", 9, activo=False)]
        self.assertEqual(self.calcular(), [])
        # el stock llega como Decimal (nunca float) y la regla es ≤ 0: el cero exacto también cuenta
        cliente = ClienteGrifo("t-admin")
        self.addCleanup(cliente.cerrar)
        self.assertIsInstance(cliente.get("/api/v1/tanques/stock")[0]["stockGal"], Decimal)
        self.estado["api"]["/api/v1/tanques/stock"] = [tanque(stock="0")]
        self.assertEqual(self.tipos(), ["tanque_sin_stock"])


class ResolverTests(ConSedes):

    def test_al_resolverse_un_pendiente_desaparece_y_los_demas_siguen(self):
        self.estado["api"] = con_todo()
        self.assertEqual(len(self.calcular()), 8)
        # el administrador aprueba el equipo y cierra la caja vieja; lo demás sigue igual
        self.estado["api"] |= {"/api/v1/terminales/activaciones": [],
                               "/api/v1/cajas": [caja(50, "Ana Torres", "2026-12-03", "06:01")]}
        self.assertEqual(self.tipos(), ["sunat_rechazados", "sunat_sin_entregar", "sunat_certificado",
                                        "estacion_bloqueada", "tanque_sin_stock", "ingreso_pendiente"])
        # y sin resolver nada, sigue saliendo cada vez que se pide: no hay «leído» ni «descartado»
        self.assertEqual(len(self.calcular()), 6)
        self.estado["api"] = sin_problemas()
        self.assertEqual(self.calcular(), [])

    def test_no_guarda_nada_ni_usa_el_modelo(self):
        self.estado["api"] = con_todo()
        prohibido = AssertionError("los pendientes no pasan por el modelo")
        with patch.object(config, "HISTORIAL", "/no/existe/historial.db"), \
                patch.object(modelo, "_chat", side_effect=prohibido), patch.object(modelo, "avisar", side_effect=prohibido):
            self.assertEqual(len(self.calcular()), 8)


class FallosTests(ConSedes):

    def test_una_fuente_que_falla_no_tumba_las_demas(self):
        for estado in (403, 404, 500, 503):
            for ruta in RUTAS:
                with self.subTest(ruta=ruta, estado=estado):
                    self.estado["api"] = con_todo()
                    self.fallas = {("api", ruta): estado}
                    tipos = self.tipos()
                    falta = {"/api/v1/comprobantes/envios": 3}.get(ruta, 1)
                    self.assertEqual(len(tipos), 8 - falta, tipos)

    def test_una_respuesta_con_otra_forma_solo_omite_esa_fuente(self):
        self.estado["api"] = con_todo() | {"/api/v1/tanques/stock": [{"tanqueId": 2}], "/api/v1/terminales": {"detail": "?"},
                                           "/api/v1/estaciones": "no es una lista"}
        self.assertEqual(self.tipos(), ["sunat_rechazados", "sunat_sin_entregar", "sunat_certificado",
                                        "activacion_pendiente", "caja_abierta_de_dias_anteriores"])
        self.assertEqual([llamada.args[1] for llamada in self.advertencias.call_args_list],
                         ["estaciones", "tanques", "ingresos"])

    def test_si_no_se_puede_conectar_con_la_sede_no_se_insiste_con_cada_fuente(self):
        self.caidas = {"api"}
        self.assertEqual(self.calcular(), [])
        self.assertEqual(len(self.pedidos), 1)

    def test_una_fuente_que_tarda_de_mas_no_corta_las_demas(self):
        # la sede sí responde: solo la lectura de los envíos (la primera y la más pesada) agota su tiempo
        self.estado["api"] = con_todo()
        self.lentas = {("api", "/api/v1/comprobantes/envios")}
        self.assertEqual(self.tipos(), ["estacion_bloqueada", "tanque_sin_stock", "activacion_pendiente",
                                        "ingreso_pendiente", "caja_abierta_de_dias_anteriores"])
        self.assertEqual([ruta for _, ruta, _ in self.pedidos], list(RUTAS))


class ConRuta(ConSedes):
    """La ruta del servicio, con el reloj fijo en AHORA."""

    def setUp(self):
        super().setUp()
        self.cliente = TestClient(servicio.app)
        reloj = patch.object(pendientes, "datetime", wraps=datetime)
        reloj.start().now.return_value = AHORA
        self.addCleanup(reloj.stop)

    def pedir(self, token="t-admin"):
        return self.cliente.get("/api/v1/asistente/pendientes", headers={"Authorization": f"Bearer {token}"} if token else {})


class RutaTests(ConRuta):

    def test_en_una_sede_la_reciben_el_administrador_y_el_dueno(self):
        self.estado["api"] = con_todo()
        for token in ("t-admin", "t-dueno"):
            respuesta = self.pedir(token)
            self.assertEqual(respuesta.status_code, 200)
            self.assertEqual(respuesta.json()["total"], 8)
        self.assertEqual(self.pedir("t-admin").json()["pendientes"][1], {
            "clave": "sunat_sin_entregar:sede", "prioridad": 1, "tipo": "sunat_sin_entregar",
            "titulo": "SUNAT · 2 sin entregar", "detalle": "Hay 2 comprobantes sin entregar a SUNAT desde el 02/12/2026 08:10.",
            "destino": "comprobantes", "desde": "2026-12-02T08:10:00-05:00", "cuenta": 2})

    def test_el_operador_recibe_403_y_sin_sesion_401(self):
        self.estado["api"] = con_todo()
        self.assertEqual(self.pedir("t-operador").status_code, 403)
        self.assertEqual(self.pedir("t-vencido").status_code, 401)
        self.assertEqual(self.pedir(None).status_code, 401)
        # a quien no le toca no se le consulta nada más que su identidad
        self.assertEqual({ruta for _, ruta, _ in self.pedidos}, {"/api/v1/auth/yo"})

    def test_si_todas_las_fuentes_fallan_responde_200_con_la_lista_vacia(self):
        self.fallas = {("api", ruta): 500 for ruta in RUTAS}
        respuesta = self.pedir()
        self.assertEqual((respuesta.status_code, respuesta.json()), (200, {"pendientes": [], "total": 0}))


class CentroTests(ConRuta):

    def setUp(self):
        super().setUp()
        for parche in (patch.object(config, "SEDES", {"N01": "http://n01", "S01": "http://s01"}),
                       patch.object(config, "CENTRO_URL", "http://centro")):
            parche.start()
            self.addCleanup(parche.stop)
        self.estado = {"n01": sin_problemas(), "s01": sin_problemas()}

    def test_en_el_centro_solo_el_dueno_y_cada_pendiente_nombra_su_sede(self):
        self.estado["n01"] |= {"/api/v1/cajas": [caja()],
                               "/api/v1/estaciones": [estacion(True, "Inventario", "2026-12-03T07:15:00-05:00")]}
        self.estado["s01"] |= {"/api/v1/cajas": [caja(60, "Rosa Quispe", "2026-11-30", "06:30")],
                               "/api/v1/terminales/activaciones": [equipo()]}
        self.assertEqual(self.pedir("t-admin").status_code, 403)
        self.assertEqual(self.pedir("t-operador").status_code, 403)
        respuesta = self.pedir("t-dueno")
        self.assertEqual(respuesta.status_code, 200)
        lista = respuesta.json()["pendientes"]
        # la caja de la Sede Sur es más antigua: va antes que la de la Sede Norte
        self.assertEqual([(p["prioridad"], p["tipo"], p["sede"], p["sedeNombre"]) for p in lista], [
            (2, "estacion_bloqueada", "N01", "Sede Norte"), (4, "activacion_pendiente", "S01", "Sede Sur"),
            (5, "caja_abierta_de_dias_anteriores", "S01", "Sede Sur"),
            (5, "caja_abierta_de_dias_anteriores", "N01", "Sede Norte")])
        self.assertEqual([p["detalle"] for p in lista], [
            "Estación principal está bloqueada en Sede Norte: Inventario.",
            "El equipo «Tablet de la isla 2» pide activarse como terminal en Sede Sur.",
            "La caja de Rosa Quispe sigue abierta desde el 30/11/2026 06:30 en Sede Sur (lleva 3 días).",
            "La caja de Jorge Paucar sigue abierta desde el 01/12/2026 07:58 en Sede Norte (lleva 2 días)."])
        self.assertEqual(len({p["clave"] for p in lista}), 4)
        self.assertEqual(lista[0]["clave"], "estacion_bloqueada:N01:1")
        # las fuentes se leen de cada sede, nunca del centro
        self.assertEqual({maquina for maquina, ruta, _ in self.pedidos if ruta in RUTAS}, {"n01", "s01"})

    def test_con_una_sede_caida_se_entregan_los_de_las_demas(self):
        self.estado["s01"] |= {"/api/v1/cajas": [caja()]}
        self.estado["n01"] = con_todo()
        self.caidas = {"n01"}
        respuesta = self.pedir("t-dueno")
        self.assertEqual(respuesta.status_code, 200)
        self.assertEqual([(p["tipo"], p["sede"]) for p in respuesta.json()["pendientes"]],
                         [("caja_abierta_de_dias_anteriores", "S01")])
        # a la sede caída se le pregunta una sola vez
        self.assertEqual(len([1 for maquina, _, _ in self.pedidos if maquina == "n01"]), 1)

    def test_sin_el_nombre_de_la_sede_queda_su_codigo(self):
        self.estado["n01"] |= {"/api/v1/cajas": [caja()]}
        self.fallas = {("centro", "/api/v1/sedes"): 503}
        [p] = self.pedir("t-dueno").json()["pendientes"]
        self.assertEqual((p["sede"], p["sedeNombre"]), ("N01", "N01"))
        self.assertIn("en N01", p["detalle"])

    def test_un_centro_que_no_puede_comprobar_quien_mira_no_entrega_nada(self):
        self.estado["n01"] = con_todo()
        with patch.object(config, "CENTRO_URL", ""):
            self.assertEqual(self.pedir("t-operador").status_code, 403)
        self.assertEqual(self.pedidos, [])

    def test_si_todas_las_sedes_fallan_responde_200_con_la_lista_vacia(self):
        self.fallas = {(sede, ruta): 500 for sede in ("n01", "s01") for ruta in RUTAS}
        respuesta = self.pedir("t-dueno")
        self.assertEqual((respuesta.status_code, respuesta.json()), (200, {"pendientes": [], "total": 0}))


class EjemploTests(ConSedes):
    """El ejemplo de la documentación: lo que responde una sede con los cinco grupos."""

    def test_la_respuesta_se_puede_escribir_como_json(self):
        self.estado["api"] = con_todo()
        cliente = ClienteGrifo("t-admin")
        self.addCleanup(cliente.cerrar)
        texto = json.dumps(pendientes.calcular(cliente, ahora=AHORA), ensure_ascii=False)
        self.assertIn('"total": 8', texto)


if __name__ == "__main__":
    unittest.main()
