package pe.edu.tecsup.grifo.playa;

import java.math.BigDecimal;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.List;
import pe.edu.tecsup.grifo.caja.dto.CajaDtos.CajaResponse;
import pe.edu.tecsup.grifo.terminal.dto.TerminalDtos.TerminalDeSesion;

/**
 * Todo lo que la terminal de playa necesita para vender, en una sola respuesta: quién trabaja,
 * en qué turno, su caja, los combustibles de la isla con su precio y el estado de cada surtidor.
 */
public record PanelTerminal(TerminalDeSesion terminal, Operador operador, Turno turno, boolean estacionBloqueada,
        String bloqueoMotivo, CajaResponse caja, List<Combustible> combustibles, List<Surtidor> surtidores,
        OffsetDateTime actualizadoEn) {

    public record Operador(Integer usuarioId, String username, String nombre, String rol) {
    }

    public record Turno(String nombre, LocalTime horaInicio, LocalTime horaFin) {
    }

    /** Un combustible que se vende en la isla, con su nombre corto (el del catálogo o, sin clave, su nombre), su precio vigente y las mangueras que lo despachan. */
    public record Combustible(Integer productoId, String codigo, String nombre, String nombreCorto, String unidad,
            BigDecimal precio, List<MangueraDeCombustible> mangueras) {
    }

    /** codigo: M-8-6, manguera 8 de la isla 6 (4.13). */
    public record MangueraDeCombustible(Integer mangueraId, Short numero, String surtidor, String codigo,
            boolean sinStock) {
    }

    /**
     * Estado de un surtidor. DISPONIBLE u FUERA_DE_SERVICIO; el sistema no lee los surtidores en
     * vivo, así que la actividad es la del último despacho registrado hoy.
     */
    public record Surtidor(Integer surtidorId, String codigo, String isla, String estado,
            List<MangueraDeSurtidor> mangueras, UltimoDespacho ultimoDespacho) {
    }

    public record MangueraDeSurtidor(Integer mangueraId, Short numero, String producto, BigDecimal precio,
            boolean activa, String codigo) {
    }

    public record UltimoDespacho(OffsetDateTime fechaHora, String producto, BigDecimal galones, BigDecimal monto,
            String unidad) {
    }
}
