"""
Configuración: estaciones (con su bloqueo remoto), terminales, clientes con crédito y los datos
de la empresa emisora. Consultar: administrador y dueño; cambiar: administrador (el dueño también
bloquea estaciones).
"""
import calendar
import re
import uuid
from datetime import date, timedelta
from decimal import Decimal

from django.contrib import messages
from django.http import HttpRequest, HttpResponse
from django.shortcuts import redirect, render
from django.utils.http import url_has_allowed_host_and_scheme, urlencode
from django.views.decorators.http import require_POST

from acceso.cliente_api import ErrorApi
from acceso.decoradores import requiere_rol

from . import cliente_api
from .forms import ClienteForm, EmpresaForm, EstacionForm


def _limpio(datos: dict) -> dict:
    return {k: (str(v) if isinstance(v, Decimal) else v) for k, v in datos.items()
            if v not in ("", None) or k in ("activo", "islaId")}


def _pasar_errores(formulario, error: ErrorApi) -> None:
    for campo, mensaje in error.errores.items():
        formulario.add_error(campo if campo in formulario.fields else None, mensaje)
    if not error.errores:
        formulario.add_error(None, str(error))


def _recargar_estaciones(request: HttpRequest) -> None:
    lista = [e for e in cliente_api.estaciones(request) if e["activo"]]
    request.session["estaciones"] = [{"id": e["id"], "codigo": e["codigo"], "nombre": e["nombre"]} for e in lista]
    if request.session.get("estacion_id") not in [e["id"] for e in lista]:
        request.session["estacion_id"] = lista[0]["id"] if lista else None


@require_POST
@requiere_rol("ADMIN", "DUENO")
def elegir_estacion(request: HttpRequest) -> HttpResponse:
    try:
        elegida = int(request.POST.get("estacion", ""))
    except ValueError:
        elegida = None
    if elegida in [e["id"] for e in request.session.get("estaciones", [])]:
        request.session["estacion_id"] = elegida
    siguiente = request.POST.get("siguiente", "")
    if not url_has_allowed_host_and_scheme(siguiente, allowed_hosts={request.get_host()}):
        siguiente = "/"
    return redirect(siguiente)


# ---------- estaciones ----------

@requiere_rol("ADMIN", "DUENO")
def estaciones(request: HttpRequest) -> HttpResponse:
    _recargar_estaciones(request)
    return render(request, "configuracion/estaciones.html", {
        "lista": cliente_api.estaciones(request), "empresa": cliente_api.empresa(request), "seccion": "estaciones"})


@requiere_rol("ADMIN")
def estacion(request: HttpRequest, id_: int | None = None) -> HttpResponse:
    actual = cliente_api.estacion(request, id_) if id_ else None
    formulario = EstacionForm(request.POST or None, initial=actual or {"activo": True}, edicion=bool(actual))
    if request.method == "POST" and formulario.is_valid():
        try:
            guardada = (cliente_api.editar_estacion(request, id_, _limpio(formulario.cleaned_data)) if actual
                        else cliente_api.crear_estacion(request, _limpio(formulario.cleaned_data)))
        except ErrorApi as error:
            _pasar_errores(formulario, error)
        else:
            _recargar_estaciones(request)
            messages.success(request, f"Estación {guardada['codigo']} guardada."
                             + ("" if actual else " Ya tiene sus series de boletas, facturas y notas de crédito."))
            return redirect("configuracion:estaciones")
    return render(request, "configuracion/formulario.html", {
        "formulario": formulario, "seccion": "estaciones", "volver": "configuracion:estaciones",
        "titulo": f"Editar {actual['nombre']}" if actual else "Nueva estación"})


@require_POST
@requiere_rol("ADMIN", "DUENO")
def bloqueo(request: HttpRequest, id_: int) -> HttpResponse:
    bloquear = request.POST.get("bloquear") == "1"
    try:
        e = cliente_api.bloqueo(request, id_, bloquear, request.POST.get("motivo", "").strip() or None)
    except ErrorApi as error:
        messages.error(request, str(error))
    else:
        messages.success(request, f"{e['nombre']}: " + ("bloqueada, no se puede vender." if bloquear
                                                        else "desbloqueada, ya se puede vender."))
    return redirect("configuracion:estaciones")


