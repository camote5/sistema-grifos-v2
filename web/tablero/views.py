"""
Panel del administrador y del dueño (prototipo "Panel de control central"): resumen en vivo de la
estación elegida, cajas, comprobantes y reportes. El dueño ve lo mismo; solo el administrador
cierra cajas y anula comprobantes.
"""
import csv
import secrets
from decimal import Decimal, InvalidOperation

from django.contrib import messages
from django.http import HttpRequest, HttpResponse, JsonResponse
from django.shortcuts import redirect, render
from django.utils import timezone
from django.views.decorators.http import require_POST

from acceso.cliente_api import ApiNoDisponible, ErrorApi
from acceso.decoradores import requiere_rol, requiere_sesion

from . import cliente_api
from .templatetags.formato import unidad

PANEL = ("ADMIN", "DUENO")
ESTADOS_CAJA = {"ENTREGADO": "Por cerrar", "ABIERTO": "Abiertas", "CERRADO": "Cerradas"}


def _estacion(request: HttpRequest) -> int | None:
    return request.session.get("estacion_id")


def _colores(nombres) -> dict:
    """Un color fijo por combustible, el mismo en todas las tarjetas."""
    return {nombre: i % 6 for i, nombre in enumerate(sorted(set(nombres)))}


@requiere_sesion
def inicio(request: HttpRequest) -> HttpResponse:
    """El operador va a su terminal; el administrador y el dueño, al resumen."""
    if request.session.get("rol") == "OPERADOR":
        return redirect("playa:terminal")
    return redirect("tablero:resumen")


def salud(request: HttpRequest) -> JsonResponse:
    """Salud del panel: responde y alcanza a la API."""
    try:
        api = cliente_api.salud()
    except (ErrorApi, ApiNoDisponible):
        return JsonResponse({"estado": "SIN_API", "aplicacion": "grifo-panel"}, status=503)
    return JsonResponse({"estado": "OK", "aplicacion": "grifo-panel", "api": api.get("estado", "OK")})


def _datos_resumen(request: HttpRequest) -> dict:
    vivo = cliente_api.en_vivo(request, _estacion(request))
    precios = {p["nombre"]: p for p in cliente_api.combustibles(request)}
    colores = _colores([t["producto"] for t in vivo["tanques"]] + list(precios))
    medios = vivo["hoy"]["porMedioDePago"]
    total = vivo["hoy"]["total"] or Decimal(0)
    reparto = [{"medio": nombre, "monto": medios.get(clave, Decimal(0)),
                "porcentaje": round(medios.get(clave, Decimal(0)) * 100 / total) if total else 0, "color": i}
               for i, (clave, nombre) in enumerate([("EFECTIVO", "Efectivo"), ("TARJETA", "Tarjeta"),
                                                    ("BILLETERA", "Billetera digital"), ("CREDITO", "Crédito")])]
    tanques = [dict(t, color=colores.get(t["producto"], 0), precio=precios.get(t["producto"]),
                    porcentaje_barra=max(0, min(100, t["porcentaje"]))) for t in vivo["tanques"]]
    return {
        "vivo": vivo,
        "tanques": tanques,
        "reparto": reparto,
        "colores": colores,
        "islas_operativas": sum(1 for i in vivo["islas"] if i["activa"] and i["surtidoresOperativos"] > 0),
        "personal": sum(len(i["operadores"]) for i in vivo["islas"]) or len(vivo["cajasAbiertas"]),
        "capacidad": sum(t["capacidadGal"] for t in vivo["tanques"]),
        "stock": sum(max(t["stockGal"], 0) for t in vivo["tanques"]),
        "niveles_por_unidad": _niveles_por_unidad(vivo["tanques"]),
    }


def _niveles_por_unidad(tanques: list[dict]) -> list[dict]:
    """Stock y capacidad sumados por unidad del combustible: galones y m³ no se suman."""
    por_unidad: dict[str, dict] = {}
    for t in tanques:
        total = por_unidad.setdefault(t.get("unidad") or "GAL", {"unidad": t.get("unidad") or "GAL", "stock": 0,
                                                                 "capacidad": 0})
        total["stock"] += max(t["stockGal"], 0)
        total["capacidad"] += t["capacidadGal"]
    return list(por_unidad.values())


@requiere_rol(*PANEL)
def resumen(request: HttpRequest) -> HttpResponse:
    if not _estacion(request):
        messages.info(request, "Registra una estación para empezar.")
        return redirect("configuracion:estaciones")
    return render(request, "tablero/resumen.html", dict(_datos_resumen(request), seccion="resumen",
                                                         hoy=timezone.localdate()))


@requiere_rol(*PANEL)
def en_vivo(request: HttpRequest) -> HttpResponse:
    """El bloque que el resumen refresca cada 10 segundos."""
    return render(request, "tablero/_en_vivo.html", _datos_resumen(request))


