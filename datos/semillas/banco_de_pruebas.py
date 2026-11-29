#!/usr/bin/env python3
"""
Banco de datos de prueba de la v2. Carga datos ficticios A TRAVÉS DE LA API, así pasan por las
mismas reglas que el uso real (hashes, validaciones, historial) y prueba el flujo nuevo de
ingreso a terminal: PIN, solicitud pendiente, aprobación o rechazo del administrador y renovación
del token (docs/v2/backend.md, 4.2). Solo usa la biblioteca estándar de Python.

Qué carga (y qué reutiliza si ya existe, buscando por clave de combustible, DNI, usuario o RUC):
  - Catálogo: GLP, Gasohol Regular, Gasohol Premium y GNV (m³), habilitados por su clave del catálogo
    de combustibles (4.18), con un tanque de 2 ramales cada uno (V15: ramal P-R-1…). Los tanques que crea los llena al 80 % con una recepción.
  - En la isla de la terminal 12 (I-06), las mangueras que falten para que cada combustible se venda
    (una terminal solo vende con las mangueras de su isla), conectadas a un ramal libre de su tanque
    en los surtidores de la isla (S1-I6; si se llena, el siguiente).
  - Personal: 5 trabajadores y sus cuentas de operador; 4 con PIN y 1 solo con contraseña.
  - 2 clientes de crédito y la terminal 12 activada con el flujo del equipo (V14): solicitud,
    aprobación del administrador y canje del código.
  - Ventas en la terminal 12 de 3 operadores (montos y galones, boletas, facturas, crédito,
    efectivo, tarjeta y billetera). Dos entregan su caja y el administrador la cierra (una con
    faltante); la tercera queda abierta.
  - Solicitudes de ingreso: aprobadas (las de los que vendieron), una rechazada con motivo y una
    que queda PENDIENTE para mostrarla en «Solicitudes de ingreso».
  - Programación de turnos (4.14) de los 5 operadores desde hoy hasta el domingo de la semana
    siguiente: Mañana, Tarde y Noche rotando y un día de descanso por semana. Los días pasados o ya
    trabajados no se tocan. Quien entrega su caja usa «Cerrar turno» (su jornada queda cerrada).
  - Una cuenta solo tiene una sesión vigente (4.14): si al entrar la API dice que ya tiene una
    abierta (por ejemplo la PENDIENTE de una carga anterior), el administrador la libera y reintenta.

Credenciales: no hay ninguna en este archivo. La clave del administrador se pide al ejecutar
(o GRIFO_SEMILLA_ADMIN_CLAVE). Los PIN y la contraseña de los operadores se generan al azar en
cada ejecución, salvo que se definan GRIFO_SEMILLA_CLAVE_OPERADORES y GRIFO_SEMILLA_PINES
(4 PIN separados por comas); se muestran al final y se guardan en el archivo --salida (permiso 600,
fuera del repositorio).

Uso:
  python3 datos/semillas/banco_de_pruebas.py --api http://localhost:8081 --usuario admin
  python3 datos/semillas/banco_de_pruebas.py --api http://127.0.0.1:8088 --usuario <administrador> --ventas 6
"""
import argparse
import getpass
import json
import os
import random
import re
import secrets
import sys
import time
import urllib.error
import urllib.request
import uuid
from datetime import date, datetime, timedelta
from zoneinfo import ZoneInfo
from decimal import Decimal
from pathlib import Path

CENTIMO = Decimal("0.01")

# Clave del catálogo de combustibles (docs/v2/backend.md, 4.18) y precio inicial. El código, el nombre,
# la unidad y la letra de ramal los pone la API desde el catálogo.
PRODUCTOS = [
    ("GLP", Decimal("7.00")),
    ("GASOHOL_REGULAR", Decimal("20.90")),
    ("GASOHOL_PREMIUM", Decimal("24.00")),
    ("GNV", Decimal("2.00")),
]
RAMALES_POR_TANQUE = 2
CAPACIDAD = {"GAL": Decimal("10000"), "M3": Decimal("1000")}

