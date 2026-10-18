"""Llamadas del panel a la API de islas, surtidores y mangueras (GRIFO-31)."""
from django.http import HttpRequest

from acceso.cliente_api import llamar


def listar_islas(request: HttpRequest) -> list[dict]:
    return llamar(request, "GET", "/api/v1/islas")


def crear_isla(request: HttpRequest, codigo: str, nombre: str) -> dict:
    return llamar(request, "POST", "/api/v1/islas", json={"codigo": codigo, "nombre": nombre})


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
