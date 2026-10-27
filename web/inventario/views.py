"""
Pantallas de inventario del panel: islas (GRIFO-34), productos y tanques (GRIFO-28), de la
estación elegida en el panel (v2).

Todo se lee de la API y cada cambio se envía a la API, que valida las reglas (códigos
únicos, manguera de 1 a 8, tanque activo, crítico < mínimo < capacidad). Si la API
rechaza un dato, el error se muestra en el campo correspondiente.
"""
from collections.abc import Callable
from datetime import UTC, datetime, timedelta

from django.contrib import messages
from django.http import Http404, HttpRequest, HttpResponse
from django.shortcuts import redirect, render
from django.views.decorators.http import require_POST

from acceso.cliente_api import ErrorApi
from acceso.decoradores import requiere_rol

from . import cliente_api
from .forms import (IslaForm, MangueraForm, PrecioForm, ProductoCorreccionForm, ProductoEdicionForm, ProductoForm,
                    TanqueCorreccionForm, TanqueEdicionForm, TanqueForm, con_unidad)


def _pasar_errores_al_formulario(formulario, error: ErrorApi, campo_conflicto: str | None = None,
                                 campos: dict[str, str] | None = None) -> None:
    """
    400: cada error en su campo. 409: el dato repetido. Otros: error general del formulario.
    campos traduce los nombres de la API a los del formulario: {"capacidadGal": "capacidad"}.
    """
    if error.estado == 400 and error.errores:
        for campo, mensaje in error.errores.items():
            campo = (campos or {}).get(campo, campo)
            formulario.add_error(campo if campo in formulario.fields else None, mensaje)
    elif error.estado == 409 and campo_conflicto:
        formulario.add_error(campo_conflicto, error.problema.get("detail") or str(error))
    else:
        formulario.add_error(None, str(error))


# ---------- Corregir errores de registro (docs/v2/backend.md, 4.11) ----------

PLAZO_CORRECCION = timedelta(hours=1)


def corregible(dato: dict) -> bool:
    """
    Registrado hace menos de una hora: el panel ofrece corregirlo o eliminarlo. Quien decide es la
    API, que además revisa que no tenga movimientos; si los tiene, su mensaje se muestra al usuario.
    """
    creado = dato.get("creadoEn")
    return bool(creado) and datetime.now(UTC) - datetime.fromisoformat(creado) < PLAZO_CORRECCION


def _resultado(request: HttpRequest, accion: Callable[[], object], exito: str) -> bool:
    """Ejecuta la llamada a la API y deja el mensaje de éxito o el motivo del rechazo."""
    try:
        accion()
    except ErrorApi as error:
        if error.estado == 401:
            raise
        messages.error(request, str(error))
        return False
    messages.success(request, exito)
    return True


def _primer_error(formulario) -> str:
    return next(iter(formulario.errors.values()))[0]


def _pantalla(request: HttpRequest, estado: int = 200, **formularios) -> HttpResponse:
    """Dibuja el árbol de islas. formularios trae el que falló, con sus errores, para mostrarlo abierto."""
    islas = cliente_api.listar_islas(request)
    for isla in islas:
        isla["corregible"] = corregible(isla)
        for surtidor in isla["surtidores"]:
            surtidor["corregible"] = corregible(surtidor)
            for manguera in surtidor["mangueras"]:
                manguera["corregible"] = corregible(manguera)
            surtidor["posiciones"] = _posiciones(isla, surtidor)
            surtidor["lleno"] = len(surtidor["mangueras"]) >= 6
        isla["surtidor_siguiente"] = max((s.get("numero") or 0 for s in isla["surtidores"]), default=0) + 1
    es_admin = request.session.get("rol") == "ADMIN"
    ramales = cliente_api.ramales_libres(request) if es_admin else []
    contexto = {
        "islas": islas,
        "ramales": ramales,
        "form_isla": formularios.get("form_isla") or IslaForm(),
        "isla_siguiente": max((i.get("numero") or 0 for i in islas), default=0) + 1,
        "error_en": formularios.get("error_en"),
        "form_con_error": formularios.get("form_con_error"),
        "form_manguera": MangueraForm(ramales=ramales) if es_admin else None,
    }
    return render(request, "inventario/islas.html", contexto, status=estado)


