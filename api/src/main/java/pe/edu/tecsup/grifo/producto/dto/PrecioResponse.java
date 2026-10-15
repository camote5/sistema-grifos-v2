package pe.edu.tecsup.grifo.producto.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.producto.PrecioProducto;

/** Un precio del historial. vigenteHasta es null en el precio vigente. */
public record PrecioResponse(BigDecimal precio, OffsetDateTime vigenteDesde, OffsetDateTime vigenteHasta,
        boolean vigente, Integer registradoPor) {

    public static PrecioResponse de(PrecioProducto p) {
        return new PrecioResponse(p.getPrecio(), Fechas.enPeru(p.getVigenteDesde()),
                Fechas.enPeru(p.getVigenteHasta()), p.getVigenteHasta() == null, p.getRegistradoPor());
    }
}
