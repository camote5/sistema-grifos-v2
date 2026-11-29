#!/usr/bin/env python3
"""
Guion de escenarios contra el beta de SUNAT (ver LEEME.md). Provoca por la API de una sede de pruebas los casos
que el asistente debe avisar: envíos normales, ráfaga, RUC inexistente, venta duplicada y plazo vencido.

No activa terminales ni crea operadores: usa una terminal ya activada y un operador con PIN de lo que dejó
datos/semillas/banco_de_celda.py al cargar la sede (--estado y --credenciales). La clave del administrador se pide
al ejecutar o llega por GRIFO_SEMILLA_ADMIN_CLAVE. Ninguna credencial vive en este archivo. Solo usa la biblioteca
estándar de Python.

Escenarios:
  normales         1 factura, 2 boletas y la nota de crédito de una boleta, espaciadas (el beta limita el ritmo).
  rafaga           N ventas seguidas, sin espera: provoca que el beta no atienda (SUNAT_NO_ATIENDE).
  ruc-inexistente  una factura a un RUC con dígito verificador válido pero que no existe.
  duplicada        dos ventas iguales en la misma caja; la segunda se confirma; el cierre sale con faltante.
  plazo-vencido    NO ejecuta nada: imprime el SQL que retrasa 8 días los comprobantes en cola.

Uso:
  python3 qa/sunat-beta/escenarios.py --api http://127.0.0.1:8089 --usuario <admin> --escenario normales \\
      --estado estado-banco-de-celda.json --credenciales credenciales-banco-de-celda.txt
"""
import argparse
import getpass
import json
import os
import random
import re
import sys
import time
import urllib.error
import urllib.request
import uuid
from decimal import Decimal
from pathlib import Path
from types import SimpleNamespace

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "datos" / "semillas"))
from banco_de_celda import ruc_valido  # noqa: E402
from banco_de_pruebas import Api, Banco, ErrorApi, a_json  # noqa: E402

CENTIMO = Decimal("0.01")
ESPERA_ENTRE_VENTAS = 4  # el beta responde 401 a envíos con menos de ~3 s de separación
ESPERA_MAXIMA = 90       # segundos que se espera a que los comprobantes salgan de la cola
EN_COLA = ("PENDIENTE", "ENVIADO")
RUC_FACTURA = ruc_valido("2060300001")      # el primer cliente de crédito de banco_de_celda.py
RUC_INEXISTENTE = ruc_valido("2099999999")  # verificador válido; no debería existir en SUNAT

SQL_PLAZO_VENCIDO = """\
-- SOLO PARA UNA SEDE DE PRUEBAS. Retrasa 8 días la emisión de los comprobantes en cola emitidos hoy, para que
-- GET /api/v1/comprobantes/envios los cuente como vencidos (plazo de factura 3 días, de boleta 7).
-- Hazlo con la API SIN PODER ENVIAR (sin red o sin certificado, LEEME.md): si pudiera enviar, los entregaría.
-- Pégalo en el psql de la base de la sede de pruebas (no en la de otra sede ni en producción).
BEGIN;
UPDATE comprobante
   SET fecha_emision = fecha_emision - interval '8 days'
 WHERE estado IN ('PENDIENTE', 'ENVIADO')
   AND (fecha_emision AT TIME ZONE 'America/Lima')::date = (now() AT TIME ZONE 'America/Lima')::date;
-- psql dice cuántas filas cambió (debe ser la cola de hoy). Si es correcto escribe COMMIT; si no, ROLLBACK;
-- Verifica: curl -s -H "Authorization: Bearer <token del admin>" <api>/api/v1/comprobantes/envios  (campo vencidos)
-- REVERSA (solo si hace falta; pegar UNA vez y despues de revisar): las filas ya no son "de hoy", se buscan por
-- haber quedado emitidas hace 8 dias. Pegar el UPDATE de ida dos veces las mueve 16 dias.
-- BEGIN;
-- UPDATE comprobante
--    SET fecha_emision = fecha_emision + interval '8 days'
--  WHERE estado IN ('PENDIENTE', 'ENVIADO')
--    AND (fecha_emision AT TIME ZONE 'America/Lima')::date = (now() AT TIME ZONE 'America/Lima')::date - 8;
-- Efecto en lo ya firmado: el XML guardado (comprobante_archivo) conserva la fecha original y es el que se
-- reenvía; solo cambia lo que ve la API y el aviso. Los que aún no se firmaron se firmarán con la fecha
-- retrasada (y SUNAT podría rechazarlos por fuera de plazo). Para el aviso basta con esta fecha: el cálculo de
-- vencidos usa solo comprobante.fecha_emision (proximo_intento y enviado_en no intervienen).
"""


