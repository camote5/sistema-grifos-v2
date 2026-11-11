"""
Inicio y cierre de sesión del panel (GRIFO-20, v2). La API valida las credenciales.

Si el navegador es una terminal activada, su credencial viaja con el inicio de sesión: así el
operador puede entrar y la API registra en qué terminal trabaja. El operador va a la terminal de
playa; el administrador y el dueño, al panel.

En una terminal activada, la pantalla de ingreso muestra a los operadores: cada uno toca su nombre
y escribe su PIN. Usuario y contraseña siguen disponibles con ?modo=clave (el administrador al
activar el equipo, o el operador sin PIN).

El ingreso del operador espera la aprobación del administrador: la terminal muestra una pantalla
de espera y, con el aviso en vivo de la API, entra sola o vuelve al inicio con el motivo del rechazo.
"""
import time

from django.conf import settings
from django.contrib import messages
from django.http import HttpRequest, HttpResponse, JsonResponse
from django.shortcuts import redirect, render
from django.utils.http import url_has_allowed_host_and_scheme
from django.views.decorators.cache import never_cache
from django.views.decorators.http import require_POST

from . import cliente_api, solicitud_local, terminal_local
from .cliente_api import ApiNoDisponible, ErrorApi
from .decoradores import requiere_rol, requiere_sesion
from .forms import (CambiarClaveForm, CodigoDeActivacionForm, IngresoPinForm, InicioSesionForm,
                    RegistroDeTerminalForm)

ROLES_DEL_PANEL = {"ADMIN", "OPERADOR", "DUENO"}
# Quién entra por cada enlace (V14); sin canal (desarrollo), todos los del panel.
ROLES_POR_CANAL = {"admin": {"ADMIN", "DUENO"}, "terminal": {"OPERADOR"}}
FUERA_DE_SU_CANAL = {"admin": "Los operadores entran por el enlace de terminales.",
                     "terminal": "El administrador y el dueño entran por su propio enlace, no por el de terminales."}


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
    canal = getattr(request, "canal", None)
    # En el enlace del administrador este navegador nunca es una terminal.
    terminal = terminal_local.leer(request) if canal != "admin" else None
    con_clave = "clave" in (request.GET.get("modo"), request.POST.get("modo"))
    if terminal and not con_clave:
        return _ingreso_con_pin(request, terminal)
    if not terminal and canal != "admin" and solicitud_local.leer(request):
        return redirect("acceso:codigo_de_activacion")
    if not terminal and canal == "terminal" and not con_clave:
        return redirect("acceso:registro")
    formulario = InicioSesionForm(request.POST or None)
    quitar_terminal = False
    if request.method == "POST" and formulario.is_valid():
        try:
            respuesta = cliente_api.iniciar_sesion(formulario.cleaned_data["username"],
                                                   formulario.cleaned_data["password"],
                                                   terminal["credencial"] if terminal else None)
        except ErrorApi as error:
            if error.estado == 401:
                # La API dice cuántos intentos quedan antes del bloqueo de 15 minutos (V23).
                formulario.add_error(None, str(error).rstrip(".") + ".")
            elif error.estado == 429:
                formulario.add_error(None, str(error).rstrip(".") + ".")
            elif error.estado == 403 and terminal and "terminal activa" in str(error):
                # La credencial ya no vale (terminal desactivada o reactivada en otro equipo).
                quitar_terminal = True
                terminal = None
                formulario.add_error(None, "La activación de este equipo ya no es válida. Pide al "
                                           "administrador que lo vuelva a activar.")
            elif error.estado == 403 and canal == "admin":
                formulario.add_error(None, FUERA_DE_SU_CANAL["admin"])
            elif error.estado == 403 and terminal:
                formulario.add_error(None, str(error))  # p. ej. la cuenta ya tiene una sesión abierta (4.14)
            elif error.estado == 403:
                formulario.add_error(None, "Los operadores entran desde una terminal activada. Este "
                                           "equipo no lo está: pide al administrador que lo active.")
            else:
                formulario.add_error(None, str(error))
        except ApiNoDisponible:
            formulario.add_error(None, "No se pudo conectar con el servidor. Intenta en unos minutos.")
        else:
            usuario = respuesta["usuario"]
            if usuario["rol"] not in ROLES_DEL_PANEL:
                formulario.add_error(None, "Esta cuenta no usa el panel.")
            elif canal and usuario["rol"] not in ROLES_POR_CANAL[canal]:
                cliente_api.salir_con_token(respuesta["token"])  # cierra la sesión de terminal que abrió
                formulario.add_error(None, FUERA_DE_SU_CANAL[canal])
            else:
                _guardar_sesion(request, respuesta)
                return _tras_ingresar(request)
    pagina = render(request, "acceso/inicio_sesion.html",
                    {"formulario": formulario, "siguiente": request.GET.get("siguiente", ""), "terminal": terminal,
                     "canal": canal})
    if quitar_terminal:
        terminal_local.borrar(pagina)
    return pagina


