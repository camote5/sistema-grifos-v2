/*
 * Resumen del panel: refresca el bloque en vivo cada 10 segundos sin recargar la página. Si el
 * usuario está escribiendo un precio, espera a que termine.
 */
(function () {
  "use strict";
  var bloque = document.getElementById("en-vivo");
  if (!bloque) { return; }
  setInterval(function () {
    var activo = document.activeElement;
    if (activo && bloque.contains(activo) && activo.tagName === "INPUT") { return; }
    fetch(bloque.dataset.url, { credentials: "same-origin" })
      .then(function (r) {
        if (r.redirected || r.status === 401 || r.status === 403) { location.reload(); }
        if (!r.ok) { throw new Error(); }
        return r.text();
      })
      .then(function (html) { bloque.innerHTML = html; })
      .catch(function () {});
  }, 10000);
})();
