/*
 * Pantalla de espera del operador (docs/v2/backend.md 4.2). Abre los avisos en vivo de la API con
 * un ticket de un solo uso: cuando el administrador aprueba o rechaza, envía el formulario
 * "continuar" y el panel decide (entrar a la terminal o volver al inicio con el motivo). No
 * consulta al servidor cada pocos segundos; si la conexión se corta, la vuelve a abrir.
 */
(function () {
  "use strict";
  var script = document.currentScript;
  var formulario = document.getElementById("continuar");
  var estado = document.getElementById("estado-avisos");
  var espera = 2000;

  function conectar() {
    fetch(script.getAttribute("data-ticket"), { credentials: "same-origin" })
      .then(function (r) { if (!r.ok) { throw new Error(r.status); } return r.json(); })
      .then(function (datos) {
        var fuente = new EventSource(datos.url);
        fuente.onopen = function () { espera = 2000; estado.textContent = "Conectado: te avisaremos al instante."; };
        ["aprobada", "rechazada"].forEach(function (nombre) {
          fuente.addEventListener(nombre, function () {
            fuente.close();
            estado.textContent = nombre === "aprobada" ? "¡Aprobado! Entrando…" : "El administrador respondió.";
            formulario.submit();
          });
        });
        // El ticket sirve una vez: ante un corte se pide otro, cada vez con más pausa.
        fuente.onerror = function () { fuente.close(); reintentar(); };
      })
      .catch(reintentar);
  }

  function reintentar() {
    estado.textContent = "Sin conexión con el servidor; reintentando…";
    setTimeout(conectar, espera);
    espera = Math.min(espera * 2, 30000);
  }

  conectar();
})();
