#!/usr/bin/env python3
"""
Banco de datos de UNA CELDA (una sede con su propia API y su propia base, docs/v2/backend.md 4.19). Amplía el
banco de pruebas (banco_de_pruebas.py) con la operación normal de la sede. Todo pasa por la API y solo usa la
biblioteca estándar de Python.

La ÚLTIMA isla de la sede queda para pruebas: tiene una manguera de cada combustible y su última terminal activada
(la 12 de banco_de_pruebas.py), pero el personal de este banco no la programa ni vende en ella. Las sedes de
SIN_ISLA_DE_PRUEBAS (E03) no la tienen: no corren banco_de_pruebas.py, todas sus islas son del plan y el banco
deja activas solo las islas del plan (quita las demás, de la última a la primera; si ya no se pueden quitar, las
desactiva).

Qué agrega (y qué reutiliza si ya existe, buscando por clave, DNI, usuario, RUC o placa):
  - Diésel B5 S-50 (clave DIESEL_B5_S50) además de los cuatro combustibles del banco de pruebas.
  - Un tanque por combustible, lleno al 80 % y con su medición inicial.
  - En cada isla normal, las mangueras del plan de la sede (ISLAS), en un ramal libre de su tanque.
  - El personal de la sede (PERSONAL), todos con PIN, programado de hoy al domingo de la semana siguiente.
  - 10 clientes de crédito con sus vehículos (placa, tope por carga y por día); uno sin vehículos.
  - En cada isla normal se activa la primera terminal LIBRE. Una terminal ya activada no se toca (expulsaría al
    equipo que la usa): si la isla no tiene una libre, queda sin ventas. Las credenciales de las que activa se
    guardan en --estado (permiso 600) y al volver a correrlo se reutilizan.
  - Ventas: los operadores se reparten entre las islas con terminal. El primero de cada isla entrega y cierra caja y
    turno (en una isla, con faltante); el siguiente deja su caja abierta. Boletas, facturas, tarjeta, billetera y
    crédito con placa y kilometraje. Solo se venden combustibles que ya tienen precio en la sede.

El plan de islas y el personal salen de --sede (por defecto, el código de la única estación de la celda). Una sede
sin plan propio usa el de E01 y el personal de E01.

Las ventas quedan con la fecha y hora de la carga (la API no admite fechas pasadas).

Credenciales: ninguna en este archivo. La clave del administrador se pide al ejecutar (o GRIFO_SEMILLA_ADMIN_CLAVE).
La contraseña y los PIN de los operadores se generan al azar (salvo GRIFO_SEMILLA_CLAVE_OPERADORES) y quedan en
--salida (permiso 600, fuera del repositorio).

Uso (después de banco_de_pruebas.py --estacion <sede>, que crea el catálogo base y la isla de pruebas):
  python3 datos/semillas/banco_de_celda.py --api http://localhost:8081 --usuario admin
  python3 datos/semillas/banco_de_celda.py --api http://127.0.0.1:8089 --usuario <administrador> --ventas 5
"""
import argparse
import getpass
import json
import os
import secrets
import sys
import uuid
from decimal import Decimal
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from banco_de_pruebas import (CAPACIDAD, PRODUCTOS, RAMALES_POR_TANQUE, Api, Banco,  # noqa: E402
                              ErrorApi, pines_al_azar)

GLP, REGULAR, PREMIUM, GNV, DIESEL = "GLP", "GASOHOL_REGULAR", "GASOHOL_PREMIUM", "GNV", "DIESEL_B5_S50"
TODOS = [GLP, REGULAR, PREMIUM, GNV, DIESEL]
PRECIO_DIESEL = Decimal("18.50")  # solo se guarda si la API no recibe precios de ms-precios

# Sedes sin isla de pruebas: todas sus islas son las de su plan (ISLAS) y no se corre banco_de_pruebas.py.
SIN_ISLA_DE_PRUEBAS = {"E03"}

