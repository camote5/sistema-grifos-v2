package pe.edu.tecsup.grifo.precios.web;

/** Resultado de «revisar la lista ya»: NUEVA, SIN_CAMBIOS, ILEGIBLE o SIN_CONEXION, y los precios que salieron. */
public record RevisionDto(String revision, int preciosPublicados) {
}