def _guardar_sesion(request: HttpRequest, respuesta: dict) -> None:
    usuario = respuesta["usuario"]
    request.session.cycle_key()
    request.session["token"] = respuesta["token"]
    request.session["canal"] = getattr(request, "canal", None)
    request.session["username"] = usuario["username"]
    request.session["nombre"] = usuario.get("nombre") or usuario["username"]
    request.session["rol"] = usuario["rol"]
    request.session["terminal"] = respuesta.get("terminal")
    request.session["pendiente"] = (respuesta.get("terminal") or {}).get("estado") == "PENDIENTE"
    if usuario["rol"] in {"ADMIN", "DUENO"}:
        _cargar_estaciones(request)
    # La sesión del panel vence junto con el token de la API (8 horas); la terminal lo renueva antes.
    request.session.set_expiry(int(respuesta["expiraEnSegundos"]))
    request.session["token_vence"] = time.time() + int(respuesta["expiraEnSegundos"])


def _tras_ingresar(request: HttpRequest) -> HttpResponse:
    if request.session.get("pendiente"):
        return redirect("acceso:espera")
    return redirect(_destino_seguro(request))


@never_cache
def espera(request: HttpRequest) -> HttpResponse:
    """Pantalla de espera mientras el administrador aprueba el ingreso a la terminal."""
    if not request.session.get("token"):
        return redirect("acceso:iniciar_sesion")
    if not request.session.get("pendiente"):
        return redirect("inicio")
    return render(request, "acceso/espera.html", {"terminal": request.session.get("terminal")})


@require_POST
def continuar(request: HttpRequest) -> HttpResponse:
    """
    Tras el aviso de la API (o el botón de la pantalla): si el ingreso fue aprobado, cambia el
    token pendiente por uno de trabajo y entra; si fue rechazado, cierra la sesión con el motivo.
    """
    if not request.session.get("token"):
        return redirect("acceso:iniciar_sesion")
    try:
        respuesta = cliente_api.renovar(request)
    except ErrorApi as error:
        if error.estado == 422:
            messages.info(request, "Tu ingreso aún espera la aprobación del administrador.")
            return redirect("acceso:espera")
        request.session.flush()
        messages.error(request, str(error))
        return redirect("acceso:iniciar_sesion")
    except ApiNoDisponible:
        messages.error(request, "No se pudo conectar con el servidor. Intenta en unos minutos.")
        return redirect("acceso:espera")
    _guardar_sesion(request, respuesta)
    return redirect("inicio")


@never_cache
def ticket_avisos(request: HttpRequest) -> HttpResponse:
    """La URL de los avisos en vivo, con un ticket de un solo uso que pide el panel con su token."""
    if not request.session.get("token"):
        return JsonResponse({"error": "Sin sesión"}, status=401)
    try:
        ticket = cliente_api.ticket_avisos(request)
    except (ErrorApi, ApiNoDisponible):
        return JsonResponse({"error": "No se pudo conectar con el servidor"}, status=503)
    return JsonResponse({"url": f"{settings.API_EVENTOS_URL}/api/v1/eventos?ticket={ticket}"})


@never_cache
def registro(request: HttpRequest) -> HttpResponse:
    """El equipo pide ser terminal (V14, 4.1). La terminal se la asigna el administrador al aprobar."""
    if request.method == "POST" and request.POST.get("accion") == "otra":
        respuesta = redirect("acceso:registro")
        solicitud_local.borrar(respuesta)
        return respuesta
    formulario = RegistroDeTerminalForm(request.POST or None)
    if request.method == "POST" and formulario.is_valid():
        try:
            solicitud = cliente_api.solicitar_activacion(formulario.cleaned_data["referencia"].strip())
        except ErrorApi as error:
            formulario.add_error(None, str(error))
        except ApiNoDisponible:
            formulario.add_error(None, "No se pudo conectar con el servidor. Intenta en unos minutos.")
        else:
            respuesta = redirect("acceso:codigo_de_activacion")
            solicitud_local.guardar(respuesta, solicitud)
            return respuesta
    return render(request, "acceso/registro.html", {"formulario": formulario})


@never_cache
def codigo_de_activacion(request: HttpRequest) -> HttpResponse:
    """El equipo escribe el código que le dio el administrador y recibe su credencial de terminal."""
    solicitud = solicitud_local.leer(request)
    if not solicitud:
        return redirect("acceso:registro")
    formulario = CodigoDeActivacionForm(request.POST or None)
    error = None
    if request.method == "POST" and formulario.is_valid():
        try:
            activacion = cliente_api.canjear_activacion(solicitud["solicitudId"], solicitud["secreto"],
                                                        formulario.cleaned_data["codigo"])
        except ErrorApi as e:
            if e.estado == 403:  # rechazada o de otro equipo: se pide otra
                messages.error(request, str(e))
                respuesta = redirect("acceso:registro")
                solicitud_local.borrar(respuesta)
                return respuesta
            error = str(e)  # aún no aprobada, código incorrecto (con los intentos que quedan) o vencida
        except ApiNoDisponible:
            error = "No se pudo conectar con el servidor. Intenta en unos minutos."
        else:
            messages.success(request, f"Este equipo quedó activado como la terminal {activacion['terminal']['codigo']}.")
            respuesta = redirect("acceso:iniciar_sesion")
            terminal_local.guardar(respuesta, activacion)
            solicitud_local.borrar(respuesta)
            return respuesta
    return render(request, "acceso/codigo.html", {"formulario": formulario, "error": error,
                                                  "solicitud_id": solicitud["solicitudId"]})


