"""
Terminal de playa (prototipo "Terminal de ventas"). El operador abre su caja, vende y al final
entrega su caja. La pantalla se arma en el navegador (estaticos/js/terminal.js) con los datos de
la API, que pide a estas vistas: el navegador nunca habla directo con la API ni ve el token.
"""
import json
import time
from datetime import datetime
from decimal import Decimal, InvalidOperation

import segno
from django.contrib import messages
from django.core.serializers.json import DjangoJSONEncoder
from django.http import HttpRequest, HttpResponse, JsonResponse
from django.shortcuts import redirect, render
from django.views.decorators.http import require_GET, require_POST

from acceso import cliente_api as acceso_api
from acceso.cliente_api import ApiNoDisponible, ErrorApi
from acceso.decoradores import requiere_rol

from . import cliente_api

QUIENES_VENDEN = ("OPERADOR", "ADMIN")
# El token se renueva cuando le quedan menos de 15 minutos: un turno largo no obliga a volver a entrar.
MARGEN_DE_RENOVACION = 15 * 60


def _json(datos, estado: int = 200) -> JsonResponse:
    return JsonResponse(datos, status=estado, encoder=DjangoJSONEncoder, safe=False)


def _error_json(error: Exception) -> JsonResponse:
    if isinstance(error, ApiNoDisponible):
        return _json({"detail": "Sin conexión con el servidor. La venta no se registró; vuelve a intentar."}, 503)
    return _json({"detail": str(error), "errores": error.errores}, error.estado)


def _estado(request: HttpRequest) -> dict:
    panel = cliente_api.panel(request)
    caja = panel.get("caja")
    ventas = cliente_api.ventas_de_caja(request, caja["id"])[:8] if caja else []
    return {"panel": panel, "ventas": ventas}


def _jornada(request: HttpRequest) -> dict | None:
    """La jornada abierta para el contador de la barra; sin jornada (o sin API) no hay contador."""
    try:
        jornada = cliente_api.jornada(request)
    except (ErrorApi, ApiNoDisponible):
        return None
    if not isinstance(jornada, dict) or jornada.get("estado") != "ABIERTA":
        return None
    # Cuándo empieza el extra: la barra lo dice y el contador cambia el texto al llegar (4.14).
    if jornada.get("programada") and jornada.get("programadoFin") and jornada.get("ahora"):
        restan = (datetime.fromisoformat(jornada["programadoFin"])
                  - datetime.fromisoformat(jornada["ahora"])).total_seconds()
        jornada["fin_hhmm"] = jornada["programadoFin"][11:16]
        if restan <= 0:
            jornada["extra_desde"] = jornada["fin_hhmm"]
        else:
            jornada["segundos_para_extra"] = int(restan)
    return jornada


def _duracion(minutos: int) -> str:
    return f"{minutos // 60} h {minutos % 60} min"


@requiere_rol(*QUIENES_VENDEN)
def terminal(request: HttpRequest) -> HttpResponse:
    if not request.session.get("terminal"):
        return render(request, "playa/sin_terminal.html", status=403)
    estado = _estado(request)
    jornada = _jornada(request)
    if not estado["panel"].get("caja"):
        return render(request, "playa/abrir_caja.html", {"panel": estado["panel"], "jornada": jornada})
    return render(request, "playa/terminal.html", {"estado": estado, "panel": estado["panel"], "jornada": jornada})


def _renovar_si_vence(request: HttpRequest) -> None:
    """Mientras la terminal está abierta, pide un token nuevo antes de que venza el actual (4.14)."""
    vence = request.session.get("token_vence")
    if not vence or vence - time.time() > MARGEN_DE_RENOVACION:
        return
    try:
        respuesta = acceso_api.renovar(request)
    except (ErrorApi, ApiNoDisponible):
        return  # se reintenta en el siguiente refresco
    request.session["token"] = respuesta["token"]
    request.session["token_vence"] = time.time() + int(respuesta["expiraEnSegundos"])
    request.session.set_expiry(int(respuesta["expiraEnSegundos"]))