@requiere_rol("ADMIN")
def empresa(request: HttpRequest) -> HttpResponse:
    actual = cliente_api.empresa(request)
    formulario = EmpresaForm(request.POST or None, initial=actual)
    if request.method == "POST" and formulario.is_valid():
        try:
            cliente_api.guardar_empresa(request, _limpio(formulario.cleaned_data))
        except ErrorApi as error:
            _pasar_errores(formulario, error)
        else:
            messages.success(request, "Datos de la empresa guardados.")
            return redirect("configuracion:estaciones")
    return render(request, "configuracion/formulario.html", {
        "formulario": formulario, "seccion": "estaciones", "volver": "configuracion:estaciones",
        "titulo": "Empresa emisora",
        "ayuda": "Estos datos salen en cada comprobante. Sin ellos no se puede enviar nada a SUNAT."})


# ---------- terminales ----------

@requiere_rol("ADMIN", "DUENO")
def terminales(request: HttpRequest) -> HttpResponse:
    """
    Las terminales numeradas de cada isla (V14), en cuadros: cada una lleva a su detalle. Se activan
    con la solicitud del equipo, no aquí.
    """
    por_isla: dict[str, list] = {}
    terminales_ = cliente_api.terminales(request, request.session.get("estacion_id"))
    for t in sorted(terminales_, key=lambda t: (t.get("numero") or 99, t["codigo"])):
        por_isla.setdefault(t.get("islaCodigo") or "Sin isla", []).append(t)
    return render(request, "configuracion/terminales.html", {"por_isla": por_isla, "seccion": "terminales"})


MOTIVOS_DE_FIN = {"SALIDA": "Salió", "CERRADA_ADMIN": "Cerrada por el administrador", "VENCIDA": "Venció",
                  "RECHAZADA": "Ingreso rechazado"}
DIA = re.compile(r"[0-9]{4}-[0-9]{2}-[0-9]{2}")


def _dia(texto: str | None) -> str | None:
    """Una fecha AAAA-MM-DD válida, o None: lo demás no se envía a la API."""
    if not texto or not DIA.fullmatch(texto):
        return None
    try:
        date.fromisoformat(texto)
    except ValueError:
        return None
    return texto


@requiere_rol("ADMIN", "DUENO")
def terminal(request: HttpRequest, terminal_id: int) -> HttpResponse:
    """
    Una terminal (V22): quién trabaja ahora, el equipo vinculado y los que tuvo, y su historial de inicios
    de sesión por rango de fechas. El administrador saca al operador, desactiva la terminal o desvincula
    el equipo; el dueño solo consulta.
    """
    if request.method == "POST" and request.session.get("rol") == "ADMIN":
        accion = request.POST.get("accion")
        try:
            if accion == "desvincular":
                cliente_api.desvincular_terminal(request, terminal_id)
                messages.success(request, "Se desvinculó el equipo. La terminal queda sin activar hasta que "
                                          "apruebes otro equipo.")
            elif accion == "sacar":
                cliente_api.cerrar_sesion(request, int(request.POST["sesion"]))
                messages.success(request, "Se cerró la sesión del operador en esta terminal.")
            elif accion == "estado":
                actual = cliente_api.terminal(request, terminal_id)
                cliente_api.editar_terminal(request, terminal_id, {
                    "nombre": actual["nombre"], "islaId": actual.get("islaId"),
                    "activo": request.POST.get("activo") == "1"})
                messages.success(request, "Terminal actualizada.")
        except ErrorApi as error:
            messages.error(request, str(error))
        except (KeyError, ValueError):
            messages.error(request, "No se pudo completar la acción.")
        return redirect("configuracion:terminal", terminal_id=terminal_id)
    datos = cliente_api.terminal(request, terminal_id)
    equipos = cliente_api.equipos_de_terminal(request, terminal_id)
    desde, hasta = _dia(request.GET.get("desde")), _dia(request.GET.get("hasta"))
    error_rango = None
    try:
        sesiones = cliente_api.sesiones_de_terminal(request, terminal_id, desde, hasta)
    except ErrorApi as error:
        if error.estado != 422:
            raise
        sesiones, error_rango = [], str(error)
    for s in sesiones:
        s["motivo_texto"] = MOTIVOS_DE_FIN.get(s.get("motivoFin") or "", s.get("motivoFin") or "")
    return render(request, "configuracion/terminal.html", {
        "terminal": datos, "equipos": equipos, "sesiones": sesiones, "desde": desde or "", "hasta": hasta or "",
        "error_rango": error_rango, "seccion": "terminales"})


