"""Estaciones, terminales, clientes y empresa en la API."""
from acceso.cliente_api import llamar, llamar_archivo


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


def terminal(request, id_: int) -> dict:
    return llamar(request, "GET", f"/api/v1/terminales/{id_}")


def equipos_de_terminal(request, id_: int) -> list:
    """Los equipos que tuvo la terminal: el vinculado, los reemplazados y los desvinculados (V22)."""
    return llamar(request, "GET", f"/api/v1/terminales/{id_}/equipos")


def sesiones_de_terminal(request, id_: int, desde: str | None, hasta: str | None) -> list:
    """Inicios de sesión de la terminal entre dos días; sin fechas, la API toma los últimos 7 días."""
    params = {k: v for k, v in (("desde", desde), ("hasta", hasta)) if v}
    return llamar(request, "GET", f"/api/v1/terminales/{id_}/sesiones", params=params or None)


def desvincular_terminal(request, id_: int) -> dict:
    """Quita la terminal al equipo vinculado: su navegador ya no entra (V22)."""
    return llamar(request, "POST", f"/api/v1/terminales/{id_}/desvincular")


def editar_terminal(request, id_: int, datos: dict) -> dict:
    return llamar(request, "PUT", f"/api/v1/terminales/{id_}", json=datos)


def solicitudes(request, estacion_id: int | None) -> list:
    return llamar(request, "GET", "/api/v1/terminales/solicitudes",
                  params={"estacionId": estacion_id} if estacion_id else None)


def aprobar_ingreso(request, sesion_id: int) -> dict:
    return llamar(request, "POST", f"/api/v1/terminales/sesiones/{sesion_id}/aprobar")


def rechazar_ingreso(request, sesion_id: int, motivo: str) -> dict:
    return llamar(request, "POST", f"/api/v1/terminales/sesiones/{sesion_id}/rechazar", json={"motivo": motivo})


def activaciones(request) -> list:
    """Equipos que piden activarse como terminal (V14)."""
    return llamar(request, "GET", "/api/v1/terminales/activaciones")


def aprobar_activacion(request, solicitud_id: int, terminal_id: int) -> dict:
    """Devuelve el código que el administrador entrega al personal; es la única vez que se ve."""
    return llamar(request, "POST", f"/api/v1/terminales/activaciones/{solicitud_id}/aprobar",
                  json={"terminalId": terminal_id})


def rechazar_activacion(request, solicitud_id: int, motivo: str) -> None:
    llamar(request, "POST", f"/api/v1/terminales/activaciones/{solicitud_id}/rechazar", json={"motivo": motivo})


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


# ---------- líneas de crédito (docs/v2/backend.md 4.15) ----------

def linea(request, cliente_id: int) -> dict:
    return llamar(request, "GET", f"/api/v1/clientes/{cliente_id}/linea")


def cambiar_linea(request, cliente_id: int, datos: dict) -> dict:
    return llamar(request, "POST", f"/api/v1/clientes/{cliente_id}/linea", json=datos)


def periodos(request, cliente_id: int) -> list:
    return llamar(request, "GET", f"/api/v1/clientes/{cliente_id}/periodos")


def cuenta(request, cliente_id: int, mes: str | None) -> dict:
    return llamar(request, "GET", f"/api/v1/clientes/{cliente_id}/cuenta", params={"mes": mes} if mes else None)


def pagar(request, cliente_id: int, datos: dict) -> dict:
    return llamar(request, "POST", f"/api/v1/clientes/{cliente_id}/pagos", json=datos)


def anular_pago(request, cliente_id: int, pago_id: int, motivo: str) -> dict:
    return llamar(request, "POST", f"/api/v1/clientes/{cliente_id}/pagos/{pago_id}/anular", json={"motivo": motivo})


def adjuntar(request, cliente_id: int, de: str, id_: int, archivo) -> dict:
    """de: "pagos" o "devoluciones". El archivo se reenvía a la API tal cual (multipart)."""
    return llamar(request, "POST", f"/api/v1/clientes/{cliente_id}/{de}/{id_}/documentos",
                  files={"archivo": (archivo.name, archivo.read(), archivo.content_type)})


def registrar_devolucion(request, cliente_id: int, devolucion_id: int, datos: dict) -> dict:
    return llamar(request, "POST", f"/api/v1/clientes/{cliente_id}/devoluciones/{devolucion_id}/registrar", json=datos)


def unidades(request, cliente_id: int) -> list:
    return llamar(request, "GET", f"/api/v1/clientes/{cliente_id}/unidades")


def guardar_unidad(request, cliente_id: int, unidad_id: int | None, datos: dict) -> dict:
    if unidad_id:
        return llamar(request, "PUT", f"/api/v1/clientes/{cliente_id}/unidades/{unidad_id}", json=datos)
    return llamar(request, "POST", f"/api/v1/clientes/{cliente_id}/unidades", json=datos)


def productos(request) -> list:
    return llamar(request, "GET", "/api/v1/productos")


def documento(request, cliente_id: int, documento_id: int) -> tuple[bytes, dict]:
    return llamar_archivo(request, "GET", f"/api/v1/clientes/{cliente_id}/documentos/{documento_id}")


def descarga(request, cliente_id: int, desde: str, hasta: str) -> tuple[bytes, dict]:
    return llamar_archivo(request, "GET", f"/api/v1/clientes/{cliente_id}/comprobantes/descarga",
                          params={"desde": desde, "hasta": hasta})