# Combustibles de cada isla normal, por clave del catálogo (la última isla, la de pruebas, lleva todos).
ISLAS = {
    "E01": {1: [REGULAR, PREMIUM, DIESEL], 2: [REGULAR, PREMIUM, DIESEL], 3: [REGULAR, PREMIUM, DIESEL],
            4: [GLP, REGULAR], 5: [GLP, GNV]},
    "E02": {1: [REGULAR, PREMIUM, DIESEL], 2: [REGULAR, PREMIUM, DIESEL], 3: [GLP, GNV],
            4: [REGULAR, DIESEL], 5: [GLP, REGULAR]},
    "E03": {1: TODOS, 2: TODOS},
}
CAJA_CON_FALTANTE = {"E01": 4, "E02": 2}  # isla donde el primer cierre sale con S/ 2.00 de menos

PERSONAL = {  # sede: [(dni, nombres, apellidos, usuario)]
    "E01": [
        ("71990011", "Miguel Ángel", "Ramos Chávez", "miguel.ramos"),
        ("71990012", "Lucía", "Mendoza Paredes", "lucia.mendoza"),
        ("71990013", "Pedro", "Salazar Ccori", "pedro.salazar"),
        ("71990014", "Elena", "Vargas Huanca", "elena.vargas"),
        ("71990015", "Raúl", "Castillo Inga", "raul.castillo"),
        ("71990016", "Sofía", "Rojas Apaza", "sofia.rojas"),
        ("71990017", "Diego", "Ñahui Torres", "diego.nahui"),
        ("71990018", "Patricia", "León Quispe", "patricia.leon"),
    ],
    "E02": [
        ("71990021", "Julio", "Cárdenas Mayta", "julio.cardenas"),
        ("71990022", "Milagros", "Soto Yupanqui", "milagros.soto"),
        ("71990023", "Óscar", "Valdivia Ruiz", "oscar.valdivia"),
        ("71990024", "Karina", "Espinoza Laura", "karina.espinoza"),
        ("71990025", "Hugo", "Benites Llanos", "hugo.benites"),
        ("71990026", "Rocío", "Gutiérrez Pinto", "rocio.gutierrez"),
    ],
    "E03": [  # manuel.vega (operador de E03) ya existe: no se crea ni se toca
        ("71990031", "Walter", "Huamán Cusi", "walter.huaman"),
        ("71990032", "Yessenia", "Aliaga Tello", "yessenia.aliaga"),
        ("71990033", "Jorge", "Paucar Villanueva", "jorge.paucar"),
    ],
}

# Clientes de crédito por sede (una sede sin los suyos usa los de E01): base del RUC (10 dígitos; el verificador se
# calcula), límite y vehículos.
CLIENTES = {
    "E01": [
        ("2060300001", Decimal("8000.00"), [("AXK-512", "Camión Volvo FH 460"), ("AXK-513", "Camión Volvo FH 460")]),
        ("2060300002", Decimal("3500.00"), [("BRT-204", "Minivan Toyota Hiace")]),
        ("2060300003", Decimal("12000.00"), [("C7F-881", "Tracto Scania R450"), ("C7F-882", "Tracto Scania R450"),
                                             ("C7F-883", "Cisterna Hino 500")]),
        ("2060300004", Decimal("1500.00"), [("D2M-310", "Station wagon Toyota Corolla")]),
        ("2060300005", Decimal("6000.00"), [("EKL-745", "Bus Mercedes-Benz O500")]),
        ("2060300006", Decimal("2000.00"), [("F4P-118", "Camioneta Nissan Frontier")]),
        ("2060300007", Decimal("4500.00"), [("GHT-660", "Volquete Volvo FMX"), ("GHT-661", "Volquete Volvo FMX")]),
        ("2060300008", Decimal("1000.00"), []),
        ("2060300009", Decimal("9000.00"), [("J8R-020", "Furgón Isuzu NPR")]),
        ("2060300010", Decimal("2500.00"), [("K1W-907", "Auto GNV Hyundai Accent")]),
    ],
    "E03": [
        ("2060300031", Decimal("6000.00"), [(f"E3A-1{n:02d}", "Camión Volvo FH 460") for n in range(1, 11)]),
        ("2060300032", Decimal("4000.00"), [(f"E3B-2{n:02d}", "Minivan Toyota Hiace") for n in range(1, 11)]),
    ],
}


