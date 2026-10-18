"""Inicio y cierre de sesión del panel (GRIFO-20). La API valida las credenciales."""
from django.contrib import messages
from django.http import HttpRequest, HttpResponse
from django.shortcuts import redirect, render
from django.utils.http import url_has_allowed_host_and_scheme
from django.views.decorators.cache import never_cache
from django.views.decorators.http import require_POST

from . import cliente_api
from .cliente_api import ApiNoDisponible, ErrorApi
from .forms import InicioSesionForm

# El playero trabaja en la isla con la app móvil; el panel es del administrador y del cajero.
ROLES_DEL_PANEL = {"ADMIN", "CAJERO"}


def _destino_seguro(request: HttpRequest) -> str:
    siguiente = request.POST.get("siguiente") or request.GET.get("siguiente") or ""
    if url_has_allowed_host_and_scheme(siguiente, allowed_hosts={request.get_host()},
                                       require_https=request.is_secure()):
        return siguiente
    return "/"


@never_cache
def iniciar_sesion(request: HttpRequest) -> HttpResponse:
    if request.session.get("token"):
        return redirect("inicio")
    formulario = InicioSesionForm(request.POST or None)
    if request.method == "POST" and formulario.is_valid():
        try:
            respuesta = cliente_api.iniciar_sesion(formulario.cleaned_data["username"],
                                                   formulario.cleaned_data["password"])
        except ErrorApi as error:
            if error.estado == 401:
                formulario.add_error(None, "Usuario o contraseña incorrectos.")
            else:
                formulario.add_error(None, str(error))
        except ApiNoDisponible:
            formulario.add_error(None, "No se pudo conectar con el servidor. Intenta en unos minutos.")
        else:
            usuario = respuesta["usuario"]
            if usuario["rol"] not in ROLES_DEL_PANEL:
                formulario.add_error(None, "El panel es para administradores y cajeros. "
                                           "Los playeros usan la app móvil.")
            else:
                request.session.cycle_key()
                request.session["token"] = respuesta["token"]
                request.session["username"] = usuario["username"]
                request.session["rol"] = usuario["rol"]
                # La sesión del panel vence junto con el token de la API (8 horas).
                request.session.set_expiry(int(respuesta["expiraEnSegundos"]))
                return redirect(_destino_seguro(request))
    return render(request, "acceso/inicio_sesion.html",
                  {"formulario": formulario, "siguiente": request.GET.get("siguiente", "")})


@require_POST
def cerrar_sesion(request: HttpRequest) -> HttpResponse:
    request.session.flush()
    messages.success(request, "Cerraste sesión.")
    return redirect("acceso:iniciar_sesion")
