package pe.edu.tecsup.grifo.facturacion.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.facturacion.Comprobante;
import pe.edu.tecsup.grifo.facturacion.DocumentoCliente;

/** Comprobantes electrónicos (v2, docs/v2/backend.md 4.4 y 4.5). */
public final class ComprobanteDtos {

    private ComprobanteDtos() {
    }

    /**
     * Motivo de la nota de crédito, del catálogo 09 de SUNAT. Solo anulaciones totales:
     * 01 anulación de la operación, 02 anulación por error en el RUC.
     */
    public record NotaCreditoRequest(
            @NotBlank(message = "El motivo es obligatorio")
            @Pattern(regexp = "01|02", message = "El motivo debe ser 01 (anulación) o 02 (error en el RUC)")
            String motivo,

            @NotBlank(message = "La descripción del motivo es obligatoria")
            @Size(max = 200, message = "La descripción admite hasta 200 caracteres")
            String descripcion) {
    }

    /** Lo que necesita la terminal para imprimir el ticket y el panel para seguir el envío. */
    public record ComprobanteResponse(Long id, Long ventaId, String tipo, String tipoDescripcion, String serie,
            Integer numero, String numeroCompleto, OffsetDateTime fechaEmision, String clienteTipoDocumento,
            String clienteNumeroDocumento, String clienteNombre, String clienteDireccion, BigDecimal gravada,
            BigDecimal igv, BigDecimal total, String estado, int intentos, OffsetDateTime proximoIntento,
            String codigoRespuesta, String mensajeRespuesta, String hash, String qr, String enlacePdf,
            String enlaceXml, String enlaceCdr, Long referenciaId, String referenciaNumero, String motivoCodigo,
            String motivoDescripcion, String clienteVerificacion) {

        public static ComprobanteResponse de(Comprobante c) {
            Comprobante ref = c.getReferencia();
            return new ComprobanteResponse(c.getId(), c.getVenta().getId(), c.getTipo(), descripcion(c.getTipo()),
                    c.getSerie(), c.getNumero(), c.numeroCompleto(), Fechas.enPeru(c.getFechaEmision()),
                    c.cliente().tipo() == DocumentoCliente.NINGUNO ? null : c.cliente().tipo().name(),
                    c.cliente().numero(), c.cliente().nombre(), c.cliente().direccion(), c.getGravada(), c.getIgv(),
                    c.getTotal(), c.getEstado(), c.getIntentos(), c.enCola() ? Fechas.enPeru(c.getProximoIntento()) : null,
                    c.getCodigoRespuesta(), c.getMensajeRespuesta(), c.getHash(), c.getQr(), c.getEnlacePdf(),
                    c.getEnlaceXml(), c.getEnlaceCdr(), ref == null ? null : ref.getId(),
                    ref == null ? null : ref.numeroCompleto(), c.getMotivoCodigo(), c.getMotivoDescripcion(),
                    c.cliente().verificacion());
        }

        private static String descripcion(String tipo) {
            return switch (tipo) {
                case "01" -> "FACTURA";
                case "03" -> "BOLETA";
                default -> "NOTA_CREDITO";
            };
        }
    }
}