# ---------- clientes ----------

ENTIDADES = {"ISLA": "Islas", "SURTIDOR": "Surtidores", "MANGUERA": "Mangueras", "TANQUE": "Tanques",
             "PRODUCTO": "Combustibles"}


@requiere_rol("ADMIN")
def solicitudes(request: HttpRequest) -> HttpResponse:
    """
    Ingresos de operadores a las terminales que esperan aprobación (docs/v2/backend.md, 4.2) y
    equipos que piden activarse como terminal (4.1): el administrador les asigna la terminal y su
    código se muestra aquí una sola vez, para entregarlo al personal.
    """
    codigo = None
    accion = request.POST.get("accion")
    if request.method == "POST" and accion in ("aprobar_equipo", "rechazar_equipo"):
        solicitud = int(request.POST["solicitud"])
        try:
            if accion == "aprobar_equipo":
                codigo = cliente_api.aprobar_activacion(request, solicitud, int(request.POST["terminal"]))
            else:
                cliente_api.rechazar_activacion(request, solicitud, request.POST.get("motivo", "")[:200])
                messages.success(request, "Se rechazó la activación del equipo.")
                return redirect("configuracion:solicitudes")
        except (ErrorApi, ValueError, KeyError) as error:
            messages.error(request, str(error) if isinstance(error, ErrorApi) else "Elige la terminal del equipo.")
            return redirect("configuracion:solicitudes")
    elif request.method == "POST":
        sesion = int(request.POST["sesion"])
        try:
            if request.POST.get("accion") == "aprobar":
                s = cliente_api.aprobar_ingreso(request, sesion)
                messages.success(request, f"{s['nombre']} ya puede trabajar en la terminal {s['terminalCodigo']}.")
            else:
                s = cliente_api.rechazar_ingreso(request, sesion, request.POST.get("motivo", "")[:200])
                messages.success(request, f"Se rechazó el ingreso de {s['nombre']}.")
        except ErrorApi as error:
            messages.error(request, str(error))
        return redirect("configuracion:solicitudes")
    estacion_id = request.session.get("estacion_id")
    terminales = [t for t in cliente_api.terminales(request, estacion_id) if t.get("numero") and t["activo"]]
    return render(request, "configuracion/solicitudes.html", {
        "solicitudes": cliente_api.solicitudes(request, estacion_id), "equipos": cliente_api.activaciones(request),
        "terminales": sorted(terminales, key=lambda t: t["numero"]), "codigo": codigo, "seccion": "solicitudes"})


@requiere_rol("ADMIN", "DUENO")
def historial(request: HttpRequest) -> HttpResponse:
    """Quién registró, corrigió o eliminó la configuración, con los datos antes y después (4.11)."""
    entidad = request.GET.get("entidad")
    entidad = entidad if entidad in ENTIDADES else None
    cambios = cliente_api.historial_configuracion(request, entidad)
    for cambio in cambios:
        claves = list(dict.fromkeys([*(cambio.get("antes") or {}), *(cambio.get("despues") or {})]))
        cambio["campos"] = [{"campo": c, "antes": (cambio.get("antes") or {}).get(c),
                             "despues": (cambio.get("despues") or {}).get(c)} for c in claves]
    return render(request, "configuracion/historial.html", {"cambios": cambios, "entidad": entidad,
                                                            "entidades": ENTIDADES, "seccion": "historial"})


@requiere_rol("ADMIN", "DUENO")
def clientes(request: HttpRequest) -> HttpResponse:
    q = request.GET.get("q") or None
    return render(request, "configuracion/clientes.html", {"clientes": cliente_api.clientes(request, q),
                                                           "q": q or "", "seccion": "clientes"})


@requiere_rol("ADMIN")
def cliente(request: HttpRequest, id_: int | None = None) -> HttpResponse:
    actual = cliente_api.cliente(request, id_) if id_ else None
    formulario = ClienteForm(request.POST or None, initial=actual or {"activo": True, "limiteCredito": 0},
                             edicion=bool(actual))
    if request.method == "POST" and formulario.is_valid():
        try:
            guardado = (cliente_api.editar_cliente(request, id_, _limpio(formulario.cleaned_data)) if actual
                        else cliente_api.crear_cliente(request, _limpio(formulario.cleaned_data)))
        except ErrorApi as error:
            _pasar_errores(formulario, error)
        else:
            messages.success(request, f"{guardado['razonSocial']} guardado.")
            return redirect("configuracion:clientes")
    return render(request, "configuracion/formulario.html", {
        "formulario": formulario, "seccion": "clientes", "volver": "configuracion:clientes",
        "titulo": actual["razonSocial"] if actual else "Nuevo cliente con crédito"})


