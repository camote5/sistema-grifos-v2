"""Datos de la sesión disponibles en todas las plantillas (menú, cabecera y permisos)."""
from django.http import HttpRequest
from django.urls import reverse


def sesion(request: HttpRequest) -> dict:
    rol = request.session.get("rol")
    nombre = request.session.get("nombre") or request.session.get("username") or ""
    return {
        "sesion_usuario": request.session.get("username"),
        "sesion_nombre": nombre,
        "sesion_iniciales": "".join(parte[0] for parte in nombre.split()[:2]).upper(),
        "sesion_rol": rol,
        "sesion_rol_nombre": {"ADMIN": "Administrador", "OPERADOR": "Operador", "DUENO": "Dueño"}.get(rol, rol),
        "sesion_terminal": request.session.get("terminal"),
        "es_admin": rol == "ADMIN",
        "es_dueno": rol == "DUENO",
        "es_operador": rol == "OPERADOR",
        "estaciones": request.session.get("estaciones", []),
        "estacion_id": request.session.get("estacion_id"),
        "seccion": _seccion(request),
        # Los avisos en vivo del administrador (ingresos por aprobar) se abren con esta URL.
        "url_ticket_avisos": reverse("acceso:ticket_avisos"),
    }


def _seccion(request: HttpRequest) -> str:
    """El ítem del menú lateral que corresponde a la página (las vistas pueden indicarlo ellas)."""
    coincidencia = getattr(request, "resolver_match", None)
    if not coincidencia or coincidencia.namespace != "inventario":
        return ""
    nombre = coincidencia.url_name or ""
    if "isla" in nombre or "surtidor" in nombre or "manguera" in nombre:
        return "islas"
    if "tanque" in nombre:
        return "tanques"
    return "productos"
