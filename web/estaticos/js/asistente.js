/*
 * Asistente del administrador como chat: pregunta sin recargar la página (Accept: application/json) y
 * guarda la conversación en sessionStorage, con una clave que cambia en cada inicio de sesión (las de
 * sesiones anteriores se borran). Sin JavaScript, los formularios funcionan solos.
 */
(function () {
  "use strict";
  var script = document.currentScript;
  var lista = document.getElementById("chat-mensajes");
  var formulario = document.getElementById("chat-formulario");
  if (!lista || !formulario || !window.fetch) { return; }
  var PREFIJO = "grifo-asistente:";
  var MAXIMO = 60;
  var clave = PREFIJO + script.getAttribute("data-clave");
  var campo = document.getElementById("pregunta");
  var enviar = formulario.querySelector(".chat-enviar");
  var contador = document.getElementById("chat-contador");
  var estado = document.getElementById("chat-estado");
  var vacio = document.getElementById("chat-vacio");
  var csrf = formulario.querySelector("[name=csrfmiddlewaretoken]").value;
  var fecha = new Intl.DateTimeFormat("es-PE", { timeZone: "America/Lima", day: "2-digit", month: "2-digit", year: "numeric" });
  var hora = new Intl.DateTimeFormat("es-PE", { timeZone: "America/Lima", hour: "2-digit", minute: "2-digit", hourCycle: "h23" });
  var esperando = false;
  var ronda = 0;
  var ultimoDia = null;
  var mensajes = leer();

  function ahora() { var d = new Date(); return fecha.format(d) + " " + hora.format(d); }

  function leer() {
    try {
      for (var i = sessionStorage.length - 1; i >= 0; i--) {
        var k = sessionStorage.key(i);
        if (k && k.indexOf(PREFIJO) === 0 && k !== clave) { sessionStorage.removeItem(k); }
      }
      var datos = JSON.parse(sessionStorage.getItem(clave) || "[]");
      return Array.isArray(datos) ? datos : [];
    } catch (e) { return []; }
  }

  function guardar() {
    mensajes = mensajes.slice(-MAXIMO);
    try { sessionStorage.setItem(clave, JSON.stringify(mensajes)); } catch (e) { /* sin almacenamiento: queda en la página */ }
  }

  function clonar(id) { return document.getElementById(id).content.firstElementChild.cloneNode(true); }

  function bajar() { lista.scrollTop = lista.scrollHeight; }

  function pintar(m) {
    var dia = m.fecha_hora.slice(0, 10);
    if (dia !== ultimoDia) {
      var separador = clonar("plantilla-dia");
      separador.textContent = dia === fecha.format(new Date()) ? "Hoy · " + dia : dia;
      lista.appendChild(separador);
      ultimoDia = dia;
    }
    var nodo;
    if (m.de === "propia") {
      nodo = clonar("plantilla-propia");
      nodo.querySelector(".burbuja-pie").textContent = m.fecha_hora;
    } else {
      nodo = clonar("plantilla-ia");
      nodo.querySelector(".js-pie").textContent = m.pie || "";
      nodo.querySelector(".js-hora").textContent = m.fecha_hora;
    }
    nodo.querySelector(".burbuja-texto").textContent = m.texto;
    lista.appendChild(nodo);
  }

  function pintarError(texto, pregunta) {
    var nodo = clonar("plantilla-error");
    nodo.querySelector(".burbuja-texto").textContent = texto;
    nodo.querySelector(".js-hora").textContent = ahora();
    nodo.querySelector(".js-reintentar").addEventListener("click", function () {
      nodo.remove();
      consultar(pregunta);
    });
    lista.appendChild(nodo);
  }

  function actualizarEnvio() {
    contador.textContent = campo.value.length + "/500";
    enviar.disabled = esperando || campo.value.trim().length < 2;
  }

  function ajustarAltura() {
    campo.style.height = "auto";
    campo.style.height = Math.min(campo.scrollHeight, 120) + "px";
  }

  function ocupado(si) {
    esperando = si;
    document.querySelectorAll(".js-sugerencias button").forEach(function (b) { b.disabled = si; });
    actualizarEnvio();
    estado.textContent = si ? "consultando los datos…" : estado.getAttribute("data-reposo");
    estado.classList.toggle("ocupado", si);
    var previo = document.getElementById("chat-escribiendo");
    if (previo) { previo.remove(); }
    if (si) { lista.appendChild(clonar("plantilla-escribiendo")); }
    bajar();
  }

  function consultar(pregunta) {
    var mia = ronda;
    ocupado(true);
    var cuerpo = new FormData();
    cuerpo.append("pregunta", pregunta);
    fetch(location.pathname, {
      method: "POST",
      credentials: "same-origin",
      headers: { "Accept": "application/json", "X-CSRFToken": csrf },
      body: cuerpo
    }).then(function (resp) {
      // Sin JSON es otra página (la sesión venció o cambió el rol): recargar lleva a donde corresponde.
      if ((resp.headers.get("Content-Type") || "").indexOf("application/json") !== 0) { location.reload(); return null; }
      return resp.json().then(function (datos) { return { ok: resp.ok, datos: datos }; });
    }).then(function (r) {
      if (!r || mia !== ronda) { return; }
      ocupado(false);
      if (!r.ok) { pintarError(r.datos.detail || "El asistente no pudo responder.", pregunta); bajar(); return; }
      var m = { de: "ia", texto: r.datos.respuesta, pie: r.datos.pie, fecha_hora: r.datos.fecha_hora };
      mensajes.push(m);
      guardar();
      pintar(m);
      bajar();
    }).catch(function () {
      if (mia !== ronda) { return; }
      ocupado(false);
      pintarError("Sin conexión con el panel. Revisa la red e intenta de nuevo.", pregunta);
      bajar();
    });
  }

  function preguntar(texto) {
    var pregunta = (texto || "").trim().slice(0, 500);
    if (pregunta.length < 2 || esperando) { return; }
    vacio.hidden = true;
    var m = { de: "propia", texto: pregunta, fecha_hora: ahora() };
    mensajes.push(m);
    guardar();
    pintar(m);
    campo.value = "";
    ajustarAltura();
    consultar(pregunta);
  }

  formulario.addEventListener("submit", function (e) {
    e.preventDefault();
    preguntar(campo.value);
  });
  campo.addEventListener("keydown", function (e) {
    if (e.key === "Enter" && !e.shiftKey && !e.isComposing) {
      e.preventDefault();
      preguntar(campo.value);
    }
  });
  campo.addEventListener("input", function () { actualizarEnvio(); ajustarAltura(); });
  document.querySelectorAll(".js-sugerencias button").forEach(function (boton) {
    boton.addEventListener("click", function (e) {
      e.preventDefault();
      preguntar(boton.value);
    });
  });
  document.getElementById("nueva-conversacion").addEventListener("click", function (e) {
    e.preventDefault();
    ronda++;
    ocupado(false);
    mensajes = [];
    try { sessionStorage.removeItem(clave); } catch (err) { /* nada que borrar */ }
    Array.prototype.slice.call(lista.children).forEach(function (hijo) { if (hijo !== vacio) { hijo.remove(); } });
    ultimoDia = null;
    vacio.hidden = false;
    campo.focus();
  });

  // Una respuesta que llegó por el formulario (antes de cargar el script) se deja como está.
  if (!lista.querySelector(".burbuja")) {
    mensajes.forEach(pintar);
    if (mensajes.length) { vacio.hidden = true; }
  }
  actualizarEnvio();
  bajar();
})();
