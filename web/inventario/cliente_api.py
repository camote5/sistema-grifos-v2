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


def agregar_isla(request: HttpRequest) -> dict:
    """La isla siguiente de la estación, con sus dos terminales; número y código los pone la API (V14)."""
    return llamar(request, "POST", "/api/v1/islas", json={"estacionId": _estacion(request)})


def actualizar_isla(request: HttpRequest, isla_id: int, nombre: str, activo: bool, codigo: str | None = None) -> dict:
    """codigo solo al corregir una isla recién registrada (docs/v2/backend.md, 4.11)."""
    return llamar(request, "PUT", f"/api/v1/islas/{isla_id}",
                  json=_con_correccion({"nombre": nombre, "activo": activo}, codigo=codigo))


def eliminar_isla(request: HttpRequest, isla_id: int) -> None:
    llamar(request, "DELETE", f"/api/v1/islas/{isla_id}")


def agregar_surtidor(request: HttpRequest, isla_id: int, codigo: str) -> dict:
    return llamar(request, "POST", f"/api/v1/islas/{isla_id}/surtidores", json={"codigo": codigo})


def cambiar_activo_surtidor(request: HttpRequest, isla_id: int, surtidor_id: int, activo: bool,
                            codigo: str | None = None) -> dict:
    return llamar(request, "PUT", f"/api/v1/islas/{isla_id}/surtidores/{surtidor_id}",
                  json=_con_correccion({"activo": activo}, codigo=codigo))


def eliminar_surtidor(request: HttpRequest, isla_id: int, surtidor_id: int) -> dict:
    return llamar(request, "DELETE", f"/api/v1/islas/{isla_id}/surtidores/{surtidor_id}")


def agregar_manguera(request: HttpRequest, isla_id: int, surtidor_id: int, numero: int, tanque_id: int) -> dict:
    return llamar(request, "POST", f"/api/v1/islas/{isla_id}/surtidores/{surtidor_id}/mangueras",
                  json={"numero": numero, "tanqueId": tanque_id})


def actualizar_manguera(request: HttpRequest, isla_id: int, surtidor_id: int, manguera_id: int,
                        tanque_id: int, activo: bool, numero: int | None = None) -> dict:
    return llamar(request, "PUT", f"/api/v1/islas/{isla_id}/surtidores/{surtidor_id}/mangueras/{manguera_id}",
                  json=_con_correccion({"tanqueId": tanque_id, "activo": activo}, numero=numero))


def eliminar_manguera(request: HttpRequest, isla_id: int, surtidor_id: int, manguera_id: int) -> dict:
    return llamar(request, "DELETE", f"/api/v1/islas/{isla_id}/surtidores/{surtidor_id}/mangueras/{manguera_id}")


def _con_correccion(cuerpo: dict, **correccion) -> dict:
    """Agrega solo los datos de corrección que se enviaron: sin ellos la API no aplica la regla de 4.11."""
    return cuerpo | {campo: valor for campo, valor in correccion.items() if valor is not None}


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


def actualizar_producto(request: HttpRequest, producto_id: int, nombre: str, activo: bool,
                        codigo: str | None = None, unidad: str | None = None) -> dict:
    """codigo y unidad solo al corregir un producto recién registrado (4.11)."""
    return llamar(request, "PUT", f"/api/v1/productos/{producto_id}",
                  json=_con_correccion({"nombre": nombre, "activo": activo}, codigo=codigo, unidad=unidad))


def eliminar_producto(request: HttpRequest, producto_id: int) -> None:
    llamar(request, "DELETE", f"/api/v1/productos/{producto_id}")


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


def actualizar_tanque(request: HttpRequest, tanque_id: int, minimo: Decimal, critico: Decimal, activo: bool,
                      codigo: str | None = None, producto_id: int | None = None,
                      capacidad: Decimal | None = None) -> dict:
    """codigo, producto_id y capacidad solo al corregir un tanque recién registrado (4.11)."""
    return llamar(request, "PUT", f"/api/v1/tanques/{tanque_id}", json=_con_correccion({
        "nivelMinimoGal": _numero(minimo), "nivelCriticoGal": _numero(critico), "activo": activo},
        codigo=codigo, productoId=producto_id, capacidadGal=_numero(capacidad)))


def eliminar_tanque(request: HttpRequest, tanque_id: int) -> None:
    llamar(request, "DELETE", f"/api/v1/tanques/{tanque_id}")