@require_POST
@requiere_rol(*PANEL)
def cambiar_precio(request: HttpRequest, producto_id: int) -> HttpResponse:
    precio = request.POST.get("precio", "").strip()
    try:
        Decimal(precio)
        producto = cliente_api.cambiar_precio(request, producto_id, precio)
    except InvalidOperation:
        messages.error(request, "Escribe el precio con números, por ejemplo 16.90.")
    except ErrorApi as error:
        messages.error(request, str(error))
    else:
        messages.success(request, f"{producto['nombre']}: nuevo precio S/ {producto['precioVigente']} "
                                  f"por {unidad(producto.get('unidad'))}.")
    return redirect("tablero:resumen")


# ---------- cajas ----------

@requiere_rol(*PANEL)
def cajas(request: HttpRequest) -> HttpResponse:
    estado = request.GET.get("estado", "ENTREGADO")
    fecha = request.GET.get("fecha") or (timezone.localdate().isoformat() if estado == "CERRADO" else None)
    lista = cliente_api.cajas(request, estado=estado, fecha=fecha, estacionId=_estacion(request))
    return render(request, "tablero/cajas.html", {"cajas": lista, "estado": estado, "fecha": fecha,
                                                  "estados": ESTADOS_CAJA, "seccion": "cajas"})


@requiere_rol(*PANEL)
def caja(request: HttpRequest, caja_id: int) -> HttpResponse:
    if request.method == "POST":
        if request.session.get("rol") != "ADMIN":
            return render(request, "acceso/sin_permiso.html", status=403)
        contado = request.POST.get("efectivoContado", "").strip()
        try:
            Decimal(contado)
            cerrada = cliente_api.cerrar_caja(request, caja_id, contado, request.POST.get("observacion", "").strip())
        except InvalidOperation:
            messages.error(request, "Escribe el efectivo contado con números.")
        except ErrorApi as error:
            messages.error(request, str(error))
        else:
            diferencia = cerrada["diferencia"]
            texto = "cuadra exacto" if diferencia == 0 else (f"sobran S/ {diferencia}" if diferencia > 0
                                                           else f"faltan S/ {-diferencia}")
            messages.success(request, f"Caja de {cerrada['operadorNombre']} cerrada: {texto}.")
            return redirect("tablero:caja", caja_id=caja_id)
    return render(request, "tablero/caja.html", {"caja": cliente_api.caja(request, caja_id), "seccion": "cajas"})


# ---------- comprobantes ----------

@requiere_rol(*PANEL)
def comprobantes(request: HttpRequest) -> HttpResponse:
    fecha = request.GET.get("fecha") or timezone.localdate().isoformat()
    estado = request.GET.get("estado") or None
    tipo = request.GET.get("tipo") or None
    lista = cliente_api.comprobantes(request, fecha=fecha, estado=estado, tipo=tipo, estacionId=_estacion(request))
    return render(request, "tablero/comprobantes.html", {
        "comprobantes": lista, "fecha": fecha, "estado": estado, "tipo": tipo, "seccion": "comprobantes",
        "estados": ["PENDIENTE", "ENVIADO", "ACEPTADO", "OBSERVADO", "RECHAZADO", "ANULADO"]})


@require_POST
@requiere_rol("ADMIN")
def reintentar(request: HttpRequest, comprobante_id: int) -> HttpResponse:
    try:
        c = cliente_api.reintentar(request, comprobante_id)
    except ErrorApi as error:
        messages.error(request, str(error))
    else:
        messages.success(request, f"{c['numeroCompleto']}: {c['estado'].lower()}.")
    return redirect(request.POST.get("siguiente") or "tablero:comprobantes")


@require_POST
@requiere_rol("ADMIN")
def anular(request: HttpRequest, comprobante_id: int) -> HttpResponse:
    descripcion = request.POST.get("descripcion", "").strip()
    if not descripcion:
        messages.error(request, "Indica por qué se anula.")
        return redirect(request.POST.get("siguiente") or "tablero:comprobantes")
    try:
        nota = cliente_api.anular(request, comprobante_id, request.POST.get("motivo", "01"), descripcion)
    except ErrorApi as error:
        messages.error(request, str(error))
    else:
        messages.success(request, f"Se emitió la nota de crédito {nota['numeroCompleto']} "
                                  f"({nota['estado'].lower()}). La venta quedó anulada.")
    return redirect(request.POST.get("siguiente") or "tablero:comprobantes")


# ---------- reportes ----------

@requiere_rol(*PANEL)
def reportes(request: HttpRequest) -> HttpResponse:
    tipo = request.GET.get("tipo", "diario")
    if tipo not in ("diario", "semanal", "mensual"):
        tipo = "diario"
    clave = request.GET.get("clave") or None
    alcance = request.GET.get("alcance", "estacion")
    estacion = _estacion(request) if alcance == "estacion" else None
    try:
        reporte = cliente_api.reporte(request, tipo, clave, estacion)
    except ErrorApi as error:
        messages.error(request, str(error))
        reporte = cliente_api.reporte(request, tipo, None, estacion)
    if request.GET.get("formato") == "csv":
        return _csv(reporte)
    return render(request, "tablero/reportes.html", {"reporte": reporte, "tipo": tipo, "alcance": alcance,
                                                     "seccion": "reportes"})


