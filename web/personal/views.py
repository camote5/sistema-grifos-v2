"""
Personal (prototipo "Despachadores"): trabajadores y sus cuentas. El dueño consulta los
trabajadores; el administrador los gestiona junto con las cuentas de acceso. Las horas del
personal (4.14) son solo del administrador: programación, ficha, anomalías y CSV. La API calcula
todo; aquí solo se elige el período y se muestra.
"""
import calendar
import csv
from datetime import date, timedelta

from django.contrib import messages
from django.http import HttpRequest, HttpResponse
from django.shortcuts import redirect, render
from django.urls import reverse
from django.utils.timezone import localdate

from acceso.cliente_api import ErrorApi
from acceso.decoradores import requiere_rol

from . import cliente_api
from .forms import ClaveForm, CorreccionForm, PinForm, TrabajadorForm, UsuarioForm


def _pasar_errores(formulario, error: ErrorApi) -> None:
    for campo, mensaje in error.errores.items():
        formulario.add_error(campo if campo in formulario.fields else None, mensaje)
    if not error.errores:
        formulario.add_error(None, str(error))


def _limpio(datos: dict) -> dict:
    return {k: (v.isoformat() if hasattr(v, "isoformat") else v) for k, v in datos.items() if v not in ("", None)
            or k == "activo"}


def _quincena(dia: date) -> tuple[date, date]:
    if dia.day <= 15:
        return dia.replace(day=1), dia.replace(day=15)
    return dia.replace(day=16), dia.replace(day=calendar.monthrange(dia.year, dia.month)[1])


def _periodo(request: HttpRequest) -> tuple[str, str]:
    """El período de ?desde=&hasta=; sin fechas, la quincena actual."""
    desde, hasta = request.GET.get("desde"), request.GET.get("hasta")
    try:
        return date.fromisoformat(desde).isoformat(), date.fromisoformat(hasta).isoformat()
    except (TypeError, ValueError):
        inicio, fin = _quincena(localdate())
        return inicio.isoformat(), fin.isoformat()


def _periodos_rapidos() -> list[dict]:
    """Atajos del selector: primera y segunda quincena y mes completo del mes actual."""
    hoy = localdate()
    fin_de_mes = hoy.replace(day=calendar.monthrange(hoy.year, hoy.month)[1])
    return [{"nombre": "1.ª quincena", "desde": hoy.replace(day=1), "hasta": hoy.replace(day=15)},
            {"nombre": "2.ª quincena", "desde": hoy.replace(day=16), "hasta": fin_de_mes},
            {"nombre": "Mes", "desde": hoy.replace(day=1), "hasta": fin_de_mes}]


def _o_aviso(request: HttpRequest, consulta, vacio):
    """Un período que la API rechaza (fechas al revés o demasiado largo) se avisa sin caer la página."""
    try:
        return consulta()
    except ErrorApi as error:
        messages.error(request, str(error))
        return vacio


def _estado_de_hoy(fila: dict | None) -> str | None:
    if not fila:
        return None
    if fila["diasFaltados"]:
        return "Falta"
    if fila["diasTrabajados"]:
        return "Con jornada"
    return "Programado" if fila["diasProgramados"] else "Descanso"


@requiere_rol("ADMIN", "DUENO")
def lista(request: HttpRequest) -> HttpResponse:
    q = request.GET.get("q") or None
    trabajadores = cliente_api.trabajadores(request, q)
    es_admin = request.session.get("rol") == "ADMIN"
    usuarios = cliente_api.usuarios(request) if es_admin else []
    if es_admin:
        desde, hasta = _periodo(request)
        resumen = {f["trabajadorId"]: f for f in _o_aviso(request, lambda: cliente_api.resumen(request, desde, hasta), [])}
        hoy = localdate().isoformat()
        de_hoy = {f["trabajadorId"]: f for f in _o_aviso(request, lambda: cliente_api.resumen(request, hoy, hoy), [])}
        administrativos = {u["trabajadorId"] for u in usuarios if u.get("rol") == "ADMIN" and u.get("trabajadorId")}
        for t in trabajadores:
            t["horas"] = resumen.get(t["id"])
            t["hoy"] = _estado_de_hoy(de_hoy.get(t["id"]))
            t["administrativo"] = t["id"] in administrativos
    return render(request, "personal/lista.html", {"trabajadores": trabajadores, "usuarios": usuarios, "q": q or "",
                                                   "seccion": "personal"})


@requiere_rol("ADMIN")
def ficha(request: HttpRequest, id_: int) -> HttpResponse:
    """Datos, horario de los próximos 7 días, jornadas y resumen del período de un trabajador."""
    desde, hasta = _periodo(request)
    persona = cliente_api.trabajador(request, id_)
    resumen = next((f for f in _o_aviso(request, lambda: cliente_api.resumen(request, desde, hasta), [])
                    if f["trabajadorId"] == id_), None)
    jornadas = _o_aviso(request, lambda: cliente_api.jornadas(request, id_, desde, hasta), [])
    hoy = localdate()
    proximos = next((f["dias"] for f in cliente_api.programacion(request, hoy.isoformat(),
                                                                 (hoy + timedelta(days=6)).isoformat())
                     if f["trabajadorId"] == id_), [])
    for j in jornadas:
        j["formulario"] = CorreccionForm(initial={"trabajador": id_, "entrada": (j.get("entrada") or "")[:16],
                                                  "salida": (j.get("salida") or j.get("ahora") or "")[:16]},
                                         auto_id=f"j{j['id']}_%s")
    return render(request, "personal/ficha.html", {
        "persona": persona, "resumen": resumen, "jornadas": jornadas, "proximos": proximos, "desde": desde,
        "hasta": hasta, "periodos": _periodos_rapidos(), "seccion": "personal"})


