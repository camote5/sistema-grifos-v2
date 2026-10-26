/*
 * Ingreso con PIN en la terminal: el teclado en pantalla escribe en el campo del PIN, para
 * pantallas táctiles sin teclado físico. Sin JavaScript, el campo se escribe normalmente.
 */
(function () {
  "use strict";
  var pin = document.getElementById("id_pin");
  if (!pin) { return; }
  document.querySelectorAll(".pin-teclado [data-tecla]").forEach(function (boton) {
    boton.addEventListener("click", function () {
      var tecla = boton.getAttribute("data-tecla");
      if (tecla === "borrar") { pin.value = ""; }
      else if (tecla === "atras") { pin.value = pin.value.slice(0, -1); }
      else if (pin.value.length < 6) { pin.value += tecla; }
    });
  });
  // Al tocar un nombre, el cursor pasa al PIN.
  document.querySelectorAll(".operador input").forEach(function (radio) {
    radio.addEventListener("change", function () { pin.value = ""; pin.focus(); });
  });
})();
