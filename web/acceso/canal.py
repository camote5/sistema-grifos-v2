"""
Dos enlaces: administrador y terminales (V14, docs/v2/backend.md 4.1).

nginx marca cada petición con X-Grifo-Canal (admin o terminal) y reemplaza la que envíe el cliente.
Cada enlace solo abre sus páginas; lo demás responde 404. La sesión recuerda por qué enlace entró y
no sirve en el otro: los navegadores comparten cookies entre puertos del mismo dominio. Sin la
cabecera (desarrollo con runserver) no se restringe nada.
"""
from django.http import Http404, HttpRequest
from django.shortcuts import redirect

CANALES = {"admin", "terminal"}

# Lo único que existe en el enlace de terminales.
RUTAS_DE_TERMINAL = ("/acceso/", "/playa/", "/static/", "/salud/")
# En /acceso/, lo que no es del equipo de playa.
ACCESO_SOLO_ADMIN = ("/acceso/clave/",)
# Lo que no existe en el enlace del administrador.
RUTAS_SOLO_TERMINAL = ("/playa/", "/acceso/registro/", "/acceso/espera/")


class CanalMiddleware:

    def __init__(self, get_response):
        self.get_response = get_response

    def __call__(self, request: HttpRequest):
        canal = request.META.get("HTTP_X_GRIFO_CANAL")
        request.canal = canal if canal in CANALES else None
        if request.canal:
            ruta = request.path
            if request.canal == "terminal" and (
                    ruta != "/" and not ruta.startswith(RUTAS_DE_TERMINAL) or ruta.startswith(ACCESO_SOLO_ADMIN)):
                raise Http404
            if request.canal == "admin" and ruta.startswith(RUTAS_SOLO_TERMINAL):
                raise Http404
            sesion_canal = request.session.get("canal")
            if request.session.get("token") and sesion_canal != request.canal:
                request.session.flush()
                return redirect("acceso:iniciar_sesion")
        return self.get_response(request)
