package pe.edu.tecsup.grifo.monitoreo.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import pe.edu.tecsup.grifo.comun.Volumen;
import java.util.Map;

/**
 * Lo que la app del dueño y el panel del administrador muestran de cada estación, consultado cada
 * 10–15 s (docs/v2/backend.md 4.8). alertas son mensajes listos para mostrar.
 */
public record EstacionEnVivo(Short estacionId, String codigo, String nombre, boolean bloqueada, String bloqueoMotivo,
        Hoy hoy, List<IslaEnVivo> islas, List<CajaAbierta> cajasAbiertas, long cajasPorCerrar,
        List<TerminalActiva> terminales, List<TanqueEnVivo> tanques, List<VentaReciente> ultimasVentas,
        ComprobantesEnVivo comprobantes, List<String> alertas, OffsetDateTime actualizadoEn) {

    /**
     * Lo vendido hoy. ayerMismaHora es lo vendido ayer hasta esta misma hora; variacion, el cambio
     * en porcentaje (null si ayer no hubo ventas). galones suma todo; volumenes lo separa por unidad.
     */
    public record Hoy(long ventas, BigDecimal total, BigDecimal galones, Map<String, BigDecimal> porMedioDePago,
            BigDecimal ayerMismaHora, BigDecimal variacion, OffsetDateTime ultimaVenta, List<Volumen> volumenes) {
    }

    /** operadores: quiénes están ahora en una terminal de la isla. */
    public record IslaEnVivo(Short islaId, String codigo, String nombre, boolean activa, long surtidores,
            long surtidoresOperativos, List<String> operadores, BigDecimal total, BigDecimal galones) {
    }

    /** terminalActual: dónde tiene la sesión abierta ahora el operador (null si salió). */
    public record CajaAbierta(Integer cajaId, String operador, String operadorNombre, OffsetDateTime desde,
            String turno, String terminalActual, long ventas, BigDecimal total, BigDecimal efectivoEsperado) {
    }

    public record TerminalActiva(Integer terminalId, String codigo, String nombre, String isla, String ocupante,
            String ocupanteNombre, boolean ocupantePendiente) {
    }

    public record TanqueEnVivo(Integer tanqueId, String tanque, String producto, BigDecimal stockGal,
            BigDecimal capacidadGal, BigDecimal porcentaje, String nivel, String unidad) {
    }

    /**
     * medioPago es MIXTO si se pagó con más de un medio. unidad es la unidad común de los productos de
     * la venta (galones suma toda la cantidad); null si la venta mezcla unidades.
     */
    public record VentaReciente(Long ventaId, OffsetDateTime fechaHora, String isla, String operador,
            String productos, BigDecimal galones, BigDecimal total, String medioPago, String comprobante,
            String estadoComprobante, String estado, String unidad) {
    }

    public record ComprobantesEnVivo(long enCola, long rechazadosHoy, OffsetDateTime colaDesde) {
    }
}
