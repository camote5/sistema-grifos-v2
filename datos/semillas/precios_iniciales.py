#!/usr/bin/env python3
"""
Precios iniciales por ms-precios (docs/v2/backend.md 4.17). Con el token de un DUENO:
  1. le pide revisar la lista de Petroperú ya (calcula y publica lo aprobado),
  2. muestra los cálculos (con el motivo de los retenidos) y los precios vigentes de cada sede,
  3. con --publicar-gnv PRECIO, publica ese precio manual del GNV (código 004) en cada sede activa.

No guarda ninguna clave: la del dueño se pide al ejecutar (o GRIFO_SEMILLA_DUENO_CLAVE). Solo usa la biblioteca
estándar de Python.

Uso:
  python3 datos/semillas/precios_iniciales.py --api http://localhost:8081 --precios http://localhost:8082 --usuario <dueno>
  python3 datos/semillas/precios_iniciales.py --usuario <dueno> --publicar-gnv 2.10
"""
import argparse
import getpass
import json
import os
import sys
import urllib.error
import urllib.request
from decimal import Decimal, InvalidOperation

GNV = "004"


class ErrorApi(Exception):
    def __init__(self, estado: int, detalle: str):
        super().__init__(f"{estado}: {detalle}")


def llamar(base: str, metodo: str, ruta: str, cuerpo=None, token: str | None = None):
    datos = json.dumps(cuerpo).encode() if cuerpo is not None else None
    peticion = urllib.request.Request(f"{base.rstrip('/')}{ruta}", method=metodo, data=datos)
    peticion.add_header("Content-Type", "application/json")
    peticion.add_header("Accept", "application/json")
    if token:
        peticion.add_header("Authorization", f"Bearer {token}")
    try:
        with urllib.request.urlopen(peticion, timeout=60) as respuesta:
            texto = respuesta.read().decode()
            return json.loads(texto) if texto else None
    except urllib.error.HTTPError as e:
        try:
            detalle = json.loads(e.read().decode()).get("detail", e.reason)
        except (ValueError, AttributeError):
            detalle = e.reason
        raise ErrorApi(e.code, str(detalle)) from None
    except urllib.error.URLError as e:
        raise ErrorApi(0, f"no se pudo conectar con {base}: {e.reason}") from None


def precio_valido(texto: str) -> Decimal:
    try:
        valor = Decimal(texto)
    except InvalidOperation:
        raise argparse.ArgumentTypeError(f"«{texto}» no es un precio") from None
    if valor <= 0 or valor > 100:
        raise argparse.ArgumentTypeError("el precio debe ser mayor que 0 y menor o igual que 100")
    return valor.quantize(Decimal("0.01"))


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--api", default="http://localhost:8081", help="URL de la API (para iniciar sesión)")
    ap.add_argument("--precios", default="http://localhost:8082", help="URL de ms-precios")
    ap.add_argument("--usuario", required=True, help="usuario con rol DUENO")
    ap.add_argument("--publicar-gnv", type=precio_valido, metavar="PRECIO",
                    help="publica este precio del GNV (004) en cada sede activa")
    args = ap.parse_args()

    clave = os.environ.get("GRIFO_SEMILLA_DUENO_CLAVE") or getpass.getpass(f"Clave de {args.usuario}: ")
    try:
        token = llamar(args.api, "POST", "/api/v1/auth/login", {"username": args.usuario, "password": clave})["token"]

        revision = llamar(args.precios, "POST", "/api/v1/fuentes/petroperu/revisar", token=token)
        print(f"Revisión de la lista de Petroperú: {revision['revision']} "
              f"({revision['preciosPublicados']} precios publicados)")
        fuentes = llamar(args.precios, "GET", "/api/v1/fuentes", token=token)
        lista = fuentes.get("ultimaLista")
        if lista:
            print(f"Última lista: {lista['numero']} ({lista['estado']}), vigente desde {lista['vigenteDesde']}")
        else:
            print("Todavía no se leyó ninguna lista.")

        sedes = [s for s in llamar(args.precios, "GET", "/api/v1/sedes", token=token) if s["activa"]]
        if args.publicar_gnv is not None:
            for sede in sedes:
                p = llamar(args.precios, "POST", "/api/v1/precios/manual", token=token,
                           cuerpo={"sede": sede["codigo"], "producto": GNV, "precio": float(args.publicar_gnv)})
                print(f"GNV {p['precio']} publicado en {sede['codigo']} (versión {p['version']})")

        retenidos = llamar(args.precios, "GET", "/api/v1/calculos?resultado=RETENIDO", token=token)
        for c in retenidos:
            print(f"RETENIDO {c['sede']} {c['producto']}: {c['motivo']}")
        for sede in sedes:
            vigentes = llamar(args.precios, "GET", f"/api/v1/precios/vigentes?sede={sede['codigo']}", token=token)
            print(f"\nPrecios vigentes de {sede['codigo']} ({sede['nombre']}, planta {sede['planta']}):")
            for p in vigentes["precios"]:
                print(f"  {p['producto']}  S/ {Decimal(str(p['precio'])):.2f}  versión {p['version']}  {p['origen']}")
    except ErrorApi as e:
        print(f"Error: {e}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
