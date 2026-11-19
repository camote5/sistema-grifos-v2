from rest_framework.permissions import BasePermission

ROLES_DE_REPORTES = {"ADMIN", "DUENO", "REPORTES"}


class PuedeLeerReportes(BasePermission):
    """Los mismos roles que Spring para los reportes; un ingreso pendiente de aprobación no lee nada."""

    message = "Tu rol no tiene permiso para esta operación"

    def has_permission(self, request, view):
        usuario = request.user
        return bool(usuario and not usuario.pendiente and usuario.rol in ROLES_DE_REPORTES)