def _posiciones(isla: dict, surtidor: dict) -> list[dict]:
    """Las 6 posiciones del bloque del surtidor (S2 → 7 a 12), con su manguera o libres (4.13)."""
    primero = 6 * ((surtidor.get("numero") or 1) - 1) + 1
    por_numero = {m["numero"]: m for m in surtidor["mangueras"]}
    isla_corta = str(isla["numero"]) if isla.get("numero") else isla["codigo"].removeprefix("I-")
    return [{"codigo": f"M-{n}-{isla_corta}", "manguera": por_numero.get(n)} for n in range(primero, primero + 6)]


@requiere_rol("ADMIN", "DUENO")
def lista_islas(request: HttpRequest) -> HttpResponse:
    return _pantalla(request)


@require_POST
@requiere_rol("ADMIN")
def crear_isla(request: HttpRequest) -> HttpResponse:
    """Agrega la isla siguiente con sus dos terminales (V14)."""
    try:
        isla = cliente_api.agregar_isla(request)
    except ErrorApi as error:
        if error.estado == 401:
            raise
        messages.error(request, str(error))
    else:
        n = isla["numero"]
        messages.success(request, f"Isla {isla['codigo']} agregada con las terminales {2 * n - 1} y {2 * n}.")
    return redirect("inventario:lista_islas")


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
    """El surtidor siguiente de la isla, con su bloque de 6 mangueras; el código lo pone la API (4.13)."""
    try:
        isla = cliente_api.agregar_surtidor(request, isla_id)
    except ErrorApi as error:
        if error.estado == 401:
            raise
        messages.error(request, str(error))
    else:
        messages.success(request, f"Surtidor {isla['surtidores'][-1]['codigo']} agregado." if isla.get("surtidores")
                         else "Surtidor agregado.")
    return redirect("inventario:lista_islas")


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
    ramales = cliente_api.ramales_libres(request)
    formulario = MangueraForm(request.POST, ramales=ramales)
    if formulario.is_valid():
        try:
            cliente_api.agregar_manguera(request, isla_id, surtidor_id, formulario.cleaned_data["ramal"])
        except ErrorApi as error:
            if error.estado == 401:
                raise
            _pasar_errores_al_formulario(formulario, error, "ramal")
        else:
            ramal = dict(ramales)[formulario.cleaned_data["ramal"]].split(" · ")[0]
            messages.success(request, f"Manguera agregada con el ramal {ramal}.")
            return redirect("inventario:lista_islas")
    return _pantalla(request, 400, error_en=("surtidor", surtidor_id), form_con_error=formulario)


@require_POST
@requiere_rol("ADMIN")
def reasignar_manguera(request: HttpRequest, isla_id: int, surtidor_id: int, manguera_id: int) -> HttpResponse:
    """Conecta la manguera a otro ramal (mantenimiento o reconexión); conserva su código (4.13)."""
    ramales = cliente_api.ramales_libres(request)
    formulario = MangueraForm(request.POST, ramales=ramales)
    if not formulario.is_valid():
        messages.error(request, _primer_error(formulario))
    else:
        ramal = formulario.cleaned_data["ramal"]
        _resultado(request, lambda: cliente_api.actualizar_manguera(request, isla_id, surtidor_id, manguera_id, ramal,
                                                                    request.POST.get("activo") == "true"),
                   f"Manguera reasignada al ramal {dict(ramales)[ramal].split(' · ')[0]}.")
    return redirect("inventario:lista_islas")


