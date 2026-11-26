package pe.edu.tecsup.grifo.reporte.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import pe.edu.tecsup.grifo.comun.Volumen;

/**
 * Reporte agregado de un periodo (docs/v2/backend.md 4.7). Spring lo calcula; el panel, la app
 * del dueño y la IA solo reciben esto, nunca filas crudas. Montos en soles; cada volumen va en la
 * unidad de su combustible (gal, L o m³) y los totales, separados por unidad en volumenes.
 */
public record Reporte(PeriodoInfo periodo, Ventas ventas, Comparacion comparacion, Combustible combustible,
        List<Operador> operadores, Cajas cajas, List<Tanque> inventario, Comprobantes comprobantes) {

    /** Contra el periodo anterior del mismo tipo. Variaciones en porcentaje; null si antes no hubo ventas. */
    public record Comparacion(String periodoAnterior, long ventasAnterior, BigDecimal totalAnterior,
            BigDecimal galonesAnterior, BigDecimal variacionTotal, BigDecimal variacionGalones,
            List<Volumen> volumenesAnterior, List<VariacionDeVolumen> variacionPorUnidad) {
    }

    /** Cambio porcentual del volumen de una unidad (gal, L, m³) contra el periodo anterior; solo si antes hubo de esa unidad. */
    public record VariacionDeVolumen(String unidad, BigDecimal variacion) {
    }

    public record PeriodoInfo(String tipo, String clave, LocalDate desde, LocalDate hasta, Short estacionId,
            String estacionCodigo) {
    }

    /** ticketPromedio: total entre cantidad, a 2 decimales; null si no hubo ventas. */
    public record Ventas(long cantidad, long anuladas, BigDecimal total, BigDecimal gravada, BigDecimal igv,
            Map<String, BigDecimal> porMedioDePago, Map<String, BigDecimal> porComprobante,
            BigDecimal ticketPromedio) {
    }

    /** galones suma todo, como antes; volumenes lo separa por unidad (gal y m³ no se suman). */
    @Schema(name = "CombustibleDelReporte")
    public record Combustible(BigDecimal galones, List<Producto> porProducto, List<Manguera> porManguera,
            List<Volumen> volumenes) {
    }

    /** galones: la cantidad vendida, en la unidad del producto. */
    public record Producto(String codigo, String nombre, BigDecimal galones, BigDecimal importe, String unidad) {
    }

    public record Manguera(Integer mangueraId, String estacion, String isla, String surtidor, Short numero,
            String producto, BigDecimal galones, BigDecimal importe, String unidad) {
    }

    /** Resultado de cada operador; terminales son los códigos de las terminales donde vendió. */
    @Schema(name = "OperadorDelReporte")
    public record Operador(Integer operadorId, String operador, String nombre, long ventas, BigDecimal total, BigDecimal galones,
            List<String> terminales, List<Volumen> volumenes) {
    }

    public record Cajas(long cerradas, long abiertas, BigDecimal diferenciaTotal, List<Cierre> cierres) {
    }

    /** Diferencia negativa: faltó efectivo; positiva: sobró. */
    public record Cierre(Integer cajaId, String operador, LocalDate fecha, String turno, BigDecimal esperado,
            BigDecimal contado, BigDecimal diferencia) {
    }

    /** Stock teórico al cierre del periodo contra la última medición (varillaje), con su merma. */
    public record Tanque(Integer tanqueId, String tanque, String producto, BigDecimal stockGal, String nivel,
            boolean mermaCalculada, BigDecimal medidoGal, BigDecimal mermaGal, BigDecimal mermaPorcentaje) {
    }

    public record Comprobantes(Map<String, Long> porEstado, long notasDeCredito, BigDecimal totalAnulado,
            List<Rechazado> rechazados) {
    }

    public record Rechazado(String numero, String tipo, BigDecimal total, String mensaje) {
    }
}