@requiere_rol("ADMIN")
def corregir_jornada(request: HttpRequest, id_: int) -> HttpResponse:
    """Corrige entrada y salida de una jornada con motivo; la API recalcula los minutos."""
    formulario = CorreccionForm(request.POST)
    if not formulario.is_valid():
        errores = [e for lista_ in formulario.errors.values() for e in lista_]
        messages.error(request, " ".join(errores))
        trabajador = request.POST.get("trabajador", "")
        return redirect("personal:ficha", id_=int(trabajador)) if trabajador.isdigit() else redirect("personal:lista")
    datos = formulario.cleaned_data
    try:
        cliente_api.corregir_jornada(request, id_, {
            "entrada": datos["entrada"].strftime("%Y-%m-%dT%H:%M:00-05:00"),
            "salida": datos["salida"].strftime("%Y-%m-%dT%H:%M:00-05:00"), "motivo": datos["motivo"].strip()})
    except ErrorApi as error:
        messages.error(request, str(error))
    else:
        messages.success(request, "Jornada corregida; los minutos se recalcularon.")
    return redirect("personal:ficha", id_=datos["trabajador"])


def _lunes(texto: str | None) -> date:
    try:
        dia = date.fromisoformat(texto)
    except (TypeError, ValueError):
        dia = localdate()
    return dia - timedelta(days=dia.weekday())


@requiere_rol("ADMIN")
def programacion(request: HttpRequest) -> HttpResponse:
    """Cuadrícula semanal: Mañana, Tarde, Noche o descanso por trabajador y día."""
    lunes = _lunes(request.POST.get("semana") or request.GET.get("semana"))
    domingo = lunes + timedelta(days=6)
    filas = cliente_api.programacion(request, lunes.isoformat(), domingo.isoformat())
    if request.method == "POST":
        cambios = errores = 0
        for fila in filas:
            for dia in fila["dias"]:
                campo = f"c_{fila['trabajadorId']}_{dia['fecha']}"
                if dia["trabajada"] or campo not in request.POST:
                    continue
                elegido = int(request.POST[campo]) if request.POST[campo].isdigit() else None
                if elegido == dia["turnoId"]:
                    continue
                try:
                    cliente_api.programar(request, fila["trabajadorId"], dia["fecha"], elegido,
                                          request.POST.get("motivo", "").strip() or None)
                    cambios += 1
                except ErrorApi as error:
                    errores += 1
                    messages.error(request, f"{fila['nombre']}, {dia['fecha']}: {error}")
        if cambios:
            messages.success(request, f"Programación guardada ({cambios} {'día' if cambios == 1 else 'días'}).")
        elif not errores:
            messages.info(request, "No había cambios que guardar.")
        return redirect(f"{reverse('personal:programacion')}?semana={lunes.isoformat()}")
    return render(request, "personal/programacion.html", {
        "filas": filas, "lunes": lunes, "domingo": domingo, "anterior": lunes - timedelta(days=7),
        "siguiente": lunes + timedelta(days=7),
        "turnos": [(t["id"], f"{t['nombre']} {t['horaInicio'][:5]}–{t['horaFin'][:5]}")
                   for t in _o_aviso(request, lambda: cliente_api.turnos(request), [])],
        "fechas": [lunes + timedelta(days=i) for i in range(7)], "seccion": "programacion"})


@requiere_rol("ADMIN")
def copiar_semana(request: HttpRequest) -> HttpResponse:
    lunes = _lunes(request.POST.get("semana"))
    if request.method == "POST":
        try:
            cliente_api.copiar_semana(request, lunes.isoformat())
        except ErrorApi as error:
            messages.error(request, str(error))
        else:
            messages.success(request, "Se copió la semana anterior (los días ya trabajados o pasados no cambian).")
    return redirect(f"{reverse('personal:programacion')}?semana={lunes.isoformat()}")


@requiere_rol("ADMIN")
def anomalias(request: HttpRequest) -> HttpResponse:
    desde, hasta = _periodo(request)
    return render(request, "personal/anomalias.html", {
        "anomalias": _o_aviso(request, lambda: cliente_api.anomalias(request, desde, hasta), []),
        "desde": desde, "hasta": hasta,
        "periodos": _periodos_rapidos(), "seccion": "personal"})


@requiere_rol("ADMIN")
def resumen_csv(request: HttpRequest) -> HttpResponse:
    """El resumen del período para planillas."""
    desde, hasta = _periodo(request)
    respuesta = HttpResponse(content_type="text/csv; charset=utf-8")
    respuesta["Content-Disposition"] = f'attachment; filename="personal-{desde}-a-{hasta}.csv"'
    respuesta.write("\ufeff")  # BOM: Excel abre bien las tildes
    escritor = csv.writer(respuesta)
    escritor.writerow(["Período", desde, hasta])
    escritor.writerow(["Trabajador", "DNI", "Usuario", "Días programados", "Días trabajados", "Días faltados",
                       "Min. programados", "Min. trabajados", "Min. extra", "Min. en falta", "Min. de tardanza",
                       "Tardanzas", "Promedio min/día", "Calificación"])
    for f in _o_aviso(request, lambda: cliente_api.resumen(request, desde, hasta), []):
        escritor.writerow([f["nombre"], f["dni"], f["usuario"], f["diasProgramados"], f["diasTrabajados"],
                           f["diasFaltados"], f["minutosProgramados"], f["minutosTrabajados"], f["minutosExtra"],
                           f["minutosFalta"], f["minutosTardanza"], f["tardanzas"], f["promedioMinutosPorDia"],
                           f["calificacion"]])
    return respuesta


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