@require_POST
@requiere_rol("ADMIN")
def cambiar_estado_manguera(request: HttpRequest, isla_id: int, surtidor_id: int, manguera_id: int) -> HttpResponse:
    activo = request.POST.get("activo") == "true"
    try:
        cliente_api.actualizar_manguera(request, isla_id, surtidor_id, manguera_id,
                                        int(request.POST.get("ramal_id", 0)), activo)
    except ErrorApi as error:
        if error.estado == 401:
            raise
        messages.error(request, str(error))
    else:
        messages.success(request, f"Manguera {'activada' if activo else 'desactivada'}.")
    return redirect("inventario:lista_islas")


@require_POST
@requiere_rol("ADMIN")
def corregir_isla(request: HttpRequest, isla_id: int) -> HttpResponse:
    formulario = IslaForm(request.POST)
    if not formulario.is_valid():
        messages.error(request, _primer_error(formulario))
    else:
        datos = formulario.cleaned_data
        _resultado(request, lambda: cliente_api.actualizar_isla(request, isla_id, datos["nombre"],
                                                                request.POST.get("activo") == "true",
                                                                codigo=datos["codigo"]),
                   f"Isla {datos['codigo'].upper()} corregida.")
    return redirect("inventario:lista_islas")


@require_POST
@requiere_rol("ADMIN")
def eliminar_isla(request: HttpRequest, isla_id: int) -> HttpResponse:
    _resultado(request, lambda: cliente_api.eliminar_isla(request, isla_id), "Isla eliminada.")
    return redirect("inventario:lista_islas")


@require_POST
@requiere_rol("ADMIN")
def eliminar_surtidor(request: HttpRequest, isla_id: int, surtidor_id: int) -> HttpResponse:
    _resultado(request, lambda: cliente_api.eliminar_surtidor(request, isla_id, surtidor_id), "Surtidor eliminado.")
    return redirect("inventario:lista_islas")


@require_POST
@requiere_rol("ADMIN")
def eliminar_manguera(request: HttpRequest, isla_id: int, surtidor_id: int, manguera_id: int) -> HttpResponse:
    _resultado(request, lambda: cliente_api.eliminar_manguera(request, isla_id, surtidor_id, manguera_id),
               "Manguera eliminada.")
    return redirect("inventario:lista_islas")


# ---------- Productos y precios (GRIFO-28) ----------

TIPOS_VALIDOS = {"COMBUSTIBLE", "TIENDA"}


def _con_fechas(precio: dict) -> dict:
    """La API manda las fechas en ISO 8601; la plantilla las formatea como datetime. Devuelve una copia."""
    precio = dict(precio)
    for campo in ("vigenteDesde", "vigenteHasta"):
        if precio.get(campo):
            precio[campo] = datetime.fromisoformat(precio[campo])
    return precio


@requiere_rol("ADMIN", "DUENO")
def lista_productos(request: HttpRequest) -> HttpResponse:
    tipo = request.GET.get("tipo")
    tipo = tipo if tipo in TIPOS_VALIDOS else None
    return render(request, "inventario/productos.html",
                  {"productos": cliente_api.listar_productos(request, tipo), "tipo": tipo})


@requiere_rol("ADMIN")
def nuevo_producto(request: HttpRequest) -> HttpResponse:
    formulario = ProductoForm(request.POST or None)
    if request.method == "POST" and formulario.is_valid():
        datos = formulario.cleaned_data
        try:
            producto = cliente_api.crear_producto(request, datos["codigo"], datos["nombre"], datos["tipo"],
                                                  datos["unidad"], datos["precio"],
                                                  datos["letra_ramal"] if datos["tipo"] == "COMBUSTIBLE" else None)
        except ErrorApi as error:
            if error.estado == 401:
                raise
            _pasar_errores_al_formulario(formulario, error, "codigo")
        else:
            messages.success(request, f"Producto {producto['codigo']} registrado.")
            return redirect("inventario:detalle_producto", producto_id=producto["id"])
    return render(request, "inventario/producto_nuevo.html", {"formulario": formulario},
                  status=400 if formulario.errors else 200)


