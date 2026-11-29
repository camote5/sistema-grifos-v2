from django.conf import settings
from rest_framework.permissions import BasePermission

ROLES_DE_REPORTES = {"ADMIN", "DUENO", "REPORTES"}


class PuedeLeerReportes(BasePermission):
    """Los mismos roles que Spring para los reportes; un ingreso pendiente de aprobación no lee nada."""

    message = "Tu rol no tiene permiso para esta operación"

    def has_permission(self, request, view):
        usuario = request.user
        if settings.GRIFO_JWT_EMISOR == settings.EMISOR_DEL_CENTRO:
            # la analítica del centro junta todas las sedes: es solo del dueño
            return bool(usuario and not usuario.pendiente and usuario.rol == "DUENO")
        return bool(usuario and not usuario.pendiente and usuario.rol in ROLES_DE_REPORTES)


class PuedeLeerHallazgos(BasePermission):
    """Los hallazgos nombran personas: solo el administrador y el dueño (en el centro, solo el dueño)."""

    message = "Tu rol no tiene permiso para esta operación"

    def has_permission(self, request, view):
        usuario = request.user
        if not usuario or usuario.pendiente:
            return False
        if settings.GRIFO_JWT_EMISOR == settings.EMISOR_DEL_CENTRO:
            return usuario.rol == "DUENO"
        return usuario.rol in {"ADMIN", "DUENO"}
