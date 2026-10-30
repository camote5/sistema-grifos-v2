// Contador de la jornada en la barra de la terminal (4.14): parte de los segundos trabajados que
// calculó la API y suma uno por segundo. «Cerrar turno» pide confirmación con lo trabajado.
(function () {
  "use strict";
  var caja = document.getElementById("jornada");
  var contador = document.getElementById("jornada-contador");
  var formulario = document.getElementById("cerrar-turno");
  if (!caja || !contador) return;

  var base = parseInt(caja.dataset.segundos, 10) || 0;
  var inicio = Date.now();

  function segundos() {
    return base + Math.floor((Date.now() - inicio) / 1000);
  }

  function dos(n) {
    return (n < 10 ? "0" : "") + n;
  }

  var paraExtra = parseInt(caja.dataset.segundosParaExtra, 10);
  var turno = document.getElementById("jornada-turno");

  function pintar() {
    var s = segundos();
    if (turno && paraExtra && Math.floor((Date.now() - inicio) / 1000) >= paraExtra) {
      turno.textContent = " · extra desde las " + caja.dataset.fin;
      paraExtra = 0;
    }
    contador.textContent = dos(Math.floor(s / 3600)) + ":" + dos(Math.floor(s / 60) % 60) + ":" + dos(s % 60);
  }

  pintar();
  setInterval(pintar, 1000);

  if (formulario) {
    formulario.addEventListener("submit", function (evento) {
      var minutos = Math.floor(segundos() / 60);
      var texto = "Se cierra tu jornada (" + Math.floor(minutos / 60) + " h " + (minutos % 60) + " min). "
        + "Para volver a trabajar hoy tendrás que iniciar una jornada nueva.";
      if (!window.confirm(texto)) evento.preventDefault();
    });
  }
})();
