package pe.edu.tecsup.grifo.caja.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import pe.edu.tecsup.grifo.caja.MovimientoCaja;
import pe.edu.tecsup.grifo.comun.Volumen;
import pe.edu.tecsup.grifo.caja.TurnoCaja;
import pe.edu.tecsup.grifo.comun.Fechas;

/** Cajas de los operadores (v2, docs/v2/backend.md 4.6). */
public final class CajaDtos {

    private CajaDtos() {
    }

    public record AbrirCajaRequest(
            @NotNull(message = "El fondo inicial es obligatorio")
            @DecimalMin(value = "0", message = "El fondo inicial no puede ser negativo")
            @Digits(integer = 10, fraction = 2, message = "El fondo admite hasta 10 enteros y 2 decimales")
            BigDecimal montoInicial) {
    }

    @Schema(name = "CierreDeCajaRequest")
    public record CierreRequest(
            @NotNull(message = "El efectivo contado es obligatorio")
            @DecimalMin(value = "0", message = "El efectivo contado no puede ser negativo")
            @Digits(integer = 10, fraction = 2, message = "El efectivo admite hasta 10 enteros y 2 decimales")
            BigDecimal efectivoContado,

            @Size(max = 200, message = "La observación admite hasta 200 caracteres")
            String observacion) {
    }

    public record EntregaRequest(
            @NotNull(message = "El efectivo que entregas es obligatorio")
            @DecimalMin(value = "0", message = "El efectivo no puede ser negativo")
            @Digits(integer = 10, fraction = 2, message = "El efectivo admite hasta 10 enteros y 2 decimales")
            BigDecimal efectivoDeclarado,

            @Size(max = 200, message = "La observación admite hasta 200 caracteres")
            String observacion) {
    }

    public record MovimientoRequest(
            @NotBlank(message = "El tipo es obligatorio")
            @Pattern(regexp = "INGRESO|EGRESO", message = "El tipo debe ser INGRESO o EGRESO")
            String tipo,

            @NotNull(message = "El monto es obligatorio")
            @DecimalMin(value = "0.01", message = "El monto debe ser mayor que cero")
            @Digits(integer = 10, fraction = 2, message = "El monto admite hasta 10 enteros y 2 decimales")
            BigDecimal monto,

            @NotBlank(message = "El motivo es obligatorio")
            @Size(max = 150, message = "El motivo admite hasta 150 caracteres")
            String motivo) {
    }

    /**
     * Lo que pasó en la caja. efectivoEsperado = fondo inicial + ventas en efectivo + ingresos -
     * egresos; las ventas anuladas no cuentan. galones suma todo; volumenes lo separa por unidad.
     */
    public record ResumenCaja(long ventas, long anuladas, BigDecimal total, BigDecimal galones,
            Map<String, BigDecimal> porMedioDePago, BigDecimal ingresos, BigDecimal egresos,
            BigDecimal efectivoEsperado, List<Volumen> volumenes) {
    }

    /** Una terminal donde trabajó el operador mientras su caja estuvo abierta. */
    public record TerminalUsada(Integer terminalId, String codigo, String nombre, OffsetDateTime desde,
            OffsetDateTime hasta) {
    }

    public record MovimientoResponse(Integer id, String tipo, BigDecimal monto, String motivo,
            OffsetDateTime fechaHora) {

        public static MovimientoResponse de(MovimientoCaja m) {
            return new MovimientoResponse(m.getId(), m.getTipo(), m.getMonto(), m.getMotivo(),
                    Fechas.enPeru(m.getFechaHora()));
        }
    }

    public record CajaResponse(Integer id, Short estacionId, String estacionCodigo, Integer operadorId,
            String operador, String operadorNombre, String turno, LocalDate fecha, OffsetDateTime abiertoEn, OffsetDateTime cerradoEn,
            String estado, BigDecimal montoInicial, BigDecimal efectivoEsperado, BigDecimal efectivoDeclarado,
            OffsetDateTime entregadoEn, BigDecimal efectivoContado, BigDecimal diferencia, String cerradoPor,
            String observacion, ResumenCaja resumen,
            List<TerminalUsada> terminales, List<MovimientoResponse> movimientos) {

        /** Hasta el cierre, el efectivo esperado es el del momento; al cerrar queda congelado. */
        public static CajaResponse de(TurnoCaja c, ResumenCaja resumen, List<TerminalUsada> terminales,
                List<MovimientoResponse> movimientos) {
            return new CajaResponse(c.getId(), c.getEstacion().getId(), c.getEstacion().getCodigo(),
                    c.getOperador().getId(), c.getOperador().getUsername(), c.getOperador().nombreVisible(),
                    c.getTurno().getNombre(), c.getFecha(),
                    Fechas.enPeru(c.getAbiertoEn()), Fechas.enPeru(c.getCerradoEn()), c.getEstado(),
                    c.getMontoInicial(), c.estaCerrada() ? c.getEfectivoEsperado() : resumen.efectivoEsperado(),
                    c.getEfectivoDeclarado(), Fechas.enPeru(c.getEntregadoEn()), c.getEfectivoContado(),
                    c.getDiferencia(),
                    c.getCerradoPor() == null ? null : c.getCerradoPor().getUsername(), c.getObservacion(), resumen,
                    terminales, movimientos);
        }
    }
}