def _csv(reporte: dict) -> HttpResponse:
    p = reporte["periodo"]
    respuesta = HttpResponse(content_type="text/csv; charset=utf-8")
    respuesta["Content-Disposition"] = f'attachment; filename="reporte-{p["tipo"].lower()}-{p["clave"]}.csv"'
    respuesta.write("﻿")  # BOM: Excel abre bien las tildes
    escritor = csv.writer(respuesta)
    v = reporte["ventas"]
    escritor.writerow(["Reporte", p["tipo"], p["clave"], p.get("estacionCodigo") or "Todas las estaciones"])
    escritor.writerow([])
    escritor.writerow(["Ventas", "Anuladas", "Total", "Gravada", "IGV"])
    escritor.writerow([v["cantidad"], v["anuladas"], v["total"], v["gravada"], v["igv"]])
    escritor.writerow([])
    escritor.writerow(["Medio de pago", "Monto"])
    for medio, monto in v["porMedioDePago"].items():
        escritor.writerow([medio, monto])
    escritor.writerow([])
    escritor.writerow(["Combustible", "Cantidad", "Unidad", "Importe"])
    for prod in reporte["combustible"]["porProducto"]:
        escritor.writerow([prod["nombre"], prod["galones"], unidad(prod.get("unidad")), prod["importe"]])
    escritor.writerow([])
    # Una columna numérica por unidad: galones y m³ no se suman, y así la hoja de cálculo sí los suma.
    escritor.writerow(["Operador", "Ventas", "Total", "gal", "L", "m³", "Terminales"])
    for op in reporte["operadores"]:
        por_unidad = {v["unidad"]: v["cantidad"] for v in op.get("volumenes") or [{"unidad": "GAL", "cantidad": op["galones"]}]}
        escritor.writerow([op["nombre"], op["ventas"], op["total"], *(por_unidad.get(u, "") for u in ("GAL", "L", "M3")),
                           " ".join(op["terminales"])])
    escritor.writerow([])
    escritor.writerow(["Caja", "Operador", "Turno", "Esperado", "Contado", "Diferencia"])
    for c in reporte["cajas"]["cierres"]:
        escritor.writerow([c["cajaId"], c["operador"], c["turno"], c["esperado"], c["contado"], c["diferencia"]])
    return respuesta


CONSULTAS_DEL_ASISTENTE = {"asistencia": "asistencia", "horario": "horario", "anomalias": "anomalías",
                           "ventas": "ventas", "tanques": "tanques", "merma": "merma",
                           "ventas_operador": "ventas del operador",
                           "sesiones_operador": "sesiones del operador"}


def _pie_del_asistente(respuesta: dict) -> str:
    """Debajo de cada respuesta: quién la redactó y qué consulta usó (fuera de alcance no nombra ninguna)."""
    origen = ("Redactado por la IA con cifras verificadas" if respuesta.get("origen") == "modelo"
              else "Respuesta armada con los datos del sistema")
    consulta = CONSULTAS_DEL_ASISTENTE.get(respuesta.get("herramienta"))
    return f"{origen} · consulta {consulta}" if consulta else origen


@requiere_rol("ADMIN")
def asistente(request: HttpRequest) -> HttpResponse:
    """
    Asistente de IA del administrador (4.14), solo de consulta: horarios, asistencia, faltas, horas
    extra y en falta, anomalías, y también ventas, tanques y merma. Las cifras las verifica el servicio ia/.
    La página es un chat: asistente.js pregunta con Accept: application/json y guarda la conversación en
    el navegador; sin JavaScript, el formulario muestra la última pregunta con su respuesta.
    """
    pregunta = (request.POST.get("pregunta") or "").strip()[:500] if request.method == "POST" else ""
    respuesta, error = None, None
    estado = 200
    if pregunta:
        try:
            respuesta = cliente_api.preguntar_al_asistente(request, pregunta)
        except ApiNoDisponible:
            error = "El asistente no está disponible en este momento. Intenta en unos minutos."
            estado = 503
        except ErrorApi as e:
            error = str(e)
            estado = e.estado
    elif request.method == "POST":
        error = "Escribe tu pregunta."
        estado = 400
    ahora = timezone.localtime().strftime("%d/%m/%Y %H:%M")
    if request.method == "POST" and "application/json" in request.headers.get("Accept", ""):
        if error:
            return JsonResponse({"detail": error}, status=estado)
        return JsonResponse({"respuesta": respuesta.get("respuesta", ""), "pie": _pie_del_asistente(respuesta),
                             "fecha_hora": ahora})
    # Clave de la conversación guardada en el navegador: cambia en cada inicio de sesión.
    clave = request.session.setdefault("asistente_clave", secrets.token_hex(8))
    return render(request, "tablero/asistente.html", {"pregunta": pregunta, "respuesta": respuesta, "error": error,
                                                      "ahora": ahora, "clave": clave,
                                                      "pie": _pie_del_asistente(respuesta) if respuesta else "",
                                                      "seccion": "asistente"})
