"""Estaciones, terminales, clientes y empresa en la API."""
from acceso.cliente_api import llamar


def estaciones(request) -> list:
    return llamar(request, "GET", "/api/v1/estaciones")


def estacion(request, id_: int) -> dict:
    return llamar(request, "GET", f"/api/v1/estaciones/{id_}")


def crear_estacion(request, datos: dict) -> dict:
    return llamar(request, "POST", "/api/v1/estaciones", json=datos)


def editar_estacion(request, id_: int, datos: dict) -> dict:
    return llamar(request, "PUT", f"/api/v1/estaciones/{id_}", json=datos)


def bloqueo(request, id_: int, bloquear: bool, motivo: str | None) -> dict:
    return llamar(request, "POST", f"/api/v1/estaciones/{id_}/bloqueo", json={"bloquear": bloquear, "motivo": motivo})


def terminales(request, estacion_id: int | None) -> list:
    return llamar(request, "GET", "/api/v1/terminales", params={"estacionId": estacion_id} if estacion_id else None)


def crear_terminal(request, datos: dict) -> dict:
    return llamar(request, "POST", "/api/v1/terminales", json=datos)


def editar_terminal(request, id_: int, datos: dict) -> dict:
    return llamar(request, "PUT", f"/api/v1/terminales/{id_}", json=datos)


def generar_activacion(request, id_: int) -> dict:
    return llamar(request, "POST", f"/api/v1/terminales/{id_}/activacion")


def solicitudes(request, estacion_id: int | None) -> list:
    return llamar(request, "GET", "/api/v1/terminales/solicitudes",
                  params={"estacionId": estacion_id} if estacion_id else None)


def aprobar_ingreso(request, sesion_id: int) -> dict:
    return llamar(request, "POST", f"/api/v1/terminales/sesiones/{sesion_id}/aprobar")


def rechazar_ingreso(request, sesion_id: int, motivo: str) -> dict:
    return llamar(request, "POST", f"/api/v1/terminales/sesiones/{sesion_id}/rechazar", json={"motivo": motivo})


def cerrar_sesion(request, sesion_id: int) -> dict:
    return llamar(request, "POST", f"/api/v1/terminales/sesiones/{sesion_id}/cerrar")


def islas(request, estacion_id: int | None) -> list:
    return llamar(request, "GET", "/api/v1/islas", params={"estacionId": estacion_id} if estacion_id else None)


def clientes(request, q: str | None) -> list:
    return llamar(request, "GET", "/api/v1/clientes", params={"q": q} if q else None)


def cliente(request, id_: int) -> dict:
    return llamar(request, "GET", f"/api/v1/clientes/{id_}")


def crear_cliente(request, datos: dict) -> dict:
    return llamar(request, "POST", "/api/v1/clientes", json=datos)


def editar_cliente(request, id_: int, datos: dict) -> dict:
    return llamar(request, "PUT", f"/api/v1/clientes/{id_}", json=datos)


def empresa(request) -> dict | None:
    from acceso.cliente_api import ErrorApi
    try:
        return llamar(request, "GET", "/api/v1/empresa")
    except ErrorApi as error:
        if error.estado == 404:
            return None
        raise


def guardar_empresa(request, datos: dict) -> dict:
    return llamar(request, "PUT", "/api/v1/empresa", json=datos)


def historial_configuracion(request, entidad: str | None = None) -> list:
    """Altas, cambios y bajas de islas, surtidores, mangueras, tanques y combustibles (docs/v2/backend.md, 4.11)."""
    return llamar(request, "GET", "/api/v1/historial-configuracion", params={"entidad": entidad} if entidad else None)