# DNI de 8 dígitos que empiezan en 7199: fáciles de reconocer como datos de prueba.
PERSONAL = [  # dni, nombres, apellidos, usuario, ¿con PIN?
    ("71990001", "Rosa", "Quispe Mamani", "rosa.quispe", True),
    ("71990002", "Luis", "Pari Condori", "luis.pari", True),
    ("71990003", "Carmen", "Flores Ríos", "carmen.flores", True),
    ("71990004", "Jorge", "Huamán Soto", "jorge.huaman", True),
    ("71990005", "Ana", "Torres Vega", "ana.torres", False),
]
CLIENTES = [  # RUC ficticio con dígito verificador válido, razón social, límite de crédito
    ("20601234565", "Transportes Andinos de Prueba S.A.C.", Decimal("5000.00")),
    ("20607654329", "Agrícola del Sur de Prueba E.I.R.L.", Decimal("2500.00")),
]
TERMINAL = 12  # número de la terminal de pruebas; su isla es la I-06
LIMA = ZoneInfo("America/Lima")


def hoy_en_lima() -> date:
    """La fecha de la estación, aunque el equipo que corre el cargador esté en otra zona horaria."""
    return datetime.now(LIMA).date()


class ErrorApi(Exception):
    def __init__(self, estado: int, detalle: str):
        super().__init__(f"{estado}: {detalle}")
        self.estado = estado
        self.detalle = detalle


def a_json(cuerpo) -> bytes:
    """Los Decimal salen como números exactos (7.00), no como texto ni como float."""
    texto = json.dumps(cuerpo, default=lambda v: f"@@{v}@@" if isinstance(v, Decimal) else str(v))
    return re.sub(r'"@@(-?[0-9.E+-]+)@@"', r"\1", texto).encode()


class Api:
    def __init__(self, base: str):
        self.base = base.rstrip("/")

    def llamar(self, metodo: str, ruta: str, cuerpo=None, token: str | None = None):
        for intento in range(5):
            peticion = urllib.request.Request(f"{self.base}{ruta}", method=metodo,
                                              data=a_json(cuerpo) if cuerpo is not None else None)
            peticion.add_header("Content-Type", "application/json")
            peticion.add_header("Accept", "application/json")
            if token:
                peticion.add_header("Authorization", f"Bearer {token}")
            try:
                with urllib.request.urlopen(peticion, timeout=30) as respuesta:
                    datos = respuesta.read()
                    return json.loads(datos, parse_float=Decimal) if datos else None
            except urllib.error.HTTPError as error:
                if error.code == 429 and intento < 4:  # límite de nginx: espera y reintenta
                    time.sleep(2 * (intento + 1))
                    continue
                try:
                    problema = json.loads(error.read() or b"{}")
                except ValueError:
                    problema = {}
                raise ErrorApi(error.code, problema.get("detail") or problema.get("title") or error.reason) from None
            finally:
                time.sleep(0.05)  # sin ráfagas: el despliegue limita peticiones por segundo

    def login(self, usuario: str, clave: str) -> dict:
        return self.llamar("POST", "/api/v1/auth/login", {"username": usuario, "password": clave})