def _detalle_producto(request: HttpRequest, producto_id: int, estado: int = 200, **formularios) -> HttpResponse:
    try:
        producto = cliente_api.buscar_producto(request, producto_id)
    except ErrorApi as error:
        if error.estado == 404:
            raise Http404(str(error)) from error
        raise
    inicial = {"codigo": producto["codigo"], "nombre": producto["nombre"], "unidad": producto["unidad"],
               "activo": producto["activo"]}
    contexto = {
        "producto": producto,
        "corregible": corregible(producto),
        "historial": [_con_fechas(p) for p in cliente_api.historial_precios(request, producto_id)],
        "form_edicion": formularios.get("form_edicion")
        or (ProductoCorreccionForm if corregible(producto) else ProductoEdicionForm)(initial=inicial),
        "form_precio": formularios.get("form_precio") or PrecioForm(),
    }
    return render(request, "inventario/producto_detalle.html", contexto, status=estado)


@requiere_rol("ADMIN", "DUENO")
def detalle_producto(request: HttpRequest, producto_id: int) -> HttpResponse:
    return _detalle_producto(request, producto_id)


@require_POST
@requiere_rol("ADMIN")
def editar_producto(request: HttpRequest, producto_id: int) -> HttpResponse:
    correccion = "codigo" in request.POST
    formulario = (ProductoCorreccionForm if correccion else ProductoEdicionForm)(request.POST)
    if formulario.is_valid():
        datos = formulario.cleaned_data
        try:
            cliente_api.actualizar_producto(request, producto_id, datos["nombre"], datos["activo"],
                                            codigo=datos.get("codigo"), unidad=datos.get("unidad"))
        except ErrorApi as error:
            if error.estado in (401, 404):
                raise
            _pasar_errores_al_formulario(formulario, error)
        else:
            messages.success(request, "Producto actualizado.")
            return redirect("inventario:detalle_producto", producto_id=producto_id)
    return _detalle_producto(request, producto_id, 400, form_edicion=formulario)


@require_POST
@requiere_rol("ADMIN")
def eliminar_producto(request: HttpRequest, producto_id: int) -> HttpResponse:
    if _resultado(request, lambda: cliente_api.eliminar_producto(request, producto_id), "Producto eliminado."):
        return redirect("inventario:lista_productos")
    return redirect("inventario:detalle_producto", producto_id=producto_id)


@require_POST
@requiere_rol("ADMIN")
def cambiar_precio(request: HttpRequest, producto_id: int) -> HttpResponse:
    formulario = PrecioForm(request.POST)
    if formulario.is_valid():
        try:
            producto = cliente_api.cambiar_precio(request, producto_id, formulario.cleaned_data["precio"])
        except ErrorApi as error:
            if error.estado in (401, 404):
                raise
            _pasar_errores_al_formulario(formulario, error)
        else:
            messages.success(request, f"Nuevo precio vigente: S/ {producto['precioVigente']:.2f}. "
                                      "El anterior quedó en el historial.")
            return redirect("inventario:detalle_producto", producto_id=producto_id)
    return _detalle_producto(request, producto_id, 400, form_precio=formulario)


# ---------- Tanques (GRIFO-28, sobre la API de GRIFO-23) ----------

CAMPOS_TANQUE = {"productoId": "producto", "capacidadGal": "capacidad", "nivelMinimoGal": "nivel_minimo",
                 "nivelCriticoGal": "nivel_critico", "ramales": "ramales"}


def _combustibles(request: HttpRequest) -> list[tuple[int, str, str]]:
    """(id, etiqueta, unidad): el tanque mide en la unidad de su combustible."""
    return [(p["id"], f"{p['codigo']} · {p['nombre']}", p.get("unidad") or "GAL")
            for p in cliente_api.listar_productos(request, "COMBUSTIBLE", solo_activos=True)]


@requiere_rol("ADMIN", "DUENO")
def lista_tanques(request: HttpRequest) -> HttpResponse:
    return render(request, "inventario/tanques.html", {"tanques": cliente_api.listar_tanques(request)})


