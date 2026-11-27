package pe.edu.tecsup.grifo.precios.fuentes;

/**
 * {@code listaId} viene con {@link Revision#NUEVA} y con una {@link Revision#ILEGIBLE} que sí guardó su lista (el PDF
 * se descargó pero no se pudo leer); una ILEGIBLE sin lista guardada (la página no trae enlace a un PDF) lo trae nulo.
 */
public record ResultadoRevision(Revision revision, Long listaId) {
}
