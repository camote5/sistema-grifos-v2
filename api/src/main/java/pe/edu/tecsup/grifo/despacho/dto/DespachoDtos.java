package pe.edu.tecsup.grifo.despacho.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.despacho.Despacho;

/** Respuesta de GRIFO-38. uuidDispositivo lo genera la API al vender (v2). */
public final class DespachoDtos {

    private DespachoDtos() {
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
