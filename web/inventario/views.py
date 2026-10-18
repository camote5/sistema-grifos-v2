"""
Configuración de islas, surtidores y mangueras (GRIFO-34).

El árbol se lee de la API; cada cambio se envía a la API, que valida las reglas
(códigos únicos, manguera de 1 a 8, tanque activo). Si la API rechaza un dato, el
error se muestra en el campo correspondiente.
"""
from django.contrib import messages
from django.http import HttpRequest, HttpResponse
from django.shortcuts import redirect, render
from django.views.decorators.http import require_POST

from acceso.cliente_api import ErrorApi
from acceso.decoradores import requiere_rol, requiere_sesion

from . import cliente_api
from .forms import IslaForm, MangueraForm, SurtidorForm
from .models import tanques_para_elegir


def _pasar_errores_al_formulario(formulario, error: ErrorApi, campo_conflicto: str | None = None) -> None:
    """400: cada error en su campo. 409: el dato repetido. Otros: error general del formulario."""
    if error.estado == 400 and error.errores:
        for campo, mensaje in error.errores.items():
            formulario.add_error(campo if campo in formulario.fields else None, mensaje)
    elif error.estado == 409 and campo_conflicto:
        formulario.add_error(campo_conflicto, error.problema.get("detail") or str(error))
    else:
        formulario.add_error(None, str(error))


def _pantalla(request: HttpRequest, estado: int = 200, **formularios) -> HttpResponse:
    """Dibuja el árbol de islas. formularios trae el que falló, con sus errores, para mostrarlo abierto."""
    contexto = {
        "islas": cliente_api.listar_islas(request),
        "form_isla": formularios.get("form_isla") or IslaForm(),
        "error_en": formularios.get("error_en"),
        "form_con_error": formularios.get("form_con_error"),
        "form_surtidor": SurtidorForm(),
        "form_manguera": MangueraForm(tanques=tanques_para_elegir()) if request.session.get("rol") == "ADMIN" else None,
    }
    return render(request, "inventario/islas.html", contexto, status=estado)


@requiere_sesion
def lista_islas(request: HttpRequest) -> HttpResponse:
    return _pantalla(request)


@require_POST
@requiere_rol("ADMIN")
def crear_isla(request: HttpRequest) -> HttpResponse:
    formulario = IslaForm(request.POST)
    if formulario.is_valid():
        try:
            isla = cliente_api.crear_isla(request, formulario.cleaned_data["codigo"], formulario.cleaned_data["nombre"])
        except ErrorApi as error:
            if error.estado == 401:
                raise
            _pasar_errores_al_formulario(formulario, error, "codigo")
        else:
            messages.success(request, f"Isla {isla['codigo']} registrada.")
            return redirect("inventario:lista_islas")
    return _pantalla(request, 400, form_isla=formulario)


@require_POST
@requiere_rol("ADMIN")
def cambiar_estado_isla(request: HttpRequest, isla_id: int) -> HttpResponse:
    activo = request.POST.get("activo") == "true"
    try:
        isla = cliente_api.actualizar_isla(request, isla_id, request.POST.get("nombre", ""), activo)
    except ErrorApi as error:
        if error.estado == 401:
            raise
        messages.error(request, str(error))
    else:
        messages.success(request, f"Isla {isla['codigo']} {'activada' if activo else 'desactivada'}.")
    return redirect("inventario:lista_islas")


@require_POST
@requiere_rol("ADMIN")
def agregar_surtidor(request: HttpRequest, isla_id: int) -> HttpResponse:
    formulario = SurtidorForm(request.POST)
    if formulario.is_valid():
        try:
            cliente_api.agregar_surtidor(request, isla_id, formulario.cleaned_data["codigo"])
        except ErrorApi as error:
            if error.estado == 401:
                raise
            _pasar_errores_al_formulario(formulario, error, "codigo")
        else:
            messages.success(request, f"Surtidor {formulario.cleaned_data['codigo'].upper()} agregado.")
            return redirect("inventario:lista_islas")
    return _pantalla(request, 400, error_en=("isla", isla_id), form_con_error=formulario)


@require_POST
@requiere_rol("ADMIN")
def cambiar_estado_surtidor(request: HttpRequest, isla_id: int, surtidor_id: int) -> HttpResponse:
    activo = request.POST.get("activo") == "true"
    try:
        cliente_api.cambiar_activo_surtidor(request, isla_id, surtidor_id, activo)
    except ErrorApi as error:
        if error.estado == 401:
            raise
        messages.error(request, str(error))
    else:
        messages.success(request, f"Surtidor {'activado' if activo else 'desactivado'}.")
    return redirect("inventario:lista_islas")


@require_POST
@requiere_rol("ADMIN")
def agregar_manguera(request: HttpRequest, isla_id: int, surtidor_id: int) -> HttpResponse:
    formulario = MangueraForm(request.POST, tanques=tanques_para_elegir())
    if formulario.is_valid():
        try:
            cliente_api.agregar_manguera(request, isla_id, surtidor_id, formulario.cleaned_data["numero"],
                                         formulario.cleaned_data["tanque"])
        except ErrorApi as error:
            if error.estado == 401:
                raise
            _pasar_errores_al_formulario(formulario, error, "numero")
        else:
            messages.success(request, f"Manguera {formulario.cleaned_data['numero']} agregada.")
            return redirect("inventario:lista_islas")
    return _pantalla(request, 400, error_en=("surtidor", surtidor_id), form_con_error=formulario)


@require_POST
@requiere_rol("ADMIN")
def cambiar_estado_manguera(request: HttpRequest, isla_id: int, surtidor_id: int, manguera_id: int) -> HttpResponse:
    activo = request.POST.get("activo") == "true"
    try:
        cliente_api.actualizar_manguera(request, isla_id, surtidor_id, manguera_id,
                                        int(request.POST.get("tanque_id", 0)), activo)
    except ErrorApi as error:
        if error.estado == 401:
            raise
        messages.error(request, str(error))
    else:
        messages.success(request, f"Manguera {'activada' if activo else 'desactivada'}.")
    return redirect("inventario:lista_islas")