@require_GET
@requiere_rol(*QUIENES_VENDEN)
def estado(request: HttpRequest) -> JsonResponse:
    """Lo que la terminal refresca cada 10 segundos; de paso renueva el token si está por vencer."""
    _renovar_si_vence(request)
    try:
        return _json(_estado(request))
    except (ErrorApi, ApiNoDisponible) as error:
        return _error_json(error)


@require_POST
@requiere_rol(*QUIENES_VENDEN)
def vender(request: HttpRequest) -> JsonResponse:
    """Recibe la venta armada en el navegador y la registra en la API (con su uuid)."""
    try:
        cuerpo = json.loads(request.body)
    except ValueError:
        return _json({"detail": "La venta llegó incompleta."}, 400)
    try:
        return _json(cliente_api.vender(request, cuerpo), 201)
    except (ErrorApi, ApiNoDisponible) as error:
        return _error_json(error)


@require_GET
@requiere_rol(*QUIENES_VENDEN)
def documento(request: HttpRequest, numero: str) -> JsonResponse:
    try:
        return _json(cliente_api.documento(request, numero))
    except (ErrorApi, ApiNoDisponible) as error:
        return _error_json(error)


@require_POST
@requiere_rol(*QUIENES_VENDEN)
def abrir_caja(request: HttpRequest) -> HttpResponse:
    monto = request.POST.get("montoInicial", "").strip() or "0"
    try:
        Decimal(monto)
        cliente_api.abrir_caja(request, monto)
    except InvalidOperation:
        messages.error(request, "Escribe el fondo inicial con números, por ejemplo 200.00.")
    except ErrorApi as error:
        messages.error(request, str(error))
    else:
        messages.success(request, "Caja abierta. ¡Buen turno!")
    return redirect("playa:terminal")


@requiere_rol(*QUIENES_VENDEN)
def arqueo(request: HttpRequest) -> HttpResponse:
    """Resumen de la caja y entrega al final del turno."""
    panel = cliente_api.panel(request)
    if request.method == "POST":
        efectivo = request.POST.get("efectivoDeclarado", "").strip()
        try:
            Decimal(efectivo)
            caja = cliente_api.entregar_caja(request, efectivo, request.POST.get("observacion", "").strip())
        except InvalidOperation:
            messages.error(request, "Escribe el efectivo que entregas, por ejemplo 2380.00.")
        except ErrorApi as error:
            messages.error(request, str(error))
        else:
            return render(request, "playa/entregada.html", {"caja": caja, "panel": panel})
    return render(request, "playa/arqueo.html", {"panel": panel, "caja": panel.get("caja"),
                                                 "jornada": _jornada(request)})


@require_POST
@requiere_rol(*QUIENES_VENDEN)
def cerrar_turno(request: HttpRequest) -> HttpResponse:
    """«Cerrar turno»: la API cierra la sesión y la jornada; el panel vuelve a la pantalla de ingreso."""
    try:
        jornada = cliente_api.cerrar_turno(request)
    except ErrorApi as error:
        messages.error(request, str(error))
        return redirect("playa:terminal")
    except ApiNoDisponible:
        messages.error(request, "Sin conexión con el servidor. Tu turno sigue abierto; vuelve a intentar.")
        return redirect("playa:terminal")
    request.session.flush()
    messages.success(request, f"Cerraste tu turno: {_duracion(jornada.get('minutosTrabajados', 0))} trabajados.")
    return redirect("acceso:iniciar_sesion")


@requiere_rol(*QUIENES_VENDEN, "DUENO")
def ticket(request: HttpRequest, venta_id: int) -> HttpResponse:
    """Ticket para la impresora térmica, con el QR y el hash del comprobante."""
    venta = cliente_api.venta(request, venta_id)
    try:
        empresa = cliente_api.empresa(request)
    except ErrorApi:
        empresa = None
    comprobante = venta.get("comprobante") or {}
    qr = segno.make(comprobante["qr"], error="m").svg_inline(scale=3, border=0) if comprobante.get("qr") else None
    return render(request, "playa/ticket.html", {"venta": venta, "comprobante": comprobante, "empresa": empresa,
                                                 "qr": qr})