def llamar_crudo(api: Api, metodo: str, ruta: str, cuerpo=None, token: str | None = None) -> tuple[int, dict]:
    """Como Api.llamar, pero devuelve (estado HTTP, cuerpo) también en los errores: hace falta ver el 409."""
    for intento in range(5):
        peticion = urllib.request.Request(f"{api.base}{ruta}", method=metodo,
                                          data=a_json(cuerpo) if cuerpo is not None else None)
        peticion.add_header("Content-Type", "application/json")
        peticion.add_header("Accept", "application/json")
        if token:
            peticion.add_header("Authorization", f"Bearer {token}")
        try:
            with urllib.request.urlopen(peticion, timeout=60) as respuesta:
                datos = respuesta.read()
                return respuesta.status, (json.loads(datos, parse_float=Decimal) if datos else {})
        except urllib.error.HTTPError as error:
            if error.code == 429 and intento < 4:
                time.sleep(2 * (intento + 1))
                continue
            try:
                return error.code, json.loads(error.read() or b"{}", parse_float=Decimal)
            except ValueError:
                return error.code, {}
    raise RuntimeError("demasiados 429")


def leer_credenciales(ruta: str) -> dict:
    """{usuario: PIN} del archivo que escribió banco_de_celda.py (líneas «Nombre  usuario  PIN»)."""
    pines = {}
    for linea in Path(ruta).read_text(encoding="utf-8").splitlines():
        partes = re.match(r"^\s*(.+?)\s+([a-z][a-z0-9._-]*)\s+(\d{4})\s*$", linea)
        if partes:
            pines[partes.group(2)] = partes.group(3)
    if not pines:
        sys.exit(f"No encontré operadores con PIN en {ruta}.")
    return pines


