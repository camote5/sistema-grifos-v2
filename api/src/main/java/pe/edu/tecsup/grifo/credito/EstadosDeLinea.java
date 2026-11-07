package pe.edu.tecsup.grifo.credito;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import org.springframework.stereotype.Component;
import pe.edu.tecsup.grifo.cliente.Cliente;

/**
 * Los cambios de estado de una línea, siempre con historial. El sistema suspende por falta de pago y
 * reactiva cuando se paga todo lo de meses anteriores, solo si la suspendió él.
 */
@Component
public class EstadosDeLinea {

    private static final DateTimeFormatter MES = DateTimeFormatter.ofPattern("MM/yyyy");

    private final HistorialLineaRepository historial;
    private final LibroCredito libro;

    public EstadosDeLinea(HistorialLineaRepository historial, LibroCredito libro) {
        this.historial = historial;
        this.libro = libro;
    }

    public void cambiar(Cliente cliente, String nuevo, String motivo, Integer por, boolean porSistema,
            OffsetDateTime ahora) {
        historial.save(new HistorialLinea(cliente, cliente.getEstadoLinea(), nuevo, null, null, motivo, por, ahora));
        cliente.cambiarEstado(nuevo, motivo, por, porSistema, ahora);
    }

    /** Suspende por falta de pago si debe algo de antes del mes de {@code hoy}. Devuelve si la suspendió. */
    public boolean suspenderSiDebe(Cliente cliente, LocalDate hoy, OffsetDateTime ahora) {
        LocalDate enFalta = libro.primerMesEnFaltaAntesDe(cliente.getId(), hoy.withDayOfMonth(1));
        if (enFalta == null || !Cliente.LINEA_ACTIVA.equals(cliente.getEstadoLinea())) {
            return false;
        }
        cambiar(cliente, Cliente.LINEA_SUSPENDIDA, "Falta de pago del período " + MES.format(enFalta), null, true, ahora);
        return true;
    }

    /** Tras un pago: si el sistema la suspendió y ya no debe nada de meses anteriores, la reactiva. */
    public void revisarTrasPago(Cliente cliente, LocalDate hoy, OffsetDateTime ahora) {
        if (Cliente.LINEA_SUSPENDIDA.equals(cliente.getEstadoLinea()) && cliente.isEstadoPorSistema()
                && libro.pendienteAntesDe(cliente.getId(), hoy.withDayOfMonth(1)).compareTo(BigDecimal.ZERO) == 0) {
            cambiar(cliente, Cliente.LINEA_ACTIVA, "Reactivada por pago", null, true, ahora);
        }
    }

    /** Tras anular un pago: si el sistema la había reactivado y vuelve a deber de meses anteriores, la suspende. */
    public void revisarTrasAnularPago(Cliente cliente, LocalDate hoy, OffsetDateTime ahora) {
        if (Cliente.LINEA_ACTIVA.equals(cliente.getEstadoLinea()) && cliente.isEstadoPorSistema()) {
            suspenderSiDebe(cliente, hoy, ahora);
        }
    }
}
