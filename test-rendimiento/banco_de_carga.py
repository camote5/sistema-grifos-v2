#!/usr/bin/env python3
"""
Deja una sede lista para las pruebas de rendimiento (test-rendimiento/README.md), por su entrada (el gateway), como
lo haría su administrador:

  - Islas de carga: agrega islas hasta tener --operadores terminales LIBRES para la prueba. Nunca reactiva una
    terminal ya activada: las de los equipos reales de la sede no se tocan.
  - En cada isla de carga, una manguera de cada combustible de --combustibles (todas al mismo tanque: es lo que
    hace falta para forzar ventas simultáneas sobre un mismo tanque).
  - Operadores de carga «carga.NN», con trabajador, PIN y turno programado.
  - Clientes con crédito y vehículos: los del banco de la celda (datos/semillas/banco_de_celda.py).
  - Stock: una recepción por tanque para dejarlo al 90 % (el stock se audita contra recepciones − despachos).

No vende nada. Se puede repetir: no duplica lo que ya existe. Deja en --estado (permiso 600, fuera del repositorio)
las credenciales que usa el generador de carga: terminales, operadores con su PIN y mangueras.

  GRIFO_SEMILLA_ADMIN_CLAVE=… python3 banco_de_carga.py --api http://10.10.50.11:8088 --usuario <admin> \\
      --operadores 20 --estado .estado/e01.json
"""
import argparse
import getpass
import json
import os
import secrets
import sys
from decimal import Decimal
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "datos" / "semillas"))
from banco_de_celda import DIESEL, GLP, GNV, PREMIUM, REGULAR, TODOS, BancoDeCelda  # noqa: E402
from banco_de_pruebas import CAPACIDAD, Api, ErrorApi  # noqa: E402

MAXIMO_DE_ISLAS = 20          # el tope de una estación
NOMBRES = ["Ana", "Luis", "Rosa", "Juan", "Elena", "Pedro", "Carla", "Diego", "Lucía", "Mario",
           "Paola", "Hugo", "Sara", "Iván", "Nora", "Raúl", "Irma", "Omar", "Vera", "Saúl",
           "Olga", "Abel", "Inés", "Tito", "Ruth", "Gino", "Edith", "Noel", "Dina", "Ciro"]


