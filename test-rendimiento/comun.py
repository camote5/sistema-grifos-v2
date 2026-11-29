"""
Lo común a las pruebas de rendimiento: leer el banco de carga de cada sede (.estado/<sede>.json) y hacer, por la
entrada de la sede, lo que hace un operador al empezar su turno: ingresar con PIN en su terminal, esperar la
aprobación del administrador y abrir su caja. Solo usa `requests` (viene con Locust).
"""
import json
import os
import threading
import time
import uuid
from decimal import Decimal
from pathlib import Path

import requests

AQUI = Path(__file__).resolve().parent
SEDES = [s.strip().lower() for s in os.getenv("SEDES", "e01,e02").split(",") if s.strip()]
IMPORTES = [20, 30, 50, 80, 100, 150]
GALONES = ["2.500", "5.000", "8.250", "10.000"]
MEDIOS = ["EFECTIVO", "EFECTIVO", "EFECTIVO", "TARJETA", "BILLETERA"]
# En producción las peticiones llegan con el nombre del dominio (lo pone Tailscale Funnel); la analítica lo exige.
DOMINIO = {"Host": os.environ["DOMINIO"]} if os.getenv("DOMINIO") else {}


class Sede:
    """El banco de carga de una sede y su administrador (que aprueba los ingresos, como en la realidad)."""

    def __init__(self, codigo: str):
        self.codigo = codigo.upper()
        datos = json.loads((AQUI / ".estado" / f"{codigo}.json").read_text(encoding="utf-8"))
        self.api = os.getenv(f"API_{self.codigo}", datos["api"]).rstrip("/")
        self.estacion_id = datos["estacionId"]
        self.mangueras = datos["mangueras"]          # {id de isla: {código de producto: id de manguera}}
        self.clientes = datos.get("clientes", [])
        # un puesto = un operador en su terminal
        self.puestos = [{"operador": o, "terminal": t} for o, t in zip(datos["operadores"], datos["terminales"])]
        self._libres = list(range(len(self.puestos)))
        self._candado = threading.Lock()
        self._admin = None
        self._admin_hasta = 0.0
        self._archivo = AQUI / ".estado" / f"turnos-{codigo}.json"
        self.turnos = json.loads(self._archivo.read_text()) if self._archivo.exists() else {}

    def recordar(self, usuario: str, token: str) -> None:
        with self._candado:
            self.turnos[usuario] = token
            self._archivo.write_text(json.dumps(self.turnos))
            self._archivo.chmod(0o600)

    def tomar_puesto(self):
        with self._candado:
            return self.puestos[self._libres.pop(0)] if self._libres else None

    def admin(self) -> str:
        """El token del administrador de la sede (variables ADMIN_<SEDE>_USUARIO y ADMIN_<SEDE>_CLAVE)."""
        with self._candado:
            if self._admin is None or time.time() > self._admin_hasta:
                r = pedir("POST", f"{self.api}/api/v1/auth/login", json={
                    "username": os.environ[f"ADMIN_{self.codigo}_USUARIO"],
                    "password": os.environ[f"ADMIN_{self.codigo}_CLAVE"]})
                r.raise_for_status()
                self._admin = r.json()["token"]
                self._admin_hasta = time.time() + 3600
            return self._admin


def pedir(metodo: str, url: str, token: str | None = None, reintentos: int = 12, **kw):
    """Una petición fuera de la medición (preparación). Ante el límite de la entrada (429) espera y reintenta."""
    cabeceras = dict(DOMINIO, **({"Authorization": f"Bearer {token}"} if token else {}))
    for intento in range(reintentos):
        r = requests.request(metodo, url, headers=cabeceras, timeout=30, **kw)
        if r.status_code != 429:
            return r
        time.sleep(min(15, 3 * (intento + 1)))
    return r


def empezar_turno(sede: Sede, puesto: dict) -> dict:
    """
    Ingreso con PIN → aprobación del administrador → token de trabajo → caja abierta. Devuelve lo que el operador
    necesita para vender y cuánto esperó (el ingreso está limitado a 5 por minuto por IP en la entrada).
    """
    inicio = time.time()
    operador, terminal = puesto["operador"], puesto["terminal"]
    # Un turno ya empezado (de una corrida anterior) se retoma: su token dura 8 horas, como el del operador real que
    # sigue en su terminal. Así las corridas miden ventas; el inicio de turno se mide aparte (REUSAR_TURNOS=no).
    guardado = sede.turnos.get(operador["usuario"])
    if guardado and os.getenv("REUSAR_TURNOS", "si") == "si":
        # se comprueba con una cotización: exige la sesión de terminal abierta, igual que una venta
        mangueras = sede.mangueras[str(terminal["islaId"])]
        prueba = {"items": [{"mangueraId": next(iter(mangueras.values())), "importe": 20}]}
        if pedir("POST", f"{sede.api}/api/v1/ventas/cotizacion", guardado, json=prueba).status_code == 200:
            return {"sede": sede, "token": guardado, "operador": operador["usuario"], "retomado": True,
                    "mangueras": sede.mangueras[str(terminal["islaId"])], "espera": time.time() - inicio}
    cuerpo = {"terminal": terminal["credencial"], "usuarioId": operador["id"], "pin": operador["pin"]}
    r = pedir("POST", f"{sede.api}/api/v1/auth/login-pin", json=cuerpo)
    if r.status_code == 403 and "sesión abierta" in r.text:
        # quedó una sesión de una corrida anterior: el administrador saca al operador y vuelve a entrar
        for sesion in pedir("GET", f"{sede.api}/api/v1/terminales/sesiones?usuarioId={operador['id']}",
                            sede.admin()).json():
            if sesion.get("fin") is None:
                pedir("POST", f"{sede.api}/api/v1/terminales/sesiones/{sesion['id']}/cerrar", sede.admin())
        r = pedir("POST", f"{sede.api}/api/v1/auth/login-pin", json=cuerpo)
    r.raise_for_status()
    token, sesion = r.json()["token"], r.json()["terminal"]
    if sesion.get("estado") == "PENDIENTE":
        pedir("POST", f"{sede.api}/api/v1/terminales/sesiones/{sesion['sesionId']}/aprobar", sede.admin()).raise_for_status()
        token = pedir("POST", f"{sede.api}/api/v1/auth/renovar", token).json()["token"]
    if pedir("GET", f"{sede.api}/api/v1/cajas/actual", token).status_code != 200:
        pedir("POST", f"{sede.api}/api/v1/cajas", token, json={"montoInicial": 100}).raise_for_status()
    sede.recordar(operador["usuario"], token)
    return {"sede": sede, "token": token, "operador": operador["usuario"], "retomado": False,
            "mangueras": sede.mangueras[str(terminal["islaId"])], "espera": time.time() - inicio}


def venta(azar, mangueras: dict, producto: str | None = None, importe=None) -> dict:
    """El cuerpo de una venta al contado por importe (la API calcula los galones). uuid nuevo: es su identidad."""
    producto = producto or azar.choice(sorted(mangueras))
    monto = importe or azar.choice(IMPORTES)
    return {"uuid": str(uuid.uuid4()), "comprobante": "BOLETA",
            "items": [{"mangueraId": mangueras[producto], "importe": monto}], "confirmaParecida": True,
            "pagos": [{"medio": azar.choice(MEDIOS), "monto": monto}]}


def decimal(valor) -> Decimal:
    return Decimal(str(valor))
