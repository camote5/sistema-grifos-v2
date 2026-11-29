package pe.edu.tecsup.grifo.venta.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.facturacion.dto.ComprobanteDtos.ComprobanteResponse;
import pe.edu.tecsup.grifo.venta.PagoVenta;
import pe.edu.tecsup.grifo.venta.Venta;
import pe.edu.tecsup.grifo.venta.VentaDetalle;

/** Ventas desde la terminal (v2, docs/v2/backend.md 4.3). */
public final class VentaDtos {

    private VentaDtos() {
    }

    /**
     * Un despacho que se cobra: por galones (el total sale del precio) o por importe en soles (los
     * galones salen del precio). Uno de los dos, no ambos.
     */
    public record ItemRequest(
            @NotNull(message = "La manguera es obligatoria")
            Integer mangueraId,

            @DecimalMin(value = "0.001", message = "Los galones deben ser mayores que cero")
            @Digits(integer = 5, fraction = 3, message = "Los galones admiten hasta 5 enteros y 3 decimales")
            BigDecimal galones,

            @DecimalMin(value = "0.01", message = "El importe debe ser mayor que cero")
            @Digits(integer = 7, fraction = 2, message = "El importe admite hasta 7 enteros y 2 decimales")
            BigDecimal importe) {
    }

    /** Lo que se quiere cobrar, para saber cuánto costaría antes de vender. */
    public record CotizacionRequest(
            @NotEmpty(message = "Indica qué se va a vender")
            @Size(max = 5, message = "Una venta admite hasta 5 despachos")
            List<@Valid @NotNull ItemRequest> items) {
    }

    /** Un despacho calculado con el precio vigente: galones a 3 decimales, importe a 2. */
    public record ItemCotizado(Integer mangueraId, Integer productoId, String producto, String unidad,
            BigDecimal precio, BigDecimal galones, BigDecimal importe) {
    }

    /** El total que la venta cobraría ahora mismo. No guarda nada. */
    public record Cotizacion(List<ItemCotizado> items, BigDecimal total) {
    }

    /** El cliente que figura en el comprobante. Vacío o NINGUNO: boleta sin identificar. */
    @Schema(name = "ClienteDelComprobanteRequest")
    public record ClienteRequest(
            @NotBlank(message = "El tipo de documento es obligatorio")
            @Pattern(regexp = "NINGUNO|DNI|CE|RUC|PASAPORTE",
                    message = "El tipo de documento debe ser NINGUNO, DNI, CE, RUC o PASAPORTE")
            String tipoDocumento,

            @Size(max = 15, message = "El número de documento admite hasta 15 caracteres")
            String numero,

            @Size(max = 150, message = "El nombre admite hasta 150 caracteres")
            String nombre,

            @Size(max = 200, message = "La dirección admite hasta 200 caracteres")
            String direccion) {
    }

    @Schema(name = "PagoDeVentaRequest")
    public record PagoRequest(
            @NotBlank(message = "El medio de pago es obligatorio")
            @Pattern(regexp = "EFECTIVO|TARJETA|BILLETERA|CREDITO",
                    message = "El medio de pago debe ser EFECTIVO, TARJETA, BILLETERA o CREDITO")
            String medio,

            @NotNull(message = "El monto del pago es obligatorio")
            @DecimalMin(value = "0.01", message = "El monto del pago debe ser mayor que cero")
            @Digits(integer = 10, fraction = 2, message = "El monto admite hasta 10 enteros y 2 decimales")
            BigDecimal monto,

            @Size(max = 50, message = "La referencia admite hasta 50 caracteres")
            String referencia) {
    }