def ruc_valido(base: str) -> str:
    """Agrega el dígito verificador de SUNAT (módulo 11) a los 10 primeros dígitos."""
    suma = sum(int(d) * p for d, p in zip(base, [5, 4, 3, 2, 7, 6, 5, 4, 3, 2]))
    resto = 11 - suma % 11
    return base + str({10: 0, 11: 1}.get(resto, resto))


def normalizar_placa(placa: str) -> str:
    """La API guarda la placa sin guion ni espacios y en mayúsculas (AXK-512 → AXK512)."""
    return "".join(c for c in placa.upper() if c.isalnum())


class BancoDeCelda(Banco):
    def __init__(self, api, admin, args):
        super().__init__(api, admin, args)
        ruta = Path(args.estado)
        self.estado = json.loads(ruta.read_text(encoding="utf-8")) if ruta.exists() else {}

    # ---------- la sede y su catálogo ----------

    def sede(self) -> dict:
        """La estación de la celda: la única que hay, o la de --sede si la API tiene varias."""
        estaciones = self.get("/api/v1/estaciones")
        if self.args.sede:
            estacion = next((e for e in estaciones if e["codigo"] == self.args.sede.upper()), None)
            if estacion is None:
                sys.exit(f"La API no tiene la sede {self.args.sede}.")
            return estacion
        if len(estaciones) != 1:
            sys.exit("La API tiene varias estaciones: indica cuál con --sede.")
        return estaciones[0]

    def combustibles(self, habilitar_todos: bool = False) -> dict:
        """
        {clave: producto} de los cinco combustibles; habilita el Diésel si falta. Con habilitar_todos (una sede sin
        banco_de_pruebas.py) habilita también los cuatro que ese banco habilitaría.
        """
        productos = {p["combustible"]: p for p in self.get("/api/v1/productos") if p.get("combustible")}
        for clave, precio in [*PRODUCTOS, (DIESEL, PRECIO_DIESEL)]:
            if clave in productos or (clave != DIESEL and not habilitar_todos):
                continue
            productos[clave] = self.post("/api/v1/productos", {"tipo": "COMBUSTIBLE", "combustible": clave,
                                                               "precio": precio})
            self.anotar(f"Combustible {productos[clave]['codigo']} {productos[clave]['nombre']} habilitado")
        faltan = [c for c in TODOS if c not in productos]
        if faltan:
            sys.exit("Faltan combustibles (" + ", ".join(faltan) + "): corre antes banco_de_pruebas.py.")
        return productos

    def tanques(self, estacion: dict, productos: dict) -> dict:
        """{código de producto: tanque}; crea, llena al 80 % y mide los que falten."""
        tanques = [t for t in self.get(f"/api/v1/tanques?estacionId={estacion['id']}") if t["activo"]]
        resultado = {}
        for clave in TODOS:
            producto = productos[clave]
            tanque = next((t for t in tanques if t["productoId"] == producto["id"]), None)
            if tanque is None:
                capacidad = CAPACIDAD[producto["unidad"]]
                tanque = self.post("/api/v1/tanques", {
                    "estacionId": estacion["id"], "codigo": f"T{producto['codigo']}", "productoId": producto["id"],
                    "capacidadGal": capacidad, "nivelMinimoGal": capacidad * Decimal("0.15"),
                    "nivelCriticoGal": capacidad * Decimal("0.05"), "ramales": RAMALES_POR_TANQUE})
                volumen = capacidad * Decimal("0.8")
                self.post("/api/v1/recepciones", {"tanqueId": tanque["id"],
                                                  "guiaRemision": f"{estacion['codigo']}-{producto['codigo']}-0001",
                                                  "volumenGal": volumen})
                self.post("/api/v1/mediciones", {"tanqueId": tanque["id"], "volumenGal": volumen})
                self.anotar(f"Tanque {tanque['codigo']} de {producto['nombre']} creado, llenado al 80 % y medido")
            resultado[producto["codigo"]] = tanque
        return resultado

    def islas(self, estacion: dict) -> list[dict]:
        return sorted((i for i in self.get(f"/api/v1/islas?estacionId={estacion['id']}")
                       if i["activo"] and i.get("numero")), key=lambda i: i["numero"])

    def dejar_las_del_plan(self, estacion: dict, plan: dict) -> list[dict]:
        """
        Deja activas solo las islas del plan y devuelve esas. Las que sobran se quitan de la última a la primera (la
        API solo quita la última, con sus terminales, dentro de la hora de creada y si no tiene mangueras ni terminales
        activadas); si ya pasó la hora o dejó de ser la última, se desactivan. Las ya inactivas no se tocan.
        """
        for isla in reversed(self.islas(estacion)):
            if isla["numero"] in plan:
                break
            try:
                self.api.llamar("DELETE", f"/api/v1/islas/{isla['id']}", token=self.admin)
                self.anotar(f"Isla {isla['codigo']} quitada: el plan de {estacion['codigo']} no la tiene")
            except ErrorApi as error:
                if error.estado != 422 or not any(t in error.detalle for t in ("hace más de", "última isla")):
                    raise
                self.api.llamar("PUT", f"/api/v1/islas/{isla['id']}", {"nombre": isla["nombre"], "activo": False},
                                token=self.admin)
                self.anotar(f"Isla {isla['codigo']} desactivada: el plan de {estacion['codigo']} no la tiene")
        return self.islas(estacion)

    def equipar(self, estacion: dict, isla: dict, codigos: list[str], tanques: dict) -> dict:
        """Deja en la isla una manguera activa de cada combustible pedido. Devuelve {código: id de manguera}."""
        def activas(isla):
            resultado = {}
            for s in isla["surtidores"]:
                for m in (s["mangueras"] if s["activo"] else []):
                    if m["activo"]:
                        resultado.setdefault(m["productoCodigo"], m["id"])
            return resultado

        for codigo in codigos:
            if codigo in activas(isla):
                continue
            surtidor = next((s for s in isla["surtidores"] if s["activo"] and len(s["mangueras"]) < 6), None)
            if surtidor is None:
                isla = self.post(f"/api/v1/islas/{isla['id']}/surtidores")
                surtidor = isla["surtidores"][-1]
            ramal = self.ramal_libre(estacion["id"], tanques[codigo])
            isla = self.post(f"/api/v1/islas/{isla['id']}/surtidores/{surtidor['id']}/mangueras",
                             {"ramalId": ramal["id"]})
            self.anotar(f"{isla['codigo']}: manguera de {codigo} en {surtidor['codigo']}, ramal {ramal['codigo']}")
        return {c: m for c, m in activas(isla).items() if c in codigos}

    # ---------- terminales ----------

    def activar(self, estacion: dict, isla: dict, de_pruebas: bool = False) -> tuple[str, dict] | None:
        """
        La terminal con que este banco vende en la isla. Reutiliza la que activó en una carga anterior (--estado)
        si sigue sirviendo; si no, activa una LIBRE como lo haría un equipo (la primera; en la isla de pruebas, la
        última). Nunca reactiva una terminal ya activada. En la isla de pruebas, si ya hay una activada (la 12 de
        banco_de_pruebas.py), no activa otra.
        """
        clave = f"{estacion['codigo']}:{isla['codigo']}"
        guardada = self.estado.get(clave)
        if guardada:
            try:
                self.api.llamar("POST", "/api/v1/auth/terminal/equipo", {"terminal": guardada["credencial"]})
                return guardada["credencial"], guardada["terminal"]
            except ErrorApi:
                self.estado.pop(clave)  # la desvincularon o se activó otro equipo: se busca otra
        terminales = sorted((t for t in self.get(f"/api/v1/terminales?estacionId={estacion['id']}")
                             if t["islaId"] == isla["id"] and t["activo"]), key=lambda t: t["numero"],
                            reverse=de_pruebas)
        libre = next((t for t in terminales if not t["activada"]), None)
        if libre is None or (de_pruebas and any(t["activada"] for t in terminales)):
            return None
        solicitud = self.api.llamar("POST", "/api/v1/activacion/solicitudes",
                                    {"referencia": f"Banco de celda {estacion['codigo']} {isla['codigo']}"})
        codigo = self.post(f"/api/v1/terminales/activaciones/{solicitud['solicitudId']}/aprobar",
                           {"terminalId": libre["id"]})["codigo"]
        activacion = self.api.llamar("POST", "/api/v1/activacion/canje", {
            "solicitudId": solicitud["solicitudId"], "secreto": solicitud["secreto"], "codigo": codigo})
        self.anotar(f"Terminal {libre['numero']} ({isla['codigo']}) activada")
        self.estado[clave] = {"credencial": activacion["credencial"],
                              "terminal": {"id": libre["id"], "numero": libre["numero"]}}
        ruta = Path(self.args.estado)
        ruta.write_text(json.dumps(self.estado, indent=2), encoding="utf-8")
        ruta.chmod(0o600)
        return activacion["credencial"], libre

    # ---------- personas ----------

    def operadores(self, personal: list[tuple], clave: str) -> list[dict]:
        trabajadores = {t["dni"]: t for t in self.get("/api/v1/trabajadores")}
        usuarios = {u["username"]: u for u in self.get("/api/v1/usuarios")}
        resultado = []
        for (dni, nombres, apellidos, usuario), pin in zip(personal, pines_al_azar(len(personal))):
            trabajador = trabajadores.get(dni) or self.post("/api/v1/trabajadores", {
                "dni": dni, "nombres": nombres, "apellidos": apellidos, "telefono": f"9{dni[1:]}",
                "fechaIngreso": "2026-09-01"})
            cuenta = usuarios.get(usuario)
            if cuenta is None:
                cuenta = self.post("/api/v1/usuarios", {"username": usuario, "password": clave, "rol": "OPERADOR",
                                                        "trabajadorId": trabajador["id"]})
            else:
                self.post(f"/api/v1/usuarios/{cuenta['id']}/clave", {"password": clave})
            self.post(f"/api/v1/usuarios/{cuenta['id']}/pin", {"pin": pin})
            resultado.append({"id": cuenta["id"], "usuario": usuario, "nombre": f"{nombres} {apellidos}", "pin": pin})
        self.anotar(f"{len(resultado)} operadores con PIN")
        return resultado

    def clientes_credito(self, sede: str) -> list[dict]:
        resultado = []
        for base, limite, vehiculos in CLIENTES.get(sede, CLIENTES["E01"]):
            ruc = ruc_valido(base)
            cliente = next((c for c in self.get(f"/api/v1/clientes?q={ruc}") if c["ruc"] == ruc), None)
            if cliente is None:
                cliente = self.post("/api/v1/clientes", {
                    "ruc": ruc, "direccion": f"Jr. de Prueba {base[-3:]}, Lima", "telefono": f"01{base[-7:]}",
                    "limiteCredito": limite})
            unidades = self.get(f"/api/v1/clientes/{cliente['id']}/unidades")
            placas = {normalizar_placa(u["placa"]) for u in unidades}
            for placa, descripcion in vehiculos:
                if normalizar_placa(placa) not in placas:
                    unidades.append(self.post(f"/api/v1/clientes/{cliente['id']}/unidades", {
                        "placa": placa, "descripcion": descripcion, "topePorCarga": Decimal("600.00"),
                        "topePorDia": Decimal("1500.00")}))
            cliente["unidades"] = [u for u in unidades if u.get("activa", True)]
            resultado.append(cliente)
        self.anotar(f"{len(resultado)} clientes de crédito con "
                    f"{sum(len(c['unidades']) for c in resultado)} vehículos")
        return resultado

    # ---------- ventas ----------

    def vender(self, token: str, mangueras: dict, clientes: list[dict], cantidad: int) -> Decimal:
        """
        Como el banco de pruebas, pero el crédito va con la placa de una unidad del cliente y el kilometraje (la
        API lo exige). Si choca con un tope o con el disponible, la venta va como boleta al contado.
        """
        total = Decimal("0")
        mangueras = self.con_precio(token, mangueras)
        con_vehiculo = [c for c in clientes if c["unidades"]]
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
            caso = (i + self.azar.randrange(6)) % 6
            cliente = self.azar.choice(clientes)
            if caso == 4:
                venta.update(comprobante="FACTURA", cliente={"tipoDocumento": "RUC", "numero": cliente["ruc"]})
                medio = "TARJETA"
            elif caso == 5 and con_vehiculo:  # el crédito exige la placa de una unidad del cliente
                cliente = self.azar.choice(con_vehiculo)
                venta.update(comprobante="FACTURA", clienteCreditoId=cliente["id"],
                             unidadId=self.azar.choice(cliente["unidades"])["id"],
                             kilometraje=self.azar.randrange(20000, 400000))
                medio = "CREDITO"
            else:
                medio = ["EFECTIVO", "EFECTIVO", "TARJETA", "BILLETERA", "EFECTIVO", "EFECTIVO"][caso]
            venta["pagos"] = [{"medio": medio, "monto": importe}]
            try:
                self.post("/api/v1/ventas", venta, token)
            except ErrorApi as error:
                if medio != "CREDITO" or error.estado != 422:
                    raise
                # Tope de la unidad o línea sin disponible (al repetir la carga): va como boleta al contado.
                for campo in ("clienteCreditoId", "unidadId", "kilometraje"):
                    venta.pop(campo)
                venta.update(uuid=str(uuid.uuid4()), comprobante="BOLETA",
                             pagos=[{"medio": "EFECTIVO", "monto": importe}])
                self.post("/api/v1/ventas", venta, token)
            total += importe
        return total