class Guion:
    def __init__(self, api: Api, admin: str, args):
        self.api, self.admin, self.args = api, admin, args
        self.banco = Banco(api, admin, SimpleNamespace(semilla=args.semilla, estacion=args.sede))
        self.azar = random.Random(args.semilla)
        self.usados: set[Decimal] = set()

    # ---------- preparación ----------

    def preparar(self) -> None:
        """Terminal activada (del --estado), operador con PIN (de --credenciales), su isla y sus mangueras."""
        estado = json.loads(Path(self.args.estado).read_text(encoding="utf-8"))
        claves = sorted(k for k in estado if k.startswith(self.args.sede.upper() + ":"))
        if self.args.isla:
            claves = [k for k in claves if k.endswith(":" + self.args.isla)]
        if not claves:
            sys.exit(f"{self.args.estado} no tiene una terminal activada de la sede {self.args.sede}"
                     + (f" en la isla {self.args.isla}" if self.args.isla else "") + ".")
        clave = claves[-1]  # la última isla con terminal activada en --estado
        self.credencial = estado[clave]["credencial"]
        pines = leer_credenciales(self.args.credenciales)
        usuario = self.args.operador or sorted(pines)[0]
        if usuario not in pines:
            sys.exit(f"{usuario} no está en {self.args.credenciales} (hay: {', '.join(sorted(pines))}).")
        cuentas = {u["username"]: u for u in self.banco.get("/api/v1/usuarios")}
        if usuario not in cuentas:
            sys.exit(f"La API no tiene el usuario {usuario}.")
        self.operador = {"id": cuentas[usuario]["id"], "usuario": usuario, "nombre": usuario, "pin": pines[usuario]}
        estacion = next(e for e in self.banco.get("/api/v1/estaciones") if e["codigo"] == self.args.sede.upper())
        self.estacion_id = estacion["id"]
        codigo_isla = clave.split(":", 1)[1]
        mangueras = {}
        for isla in self.banco.get(f"/api/v1/islas?estacionId={self.estacion_id}"):
            if isla["codigo"] == codigo_isla:
                for s in isla["surtidores"] if isla["activo"] else []:
                    for m in s["mangueras"] if s["activo"] else []:
                        if m["activo"]:
                            mangueras.setdefault(m["productoCodigo"], m["id"])
        if not mangueras:
            sys.exit(f"La isla {codigo_isla} no tiene mangueras activas.")
        print(f"Sede {self.args.sede.upper()}, isla {codigo_isla}, operador {usuario}")
        if self.banco.get(f"/api/v1/comprobantes/envios?estacionId={self.estacion_id}")["faltanDatosEmpresa"]:
            print("  AVISO: la sede no tiene los datos de la empresa (PUT /api/v1/empresa): nada se firma ni se "
                  "envía y todo queda en cola con FALTAN_DATOS_EMPRESA.")
        self.token = self.banco.ingresar(self.operador, self.credencial, "aprobar")
        if self.token is None:
            sys.exit("No se pudo ingresar a la terminal.")
        self.manguera = self.banco.con_precio(self.token, mangueras)
        self.manguera = next(iter(sorted(self.manguera.values())))

    def abrir_caja(self, monto: Decimal = Decimal("100.00")) -> bool:
        """Abre la caja del operador. True si es nueva; False si ya la tenía abierta (se sigue en ella)."""
        try:
            self.banco.post("/api/v1/cajas", {"montoInicial": monto}, self.token)
            return True
        except ErrorApi as error:
            if error.estado != 409:
                raise
            return False

    def salir(self) -> None:
        try:
            self.api.llamar("POST", "/api/v1/auth/salir", token=self.token)
        except ErrorApi:
            pass

    # ---------- ventas ----------

    def importe_nuevo(self, base: int) -> Decimal:
        """Un importe que no se repite en toda la corrida (así la API no ve ventas parecidas)."""
        while True:
            importe = Decimal(base) + Decimal(self.azar.randrange(1, 100)) / 100
            if importe not in self.usados:
                self.usados.add(importe)
                return importe.quantize(CENTIMO)

    def pedido(self, importe: Decimal, comprobante="BOLETA", ruc: str | None = None, confirma: bool | None = None,
               id_venta: str | None = None) -> dict:
        venta = {"uuid": id_venta or str(uuid.uuid4()), "items": [{"mangueraId": self.manguera, "importe": importe}],
                 "comprobante": comprobante, "pagos": [{"medio": "EFECTIVO", "monto": importe}]}
        if ruc:
            venta["cliente"] = {"tipoDocumento": "RUC", "numero": ruc}
        if confirma is not None:  # sin el campo, la API no pregunta por una venta parecida (cliente que no la conoce)
            venta["confirmaParecida"] = confirma
        return venta

    def vender(self, pedido: dict) -> tuple[int, dict]:
        return llamar_crudo(self.api, "POST", "/api/v1/ventas", pedido, self.token)

    def vender_ok(self, pedido: dict) -> dict:
        estado, cuerpo = self.vender(pedido)
        if estado >= 300:
            raise ErrorApi(estado, cuerpo.get("detail") or cuerpo.get("title") or str(cuerpo))
        return cuerpo

    # ---------- comprobantes ----------

    def comprobante(self, id_comprobante: int) -> dict:
        return self.banco.get(f"/api/v1/comprobantes/{id_comprobante}")

    def esperar(self, ids: list[int], maximo: int = ESPERA_MAXIMA) -> list[dict]:
        """Espera hasta `maximo` s a que salgan de la cola; devuelve el último estado de cada uno."""
        limite = time.monotonic() + maximo
        while True:
            actuales = [self.comprobante(i) for i in ids]
            if all(c["estado"] not in EN_COLA for c in actuales) or time.monotonic() >= limite:
                return actuales
            time.sleep(3)

    def imprimir(self, comprobantes: list[dict]) -> None:
        for c in comprobantes:
            print(f"  {c['numeroCompleto']:<14} {c['tipoDescripcion']:<12} S/ {c['total']:>8}  {c['estado']:<9} "
                  f"intentos={c['intentos']}  codigo={c['codigoRespuesta']}  {c['mensajeRespuesta'] or ''}")

    def envios(self) -> None:
        resumen = self.banco.get(f"/api/v1/comprobantes/envios?estacionId={self.estacion_id}")
        print("\nGET /api/v1/comprobantes/envios")
        print(json.dumps(resumen, indent=2, ensure_ascii=False, default=str))

    # ---------- escenarios ----------

    def normales(self) -> None:
        print("\n== normales: factura, 2 boletas y la nota de crédito de una boleta ==")
        self.abrir_caja()
        ids = []
        for comprobante, ruc, base in (("FACTURA", RUC_FACTURA, 60), ("BOLETA", None, 25), ("BOLETA", None, 40)):
            venta = self.vender_ok(self.pedido(self.importe_nuevo(base), comprobante, ruc))
            ids.append(venta["comprobante"]["id"])
            print(f"  {comprobante} {venta['comprobante']['numeroCompleto']} por S/ {venta['total']}")
            time.sleep(ESPERA_ENTRE_VENTAS)
        boleta = ids[1]
        print(f"Espero a que la boleta {boleta} esté ACEPTADO (hasta {ESPERA_MAXIMA} s) para anularla …")
        if self.esperar([boleta])[0]["estado"] == "ACEPTADO":
            nota = self.banco.post(f"/api/v1/comprobantes/{boleta}/nota-credito",
                                   {"motivo": "01", "descripcion": "Anulación de prueba del guion de QA"})
            ids.append(nota["id"])
            print(f"  Nota de crédito {nota['numeroCompleto']} de la boleta {boleta}")
        else:
            print("  La boleta no llegó a ACEPTADO: no se anula (revisa el estado de abajo).")
        print(f"\nEstado tras esperar hasta {ESPERA_MAXIMA} s:")
        self.imprimir(self.esperar(ids))
        self.salir()

    def rafaga(self) -> None:
        print(f"\n== rafaga: {self.args.cantidad} ventas seguidas, sin espera ==")
        self.abrir_caja()
        ids = []
        for _ in range(self.args.cantidad):
            venta = self.vender_ok(self.pedido(self.importe_nuevo(20)))
            ids.append(venta["comprobante"]["id"])
        print(f"  {len(ids)} ventas registradas; espero hasta {ESPERA_MAXIMA} s …")
        comprobantes = self.esperar(ids)
        aceptados = [c for c in comprobantes if c["estado"] == "ACEPTADO"]
        en_cola = [c for c in comprobantes if c["estado"] in EN_COLA]
        print(f"  Aceptados: {len(aceptados)}   En cola: {len(en_cola)}   Otros: "
              f"{len(comprobantes) - len(aceptados) - len(en_cola)}")
        for c in en_cola:
            print(f"  en cola {c['numeroCompleto']}: {c['mensajeRespuesta']}")
        self.envios()
        self.salir()

    def ruc_inexistente(self) -> None:
        ruc = self.args.ruc or RUC_INEXISTENTE
        print(f"\n== ruc-inexistente: factura al RUC {ruc} ==")
        self.abrir_caja()
        estado, cuerpo = self.vender(self.pedido(self.importe_nuevo(30), "FACTURA", ruc))
        if estado >= 300:
            print(f"  La API rechazó la venta al verificar el documento ({estado}): "
                  f"{cuerpo.get('detail') or cuerpo.get('title') or cuerpo}")
            print("  La sede valida el RUC antes de vender: no hay comprobante que enviar.")
        else:
            id_comprobante = cuerpo["comprobante"]["id"]
            print(f"  La API aceptó la venta: factura {cuerpo['comprobante']['numeroCompleto']}; "
                  f"espero hasta {ESPERA_MAXIMA} s lo que responda SUNAT …")
            self.imprimir(self.esperar([id_comprobante]))
        self.salir()

    def duplicada(self) -> None:
        importe = self.args.importe
        print(f"\n== duplicada: dos ventas en efectivo de S/ {importe} en la misma caja ==")
        if not self.abrir_caja():
            print("  AVISO: el operador ya tenía la caja abierta; la prueba sigue en ella (no está recién abierta).")
        primera = self.vender_ok(self.pedido(importe))
        print(f"  1.ª venta: boleta {primera['comprobante']['numeroCompleto']} por S/ {primera['total']}")
        # Como la terminal: «false» en el primer intento (provoca el 409) y «true» al confirmar. Con
        # --sin-confirmar-en-terminal va sin el campo, como un cliente que no conoce la confirmación.
        segunda = self.pedido(importe, confirma=None if self.args.sin_confirmar_en_terminal else False)
        if not self.args.sin_confirmar_en_terminal:
            estado, cuerpo = self.vender(segunda)
            print(f"  2.ª venta igual, sin confirmar: HTTP {estado} codigo={cuerpo.get('codigo')} "
                  f"parecida={json.dumps(cuerpo.get('parecida'), default=str, ensure_ascii=False)}")
            if estado != 409 or cuerpo.get("codigo") != "VENTA_PARECIDA":
                sys.exit("ERROR: se esperaba 409 VENTA_PARECIDA (¿la API es anterior a esta rama? "
                         "Usa --sin-confirmar-en-terminal).")
            segunda["confirmaParecida"] = True  # el reenvío lleva el mismo uuid: la API no guardó nada en el 409
        else:
            print("  Se omite la comprobación del 409 (--sin-confirmar-en-terminal): la 2.ª va sin confirmaParecida.")
        segunda = self.vender_ok(segunda)
        como = "sin confirmaParecida" if self.args.sin_confirmar_en_terminal else "confirmada (confirmaParecida=true)"
        print(f"  2.ª venta {como}: boleta {segunda['comprobante']['numeroCompleto']}")
        self.imprimir(self.esperar([primera["comprobante"]["id"], segunda["comprobante"]["id"]], 30))
        if self.args.sin_cerrar:
            print("  --sin-cerrar: la caja queda abierta.")
        else:
            # Se declara el efectivo sin contar la 2.ª venta: el faltante es el importe.
            esperado = self.banco.get("/api/v1/cajas/actual", self.token)["efectivoEsperado"]
            declarado = esperado - importe
            caja = self.banco.post("/api/v1/cajas/actual/entrega",
                                   {"efectivoDeclarado": declarado, "observacion": "QA: no conté la 2.ª venta"},
                                   self.token)
            cierre = self.banco.post(f"/api/v1/cajas/{caja['id']}/cierre",
                                     {"efectivoContado": declarado, "observacion": "QA: cierre con faltante"})
            print(f"  Caja {cierre['id']} cerrada ({cierre['estado']}): esperado S/ {cierre['efectivoEsperado']}, "
                  f"contado S/ {cierre['efectivoContado']}, diferencia S/ {cierre['diferencia']}")
        self.salir()


