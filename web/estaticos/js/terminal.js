/*
 * Terminal de playa (prototipo "Terminal de ventas"). Arma la venta en el navegador y la envía a
 * /playa/vender; la API calcula y valida todo. Los montos se calculan en céntimos y milésimas de
 * galón (enteros), con el mismo redondeo que la API, para que el pago coincida con el total.
 *
 * Cada venta lleva un uuid. Si el envío falla por red, se reintenta con el mismo uuid y la API no
 * la duplica; solo al empezar una venta nueva se genera otro.
 */
(function () {
  "use strict";

  var G = window.GRIFO;
  var estado = JSON.parse(document.getElementById("estado-inicial").textContent);
  var venta = nuevaVenta();
  var colores = {};
  var consultaDocumento = null;
  var ICONO_TICKET = '<svg class="icono" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" ' +
    'stroke-linecap="round" stroke-linejoin="round"><path d="M6 9V2h12v7M6 18H4a2 2 0 0 1-2-2v-5a2 2 0 0 1 2-2h16a2 ' +
    '2 0 0 1 2 2v5a2 2 0 0 1-2 2h-2"/><rect x="6" y="14" width="12" height="8"/></svg>';

  function nuevaVenta() {
    return {
      uuid: uuid(),
      productoId: null,
      mangueraId: null,
      modo: "S",
      entrada: "",
      medio: "EFECTIVO",
      comprobante: "BOLETA",
      documento: null,
      enviando: false
    };
  }

  function uuid() {
    if (window.crypto && crypto.randomUUID) { return crypto.randomUUID(); }
    return "10000000-1000-4000-8000-100000000000".replace(/[018]/g, function (c) {
      return (c ^ (crypto.getRandomValues(new Uint8Array(1))[0] & (15 >> (c / 4)))).toString(16);
    });
  }

  // ---------- utilidades ----------

  function $(id) { return document.getElementById(id); }
  function soles(x) { return "S/ " + Number(x).toLocaleString("es-PE", { minimumFractionDigits: 2, maximumFractionDigits: 2 }); }
  // "2026-10-20T10:42:08-05:00" → "20/10/2026 10:42"; la API ya envía la hora de Lima.
  function fechaHora(iso) {
    return iso ? iso.substring(8, 10) + "/" + iso.substring(5, 7) + "/" + iso.substring(0, 4) + " " + iso.substring(11, 16) : "";
  }
  function texto(t) { var d = document.createElement("div"); d.textContent = t == null ? "" : t; return d.innerHTML; }
  function medioNombre(m) {
    return { EFECTIVO: "Efectivo", TARJETA: "Tarjeta", BILLETERA: "Billetera", CREDITO: "Crédito", MIXTO: "Mixto" }[m] || m;
  }
  function centimos(textoSoles) { return Math.round(Number(textoSoles) * 100); }

  function combustible() {
    var lista = estado.panel.combustibles || [];
    for (var i = 0; i < lista.length; i++) { if (lista[i].productoId === venta.productoId) { return lista[i]; } }
    return null;
  }
  /** Lo que pidió el cliente (modo y cifra tecleados). Mientras se ve convertido, manda el pedido. */
  function pedido() {
    return venta.pedido && venta.entrada === venta.pedido.convertida ? venta.pedido : venta;
  }
  /** Unidad de venta del combustible: galón, litro o m³ (GNV). */
  function medida(unidad) { return { L: "L", M3: "m³" }[unidad] || "gal"; }

  /** Total y galones de la venta, en céntimos y milésimas, redondeando como la API (HALF_UP). */
  function calcular() {
    var c = combustible();
    var p = pedido();
    var valor = Number(p.entrada || "0");
    if (!c || !valor) { return { centimos: 0, milesimas: 0, valido: false }; }
    var precio = centimos(c.precio);
    if (p.modo === "S") {
      var cts = Math.round(valor * 100);
      var mil = Math.floor((cts * 1000 * 2 + precio) / (precio * 2));  // galones = soles / precio
      return { centimos: cts, milesimas: mil, valido: cts > 0 && mil > 0 };
    }
    var m = Math.round(valor * 1000);
    var total = Math.floor((m * precio * 2 + 1000) / 2000);
    return { centimos: total, milesimas: m, valido: total > 0 && m > 0 };
  }

  // ---------- pintar ----------

  function pintarCombustibles() {
    var cont = $("combustibles");
    var lista = estado.panel.combustibles || [];
    cont.innerHTML = "";
    if (!lista.length) {
      cont.innerHTML = '<p class="suave">No hay combustibles disponibles en esta isla.</p>';
    }
    lista.forEach(function (c, i) {
      if (colores[c.productoId] === undefined) { colores[c.productoId] = Object.keys(colores).length % 6; }
      var b = document.createElement("button");
      b.type = "button";
      b.className = "opcion" + (c.productoId === venta.productoId ? " elegida" : "");
      b.innerHTML = '<span class="punto color-' + colores[c.productoId] + '" style="width:12px;height:12px"></span>' +
        '<span style="flex:1"><strong>' + texto(c.nombre) + "</strong><small>" + soles(c.precio) + " / " + medida(c.unidad) + "</small></span>";
      b.addEventListener("click", function () {
        venta.productoId = c.productoId;
        venta.mangueraId = c.mangueras.length === 1 ? c.mangueras[0].mangueraId : null;
        pintarTodo();
      });
      cont.appendChild(b);
    });
    var c = combustible();
    var mangueras = $("mangueras");
    if (c && c.mangueras.length > 1) {
      mangueras.classList.remove("oculto");
      mangueras.innerHTML = '<span class="suave">Surtidor:</span>';
      c.mangueras.forEach(function (m) {
        var b = document.createElement("button");
        b.type = "button";
        b.className = "boton pequeno " + (m.mangueraId === venta.mangueraId ? "" : "secundario");
        b.textContent = m.codigo + " · surtidor " + m.surtidor;
        b.addEventListener("click", function () { venta.mangueraId = m.mangueraId; pintarTodo(); });
        mangueras.appendChild(b);
      });
    } else {
      mangueras.classList.add("oculto");
    }
  }

  function pintarMonto() {
    var r = calcular();
    var entrada = venta.entrada || "0";
    var u = medida((combustible() || {}).unidad);
    if (pedido() !== venta) {  // vista convertida: sigue al pedido aunque cambie el combustible
      entrada = venta.entrada = venta.pedido.convertida =
        venta.modo === "G" ? (r.milesimas / 1000).toFixed(3) : (r.centimos / 100).toFixed(2);
    }
    if (venta.modo === "S") {
      $("monto").textContent = "S/ " + (venta.entrada ? entrada : "0.00");
      $("equivalente").textContent = (r.milesimas / 1000).toFixed(3) + " " + u;
    } else {
      $("monto").textContent = (venta.entrada ? entrada : "0.000") + " " + u;
      $("equivalente").textContent = soles(r.centimos / 100);
    }
    document.querySelectorAll("[data-modo]").forEach(function (b) {
      b.classList.toggle("activo", b.dataset.modo === venta.modo);
      if (b.dataset.modo === "G") { b.textContent = u === "gal" ? "Gal" : u; }
    });
    $("total-boton").firstChild.textContent = soles(r.centimos / 100) + " ";
    var listo = r.valido && venta.mangueraId && !venta.enviando && !estado.panel.estacionBloqueada &&
      (venta.comprobante !== "FACTURA" || (venta.documento && venta.documento.valido && venta.documento.tipoDocumento === "RUC" &&
        venta.documento.verificacion !== "SIN_SERVICIO")) && flotaCompleta();
    $("generar").disabled = !listo;
  }

  function pintarPagoYComprobante() {
    document.querySelectorAll("[data-medio]").forEach(function (b) {
      b.classList.toggle("elegida", b.dataset.medio === venta.medio);
    });
    document.querySelectorAll("[data-comprobante]").forEach(function (b) {
      b.classList.toggle("elegida", b.dataset.comprobante === venta.comprobante);
    });
    var doc = venta.documento;
    var empresa = doc && doc.clienteCreditoId;
    // Crédito solo con la línea activa; la venta a crédito es siempre factura.
    var credito = empresa && doc.lineaEstado === "ACTIVA";
    document.querySelector('[data-medio="CREDITO"]').classList.toggle("oculto", !credito);
    $("ayuda-credito").classList.toggle("oculto", !credito);
    if (credito) { $("ayuda-credito").textContent = "Crédito disponible: " + soles(doc.creditoDisponible); }
    if (!credito && venta.medio === "CREDITO") { venta.medio = "EFECTIVO"; }
    if (venta.medio === "CREDITO" && venta.comprobante !== "FACTURA") {
      venta.comprobante = "FACTURA";
      document.querySelectorAll("[data-comprobante]").forEach(function (b) {
        b.classList.toggle("elegida", b.dataset.comprobante === venta.comprobante);
      });
    }
    pintarFlota(doc);
    $("documento").placeholder = venta.comprobante === "FACTURA" ? "RUC del cliente" : "DNI o RUC (opcional)";
    var marca = $("estado-documento");
    if (!doc) { marca.textContent = ""; marca.className = "estado-doc"; }
    else if (!doc.valido) {
      // Mal escrito, inexistente en RENIEC o SUNAT, o un RUC que no está ACTIVO.
      marca.textContent = "✗ " + (doc.verificacion === "NO_EXISTE" ? "no existe" : doc.verificacion ? "no habilitado" : "inválido");
      marca.className = "estado-doc pastilla roja";
    }
    else if (doc.verificacion === "SIN_SERVICIO") { marca.textContent = "⚠ sin verificar"; marca.className = "estado-doc pastilla ambar"; }
    else { marca.textContent = "✓ " + (doc.nombre ? doc.nombre.substring(0, 24) : "válido"); marca.className = "estado-doc pastilla verde"; }
    // El nombre verificado no se escribe: solo se pide si no se pudo verificar.
    var pideNombre = doc && doc.valido && !doc.nombre;
    $("nombre-cliente").classList.toggle("oculto", !pideNombre);
    $("aviso-documento").textContent = doc && doc.mensaje ? doc.mensaje : "";
    $("aviso-documento").classList.toggle("oculto", !(doc && doc.mensaje));
  }

  /**
   * Placa del padrón y kilometraje: solo en una venta a crédito (capas 1 a 3). Al contado, una empresa con
   * línea es un cliente más. La misma condición decide qué se muestra, qué espera Generar y qué se envía.
   */
  function pideFlota() {
    var d = venta.documento;
    return !!(d && d.valido && d.clienteCreditoId && venta.medio === "CREDITO");
  }

  function pintarFlota(doc) {
    var empresa = doc && doc.clienteCreditoId;
    var flota = pideFlota();
    $("datos-flota").classList.toggle("oculto", !flota);
    var aviso = empresa && doc.lineaEstado && doc.lineaEstado !== "ACTIVA"
      ? "Línea de crédito " + doc.lineaEstado.toLowerCase() + (doc.lineaMotivo ? ": " + doc.lineaMotivo : "") + ". Solo al contado."
      : flota && !(doc.unidades || []).length ? "La empresa no tiene placas autorizadas: pide al administrador que las registre." : "";
    $("aviso-linea").textContent = aviso;
    $("aviso-linea").classList.toggle("oculto", !aviso);
    var select = $("placa");
    var clave = empresa ? doc.numero : "";
    if (select.dataset.empresa !== clave) {
      select.dataset.empresa = clave;
      select.length = 1;
      (empresa ? doc.unidades || [] : []).forEach(function (u) {
        var opcion = document.createElement("option");
        opcion.value = u.id;
        opcion.textContent = u.placa + (u.descripcion ? " · " + u.descripcion : "");
        select.appendChild(opcion);
      });
    }
  }

  function flotaCompleta() {
    if (!pideFlota()) { return true; }
    return $("placa").value !== "" && /^\d{1,9}$/.test($("kilometraje").value.trim());
  }

  function pintarActividad() {
    var p = estado.panel;
    var aviso = $("aviso-bloqueo");
    aviso.classList.toggle("oculto", !p.estacionBloqueada);
    aviso.textContent = p.estacionBloqueada ? "Estación bloqueada: " + p.bloqueoMotivo + ". No se puede vender." : "";

    $("surtidores").innerHTML = (p.surtidores || []).map(function (s) {
      var u = s.ultimoDespacho;
      var disponible = s.estado === "DISPONIBLE";
      return '<div class="tarjeta surtidor">' +
        '<div class="encabezado"><h3>Surtidor ' + texto(s.codigo) + "</h3>" +
        '<span class="pastilla ' + (disponible ? "verde" : "roja") + '"><span class="punto"></span> ' +
        (disponible ? "Disponible" : "Fuera de servicio") + "</span></div>" +
        '<div class="cifra-grande cifra">' + (u ? soles(u.monto) : "Listo para vender") + "</div>" +
        '<div class="encabezado" style="font-size:.85rem"><span>' + texto(u ? u.producto : s.mangueras.map(function (m) { return m.codigo + " " + m.producto; }).join(" · ")) + "</span>" +
        '<span class="suave">' + (u ? u.galones + " " + medida(u.unidad) + " · " + fechaHora(u.fechaHora) : "Sin operación") + "</span></div></div>";
    }).join("");

    $("ventas").innerHTML = (estado.ventas || []).map(function (v) {
      var pago = v.pagos.length > 1 ? "Mixto" : medioNombre(v.pagos[0].medio);
      var anulada = v.estado === "ANULADA";
      return "<tr" + (anulada ? ' class="suave"' : "") + "><td>" + fechaHora(v.fechaHora) + "</td><td>" +
        texto(v.items.map(function (i) { return i.producto; }).join(", ")) + "</td><td>" + pago + "</td>" +
        '<td class="numero"><strong>' + (anulada ? "Anulada" : soles(v.total)) + "</strong></td>" +
        '<td><a href="' + G.ticketUrl + v.id + '/" target="_blank" rel="noopener" title="Ver ticket" aria-label="Ver ticket">' +
        ICONO_TICKET + "</a></td></tr>";
    }).join("") || '<tr><td colspan="5" class="suave">Aún no hay ventas en este turno.</td></tr>';

    var caja = p.caja;
    if (caja) {
      $("caja-desde").textContent = "Desde el " + fechaHora(caja.abiertoEn);
      $("caja-total").textContent = soles(caja.resumen.total);
      $("caja-ventas").textContent = caja.resumen.ventas;
      $("caja-fondo").textContent = "Efectivo esperado · incluye fondo de " + soles(caja.montoInicial);
      $("caja-esperado").textContent = soles(caja.efectivoEsperado);
    }
  }

  function pintarTodo() {
    pintarCombustibles();
    pintarMonto();
    pintarPagoYComprobante();
  }

  // ---------- entrada ----------

  function teclear(t) {
    if (pedido() !== venta) { venta.entrada = ""; venta.pedido = null; }  // teclear en la vista convertida es un pedido nuevo
    var e = venta.entrada;
    if (t === "borrar") { venta.entrada = e.slice(0, -1); }
    else if (t === ".") { if (e.indexOf(".") < 0) { venta.entrada = (e || "0") + "."; } }
    else {
      var decimales = e.indexOf(".") >= 0 ? e.length - e.indexOf(".") - 1 : -1;
      var maximo = venta.modo === "S" ? 2 : 3;
      if (decimales >= maximo || e.replace(".", "").length >= 8) { return; }
      venta.entrada = (e === "0" ? "" : e) + t;
    }
    ocultarError();
    pintarMonto();
  }

  document.getElementById("teclado").addEventListener("click", function (ev) {
    var b = ev.target.closest("[data-tecla]");
    if (b) { teclear(b.dataset.tecla); }
  });
  document.addEventListener("keydown", function (ev) {
    if (document.activeElement && /INPUT|TEXTAREA/.test(document.activeElement.tagName)) { return; }
    if (/^[0-9]$/.test(ev.key)) { teclear(ev.key); }
    else if (ev.key === "." || ev.key === ",") { teclear("."); }
    else if (ev.key === "Backspace") { teclear("borrar"); }
    else if (ev.key === "Enter" && !$("generar").disabled) { generar(); }
  });
  document.querySelectorAll("[data-modo]").forEach(function (b) {
    b.addEventListener("click", function () {
      if (b.dataset.modo === venta.modo) { return; }
      // El pedido del cliente se respeta: el otro modo muestra su equivalente (S/ 10 → 0.417 gal,
      // y se cobra S/ 10.00) y al volver aparece el pedido tal como se tecleó.
      var r = calcular(), p = { modo: pedido().modo, entrada: pedido().entrada };
      venta.modo = b.dataset.modo;
      if (!r.valido) { venta.entrada = ""; venta.pedido = null; }
      else if (venta.modo === p.modo) { venta.entrada = p.entrada; venta.pedido = null; }
      else {
        venta.pedido = { modo: p.modo, entrada: p.entrada, convertida: "" };
        venta.entrada = "";  // pintarMonto la llena con la conversión
      }
      pintarMonto();
    });
  });
  document.querySelectorAll("[data-atajo]").forEach(function (b) {
    b.addEventListener("click", function () {
      if (b.dataset.atajo === "lleno") {
        venta.modo = "G";
        venta.entrada = "";
        mostrarError("Tanque lleno: despacha y escribe los galones que marca el surtidor.", true);
      } else {
        venta.modo = "S";
        venta.entrada = b.dataset.atajo;
        ocultarError();
      }
      pintarMonto();
    });
  });
  document.querySelectorAll("[data-medio]").forEach(function (b) {
    b.addEventListener("click", function () { venta.medio = b.dataset.medio; pintarPagoYComprobante(); pintarMonto(); });
  });
  document.querySelectorAll("[data-comprobante]").forEach(function (b) {
    b.addEventListener("click", function () { venta.comprobante = b.dataset.comprobante; pintarPagoYComprobante(); pintarMonto(); });
  });
  $("placa").addEventListener("change", pintarMonto);
  $("kilometraje").addEventListener("input", function () {
    this.value = this.value.replace(/\D/g, "");
    pintarMonto();
  });
  $("documento").addEventListener("input", function () {
    var n = this.value.replace(/\D/g, "");
    this.value = n;
    venta.documento = null;
    clearTimeout(consultaDocumento);
    if (n.length === 8 || n.length === 11) {
      consultaDocumento = setTimeout(function () {
        fetch(G.documentoUrl + n + ".json", { credentials: "same-origin" })
          .then(function (r) { return r.json(); })
          .then(function (d) {
            if ($("documento").value === n) { venta.documento = d; pintarPagoYComprobante(); pintarMonto(); }
          });
      }, 300);
    }
    pintarPagoYComprobante();
    pintarMonto();
  });

  // ---------- venta ----------

  function mostrarError(msg, esAviso) {
    var e = $("error-venta");
    e.textContent = msg;
    e.className = "mensaje " + (esAviso ? "info" : "error");
  }
  function ocultarError() { $("error-venta").className = "mensaje error oculto"; }

  function cuerpoDeVenta() {
    var r = calcular();
    var item = { mangueraId: venta.mangueraId };
    if (pedido().modo === "S") { item.importe = (r.centimos / 100).toFixed(2); }
    else { item.galones = (r.milesimas / 1000).toFixed(3); }
    var cuerpo = {
      uuid: venta.uuid,
      comprobante: venta.comprobante,
      items: [item],
      pagos: [{ medio: venta.medio, monto: (r.centimos / 100).toFixed(2) }]
    };
    var d = venta.documento;
    if (d && d.valido) {
      cuerpo.cliente = { tipoDocumento: d.tipoDocumento, numero: d.numero, nombre: d.nombre || $("nombre-cliente").value.trim() || null };
      if (venta.medio === "CREDITO") { cuerpo.clienteCreditoId = d.clienteCreditoId; }
      if (pideFlota()) {
        cuerpo.unidadId = parseInt($("placa").value, 10);
        cuerpo.kilometraje = parseInt($("kilometraje").value.trim(), 10);
      }
    }
    return cuerpo;
  }

  function generar() {
    if (venta.enviando) { return; }
    var r = calcular();
    if (venta.comprobante === "BOLETA" && r.centimos >= G.topeBoleta * 100 && !(venta.documento && venta.documento.valido)) {
      mostrarError("Desde S/ " + G.topeBoleta + ".00 la boleta debe llevar el DNI del cliente.");
      return;
    }
    venta.enviando = true;
    pintarMonto();
    fetch(G.venderUrl, {
      method: "POST",
      credentials: "same-origin",
      headers: { "Content-Type": "application/json", "X-CSRFToken": G.csrf },
      body: JSON.stringify(cuerpoDeVenta())
    }).then(function (resp) {
      return resp.json().then(function (datos) { return { ok: resp.ok, estado: resp.status, datos: datos }; });
    }).then(function (r) {
      venta.enviando = false;
      if (!r.ok) {
        var campos = r.datos.errores ? Object.values(r.datos.errores).join(". ") : "";
        mostrarError((r.datos.detail || "No se pudo registrar la venta") + (campos ? ": " + campos : ""));
        if (r.estado === 401 || r.estado === 403) { setTimeout(function () { location.reload(); }, 2500); }
        pintarMonto();
        return;
      }
      mostrarResultado(r.datos);
      refrescar();
    }).catch(function () {
      // Sin red: el uuid se conserva, así reintentar no duplica la venta.
      venta.enviando = false;
      mostrarError("Sin conexión. La venta no se confirmó; vuelve a presionar Generar venta.");
      pintarMonto();
    });
  }
  $("generar").addEventListener("click", generar);

  function mostrarResultado(v) {
    var c = v.comprobante || {};
    var aceptado = c.estado === "ACEPTADO" || c.estado === "OBSERVADO";
    $("modal-titulo").textContent = "Venta registrada";
    $("modal-cuerpo").innerHTML =
      '<p style="font-size:1.6rem;font-weight:700;margin:.25rem 0" class="cifra">' + soles(v.total) + "</p>" +
      "<p>" + texto(v.items[0].producto) + " · " + v.items[0].galones + " " + medida(v.items[0].unidad) + " · " + medioNombre(v.pagos[0].medio) + "</p>" +
      "<p><strong>" + (c.tipoDescripcion === "FACTURA" ? "Factura " : "Boleta ") + texto(c.numeroCompleto) + "</strong> " +
      '<span class="pastilla ' + (aceptado ? "verde" : "ambar") + '">' + (aceptado ? "Aceptada por SUNAT" : "En envío a SUNAT") + "</span></p>" +
      (aceptado ? "" : '<p class="ayuda">La venta está registrada. El comprobante se enviará solo en cuanto haya respuesta del PSE.</p>');
    $("imprimir").href = G.ticketUrl + v.id + "/?imprimir=1";
    $("modal").classList.remove("oculto");
    $("nueva-venta").focus();
  }

  $("nueva-venta").addEventListener("click", function () {
    $("modal").classList.add("oculto");
    var anterior = venta;
    venta = nuevaVenta();
    venta.productoId = anterior.productoId;
    venta.mangueraId = anterior.mangueraId;
    $("documento").value = "";
    $("nombre-cliente").value = "";
    $("kilometraje").value = "";
    ocultarError();
    pintarTodo();
  });

  // ---------- refresco, reloj y conexión ----------

  function conexion(ok) {
    var p = $("estado-api");
    p.className = "pastilla " + (ok ? "verde" : "roja");
    p.innerHTML = '<span class="punto"></span> ' + (ok ? "Conectado" : "Sin conexión");
  }

  function refrescar() {
    fetch(G.estadoUrl, { credentials: "same-origin" })
      .then(function (r) {
        if (r.status === 401 || r.status === 403) { location.reload(); }
        if (!r.ok) { throw new Error(); }
        return r.json();
      })
      .then(function (d) {
        estado = d;
        if (!d.panel.caja) { location.reload(); return; }
        conexion(true);
        pintarActividad();
        pintarCombustibles();
        pintarMonto();
      })
      .catch(function () { conexion(false); });
  }

  function reloj() {
    $("reloj").textContent = new Date().toLocaleTimeString("es-PE", { hour12: false });
  }

  reloj();
  setInterval(reloj, 1000);
  setInterval(refrescar, 10000);
  pintarActividad();
  pintarTodo();
})();
