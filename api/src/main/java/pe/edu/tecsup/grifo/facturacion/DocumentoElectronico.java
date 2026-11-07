package pe.edu.tecsup.grifo.facturacion;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Lo que se envía al PSE/OSE: el comprobante completo, independiente del proveedor. Cada adaptador
 * (simulador, Nubefact u otro) lo traduce al formato que pide.
 */
public record DocumentoElectronico(Emisor emisor, String tipo, String serie, int numero, OffsetDateTime fechaEmision,
        DatosCliente cliente, String moneda, BigDecimal gravada, BigDecimal igv, BigDecimal total, List<Linea> lineas,
        Referencia referencia, BigDecimal tasaIgv, FormaPago formaPago) {

    /**
     * Factura con parte a crédito: el monto pendiente y una cuota que vence el día 1 del mes siguiente
     * (docs/v2/backend.md 4.15). null = Contado.
     */
    public record FormaPago(BigDecimal montoPendiente, LocalDate vencimiento) {
    }

    /** La empresa y el establecimiento (estación) que emite. */
    public record Emisor(String ruc, String razonSocial, String nombreComercial, String direccionFiscal,
            String codigoEstablecimiento, String direccionEstablecimiento, String ubigeo) {
    }

    /**
     * Una línea del comprobante. valorUnitario es sin IGV; precioUnitario, con IGV. unidad sigue el
     * catálogo 03 de SUNAT (GLL = galón).
     */
    public record Linea(String codigo, String descripcion, String unidad, BigDecimal cantidad,
            BigDecimal valorUnitario, BigDecimal precioUnitario, BigDecimal gravada, BigDecimal igv,
            BigDecimal total) {
    }

    /** Solo en notas de crédito: el comprobante que se anula y el motivo (catálogo 09). */
    public record Referencia(String tipo, String serie, int numero, String motivoCodigo, String motivoDescripcion) {
    }

    public String numeroCompleto() {
        return serie + "-" + String.format("%08d", numero);
    }
}