# ---------- líneas de crédito (docs/v2/backend.md 4.15) ----------

ESTADOS_LINEA = {"ACTIVA": "Activa", "SUSPENDIDA": "Suspendida", "DESHABILITADA": "Deshabilitada"}
MEDIOS_COBRO = [("EFECTIVO", "Efectivo"), ("TRANSFERENCIA", "Transferencia"), ("DEPOSITO", "Depósito"),
                ("TARJETA", "Tarjeta"), ("BILLETERA", "Billetera digital")]


# Solo dígitos ASCII y sin salto de línea al final: se compara con fullmatch.
MES = re.compile(r"[0-9]{4}-(0[1-9]|1[0-2])")


def _a_credito(id_: int, mes: str | None = None) -> HttpResponse:
    destino = redirect("configuracion:credito", id_=id_)
    if mes:
        destino["Location"] += "?" + urlencode({"mes": mes})
    return destino


def _texto(request: HttpRequest, campo: str) -> str | None:
    valor = (request.POST.get(campo) or "").strip()
    return valor or None


@requiere_rol("ADMIN", "DUENO")
def credito(request: HttpRequest, id_: int) -> HttpResponse:
    mes = request.GET.get("mes") or None
    if mes and not MES.fullmatch(mes):
        messages.error(request, "El mes debe tener la forma AAAA-MM: se muestra el mes actual.")
        mes = None
    try:
        cuenta = cliente_api.cuenta(request, id_, mes)
    except ErrorApi as error:
        messages.error(request, str(error))
        cuenta = {}
        if mes:
            try:
                cuenta = cliente_api.cuenta(request, id_, None)
            except ErrorApi:
                pass
    return render(request, "configuracion/linea_credito.html", {
        "cliente": cliente_api.cliente(request, id_), "linea": cliente_api.linea(request, id_), "cuenta": cuenta,
        "periodos": cliente_api.periodos(request, id_), "unidades": cliente_api.unidades(request, id_),
        "productos": cliente_api.productos(request), "estados": ESTADOS_LINEA, "medios": MEDIOS_COBRO,
        "mes": str(cuenta.get("mes", ""))[:7], "hoy": date.today().isoformat(), "seccion": "clientes",
        # Un uuid por formulario de pago: un doble envío lo registra la API una sola vez.
        "uuid_pago": uuid.uuid4()})


@requiere_rol("ADMIN")
@require_POST
def credito_linea(request: HttpRequest, id_: int) -> HttpResponse:
    datos = {"estado": _texto(request, "estado"), "limite": _texto(request, "limite"), "motivo": _texto(request, "motivo")}
    try:
        cliente_api.cambiar_linea(request, id_, datos)
    except ErrorApi as error:
        messages.error(request, str(error))
    else:
        messages.success(request, "Línea de crédito actualizada.")
    return _a_credito(id_)


# Lo mismo que acepta la API; un archivo mayor lo corta el servidor con un 413 sin mensaje en español.
MAXIMO_ADJUNTO = 5 * 1024 * 1024


@requiere_rol("ADMIN")
@require_POST
def credito_pago(request: HttpRequest, id_: int) -> HttpResponse:
    datos = {"monto": _texto(request, "monto"), "medio": _texto(request, "medio"),
             "referencia": _texto(request, "referencia"), "observacion": _texto(request, "observacion")}
    if _texto(request, "uuid"):
        datos["uuid"] = _texto(request, "uuid")
    try:
        pago = cliente_api.pagar(request, id_, datos)
    except ErrorApi as error:
        messages.error(request, str(error))
        return _a_credito(id_, request.POST.get("mes"))
    messages.success(request, f"Pago de S/ {Decimal(datos['monto']):.2f} registrado.")
    # El pago ya quedó: un adjunto que falla se avisa aparte, para que no se vuelva a registrar el pago.
    for archivo in request.FILES.getlist("archivo"):
        if archivo.size > MAXIMO_ADJUNTO:
            messages.error(request, f"{archivo.name} no se adjuntó: pesa más de 5 MB. Puedes adjuntarlo después.")
            continue
        try:
            cliente_api.adjuntar(request, id_, "pagos", pago["id"], archivo)
        except ErrorApi as error:
            messages.error(request, f"{archivo.name} no se adjuntó: {error}. Puedes adjuntarlo después.")
    return _a_credito(id_, request.POST.get("mes"))


