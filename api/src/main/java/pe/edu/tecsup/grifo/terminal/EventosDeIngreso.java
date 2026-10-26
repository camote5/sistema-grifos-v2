package pe.edu.tecsup.grifo.terminal;

import pe.edu.tecsup.grifo.terminal.dto.TerminalDtos.SolicitudResponse;

/**
 * Lo que pasa con un ingreso a terminal (docs/v2/backend.md, 4.2). Se publican dentro de la
 * transacción y los avisos en vivo los envían después del commit, cuando ya es definitivo.
 */
public final class EventosDeIngreso {

    private EventosDeIngreso() {
    }

    /** Un operador entró a una terminal y espera la aprobación del administrador. */
    public record Solicitado(SolicitudResponse solicitud) {
    }

    /** El administrador aprobó o rechazó el ingreso (estado APROBADA o RECHAZADA). */
    public record Resuelto(Long sesionId, Integer usuarioId, String estado, String motivo) {
    }
}