def _terminal_invalida() -> HttpResponse:
    """La credencial ya no vale (terminal desactivada o reactivada en otro equipo)."""
    respuesta = redirect("acceso:iniciar_sesion")
    terminal_local.borrar(respuesta)
    return respuesta


def _ingreso_con_pin(request: HttpRequest, terminal: dict) -> HttpResponse:
    """Pantalla de la terminal: el operador toca su nombre y escribe su PIN."""
    formulario = IngresoPinForm(request.POST or None)
    error = None
    if request.method == "POST":
        if formulario.is_valid():
            try:
                respuesta = cliente_api.iniciar_sesion_pin(formulario.cleaned_data["usuario"],
                                                           formulario.cleaned_data["pin"], terminal["credencial"])
            except ErrorApi as e:
                if e.estado == 403 and "terminal activa" in str(e):
                    messages.error(request, "La activación de este equipo ya no es válida. Pide al administrador "
                                            "que lo vuelva a activar.")
                    return _terminal_invalida()
                error = str(e)  # PIN incorrecto (con los intentos que quedan) o bloqueado
            except ApiNoDisponible:
                error = "No se pudo conectar con el servidor. Intenta en unos minutos."
            else:
                _guardar_sesion(request, respuesta)
                return _tras_ingresar(request)
        else:
            error = "Toca tu nombre y escribe tu PIN de 4 a 6 dígitos."
    try:
        operadores = cliente_api.operadores_de_terminal(terminal["credencial"])
    except ErrorApi as e:
        if e.estado == 403:
            messages.error(request, "La activación de este equipo ya no es válida. Pide al administrador "
                                    "que lo vuelva a activar.")
            return _terminal_invalida()
        operadores, error = [], error or str(e)
    except ApiNoDisponible:
        operadores, error = [], error or "No se pudo conectar con el servidor. Intenta en unos minutos."
    elegido = formulario.cleaned_data.get("usuario") if formulario.is_bound and formulario.is_valid() else None
    return render(request, "acceso/ingreso_pin.html", {
        "terminal": terminal, "operadores": operadores, "elegido": elegido, "error": error,
        "siguiente": request.POST.get("siguiente") or request.GET.get("siguiente", "")})


def _cargar_estaciones(request: HttpRequest) -> None:
    """Las estaciones para el selector del panel; por defecto, la primera."""
    try:
        lista = cliente_api.estaciones(request)
    except (ErrorApi, ApiNoDisponible):
        lista = []
    request.session["estaciones"] = [{"id": e["id"], "codigo": e["codigo"], "nombre": e["nombre"]} for e in lista]
    ids = [e["id"] for e in lista]
    if request.session.get("estacion_id") not in ids:
        request.session["estacion_id"] = ids[0] if ids else None


@require_POST
def cerrar_sesion(request: HttpRequest) -> HttpResponse:
    if request.session.get("token"):
        try:
            cliente_api.cerrar_sesion(request)
        except ApiNoDisponible:
            if request.session.get("terminal"):
                # Una cuenta tiene una sola sesión vigente (4.14): si la API no se enteró, la cuenta
                # quedaría bloqueada hasta 8 h. El operador sigue dentro y vuelve a intentarlo.
                messages.error(request, "Sin conexión con el servidor: tu sesión sigue abierta en la terminal. "
                                        "Vuelve a intentar salir en un momento.")
                return redirect("playa:terminal")
        except ErrorApi:
            pass  # el token ya no valía: la sesión de la API ya está cerrada
    request.session.flush()
    messages.success(request, "Cerraste sesión.")
    return redirect("acceso:iniciar_sesion")



@requiere_sesion
def cambiar_clave(request: HttpRequest) -> HttpResponse:
    formulario = CambiarClaveForm(request.POST or None)
    if request.method == "POST" and formulario.is_valid():
        try:
            cliente_api.cambiar_clave(request, formulario.cleaned_data["actual"], formulario.cleaned_data["nueva"])
        except ErrorApi as error:
            formulario.add_error("actual" if "actual" in str(error) else "nueva", str(error))
        else:
            messages.success(request, "Tu contraseña se cambió.")
            return redirect("inicio")
    return render(request, "acceso/clave.html", {"formulario": formulario})