@requiere_rol("ADMIN")
@require_POST
def credito_anular_pago(request: HttpRequest, id_: int, pago_id: int) -> HttpResponse:
    try:
        cliente_api.anular_pago(request, id_, pago_id, request.POST.get("motivo", "").strip())
    except ErrorApi as error:
        messages.error(request, str(error))
    else:
        messages.success(request, "Pago anulado: la deuda volvió a subir.")
    return _a_credito(id_, request.POST.get("mes"))


@requiere_rol("ADMIN")
@require_POST
def credito_adjunto(request: HttpRequest, id_: int, de: str, registro_id: int) -> HttpResponse:
    if de not in ("pagos", "devoluciones"):
        return redirect("configuracion:credito", id_=id_)
    try:
        for archivo in request.FILES.getlist("archivo"):
            cliente_api.adjuntar(request, id_, de, registro_id, archivo)
    except ErrorApi as error:
        messages.error(request, str(error))
    else:
        messages.success(request, "Documento adjuntado.")
    return _a_credito(id_, request.POST.get("mes"))


@requiere_rol("ADMIN")
@require_POST
def credito_devolucion(request: HttpRequest, id_: int, devolucion_id: int) -> HttpResponse:
    try:
        cliente_api.registrar_devolucion(request, id_, devolucion_id, {"medio": _texto(request, "medio"),
                                                                       "referencia": _texto(request, "referencia")})
    except ErrorApi as error:
        messages.error(request, str(error))
    else:
        messages.success(request, "Devolución registrada.")
    return _a_credito(id_, request.POST.get("mes"))


@requiere_rol("ADMIN")
@require_POST
def credito_unidad(request: HttpRequest, id_: int, unidad_id: int | None = None) -> HttpResponse:
    productos = request.POST.getlist("productos")
    if not all(p.isdigit() for p in productos):
        messages.error(request, "Elige los combustibles de la lista.")
        return _a_credito(id_)
    datos = {"placa": _texto(request, "placa"), "descripcion": _texto(request, "descripcion"),
             "topePorCarga": _texto(request, "topePorCarga"), "topePorDia": _texto(request, "topePorDia"),
             "productos": [int(p) for p in productos],
             "activa": request.POST.get("activa", "1") == "1"}
    try:
        unidad = cliente_api.guardar_unidad(request, id_, unidad_id, datos)
    except ErrorApi as error:
        messages.error(request, str(error))
    else:
        messages.success(request, f"Placa {unidad['placa']} guardada.")
    return _a_credito(id_)


def _archivo(contenido: bytes, cabeceras: dict) -> HttpResponse:
    respuesta = HttpResponse(contenido, content_type=cabeceras.get("Content-Type", "application/octet-stream"))
    if cabeceras.get("Content-Disposition"):
        respuesta["Content-Disposition"] = cabeceras["Content-Disposition"]
    return respuesta


@requiere_rol("ADMIN", "DUENO")
def credito_documento(request: HttpRequest, id_: int, documento_id: int) -> HttpResponse:
    try:
        return _archivo(*cliente_api.documento(request, id_, documento_id))
    except ErrorApi as error:
        messages.error(request, str(error))
        return _a_credito(id_)


@requiere_rol("ADMIN", "DUENO")
def credito_descarga(request: HttpRequest, id_: int) -> HttpResponse:
    """Los comprobantes del día, la semana (lunes a domingo) o el mes de la fecha elegida."""
    try:
        fecha = date.fromisoformat(request.GET.get("fecha") or date.today().isoformat())
    except ValueError:
        fecha = date.today()
    rango = request.GET.get("rango", "dia")
    if rango == "mes":
        desde = fecha.replace(day=1)
        hasta = fecha.replace(day=calendar.monthrange(fecha.year, fecha.month)[1])
    elif rango == "semana":
        desde = fecha - timedelta(days=fecha.weekday())
        hasta = desde + timedelta(days=6)
    else:
        desde = hasta = fecha
    try:
        return _archivo(*cliente_api.descarga(request, id_, desde.isoformat(), hasta.isoformat()))
    except ErrorApi as error:
        messages.error(request, str(error))
        return _a_credito(id_)