@requiere_rol("ADMIN")
def nuevo_tanque(request: HttpRequest) -> HttpResponse:
    formulario = TanqueForm(request.POST or None, combustibles=_combustibles(request))
    if request.method == "POST" and formulario.is_valid():
        datos = formulario.cleaned_data
        try:
            tanque = cliente_api.crear_tanque(request, datos["codigo"], datos["producto"], datos["capacidad"],
                                              datos["nivel_minimo"], datos["nivel_critico"], datos["ramales"])
        except ErrorApi as error:
            if error.estado == 401:
                raise
            _pasar_errores_al_formulario(formulario, error, "codigo", CAMPOS_TANQUE)
        else:
            messages.success(request, f"Tanque {tanque['codigo']} registrado.")
            return redirect("inventario:lista_tanques")
    return render(request, "inventario/tanque_form.html",
                  {"formulario": formulario, "tanque": None, "unidades": formulario.unidades},
                  status=400 if formulario.errors else 200)


@requiere_rol("ADMIN")
def editar_tanque(request: HttpRequest, tanque_id: int) -> HttpResponse:
    try:
        tanque = cliente_api.buscar_tanque(request, tanque_id)
    except ErrorApi as error:
        if error.estado == 404:
            raise Http404(str(error)) from error
        raise
    inicial = {"nivel_minimo": tanque["nivelMinimoGal"], "nivel_critico": tanque["nivelCriticoGal"],
               "activo": tanque["activo"], "codigo": tanque["codigo"], "producto": tanque["productoId"],
               "capacidad": tanque["capacidadGal"], "unidad": tanque.get("unidad") or "GAL"}
    ramales = tanque.get("ramales") or []
    activos = sum(1 for r in ramales if r["activo"])
    inicial["ramales"] = activos or None
    if corregible(tanque):
        formulario = TanqueCorreccionForm(request.POST or None, initial=inicial, combustibles=_combustibles(request))
    else:
        formulario = TanqueEdicionForm(request.POST or None, initial=inicial)
        con_unidad(formulario, inicial["unidad"])
    if request.method == "POST" and formulario.is_valid():
        datos = formulario.cleaned_data
        try:
            # La cantidad de ramales solo viaja si cambió (sube); bajarla la rechaza la API.
            nuevos = datos.get("ramales")
            cliente_api.actualizar_tanque(request, tanque_id, datos["nivel_minimo"], datos["nivel_critico"],
                                          datos["activo"], codigo=datos.get("codigo"),
                                          producto_id=datos.get("producto"), capacidad=datos.get("capacidad"),
                                          ramales=nuevos if nuevos and nuevos != activos else None)
        except ErrorApi as error:
            if error.estado == 401:
                raise
            _pasar_errores_al_formulario(formulario, error, campos=CAMPOS_TANQUE)
        else:
            messages.success(request, f"Tanque {tanque['codigo']} actualizado.")
            return redirect("inventario:lista_tanques")
    return render(request, "inventario/tanque_form.html",
                  {"formulario": formulario, "tanque": tanque, "corregible": corregible(tanque), "ramales": ramales,
                   "unidades": getattr(formulario, "unidades", None)},
                  status=400 if formulario.errors else 200)


@require_POST
@requiere_rol("ADMIN")
def retirar_ramal(request: HttpRequest, tanque_id: int, ramal_id: int) -> HttpResponse:
    """Retira un ramal libre: queda inactivo y su número no se reutiliza (4.13)."""
    _resultado(request, lambda: cliente_api.retirar_ramal(request, tanque_id, ramal_id), "Ramal retirado.")
    return redirect("inventario:editar_tanque", tanque_id=tanque_id)


@require_POST
@requiere_rol("ADMIN")
def eliminar_tanque(request: HttpRequest, tanque_id: int) -> HttpResponse:
    if _resultado(request, lambda: cliente_api.eliminar_tanque(request, tanque_id), "Tanque eliminado."):
        return redirect("inventario:lista_tanques")
    return redirect("inventario:editar_tanque", tanque_id=tanque_id)