    /**
     * La terminal genera uuid al abrir el formulario de venta: si el envío se repite (doble clic,
     * red lenta), la API devuelve la venta ya registrada y no la duplica.
     * clienteCreditoId solo con un pago CREDITO: el comprobante sale a nombre de ese cliente.
     */
    public record VentaRequest(
            @NotNull(message = "El identificador de la venta es obligatorio")
            UUID uuid,

            @NotEmpty(message = "La venta debe tener al menos un despacho")
            @Size(max = 5, message = "Una venta admite hasta 5 despachos")
            List<@Valid @NotNull ItemRequest> items,

            @NotBlank(message = "El tipo de comprobante es obligatorio")
            @Pattern(regexp = "BOLETA|FACTURA", message = "El comprobante debe ser BOLETA o FACTURA")
            String comprobante,

            @Valid
            ClienteRequest cliente,

            Integer clienteCreditoId,

            @NotEmpty(message = "Indica cómo se pagó")
            @Size(max = 4, message = "Una venta admite hasta 4 pagos")
            List<@Valid @NotNull PagoRequest> pagos,

            /** Unidad del padrón y kilometraje: obligatorios con el RUC de una empresa con línea de crédito. */
            Integer unidadId,

            Integer kilometraje,

            /**
             * false: el cliente sabe confirmar y aún no confirmó (una venta igual a una reciente de su caja da 409).
             * true: el operador confirma que es otra venta. Nulo: un cliente que no conoce la confirmación; no se
             * le pregunta y la venta no queda marcada.
             */
            Boolean confirmaParecida) {
    }

    public record ItemResponse(Long despachoId, Integer mangueraId, Short mangueraNumero, String surtidor,
            String isla, String productoCodigo, String producto, BigDecimal galones, BigDecimal precioUnitario,
            BigDecimal importe, String unidad) {

        public static ItemResponse de(VentaDetalle d) {
            var despacho = d.getDespacho();
            var manguera = despacho.getManguera();
            return new ItemResponse(despacho.getId(), manguera.getId(), manguera.getNumero(),
                    manguera.getSurtidor().getCodigo(), manguera.getSurtidor().getIsla().getCodigo(),
                    d.getProducto().getCodigo(), d.getProducto().getNombre(), d.getCantidad(), d.getPrecioUnitario(),
                    d.getImporte(), d.getProducto().getUnidad());
        }
    }

    public record PagoResponse(String medio, BigDecimal monto, String referencia) {

        public static PagoResponse de(PagoVenta p) {
            return new PagoResponse(p.getMedioPago(), p.getMonto(), p.getReferencia());
        }
    }

    public record VentaResponse(Long id, UUID uuid, OffsetDateTime fechaHora, Short estacionId, String estacionCodigo,
            Integer terminalId, String terminalCodigo, Integer cajaId, Integer operadorId, String operador,
            String operadorNombre,
            Integer clienteCreditoId, BigDecimal gravada, BigDecimal igv, BigDecimal total, String estado,
            OffsetDateTime anuladaEn, String motivoAnulacion, List<ItemResponse> items, List<PagoResponse> pagos,
            ComprobanteResponse comprobante, String placa, Integer kilometraje) {

        public static VentaResponse de(Venta v, ComprobanteResponse comprobante) {
            var caja = v.getCaja();
            return new VentaResponse(v.getId(), v.getUuid(), Fechas.enPeru(v.getFechaHora()),
                    caja.getEstacion().getId(), caja.getEstacion().getCodigo(), v.getTerminal().getId(),
                    v.getTerminal().getCodigo(), caja.getId(), caja.getOperador().getId(),
                    caja.getOperador().getUsername(), caja.getOperador().nombreVisible(), v.getCliente() == null ? null : v.getCliente().getId(),
                    v.getSubtotal(), v.getIgv(), v.getTotal(), v.getEstado(), Fechas.enPeru(v.getAnuladaEn()),
                    v.getMotivoAnulacion(), v.getDetalles().stream().map(ItemResponse::de).toList(),
                    v.getPagos().stream().map(PagoResponse::de).toList(), comprobante,
                    v.getUnidad() == null ? null : v.getUnidad().getPlaca(), v.getKilometraje());
        }
    }
}
