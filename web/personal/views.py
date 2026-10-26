"""
Personal (prototipo "Despachadores"): trabajadores y sus cuentas. El dueño consulta los
trabajadores; el administrador los gestiona junto con las cuentas de acceso.
"""
from django.contrib import messages
from django.http import HttpRequest, HttpResponse
from django.shortcuts import redirect, render

from acceso.cliente_api import ErrorApi
from acceso.decoradores import requiere_rol

from . import cliente_api
from .forms import ClaveForm, PinForm, TrabajadorForm, UsuarioForm


def _pasar_errores(formulario, error: ErrorApi) -> None:
    for campo, mensaje in error.errores.items():
        formulario.add_error(campo if campo in formulario.fields else None, mensaje)
    if not error.errores:
        formulario.add_error(None, str(error))


def _limpio(datos: dict) -> dict:
    return {k: (v.isoformat() if hasattr(v, "isoformat") else v) for k, v in datos.items() if v not in ("", None)
            or k == "activo"}


@requiere_rol("ADMIN", "DUENO")
def lista(request: HttpRequest) -> HttpResponse:
    q = request.GET.get("q") or None
    trabajadores = cliente_api.trabajadores(request, q)
    usuarios = cliente_api.usuarios(request) if request.session.get("rol") == "ADMIN" else []
    return render(request, "personal/lista.html", {"trabajadores": trabajadores, "usuarios": usuarios, "q": q or "",
                                                   "seccion": "personal"})


@requiere_rol("ADMIN")
def trabajador(request: HttpRequest, id_: int | None = None) -> HttpResponse:
    actual = cliente_api.trabajador(request, id_) if id_ else None
    inicial = actual or {"activo": True}
    formulario = TrabajadorForm(request.POST or None, initial=inicial, edicion=bool(actual))
    if request.method == "POST" and formulario.is_valid():
        datos = _limpio(formulario.cleaned_data)
        try:
            guardado = (cliente_api.editar_trabajador(request, id_, datos) if actual
                        else cliente_api.crear_trabajador(request, datos))
        except ErrorApi as error:
            _pasar_errores(formulario, error)
        else:
            messages.success(request, f"{guardado['nombreCompleto']} guardado.")
            return redirect("personal:lista")
    return render(request, "personal/formulario.html", {"formulario": formulario, "seccion": "personal",
                                                        "titulo": f"Editar a {actual['nombreCompleto']}" if actual
                                                        else "Nuevo trabajador"})


def _opciones_trabajadores(request) -> list:
    return [(t["id"], f"{t['nombreCompleto']} · DNI {t['dni']}" + (f" (cuenta {t['username']})" if t["username"] else ""))
            for t in cliente_api.trabajadores(request) if t["activo"]]


@requiere_rol("ADMIN")
def usuario(request: HttpRequest, id_: int | None = None) -> HttpResponse:
    actual = cliente_api.usuario(request, id_) if id_ else None
    formulario = UsuarioForm(request.POST or None, initial=actual or {"rol": "OPERADOR"},
                             trabajadores=_opciones_trabajadores(request), edicion=bool(actual))
    if request.method == "POST" and formulario.is_valid():
        datos = _limpio(formulario.cleaned_data)
        try:
            guardado = (cliente_api.editar_usuario(request, id_, datos) if actual
                        else cliente_api.crear_usuario(request, datos))
        except ErrorApi as error:
            _pasar_errores(formulario, error)
        else:
            messages.success(request, f"Cuenta {guardado['username']} guardada.")
            return redirect("personal:lista")
    return render(request, "personal/formulario.html", {
        "formulario": formulario, "seccion": "personal",
        "titulo": f"Cuenta {actual['username']}" if actual else "Nueva cuenta de acceso",
        "clave": ClaveForm() if actual else None, "usuario": actual,
        "pin": PinForm() if actual and actual["rol"] == "OPERADOR" else None})


@requiere_rol("ADMIN")
def restablecer_clave(request: HttpRequest, id_: int) -> HttpResponse:
    formulario = ClaveForm(request.POST)
    if formulario.is_valid():
        try:
            cliente_api.restablecer_clave(request, id_, formulario.cleaned_data["password"])
        except ErrorApi as error:
            messages.error(request, str(error))
        else:
            messages.success(request, "Contraseña restablecida. Entrégasela a la persona para que la cambie.")
    else:
        messages.error(request, "La contraseña debe tener entre 8 y 72 caracteres.")
    return redirect("personal:usuario", id_=id_)


@requiere_rol("ADMIN")
def asignar_pin(request: HttpRequest, id_: int) -> HttpResponse:
    formulario = PinForm(request.POST)
    if formulario.is_valid():
        try:
            cliente_api.asignar_pin(request, id_, formulario.cleaned_data["pin"])
        except ErrorApi as error:
            messages.error(request, str(error))
        else:
            messages.success(request, "PIN asignado. El operador ya puede entrar a la terminal tocando su nombre.")
    else:
        messages.error(request, "El PIN tiene de 4 a 6 dígitos.")
    return redirect("personal:usuario", id_=id_)
