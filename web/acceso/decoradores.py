"""
Protección de las vistas del panel (GRIFO-20).

@requiere_sesion: sin sesión, redirige al inicio de sesión. Si la API responde
401 (token vencido), o 403 porque cerró la sesión de terminal, cierra la sesión y
también redirige. Si la API está caída,
muestra un aviso en vez de un error 500. Las páginas protegidas salen con
Cache-Control: no-store, para que el botón Atrás no las muestre tras cerrar sesión.

@requiere_rol("ADMIN"): además, solo deja pasar a esos roles.

Mientras el ingreso del operador a la terminal espera la aprobación del administrador, cualquier
página protegida lleva a la pantalla de espera (docs/v2/backend.md, 4.2).
"""
from functools import wraps
from urllib.parse import urlencode

from django.conf import settings
from django.contrib import messages
from django.shortcuts import redirect, render
from django.views.decorators.cache import never_cache

from .cliente_api import ApiNoDisponible, ErrorApi

# La API cerró la sesión de terminal (otro equipo se activó como esta terminal, el administrador sacó
# al operador, desactivó la terminal o desvinculó el equipo): el token ya no sirve en ninguna pantalla.
SESION_DE_TERMINAL_CERRADA = "Tu sesión en esta terminal"


def _al_inicio_de_sesion(request):
    return redirect(f"{settings.LOGIN_URL}?{urlencode({'siguiente': request.get_full_path()})}")


def requiere_sesion(vista):
    @never_cache
    @wraps(vista)
    def envoltura(request, *args, **kwargs):
        if not request.session.get("token"):
            return _al_inicio_de_sesion(request)
        if request.session.get("pendiente"):
            return redirect("acceso:espera")
        try:
            return vista(request, *args, **kwargs)
        except ErrorApi as error:
            if error.estado == 403 and request.session.get("terminal") and \
                    str(error).startswith(SESION_DE_TERMINAL_CERRADA):
                request.session.flush()
                messages.warning(request, str(error))
                return _al_inicio_de_sesion(request)
            if error.estado == 403:
                return render(request, "acceso/sin_permiso.html", {"motivo": str(error)}, status=403)
            if error.estado != 401:
                raise
            request.session.flush()
            messages.warning(request, "Tu sesión expiró. Vuelve a iniciar sesión.")
            return _al_inicio_de_sesion(request)
        except ApiNoDisponible:
            return render(request, "acceso/sin_api.html", status=503)

    return envoltura


def requiere_rol(*roles: str):
    def decorador(vista):
        @requiere_sesion
        @wraps(vista)
        def envoltura(request, *args, **kwargs):
            if request.session.get("rol") not in roles:
                return render(request, "acceso/sin_permiso.html", status=403)
            return vista(request, *args, **kwargs)

        return envoltura

    return decorador