class Banco:
    def __init__(self, api: Api, admin: str, args):
        self.api = api
        self.admin = admin
        self.args = args
        self.azar = random.Random(args.semilla)
        self.resumen: list[str] = []

    def get(self, ruta, token=None):
        return self.api.llamar("GET", ruta, token=token or self.admin)

    def post(self, ruta, cuerpo=None, token=None):
        return self.api.llamar("POST", ruta, cuerpo, token=token or self.admin)

    def put(self, ruta, cuerpo, token=None):
        return self.api.llamar("PUT", ruta, cuerpo, token=token or self.admin)

    def anotar(self, texto: str) -> None:
        print(f"  · {texto}")
        self.resumen.append(texto)

    # ---------- catálogo ----------

    def estacion(self) -> dict:
        estaciones = self.get("/api/v1/estaciones")
        if not estaciones:
            sys.exit("La API no tiene estaciones: la migración V2 crea la principal (E01).")
        return next((e for e in estaciones if e["codigo"] == self.args.estacion), estaciones[0])

    def catalogo(self, estacion_id: int) -> dict:
        """Devuelve {código de producto: tanque}, creando productos, tanques y stock que falten."""
        productos = {p["combustible"]: p for p in self.get("/api/v1/productos") if p.get("combustible")}
        tanques = [t for t in self.get(f"/api/v1/tanques?estacionId={estacion_id}") if t["activo"]]
        por_producto = {}
        for clave, precio in PRODUCTOS:
            producto = productos.get(clave)
            if producto is None:
                producto = self.post("/api/v1/productos", {"tipo": "COMBUSTIBLE", "combustible": clave,
                                                           "precio": precio})
                self.anotar(f"Combustible {producto['codigo']} {producto['nombre']} ({clave}) habilitado")
            codigo, nombre = producto["codigo"], producto["nombre"]
            tanque = next((t for t in tanques if t["productoId"] == producto["id"]), None)
            if tanque is None:
                capacidad = CAPACIDAD[producto["unidad"]]
                tanque = self.post("/api/v1/tanques", {
                    "estacionId": estacion_id, "codigo": f"T{codigo}", "productoId": producto["id"],
                    "capacidadGal": capacidad, "nivelMinimoGal": capacidad * Decimal("0.15"),
                    "nivelCriticoGal": capacidad * Decimal("0.05"), "ramales": RAMALES_POR_TANQUE})
                self.post("/api/v1/recepciones", {"tanqueId": tanque["id"], "guiaRemision": f"PR-{codigo}-0001",
                                                  "volumenGal": capacidad * Decimal("0.8")})
                self.anotar(f"Tanque {tanque['codigo']} de {nombre} creado y llenado al 80 %")
            por_producto[codigo] = tanque
        return por_producto

    def mangueras(self, estacion_id: int, tanques: dict, isla_codigo: str) -> dict:
        """Devuelve {código de producto: id de manguera activa} de la isla, agregando las que falten."""
        def activas():
            resultado = {}
            for isla in self.get(f"/api/v1/islas?estacionId={estacion_id}"):
                if isla["codigo"] != isla_codigo:
                    continue
                for s in isla["surtidores"] if isla["activo"] else []:
                    for m in s["mangueras"] if s["activo"] else []:
                        if m["activo"]:
                            resultado.setdefault(m["productoCodigo"], m["id"])
            return resultado

        actuales = activas()
        faltan = [c for c in tanques if c not in actuales]
        if faltan:
            isla = next(i for i in self.get(f"/api/v1/islas?estacionId={estacion_id}") if i["codigo"] == isla_codigo)
            for codigo in faltan:
                # El primer surtidor activo con lugar (S1 nace con la isla); si todos tienen sus 6, otro.
                surtidor = next((s for s in isla["surtidores"] if s["activo"] and len(s["mangueras"]) < 6), None)
                if surtidor is None:
                    isla = self.post(f"/api/v1/islas/{isla['id']}/surtidores")
                    surtidor = isla["surtidores"][-1]
                ramal = self.ramal_libre(estacion_id, tanques[codigo])
                isla = self.post(f"/api/v1/islas/{isla['id']}/surtidores/{surtidor['id']}/mangueras",
                                 {"ramalId": ramal["id"]})
                self.anotar(f"Manguera de {codigo} agregada en la isla {isla_codigo}, surtidor {surtidor['codigo']}, "
                            f"ramal {ramal['codigo']}")
            actuales = activas()
        return actuales

    def ramal_libre(self, estacion_id: int, tanque: dict) -> dict:
        """Un ramal libre del tanque; si no tiene, le agrega uno (la cantidad de ramales solo sube)."""
        def libres():
            return [r for r in self.get(f"/api/v1/ramales?estacionId={estacion_id}&soloLibres=true")
                    if r["tanqueId"] == tanque["id"]]
        encontrados = libres()
        if not encontrados:
            actual = self.get(f"/api/v1/tanques/{tanque['id']}")
            activos = sum(1 for r in actual.get("ramales", []) if r["activo"])
            self.put(f"/api/v1/tanques/{tanque['id']}", {
                "nivelMinimoGal": actual["nivelMinimoGal"], "nivelCriticoGal": actual["nivelCriticoGal"],
                "activo": True, "ramales": activos + 1})
            encontrados = libres()
        return encontrados[0]

    # ---------- personas ----------

    def personal(self, clave: str, pines: list[str]) -> list[dict]:
        trabajadores = {t["dni"]: t for t in self.get("/api/v1/trabajadores")}
        usuarios = {u["username"]: u for u in self.get("/api/v1/usuarios")}
        operadores, pin = [], iter(pines)
        for dni, nombres, apellidos, usuario, con_pin in PERSONAL:
            trabajador = trabajadores.get(dni) or self.post("/api/v1/trabajadores", {
                "dni": dni, "nombres": nombres, "apellidos": apellidos, "fechaIngreso": "2026-10-01"})
            cuenta = usuarios.get(usuario)
            if cuenta is None:
                cuenta = self.post("/api/v1/usuarios", {"username": usuario, "password": clave, "rol": "OPERADOR",
                                                        "trabajadorId": trabajador["id"]})
            else:
                self.post(f"/api/v1/usuarios/{cuenta['id']}/clave", {"password": clave})
            dato = {"id": cuenta["id"], "usuario": usuario, "nombre": f"{nombres} {apellidos}", "pin": None}
            if con_pin:
                dato["pin"] = next(pin)
                self.post(f"/api/v1/usuarios/{cuenta['id']}/pin", {"pin": dato["pin"]})
            operadores.append(dato)
        self.anotar(f"{len(operadores)} operadores listos ({sum(1 for o in operadores if o['pin'])} con PIN)")
        return operadores

    def clientes(self) -> list[dict]:
        resultado = []
        for ruc, razon, limite in CLIENTES:
            existente = next((c for c in self.get(f"/api/v1/clientes?q={ruc}") if c["ruc"] == ruc), None)
            resultado.append(existente or self.post("/api/v1/clientes", {
                "ruc": ruc, "razonSocial": razon, "direccion": "Av. de Prueba 123, Lima", "limiteCredito": limite}))
        self.anotar(f"{len(resultado)} clientes de crédito listos")
        return resultado

    def terminal(self, estacion_id: int) -> tuple[str, str]:
        """
        Activa la terminal de pruebas como lo haría un equipo (V14): pide la activación, el
        administrador la aprueba asignándole la terminal y el equipo canjea el código. Devuelve la
        credencial nueva y el código de su isla.
        """
        terminal = next(t for t in self.get(f"/api/v1/terminales?estacionId={estacion_id}")
                        if t.get("numero") == TERMINAL)
        solicitud = self.api.llamar("POST", "/api/v1/activacion/solicitudes", {"referencia": "Banco de datos de prueba"})
        codigo = self.post(f"/api/v1/terminales/activaciones/{solicitud['solicitudId']}/aprobar",
                           {"terminalId": terminal["id"]})["codigo"]
        activacion = self.api.llamar("POST", "/api/v1/activacion/canje", {
            "solicitudId": solicitud["solicitudId"], "secreto": solicitud["secreto"], "codigo": codigo})
        self.anotar(f"Terminal {terminal['codigo']} ({terminal['islaCodigo']}) activada: el equipo anterior deja de servir")
        return activacion["credencial"], terminal["islaCodigo"]

    # ---------- ingreso a terminal (4.2) ----------

    def programar(self, operadores: list[dict]) -> None:
        """Turnos rotando, con un descanso por semana, desde hoy hasta el domingo de la semana siguiente."""
        trabajadores = {u["id"]: u.get("trabajadorId") for u in self.get("/api/v1/usuarios")}
        hoy = hoy_en_lima()
        fin = hoy - timedelta(days=hoy.weekday()) + timedelta(days=13)
        asignados = 0
        for i, operador in enumerate(operadores):
            trabajador = trabajadores.get(operador["id"])
            dia = hoy
            while dia <= fin:
                turno = None if dia.weekday() == i % 7 else (i + dia.toordinal()) % 3 + 1
                try:
                    self.put("/api/v1/programacion", {"trabajadorId": trabajador, "fecha": dia.isoformat(),
                                                      "turnoId": turno})
                    asignados += 1
                except ErrorApi as error:
                    if error.estado != 422:  # día ya trabajado: se deja como está
                        raise
                dia += timedelta(days=1)
        self.anotar(f"Programación hasta el {fin:%d/%m}: {asignados} días asignados")

    def liberar(self, operador: dict) -> None:
        """«Sacar al operador»: cierra las sesiones abiertas de su cuenta (hoy o ayer)."""
        for dia in (hoy_en_lima(), hoy_en_lima() - timedelta(days=1)):
            for sesion in self.get(f"/api/v1/terminales/sesiones?fecha={dia.isoformat()}&usuarioId={operador['id']}"):
                if sesion.get("fin") is None:
                    self.post(f"/api/v1/terminales/sesiones/{sesion['id']}/cerrar")
                    self.anotar(f"Se liberó la sesión abierta de {operador['nombre']}")

    def ingresar(self, operador: dict, credencial: str, resolver: str) -> str | None:
        """Entra con PIN; si queda pendiente, el administrador lo resuelve. Devuelve el token de trabajo."""
        cuerpo = {"terminal": credencial, "usuarioId": operador["id"], "pin": operador["pin"]}
        try:
            respuesta = self.api.llamar("POST", "/api/v1/auth/login-pin", cuerpo)
        except ErrorApi as error:
            if error.estado != 403 or "sesión abierta" not in str(error):
                raise
            self.liberar(operador)
            respuesta = self.api.llamar("POST", "/api/v1/auth/login-pin", cuerpo)
        token, sesion = respuesta["token"], respuesta["terminal"]
        if sesion.get("estado") != "PENDIENTE":
            return token
        if resolver == "pendiente":
            self.anotar(f"Solicitud de {operador['nombre']} queda PENDIENTE")
            return None
        if resolver == "rechazar":
            self.post(f"/api/v1/terminales/sesiones/{sesion['sesionId']}/rechazar",
                      {"motivo": "Prueba: hoy no tiene turno asignado"})
            self.anotar(f"Ingreso de {operador['nombre']} rechazado con motivo")
            return None
        self.post(f"/api/v1/terminales/sesiones/{sesion['sesionId']}/aprobar")
        return self.api.llamar("POST", "/api/v1/auth/renovar", token=token)["token"]

    # ---------- ventas ----------

    def cotizar(self, token: str, item: dict) -> Decimal:
        """Lo que la API cobraría por ese despacho ahora, con el precio de la sede de la terminal."""
        return self.post("/api/v1/ventas/cotizacion", {"items": [item]}, token)["total"]

    def con_precio(self, token: str, mangueras: dict) -> dict:
        """
        Las mangueras cuyo combustible ya se puede vender. Con ms-precios, un combustible recién habilitado
        recibe su precio unos segundos después, y el GNV solo cuando el dueño lo publica: se espera hasta
        30 s y lo que siga sin precio se deja fuera (y se avisa).
        """
        pendientes, listas = dict(mangueras), {}
        for _ in range(11):
            for producto, manguera in list(pendientes.items()):
                try:
                    self.cotizar(token, {"mangueraId": manguera, "importe": Decimal("20")})
                    listas[producto] = pendientes.pop(producto)
                except ErrorApi as error:
                    if error.estado != 422:
                        raise
            if not pendientes:
                break
            time.sleep(3)
        if pendientes:
            self.anotar("Sin precio todavía, no se venden: " + ", ".join(sorted(pendientes)))
        if not listas:
            sys.exit("Ningún combustible de la isla tiene precio: no se puede vender.")
        return listas

    def vender(self, token: str, mangueras: dict, clientes: list[dict], cantidad: int) -> Decimal:
        total = Decimal("0")
        mangueras = self.con_precio(token, mangueras)
        for i in range(cantidad):
            producto = self.azar.choice(sorted(mangueras))
            item = {"mangueraId": mangueras[producto]}
            if self.azar.random() < 0.6:
                item["importe"] = Decimal(self.azar.choice([20, 30, 50, 80, 100, 150]))
                importe = item["importe"]
            else:
                item["galones"] = Decimal(self.azar.choice(["2.500", "5.000", "8.250", "10.000"]))
                importe = self.cotizar(token, item)
            venta = {"uuid": str(uuid.uuid4()), "items": [item], "comprobante": "BOLETA", "confirmaParecida": True}
            caso = i % 6
            if caso == 4:  # factura a un cliente con RUC
                cliente = clientes[i % len(clientes)]
                venta.update(comprobante="FACTURA", cliente={"tipoDocumento": "RUC", "numero": cliente["ruc"]})
                medio = "TARJETA"
            elif caso == 5:  # crédito de un cliente registrado
                cliente = clientes[i % len(clientes)]
                venta.update(comprobante="FACTURA", clienteCreditoId=cliente["id"])
                medio = "CREDITO"
            else:
                medio = ["EFECTIVO", "EFECTIVO", "TARJETA", "BILLETERA"][caso]
            venta["pagos"] = [{"medio": medio, "monto": importe}]
            self.post("/api/v1/ventas", venta, token)
            total += importe
        return total

    def turno(self, operador: dict, credencial: str, mangueras: dict, clientes: list[dict], cerrar: str | None):
        token = self.ingresar(operador, credencial, "aprobar")
        try:
            self.post("/api/v1/cajas", {"montoInicial": Decimal("100.00")}, token)
        except ErrorApi as error:
            if error.estado != 409:  # ya tenía la caja abierta: sigue vendiendo en ella
                raise
        total = self.vender(token, mangueras, clientes, self.args.ventas)
        texto = f"{operador['nombre']}: {self.args.ventas} ventas por S/ {total.quantize(CENTIMO)}"
        if cerrar:
            esperado = self.get("/api/v1/cajas/actual", token)["efectivoEsperado"]
            caja = self.post("/api/v1/cajas/actual/entrega", {"efectivoDeclarado": esperado,
                                                              "observacion": "Entrega de prueba"}, token)
            contado = esperado - (Decimal("2.00") if cerrar == "faltante" else Decimal("0"))
            self.post(f"/api/v1/cajas/{caja['id']}/cierre", {"efectivoContado": contado,
                                                              "observacion": "Cierre de prueba"})
            texto += f"; caja cerrada ({'faltante S/ 2.00' if cerrar == 'faltante' else 'cuadrada'})"
            jornada = self.post("/api/v1/jornadas/actual/cierre", None, token)  # «Cerrar turno» (4.14)
            texto += f"; turno cerrado ({jornada['minutosTrabajados']} min)"
        else:
            texto += "; caja abierta"
            self.api.llamar("POST", "/api/v1/auth/salir", token=token)
        self.anotar(texto)


