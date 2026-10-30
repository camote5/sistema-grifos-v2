"""Rutas de la API que usa la terminal de playa."""
from acceso.cliente_api import llamar


def panel(request) -> dict:
    """GET /api/v1/terminales/actual: operador, turno, caja, combustibles y surtidores."""
    return llamar(request, "GET", "/api/v1/terminales/actual")


def ventas_de_caja(request, caja_id: int) -> list:
    return llamar(request, "GET", "/api/v1/ventas", params={"cajaId": caja_id})


def venta(request, venta_id: int) -> dict:
    return llamar(request, "GET", f"/api/v1/ventas/{venta_id}")


def vender(request, cuerpo: dict) -> dict:
    return llamar(request, "POST", "/api/v1/ventas", json=cuerpo)


def documento(request, numero: str) -> dict:
    return llamar(request, "GET", f"/api/v1/clientes/documento/{numero}")


def abrir_caja(request, monto_inicial: str) -> dict:
    return llamar(request, "POST", "/api/v1/cajas", json={"montoInicial": monto_inicial})


def entregar_caja(request, efectivo: str, observacion: str) -> dict:
    return llamar(request, "POST", "/api/v1/cajas/actual/entrega",
                  json={"efectivoDeclarado": efectivo, "observacion": observacion})


def jornada(request) -> dict:
    """GET /api/v1/jornadas/actual: la jornada abierta del operador con sus minutos (4.14)."""
    return llamar(request, "GET", "/api/v1/jornadas/actual")


def cerrar_turno(request) -> dict:
    """POST /api/v1/jornadas/actual/cierre: cierra la sesión de la terminal y la jornada."""
    return llamar(request, "POST", "/api/v1/jornadas/actual/cierre")


def empresa(request) -> dict:
    return llamar(request, "GET", "/api/v1/empresa")
