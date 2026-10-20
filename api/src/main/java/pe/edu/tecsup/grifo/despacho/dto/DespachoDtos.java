package pe.edu.tecsup.grifo.despacho.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.despacho.Despacho;

/** Petición y respuesta de GRIFO-38. */
public final class DespachoDtos {

    private DespachoDtos() {
    }

    /**
     * Lo que envía la app. El precio y el monto no se envían: la API los calcula con el precio
     * vigente del producto a la hora del despacho. fechaHora es opcional: sin ella, la hora actual.
     */
    public record DespachoRequest(
            @NotNull(message = "El identificador del dispositivo es obligatorio")
            UUID uuidDispositivo,

            @NotNull(message = "La manguera es obligatoria")
            Integer mangueraId,

            @NotNull(message = "Los galones son obligatorios")
            @DecimalMin(value = "0.001", message = "Los galones deben ser mayores que cero")
            @Digits(integer = 5, fraction = 3, message = "Los galones admiten hasta 5 enteros y 3 decimales")
            BigDecimal galones,

            OffsetDateTime fechaHora) {
    }

    public record DespachoResponse(Long id, UUID uuidDispositivo, Integer mangueraId, Short mangueraNumero,
            String surtidor, String isla, String producto, Integer trabajadorId, String trabajador,
            OffsetDateTime fechaHora, BigDecimal galones, BigDecimal precioUnitario, BigDecimal monto,
            OffsetDateTime sincronizadoEn) {

        public static DespachoResponse de(Despacho d) {
            var manguera = d.getManguera();
            var surtidor = manguera.getSurtidor();
            return new DespachoResponse(d.getId(), d.getUuidDispositivo(), manguera.getId(), manguera.getNumero(),
                    surtidor.getCodigo(), surtidor.getIsla().getCodigo(), manguera.getTanque().getProducto().getNombre(),
                    d.getTrabajador().getId(), d.getTrabajador().nombreCompleto(), Fechas.enPeru(d.getFechaHora()),
                    d.getGalones(), d.getPrecioUnitario(), d.getMonto(), Fechas.enPeru(d.getSincronizadoEn()));
        }
    }
}
