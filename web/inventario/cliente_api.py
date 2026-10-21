"""Llamadas del panel a la API de inventario: islas, productos y tanques."""
from decimal import Decimal

from django.http import HttpRequest

from acceso.cliente_api import llamar


def _estacion(request: HttpRequest) -> int | None:
    """La estación elegida en el panel (v2): las islas y los tanques son de una estación."""
    return request.session.get("estacion_id")


def listar_islas(request: HttpRequest) -> list[dict]:
    estacion = _estacion(request)
    return llamar(request, "GET", "/api/v1/islas", params={"estacionId": estacion} if estacion else None)


def crear_isla(request: HttpRequest, codigo: str, nombre: str) -> dict:
    return llamar(request, "POST", "/api/v1/islas",
                  json={"estacionId": _estacion(request), "codigo": codigo, "nombre": nombre})


def actualizar_isla(request: HttpRequest, isla_id: int, nombre: str, activo: bool) -> dict:
    return llamar(request, "PUT", f"/api/v1/islas/{isla_id}", json={"nombre": nombre, "activo": activo})


def agregar_surtidor(request: HttpRequest, isla_id: int, codigo: str) -> dict:
    return llamar(request, "POST", f"/api/v1/islas/{isla_id}/surtidores", json={"codigo": codigo})


def cambiar_activo_surtidor(request: HttpRequest, isla_id: int, surtidor_id: int, activo: bool) -> dict:
    return llamar(request, "PUT", f"/api/v1/islas/{isla_id}/surtidores/{surtidor_id}", json={"activo": activo})


def agregar_manguera(request: HttpRequest, isla_id: int, surtidor_id: int, numero: int, tanque_id: int) -> dict:
    return llamar(request, "POST", f"/api/v1/islas/{isla_id}/surtidores/{surtidor_id}/mangueras",
                  json={"numero": numero, "tanqueId": tanque_id})


def actualizar_manguera(request: HttpRequest, isla_id: int, surtidor_id: int, manguera_id: int,
                        tanque_id: int, activo: bool) -> dict:
    return llamar(request, "PUT", f"/api/v1/islas/{isla_id}/surtidores/{surtidor_id}/mangueras/{manguera_id}",
                  json={"tanqueId": tanque_id, "activo": activo})


# ---------- Productos y precios (GRIFO-24) y tanques (GRIFO-23) — pantallas de GRIFO-28 ----------

def _numero(valor: Decimal | None) -> str | None:
    """Los decimales viajan como texto ("16.50"): exactos, sin pasar por float."""
    return None if valor is None else str(valor)


def listar_productos(request: HttpRequest, tipo: str | None = None, solo_activos: bool = False) -> list[dict]:
    parametros = {"soloActivos": str(solo_activos).lower()}
    if tipo:
        parametros["tipo"] = tipo
    return llamar(request, "GET", "/api/v1/productos", params=parametros)


def buscar_producto(request: HttpRequest, producto_id: int) -> dict:
    return llamar(request, "GET", f"/api/v1/productos/{producto_id}")


def historial_precios(request: HttpRequest, producto_id: int) -> list[dict]:
    return llamar(request, "GET", f"/api/v1/productos/{producto_id}/precios")


def crear_producto(request: HttpRequest, codigo: str, nombre: str, tipo: str, unidad: str,
                   precio: Decimal | None) -> dict:
    return llamar(request, "POST", "/api/v1/productos", json={
        "codigo": codigo, "nombre": nombre, "tipo": tipo, "unidad": unidad, "precio": _numero(precio)})


def actualizar_producto(request: HttpRequest, producto_id: int, nombre: str, activo: bool) -> dict:
    return llamar(request, "PUT", f"/api/v1/productos/{producto_id}", json={"nombre": nombre, "activo": activo})


def cambiar_precio(request: HttpRequest, producto_id: int, precio: Decimal) -> dict:
    return llamar(request, "PUT", f"/api/v1/productos/{producto_id}/precio", json={"precio": _numero(precio)})


def listar_tanques(request: HttpRequest) -> list[dict]:
    estacion = _estacion(request)
    return llamar(request, "GET", "/api/v1/tanques", params={"estacionId": estacion} if estacion else None)


def tanques_para_elegir(request: HttpRequest) -> list[tuple[int, str]]:
    """Tanques activos de la estación como opciones: [(id, "TQ-01 · Gasohol 90"), ...]."""
    return [(t["id"], f"{t['codigo']} · {t['productoNombre']}") for t in listar_tanques(request) if t["activo"]]


def buscar_tanque(request: HttpRequest, tanque_id: int) -> dict:
    return llamar(request, "GET", f"/api/v1/tanques/{tanque_id}")


def crear_tanque(request: HttpRequest, codigo: str, producto_id: int, capacidad: Decimal, minimo: Decimal,
                 critico: Decimal) -> dict:
    return llamar(request, "POST", "/api/v1/tanques", json={
        "estacionId": _estacion(request), "codigo": codigo, "productoId": producto_id, "capacidadGal": _numero(capacidad),
        "nivelMinimoGal": _numero(minimo), "nivelCriticoGal": _numero(critico)})


def actualizar_tanque(request: HttpRequest, tanque_id: int, minimo: Decimal, critico: Decimal, activo: bool) -> dict:
    return llamar(request, "PUT", f"/api/v1/tanques/{tanque_id}", json={
        "nivelMinimoGal": _numero(minimo), "nivelCriticoGal": _numero(critico), "activo": activo})
