package pe.edu.tecsup.grifo.terminal;

import pe.edu.tecsup.grifo.terminal.dto.ActivacionDtos.ActivacionPendiente;

/** Avisos en vivo al administrador sobre los equipos que piden activarse (4.1). */
public final class EventosDeActivacion {

    private EventosDeActivacion() {
    }

    public record Solicitada(ActivacionPendiente solicitud) {
    }

    /** Aprobada, rechazada o anulada: sale de la lista de pendientes. */
    public record Resuelta(Long solicitudId) {
    }
}
