"""Trabajadores y cuentas de acceso en la API."""
from acceso.cliente_api import llamar


def trabajadores(request, q: str | None = None) -> list:
    return llamar(request, "GET", "/api/v1/trabajadores", params={"q": q} if q else None)


def trabajador(request, id_: int) -> dict:
    return llamar(request, "GET", f"/api/v1/trabajadores/{id_}")


def crear_trabajador(request, datos: dict) -> dict:
    return llamar(request, "POST", "/api/v1/trabajadores", json=datos)


def editar_trabajador(request, id_: int, datos: dict) -> dict:
    return llamar(request, "PUT", f"/api/v1/trabajadores/{id_}", json=datos)


def usuarios(request) -> list:
    return llamar(request, "GET", "/api/v1/usuarios")


def usuario(request, id_: int) -> dict:
    return llamar(request, "GET", f"/api/v1/usuarios/{id_}")


def crear_usuario(request, datos: dict) -> dict:
    return llamar(request, "POST", "/api/v1/usuarios", json=datos)


def editar_usuario(request, id_: int, datos: dict) -> dict:
    return llamar(request, "PUT", f"/api/v1/usuarios/{id_}", json=datos)


def restablecer_clave(request, id_: int, password: str) -> None:
    llamar(request, "POST", f"/api/v1/usuarios/{id_}/clave", json={"password": password})


def asignar_pin(request, id_: int, pin: str) -> None:
    llamar(request, "POST", f"/api/v1/usuarios/{id_}/pin", json={"pin": pin})
