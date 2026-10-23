/*
 * Formulario del tanque: al elegir la unidad de medida quedan solo los combustibles que se venden
 * en ella, y las etiquetas de capacidad y niveles muestran su símbolo (gal, L, m³). El servidor
 * valida lo mismo: esto solo evita elegir una combinación que se rechazaría.
 */
(function () {
  "use strict";
  var datos = document.getElementById("unidades-combustibles");
  var unidad = document.querySelector("select[name=unidad]");
  var producto = document.querySelector("select[name=producto]");
  if (!datos || !unidad || !producto) { return; }
  var unidades = JSON.parse(datos.textContent);
  var simbolos = { GAL: "gal", L: "L", M3: "m³" };

  function aplicar() {
    var u = unidad.value;
    var primera = null;
    Array.prototype.forEach.call(producto.options, function (o) {
      var visible = !o.value || unidades[o.value] === u;
      o.hidden = !visible;
      o.disabled = !visible;
      if (visible && o.value && !primera) { primera = o; }
    });
    var elegida = producto.options[producto.selectedIndex];
    if (elegida && elegida.disabled) { producto.value = primera && !producto.querySelector("option[value='']") ? primera.value : ""; }
    document.querySelectorAll("form label").forEach(function (l) {
      l.childNodes.forEach(function (n) {
        if (n.nodeType === 3) { n.textContent = n.textContent.replace(/\((gal|L|m³)\)/, "(" + simbolos[u] + ")"); }
      });
    });
  }

  unidad.addEventListener("change", aplicar);
  aplicar();
})();