class BancoDeCarga(BancoDeCelda):

    def terminales_de_carga(self, estacion: dict, cuantas: int) -> list[dict]:
        """
        Las terminales que usará la prueba: las que este banco activó antes (--estado) y siguen sirviendo, más las
        libres que haga falta activar. Si no alcanzan, agrega islas (cada una trae dos terminales).
        """
        propias = []
        for guardada in self.estado.get("terminales", []):
            try:
                self.api.llamar("POST", "/api/v1/auth/terminal/equipo", {"terminal": guardada["credencial"]})
                propias.append(guardada)
            except ErrorApi:
                pass   # la desvincularon: ya no cuenta
        while len(propias) < cuantas:
            todas = [t for t in self.get(f"/api/v1/terminales?estacionId={estacion['id']}") if t["activo"]]
            libre = next((t for t in sorted(todas, key=lambda t: -t["numero"]) if not t["activada"]), None)
            if libre is None:
                if len(self.islas(estacion)) >= MAXIMO_DE_ISLAS:
                    self.anotar(f"La sede llegó a {MAXIMO_DE_ISLAS} islas: quedan {len(propias)} terminales de carga")
                    break
                isla = self.post("/api/v1/islas", {"estacionId": estacion["id"]})
                self.anotar(f"Isla de carga {isla['codigo']} agregada con sus dos terminales")
                continue
            solicitud = self.api.llamar("POST", "/api/v1/activacion/solicitudes",
                                        {"referencia": f"Prueba de rendimiento, terminal {libre['numero']}"})
            codigo = self.post(f"/api/v1/terminales/activaciones/{solicitud['solicitudId']}/aprobar",
                               {"terminalId": libre["id"]})["codigo"]
            activacion = self.api.llamar("POST", "/api/v1/activacion/canje", {
                "solicitudId": solicitud["solicitudId"], "secreto": solicitud["secreto"], "codigo": codigo})
            propias.append({"id": libre["id"], "numero": libre["numero"], "islaId": libre["islaId"],
                            "isla": libre["islaCodigo"], "credencial": activacion["credencial"]})
            self.guardar(terminales=propias)
        self.anotar(f"{len(propias)} terminales de carga activadas")
        return propias[:cuantas]

    def equipar_isla_de_carga(self, estacion: dict, isla: dict, codigos: list[str], tanques: dict,
                              productos_por_codigo: dict) -> dict:
        """
        Como equipar(), pero un tanque admite 12 ramales como mucho: cuando el de un combustible se llena, las islas
        siguientes se conectan a un segundo tanque de ese combustible («…-C»), que se crea y se llena si falta.
        """
        mangueras = {}
        for codigo in codigos:
            try:
                mangueras.update(self.equipar(estacion, isla, [codigo], tanques))
            except ErrorApi as error:
                if error.estado != 400:
                    raise
                tanques[codigo] = self.tanque_de_carga(estacion, productos_por_codigo[codigo])
                isla = self.get(f"/api/v1/islas/{isla['id']}")
                mangueras.update(self.equipar(estacion, isla, [codigo], tanques))
            isla = self.get(f"/api/v1/islas/{isla['id']}")
        return mangueras

    def tanque_de_carga(self, estacion: dict, producto: dict) -> dict:
        codigo = f"T{producto['codigo']}-C"
        existente = next((t for t in self.get(f"/api/v1/tanques?estacionId={estacion['id']}")
                          if t["codigo"] == codigo), None)
        if existente:
            return existente
        capacidad = CAPACIDAD[producto["unidad"]]
        tanque = self.post("/api/v1/tanques", {
            "estacionId": estacion["id"], "codigo": codigo, "productoId": producto["id"], "capacidadGal": capacidad,
            "nivelMinimoGal": capacidad * Decimal("0.15"), "nivelCriticoGal": capacidad * Decimal("0.05"),
            "ramales": 12})
        self.anotar(f"Tanque de carga {codigo} de {producto['nombre']} creado (12 ramales)")
        return tanque

    def operadores_de_carga(self, sede: str, cuantos: int, clave: str) -> list[dict]:
        """Operadores «carga.NN» con PIN. El DNI sale de la sede y del número, para que no choquen entre sedes."""
        numero_de_sede = int("".join(c for c in sede if c.isdigit()) or 0)
        # Los apellidos no admiten números: el orden va en una letra (Carga A, Carga B…).
        personal = [(f"7{numero_de_sede:02d}{n:05d}", NOMBRES[(n - 1) % len(NOMBRES)],
                     "Carga " + chr(ord("A") + (n - 1) % 26) + ("" if n <= 26 else chr(ord("A") + (n - 27) % 26)),
                     f"carga.{n:02d}") for n in range(1, cuantos + 1)]
        operadores = self.operadores(personal, clave)
        self.programar(operadores)
        return operadores

    def llenar(self, estacion: dict, tanques: dict, sello: str) -> None:
        """Una recepción por tanque hasta el 90 % de su capacidad, según el stock que la sede calcula ahora."""
        todos = {t["id"]: t for t in self.get(f"/api/v1/tanques?estacionId={estacion['id']}") if t["activo"]}
        for actual in self.get(f"/api/v1/tanques/stock?estacionId={estacion['id']}"):
            tanque = todos.get(actual["tanqueId"])
            if tanque is None:
                continue
            falta = (Decimal(str(actual["capacidadGal"])) * Decimal("0.90") - Decimal(str(actual["stockGal"])))
            falta = falta.quantize(Decimal("1"))
            if falta > 0:
                self.post("/api/v1/recepciones", {"tanqueId": tanque["id"], "volumenGal": falta,
                                                  "guiaRemision": f"CARGA-{tanque['codigo']}-{sello}"})
                self.anotar(f"Tanque {tanque['codigo']}: recepción de {falta} para dejarlo al 90 %")

    def guardar(self, **cambios) -> None:
        self.estado.update(cambios)
        ruta = Path(self.args.estado)
        ruta.parent.mkdir(parents=True, exist_ok=True)
        ruta.write_text(json.dumps(self.estado, indent=2, default=str), encoding="utf-8")
        ruta.chmod(0o600)