def pines_al_azar(cantidad: int) -> list[str]:
    def obvio(pin):
        pasos = {int(b) - int(a) for a, b in zip(pin, pin[1:])}
        return pasos <= {0} or pasos == {1} or pasos == {-1}
    pines = []
    while len(pines) < cantidad:
        pin = f"{secrets.randbelow(10000):04d}"
        if not obvio(pin) and pin not in pines:
            pines.append(pin)
    return pines


def main() -> int:
    parser = argparse.ArgumentParser(description="Carga el banco de datos de prueba por la API.")
    parser.add_argument("--api", default=os.getenv("GRIFO_SEMILLA_API", "http://localhost:8081"),
                        help="URL base: la API directa (localhost:8081) o el despliegue (127.0.0.1:8088)")
    parser.add_argument("--usuario", default=os.getenv("GRIFO_SEMILLA_ADMIN", "admin"), help="Administrador")
    parser.add_argument("--estacion", default="E01", help="Código de la estación (por defecto E01)")
    parser.add_argument("--ventas", type=int, default=8, help="Ventas por cada operador que vende (por defecto 8)")
    parser.add_argument("--semilla", type=int, default=2026, help="Semilla del azar de las ventas")
    parser.add_argument("--salida", default="credenciales-de-prueba.txt",
                        help="Archivo donde quedan los PIN y la contraseña generados (permiso 600)")
    args = parser.parse_args()

    clave_admin = os.getenv("GRIFO_SEMILLA_ADMIN_CLAVE") or getpass.getpass(f"Contraseña de {args.usuario}: ")
    clave_operadores = os.getenv("GRIFO_SEMILLA_CLAVE_OPERADORES") or f"Prueba-{secrets.token_hex(4)}"
    pines = [p.strip() for p in os.getenv("GRIFO_SEMILLA_PINES", "").split(",") if p.strip()] or pines_al_azar(4)
    if len(pines) != 4:
        sys.exit("GRIFO_SEMILLA_PINES debe tener 4 PIN separados por comas.")

    api = Api(args.api)
    try:
        sesion = api.login(args.usuario, clave_admin)
    except ErrorApi as error:
        sys.exit(f"No se pudo entrar como {args.usuario}: {error}")
    if sesion["usuario"]["rol"] != "ADMIN":
        sys.exit(f"{args.usuario} no es administrador.")

    banco = Banco(api, sesion["token"], args)
    print(f"Cargando el banco de datos de prueba en {args.api} …")
    try:
        estacion = banco.estacion()
        tanques = banco.catalogo(estacion["id"])
        credencial, isla = banco.terminal(estacion["id"])
        mangueras = banco.mangueras(estacion["id"], tanques, isla)
        operadores = banco.personal(clave_operadores, pines)
        clientes = banco.clientes()
        banco.programar(operadores)
        con_pin = [o for o in operadores if o["pin"]]
        if args.ventas > 0:
            for operador, cierre in zip(con_pin[:3], ["cuadrada", "faltante", None]):
                banco.turno(operador, credencial, mangueras, clientes, cierre)
        # Un ingreso rechazado y otro que queda esperando al administrador.
        banco.ingresar(con_pin[3], credencial, "rechazar")
        banco.ingresar(con_pin[3], credencial, "pendiente")
    except ErrorApi as error:
        sys.exit(f"La API rechazó un paso: {error}")

    lineas = ["Banco de datos de prueba: credenciales generadas (datos ficticios)", "",
              f"API: {args.api}", f"Contraseña de los operadores: {clave_operadores}", "",
              "Operador                 Usuario          PIN"]
    lineas += [f"{o['nombre']:<24} {o['usuario']:<16} {o['pin'] or '(sin PIN)'}" for o in operadores]
    salida = Path(args.salida)
    salida.write_text("\n".join(lineas) + "\n", encoding="utf-8")
    salida.chmod(0o600)
    print("\n" + "\n".join(lineas))
    print(f"\nGuardado en {salida.resolve()} (no lo subas al repositorio).")
    return 0


if __name__ == "__main__":
    sys.exit(main())