def main() -> int:
    parser = argparse.ArgumentParser(description="Carga el banco de datos de una celda (una sede) por la API.")
    parser.add_argument("--api", default=os.getenv("GRIFO_SEMILLA_API", "http://localhost:8081"))
    parser.add_argument("--usuario", default=os.getenv("GRIFO_SEMILLA_ADMIN", "admin"), help="Administrador")
    parser.add_argument("--sede", default="", help="Código de la sede (por defecto, la única estación de la celda)")
    parser.add_argument("--ventas", type=int, default=5, help="Ventas por operador (por defecto 5)")
    parser.add_argument("--semilla", type=int, default=2611, help="Semilla del azar de las ventas")
    parser.add_argument("--salida", default="credenciales-banco-de-celda.txt",
                        help="Archivo con las claves y PIN generados (permiso 600)")
    parser.add_argument("--estado", default="estado-banco-de-celda.json",
                        help="Credenciales de las terminales que activó este banco, para reutilizarlas (permiso 600)")
    args = parser.parse_args()

    clave_admin = os.getenv("GRIFO_SEMILLA_ADMIN_CLAVE") or getpass.getpass(f"Contraseña de {args.usuario}: ")
    clave = os.getenv("GRIFO_SEMILLA_CLAVE_OPERADORES") or f"Prueba-{secrets.token_hex(4)}"

    api = Api(args.api)
    try:
        sesion = api.login(args.usuario, clave_admin)
    except ErrorApi as error:
        sys.exit(f"No se pudo entrar como {args.usuario}: {error}")
    if sesion["usuario"]["rol"] != "ADMIN":
        sys.exit(f"{args.usuario} no es administrador.")

    banco = BancoDeCelda(api, sesion["token"], args)
    print(f"Cargando el banco de datos de la celda en {args.api} …")
    try:
        estacion = banco.sede()
        sede = estacion["codigo"]
        plan = ISLAS.get(sede, ISLAS["E01"])
        productos = banco.combustibles(habilitar_todos=sede in SIN_ISLA_DE_PRUEBAS)
        codigo = {clave: productos[clave]["codigo"] for clave in TODOS}
        tanques = banco.tanques(estacion, productos)
        clientes = banco.clientes_credito(sede)
        if sede in SIN_ISLA_DE_PRUEBAS:
            normales, de_pruebas, prueba = banco.dejar_las_del_plan(estacion, plan), None, None
            if len(normales) != len(plan):
                sys.exit(f"{sede} necesita las {len(plan)} islas de su plan y tiene {len(normales)}.")
        else:
            islas = banco.islas(estacion)
            if len(islas) < 2:
                sys.exit(f"{sede} necesita al menos 2 islas (una normal y la de pruebas).")
            *normales, de_pruebas = islas
            banco.equipar(estacion, de_pruebas, list(codigo.values()), tanques)
            prueba = banco.activar(estacion, de_pruebas, de_pruebas=True)
        operadores = banco.operadores(PERSONAL.get(sede, PERSONAL["E01"]), clave)
        banco.programar(operadores)
        # Primero se equipan las islas normales y se busca su terminal; después los operadores se reparten por
        # turnos entre las que tienen una (así nadie queda en una isla donde no se vende).
        con_terminal = []
        for isla in normales:
            claves = plan.get(isla["numero"])
            if not claves:
                continue
            mangueras = banco.equipar(estacion, isla, [codigo[c] for c in claves], tanques)
            if args.ventas <= 0:
                continue
            activada = banco.activar(estacion, isla)
            if activada is None:
                banco.anotar(f"{isla['codigo']}: no tiene terminal libre (no se reactiva la de otro equipo); "
                             f"no se vende en ella")
            else:
                con_terminal.append((isla, mangueras, activada[0]))
        for k, (isla, mangueras, credencial) in enumerate(con_terminal):
            faltante = isla["numero"] == CAJA_CON_FALTANTE.get(sede, 4)
            for orden, operador in enumerate(operadores[k::len(con_terminal)]):
                cierre = ("faltante" if faltante else "cuadrada") if orden == 0 else None
                banco.turno(operador, credencial, mangueras, clientes, cierre)
    except ErrorApi as error:
        sys.exit(f"La API rechazó un paso: {error}")

    lineas = [f"Banco de datos de la celda {sede}: credenciales generadas (datos ficticios)", "", f"API: {args.api}",
              f"Contraseña de los operadores: {clave}", "",
              (f"Isla de pruebas: {de_pruebas['codigo']}"
               + (f", terminal {prueba[1]['numero']}" if prueba else " (su terminal de pruebas ya estaba activada)")
               if de_pruebas else f"{sede} no tiene isla de pruebas"),
              "", "Operador                  Usuario            PIN"]
    lineas += [f"{o['nombre']:<25} {o['usuario']:<18} {o['pin']}" for o in operadores]
    salida = Path(args.salida)
    salida.write_text("\n".join(lineas) + "\n", encoding="utf-8")
    salida.chmod(0o600)
    print(f"\nCredenciales guardadas en {salida.resolve()} (no lo subas al repositorio).")
    return 0


if __name__ == "__main__":
    sys.exit(main())
