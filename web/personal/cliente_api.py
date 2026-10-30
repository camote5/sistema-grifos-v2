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


# ---------- horas del personal (4.14), solo ADMIN ----------

def resumen(request, desde: str, hasta: str) -> list:
    return llamar(request, "GET", "/api/v1/personal/resumen", params={"desde": desde, "hasta": hasta})


def jornadas(request, trabajador_id: int, desde: str, hasta: str) -> list:
    return llamar(request, "GET", f"/api/v1/personal/{trabajador_id}/jornadas", params={"desde": desde, "hasta": hasta})


def anomalias(request, desde: str, hasta: str) -> list:
    return llamar(request, "GET", "/api/v1/personal/anomalias", params={"desde": desde, "hasta": hasta})


def corregir_jornada(request, id_: int, datos: dict) -> dict:
    return llamar(request, "PUT", f"/api/v1/jornadas/{id_}", json=datos)


def programacion(request, desde: str, hasta: str) -> list:
    return llamar(request, "GET", "/api/v1/programacion", params={"desde": desde, "hasta": hasta})


def programar(request, trabajador_id: int, fecha: str, turno_id: int | None, motivo: str | None = None) -> None:
    """Un día pasado se cambia solo con motivo (queda en el historial)."""
    cuerpo = {"trabajadorId": trabajador_id, "fecha": fecha, "turnoId": turno_id}
    if motivo:
        cuerpo["motivo"] = motivo
    llamar(request, "PUT", "/api/v1/programacion", json=cuerpo)


def turnos(request) -> list:
    return llamar(request, "GET", "/api/v1/programacion/turnos")


def copiar_semana(request, lunes: str) -> list:
    return llamar(request, "POST", "/api/v1/programacion/copiar-semana", json={"desde": lunes})