def main() -> int:
    p = argparse.ArgumentParser(description="Guion de escenarios contra el beta de SUNAT (qa/sunat-beta/LEEME.md).")
    p.add_argument("--api", default=os.getenv("GRIFO_SEMILLA_API", "http://localhost:8081"))
    p.add_argument("--usuario", default=os.getenv("GRIFO_SEMILLA_ADMIN", "admin"), help="Administrador")
    p.add_argument("--escenario", required=True,
                   choices=["normales", "rafaga", "ruc-inexistente", "duplicada", "plazo-vencido"])
    p.add_argument("--sede", default="E03", help="Código de la sede de pruebas (por defecto E03)")
    p.add_argument("--estado", default="estado-banco-de-celda.json",
                   help="Terminales activadas que dejó banco_de_celda.py")
    p.add_argument("--credenciales", default="credenciales-banco-de-celda.txt",
                   help="PIN de los operadores que dejó banco_de_celda.py")
    p.add_argument("--operador", default="", help="Usuario del operador (por defecto, el primero del archivo)")
    p.add_argument("--isla", default="", help="Código de la isla cuya terminal se usa (por defecto, la última del --estado)")
    p.add_argument("--cantidad", type=int, default=8, help="rafaga: ventas seguidas (por defecto 8)")
    p.add_argument("--ruc", default="", help="ruc-inexistente: RUC a usar (por defecto uno con verificador válido)")
    p.add_argument("--importe", type=Decimal, default=Decimal("20.00"), help="duplicada: importe (por defecto 20.00)")
    p.add_argument("--sin-cerrar", action="store_true", help="duplicada: deja la caja abierta")
    p.add_argument("--sin-confirmar-en-terminal", action="store_true",
                   help="duplicada: manda la 2.ª sin confirmaParecida, como un cliente que no conoce la confirmación: "
                        "la API no pregunta (sirve también con una API anterior)")
    p.add_argument("--semilla", type=int, default=None,
                   help="Semilla de los importes (por defecto al azar: repetir el guion no choca con ventas parecidas)")
    args = p.parse_args()

    if args.escenario == "plazo-vencido":
        print(SQL_PLAZO_VENCIDO)
        return 0

    clave = os.getenv("GRIFO_SEMILLA_ADMIN_CLAVE") or getpass.getpass(f"Contraseña de {args.usuario}: ")
    api = Api(args.api)
    try:
        sesion = api.login(args.usuario, clave)
    except ErrorApi as error:
        sys.exit(f"No se pudo entrar como {args.usuario}: {error}")
    if sesion["usuario"]["rol"] != "ADMIN":
        sys.exit(f"{args.usuario} no es administrador.")
    guion = Guion(api, sesion["token"], args)
    try:
        guion.preparar()
        getattr(guion, args.escenario.replace("-", "_"))()
    except ErrorApi as error:
        sys.exit(f"La API rechazó un paso: {error}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