def main() -> int:
    parser = argparse.ArgumentParser(description="Banco de datos para las pruebas de rendimiento de una sede.")
    parser.add_argument("--api", required=True, help="La entrada de la sede, p. ej. http://10.10.50.11:8088")
    parser.add_argument("--usuario", required=True, help="Administrador de la sede")
    parser.add_argument("--sede", default="")
    parser.add_argument("--operadores", type=int, default=20, help="Operadores (y terminales) de carga")
    parser.add_argument("--combustibles", default=f"{REGULAR},{PREMIUM},{DIESEL}",
                        help="Claves de los combustibles que tendrá cada isla de carga")
    parser.add_argument("--estado", required=True, help="Archivo de credenciales de carga (permiso 600)")
    parser.add_argument("--semilla", type=int, default=2611)
    args = parser.parse_args()

    clave_admin = os.getenv("GRIFO_SEMILLA_ADMIN_CLAVE") or getpass.getpass(f"Contraseña de {args.usuario}: ")
    api = Api(args.api)
    try:
        sesion = api.login(args.usuario, clave_admin)
    except ErrorApi as error:
        sys.exit(f"No se pudo entrar como {args.usuario}: {error}")
    if sesion["usuario"]["rol"] != "ADMIN":
        sys.exit(f"{args.usuario} no es administrador.")

    banco = BancoDeCarga(api, sesion["token"], args)
    print(f"Preparando la sede para las pruebas de rendimiento en {args.api} …")
    try:
        estacion = banco.sede()
        sede = estacion["codigo"]
        productos = banco.combustibles()
        tanques = banco.tanques(estacion, productos)
        clientes = banco.clientes_credito()
        claves = [c.strip() for c in args.combustibles.split(",") if c.strip() in TODOS]
        codigos = [productos[c]["codigo"] for c in claves]

        por_codigo = {p["codigo"]: p for p in productos.values()}
        terminales = banco.terminales_de_carga(estacion, args.operadores)
        islas = {i["id"]: i for i in banco.islas(estacion)}
        mangueras = {}
        for isla_id in sorted({t["islaId"] for t in terminales}):
            mangueras[str(isla_id)] = banco.equipar_isla_de_carga(estacion, islas[isla_id], codigos, tanques,
                                                                  por_codigo)
        operadores = banco.operadores_de_carga(sede, len(terminales), f"Carga-{secrets.token_hex(6)}")
        banco.llenar(estacion, tanques, secrets.token_hex(3))

        precios = {p["codigo"]: p for p in banco.get("/api/v1/productos") if p.get("combustible")}
        banco.guardar(sede=sede, estacionId=estacion["id"], api=args.api, terminales=terminales,
                      operadores=operadores, mangueras=mangueras,
                      productos={c: {"clave": precios[c].get("combustible"), "nombre": precios[c]["nombre"],
                                     "unidad": precios[c].get("unidad")} for c in codigos},
                      clientes=[{"id": c["id"], "ruc": c["ruc"]} for c in clientes])
    except ErrorApi as error:
        sys.exit(f"La API rechazó la carga ({error.estado}): {error}")

    print(f"\nListo: {sede} con {len(terminales)} terminales y {len(operadores)} operadores de carga, "
          f"{len(mangueras)} islas equipadas con {', '.join(codigos)}.")
    print(f"Credenciales de carga en {args.estado} (no se suben al repositorio).")
    return 0


if __name__ == "__main__":
    sys.exit(main())
