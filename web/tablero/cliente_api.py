"""Rutas de la API que usa el panel del administrador y del dueño."""
from acceso.cliente_api import llamar


def en_vivo(request, estacion_id: int) -> dict:
    return llamar(request, "GET", f"/api/v1/monitoreo/estaciones/{estacion_id}")


def combustibles(request) -> list:
    return llamar(request, "GET", "/api/v1/productos", params={"tipo": "COMBUSTIBLE", "soloActivos": "true"})


def cambiar_precio(request, producto_id: int, precio: str) -> dict:
    return llamar(request, "PUT", f"/api/v1/productos/{producto_id}/precio", json={"precio": precio})


def cajas(request, **filtros) -> list:
    return llamar(request, "GET", "/api/v1/cajas", params={k: v for k, v in filtros.items() if v})


def caja(request, caja_id: int) -> dict:
    return llamar(request, "GET", f"/api/v1/cajas/{caja_id}")


def cerrar_caja(request, caja_id: int, contado: str, observacion: str) -> dict:
    return llamar(request, "POST", f"/api/v1/cajas/{caja_id}/cierre",
                  json={"efectivoContado": contado, "observacion": observacion})


def comprobantes(request, **filtros) -> list:
    return llamar(request, "GET", "/api/v1/comprobantes", params={k: v for k, v in filtros.items() if v})


def reintentar(request, comprobante_id: int) -> dict:
    return llamar(request, "POST", f"/api/v1/comprobantes/{comprobante_id}/reintentar")


def anular(request, comprobante_id: int, motivo: str, descripcion: str) -> dict:
    return llamar(request, "POST", f"/api/v1/comprobantes/{comprobante_id}/nota-credito",
                  json={"motivo": motivo, "descripcion": descripcion})


def reporte(request, tipo: str, clave: str | None, estacion_id: int | None) -> dict:
    parametro = {"diario": "fecha", "semanal": "semana", "mensual": "mes"}[tipo]
    params = {parametro: clave} if clave else {}
    if estacion_id:
        params["estacionId"] = estacion_id
    return llamar(request, "GET", f"/api/v1/reportes/{tipo}", params=params)


def salud() -> dict:
    return llamar(None, "GET", "/api/salud")
