"""
Carga mixta de un día pesado de grifo (test-rendimiento/README.md), por la entrada de cada sede.

  Operador (peso 9): empieza su turno (PIN, aprobación del administrador, caja) y luego, con una pausa de 2 a 8 s:
      70 %  cotiza y vende (boleta al contado por importe)
      15 %  tres ventas del mismo combustible a la vez
       5 %  reenvía la misma venta (mismo uuid) dos veces a la vez: debe ser UNA venta
      10 %  consulta su caja
  Ruido (peso 1): el administrador pide reportes y stock mientras se vende.

Los operadores se reparten entre las sedes de SEDES (por defecto e01,e02). Cada sede tiene 20 puestos (operador +
terminal); si se piden más usuarios virtuales que puestos, los que sobran comparten puesto (más carga que la real).
"""
import itertools
import random
from datetime import date

import gevent
from locust import HttpUser, between, events, task

import comun

SEDES = {codigo: comun.Sede(codigo) for codigo in comun.SEDES}
_rotacion = itertools.cycle(SEDES.values())


class Operador(HttpUser):
    host = "http://por-sede"      # cada petición lleva la dirección de su sede
    wait_time = between(2, 8)
    weight = 9

    def on_start(self):
        self.sede = next(_rotacion)
        self.azar = random.Random()
        puesto = self.sede.tomar_puesto() or self.azar.choice(self.sede.puestos)
        turno = comun.empezar_turno(self.sede, puesto)
        self.mangueras = turno["mangueras"]
        self.cabeceras = dict(comun.DOMINIO, Authorization=f"Bearer {turno['token']}")
        self.s = self.sede.codigo
        if not turno["retomado"]:
            events.request.fire(request_type="TURNO", name=f"{self.s} empezar turno (PIN + aprobación + caja)",
                                response_time=turno["espera"] * 1000, response_length=0, exception=None, context={})

    def _post(self, ruta, cuerpo, nombre):
        with self.client.post(f"{self.sede.api}{ruta}", json=cuerpo, headers=self.cabeceras,
                              name=f"{self.s} {nombre}", catch_response=True) as r:
            if r.status_code == 429:
                r.failure("429: límite de la entrada")
            elif r.status_code >= 400:
                r.failure(f"{r.status_code}: {r.text[:120]}")
            return r

    @task(70)
    def vender(self):
        cuerpo = comun.venta(self.azar, self.mangueras)
        self._post("/api/v1/ventas/cotizacion", {"items": cuerpo["items"]}, "POST /ventas/cotizacion")
        gevent.sleep(self.azar.uniform(0.5, 2.0))   # el cliente decide y paga
        self._post("/api/v1/ventas", cuerpo, "POST /ventas")

    @task(15)
    def vender_a_la_vez(self):
        producto = self.azar.choice(sorted(self.mangueras))
        gevent.joinall([gevent.spawn(self._post, "/api/v1/ventas", comun.venta(self.azar, self.mangueras, producto),
                                     "POST /ventas (3 a la vez)") for _ in range(3)])

    @task(5)
    def reintentar(self):
        cuerpo = comun.venta(self.azar, self.mangueras)
        envios = [gevent.spawn(self._post, "/api/v1/ventas", cuerpo, "POST /ventas (reintento, mismo uuid)")
                  for _ in range(2)]
        gevent.joinall(envios)
        ids = {e.value.json().get("id") for e in envios if e.value is not None and e.value.status_code < 300}
        if len(ids) > 1:
            events.request.fire(request_type="CHEQUEO", name=f"{self.s} un uuid, una venta", response_time=0,
                                response_length=0, exception=Exception(f"el mismo uuid dio {len(ids)} ventas"), context={})

    @task(10)
    def ver_caja(self):
        with self.client.get(f"{self.sede.api}/api/v1/cajas/actual", headers=self.cabeceras,
                             name=f"{self.s} GET /cajas/actual", catch_response=True) as r:
            if r.status_code >= 400:
                r.failure(f"{r.status_code}")


class Ruido(HttpUser):
    host = "http://por-sede"
    wait_time = between(4, 10)
    weight = 1

    def on_start(self):
        self.sede = next(_rotacion)
        self.s = self.sede.codigo

    def _get(self, ruta, nombre):
        with self.client.get(f"{self.sede.api}{ruta}", headers=dict(comun.DOMINIO, Authorization=f"Bearer {self.sede.admin()}"),
                             name=f"{self.s} {nombre}", catch_response=True) as r:
            if r.status_code == 429:
                r.failure("429: límite de la entrada")
            elif r.status_code >= 400:
                r.failure(f"{r.status_code}: {r.text[:120]}")

    @task(3)
    def reporte_del_mes(self):
        self._get(f"/analitica/v1/reportes/mensual?mes={date.today():%Y-%m}", "GET analítica: reporte mensual")

    @task(3)
    def reporte_del_dia(self):
        self._get(f"/api/v1/reportes/diario?fecha={date.today().isoformat()}", "GET /reportes/diario")

    @task(2)
    def stock(self):
        self._get(f"/api/v1/tanques/stock?estacionId={self.sede.estacion_id}", "GET /tanques/stock")

    @task(2)
    def monitoreo(self):
        self._get("/api/v1/monitoreo/resumen", "GET /monitoreo/resumen")
