package pe.edu.tecsup.grifo.precios.web;

import java.util.List;

/** {@code version} es la mayor publicada: la API la guarda y pide solo lo posterior. */
public record PreciosVigentes(long version, List<PrecioVigente> precios) {
}
