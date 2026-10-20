package pe.edu.tecsup.grifo.monitoreo.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Lo que la app del dueño muestra de cada estación, consultado cada 10–15 s
 * (docs/v2/backend.md 4.8). alertas son mensajes listos para mostrar.
 */
public record EstacionEnVivo(Short estacionId, String codigo, String nombre, Hoy hoy, List<CajaAbierta> cajasAbiertas,
        List<TerminalActiva> terminales, List<TanqueEnVivo> tanques, ComprobantesEnVivo comprobantes,
        List<String> alertas, OffsetDateTime actualizadoEn) {

    public record Hoy(long ventas, BigDecimal total, BigDecimal galones, OffsetDateTime ultimaVenta) {
    }

    /** terminalActual: dónde tiene la sesión abierta ahora el operador (null si salió). */
    public record CajaAbierta(Integer cajaId, String operador, OffsetDateTime desde, String terminalActual,
            long ventas, BigDecimal total, BigDecimal efectivoEsperado) {
    }

    public record TerminalActiva(Integer terminalId, String codigo, String nombre, String isla, String ocupante) {
    }

    public record TanqueEnVivo(Integer tanqueId, String tanque, String producto, BigDecimal stockGal,
            BigDecimal porcentaje, String nivel) {
    }

    public record ComprobantesEnVivo(long enCola, long rechazadosHoy, OffsetDateTime colaDesde) {
    }
}
