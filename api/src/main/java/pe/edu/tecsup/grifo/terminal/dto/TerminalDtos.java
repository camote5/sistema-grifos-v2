package pe.edu.tecsup.grifo.terminal.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.terminal.SesionTerminal;
import pe.edu.tecsup.grifo.terminal.Terminal;

/** Peticiones y respuestas de terminales y sus sesiones (v2). */
public final class TerminalDtos {

    private TerminalDtos() {
    }

    public record TerminalRequest(
            @NotNull(message = "La estación es obligatoria")
            Short estacionId,

            /** Isla de la playa donde está el equipo; vacío para una terminal de oficina. */
            Short islaId,

            @NotBlank(message = "El código es obligatorio")
            @Size(max = 10, message = "El código admite hasta 10 caracteres")
            @Pattern(regexp = "^[A-Za-z0-9-]+$", message = "El código solo admite letras, números y guion")
            String codigo,

            @NotBlank(message = "El nombre es obligatorio")
            @Size(max = 50, message = "El nombre admite hasta 50 caracteres")
            String nombre) {
    }

    public record TerminalActualizacion(
            @NotBlank(message = "El nombre es obligatorio")
            @Size(max = 50, message = "El nombre admite hasta 50 caracteres")
            String nombre,

            Short islaId,

            @NotNull(message = "Indica si la terminal está activa")
            Boolean activo) {
    }

    public record ActivarRequest(
            @NotBlank(message = "El código de activación es obligatorio")
            String codigo) {
    }

    /** Quién está trabajando ahora en la terminal, si alguien. */
    public record OcupanteResponse(Long sesionId, Integer usuarioId, String username, String nombre,
            OffsetDateTime desde) {

        public static OcupanteResponse de(SesionTerminal s) {
            return new OcupanteResponse(s.getId(), s.getUsuario().getId(), s.getUsuario().getUsername(),
                    s.getUsuario().nombreVisible(), Fechas.enPeru(s.getInicio()));
        }
    }

    public record TerminalResponse(Integer id, Short estacionId, String estacionCodigo, Short islaId,
            String islaCodigo, String codigo, String nombre, boolean activada, OffsetDateTime activadaEn,
            boolean activo, OcupanteResponse ocupante) {

        public static TerminalResponse de(Terminal t, OcupanteResponse ocupante) {
            var isla = t.getIsla();
            return new TerminalResponse(t.getId(), t.getEstacion().getId(), t.getEstacion().getCodigo(),
                    isla == null ? null : isla.getId(), isla == null ? null : isla.getCodigo(), t.getCodigo(),
                    t.getNombre(), t.estaActivada(), Fechas.enPeru(t.getActivadaEn()), t.estaActiva(), ocupante);
        }
    }

    /** Código para escribir en el equipo. Se muestra una sola vez y vence. */
    public record ActivacionResponse(Integer terminalId, String codigo, OffsetDateTime venceEn) {
    }

    /** Lo que el equipo guarda tras activarse. La credencial no se puede volver a consultar. */
    public record CredencialResponse(TerminalResponse terminal, String credencial) {
    }

    /** Resumen de la terminal desde la que se inició sesión; viaja en la respuesta del login. */
    public record TerminalDeSesion(Integer id, String codigo, String nombre, Short estacionId, String estacionCodigo,
            String estacionNombre, Short islaId, String islaCodigo, Long sesionId, String estado) {

        public static TerminalDeSesion de(SesionTerminal s) {
            Terminal t = s.getTerminal();
            var isla = t.getIsla();
            return new TerminalDeSesion(t.getId(), t.getCodigo(), t.getNombre(), t.getEstacion().getId(),
                    t.getEstacion().getCodigo(), t.getEstacion().getNombre(), isla == null ? null : isla.getId(),
                    isla == null ? null : isla.getCodigo(), s.getId(), s.getEstado());
        }
    }

    /** Una sesión del historial: en qué terminal trabajó el usuario y cuánto tiempo. */
    public record SesionResponse(Long id, Integer usuarioId, String username, String nombre, Integer terminalId,
            String terminalCodigo, String terminalNombre, Short estacionId, String estacionCodigo, String islaCodigo,
            OffsetDateTime inicio, OffsetDateTime fin, String motivoFin, boolean vigente, String estado,
            String motivoRechazo) {

        public static SesionResponse de(SesionTerminal s, boolean vigente) {
            Terminal t = s.getTerminal();
            return new SesionResponse(s.getId(), s.getUsuario().getId(), s.getUsuario().getUsername(),
                    s.getUsuario().nombreVisible(), t.getId(),
                    t.getCodigo(), t.getNombre(), t.getEstacion().getId(), t.getEstacion().getCodigo(),
                    t.getIsla() == null ? null : t.getIsla().getCodigo(), Fechas.enPeru(s.getInicio()),
                    Fechas.enPeru(s.getFin()), s.getMotivoFin(), vigente, s.getEstado(), s.getMotivoRechazo());
        }
    }

    /** Un ingreso a terminal que espera la aprobación del administrador (4.2). */
    public record SolicitudResponse(Long sesionId, Integer usuarioId, String nombre, Integer terminalId,
            String terminalCodigo, String terminalNombre, Short estacionId, String estacionCodigo, String islaCodigo,
            OffsetDateTime desde) {

        public static SolicitudResponse de(SesionTerminal s) {
            Terminal t = s.getTerminal();
            return new SolicitudResponse(s.getId(), s.getUsuario().getId(), s.getUsuario().nombreVisible(), t.getId(),
                    t.getCodigo(), t.getNombre(), t.getEstacion().getId(), t.getEstacion().getCodigo(),
                    t.getIsla() == null ? null : t.getIsla().getCodigo(), Fechas.enPeru(s.getInicio()));
        }
    }

    /** El motivo es opcional; el operador lo ve en su pantalla. */
    public record RechazoRequest(
            @Size(max = 200, message = "El motivo admite hasta 200 caracteres")
            String motivo) {
    }
}
