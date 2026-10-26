/*
 * Avisos en vivo del administrador (docs/v2/backend.md 4.2): el globo del menú cuenta los ingresos
 * por aprobar y cada solicitud nueva aparece como aviso. En la página de solicitudes la lista se
 * actualiza sola. Se abre con un ticket de un solo uso; si la conexión se corta, pide otro.
 */
(function () {
  "use strict";
  var script = document.currentScript;
  var globo = document.getElementById("globo-solicitudes");
  var avisos = document.getElementById("avisos");
  var paginaSolicitudes = script.getAttribute("data-solicitudes");
  var enSolicitudes = location.pathname === paginaSolicitudes;
  var total = 0;
  var espera = 2000;

  function contar(n) {
    total = Math.max(n, 0);
    globo.textContent = total;
    globo.hidden = total === 0;
  }

  function avisar(texto) {
    var aviso = document.createElement("a");
    aviso.className = "aviso";
    aviso.href = paginaSolicitudes;
    aviso.textContent = texto;
    avisos.appendChild(aviso);
    setTimeout(function () { aviso.remove(); }, 12000);
  }

  function recargarLista() {
    fetch(location.href, { credentials: "same-origin" })
      .then(function (r) { return r.text(); })
      .then(function (html) {
        var pagina = new DOMParser().parseFromString(html, "text/html");
        ["lista-solicitudes", "lista-equipos"].forEach(function (id) {
          var nueva = pagina.getElementById(id);
          var actual = document.getElementById(id);
          if (nueva && actual) { actual.replaceWith(nueva); }
        });
      });
  }

  function conectar() {
    fetch(script.getAttribute("data-ticket"), { credentials: "same-origin" })
      .then(function (r) { if (!r.ok) { throw new Error(r.status); } return r.json(); })
      .then(function (datos) {
        var fuente = new EventSource(datos.url);
        fuente.onopen = function () { espera = 2000; };
        fuente.addEventListener("pendientes", function (e) {
          var datos = JSON.parse(e.data);
          contar(datos.total + (datos.equipos || 0));
        });
        fuente.addEventListener("activacion", function (e) {
          contar(total + 1);
          avisar("Un equipo pide activarse como terminal: " + JSON.parse(e.data).referencia + ". Toca para revisar.");
          if (enSolicitudes) { recargarLista(); }
        });
        fuente.addEventListener("activacion-resuelta", function () {
          contar(total - 1);
          if (enSolicitudes) { recargarLista(); }
        });
        fuente.addEventListener("solicitud", function (e) {
          var s = JSON.parse(e.data);
          contar(total + 1);
          avisar(s.nombre + " pide entrar a la terminal " + s.terminalCodigo + ". Toca para revisar.");
          if (enSolicitudes) { recargarLista(); }
        });
        fuente.addEventListener("resuelta", function () {
          contar(total - 1);
          if (enSolicitudes) { recargarLista(); }
        });
        fuente.onerror = function () { fuente.close(); setTimeout(conectar, espera); espera = Math.min(espera * 2, 30000); };
      })
      .catch(function () { setTimeout(conectar, espera); espera = Math.min(espera * 2, 30000); });
  }

  conectar();
})();
