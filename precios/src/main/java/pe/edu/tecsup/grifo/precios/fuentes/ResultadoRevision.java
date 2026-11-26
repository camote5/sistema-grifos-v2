package pe.edu.tecsup.grifo.precios.fuentes;

/** {@code listaId} solo viene cuando la revisión es {@link Revision#NUEVA}. */
public record ResultadoRevision(Revision revision, Long listaId) {
}
