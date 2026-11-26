package pe.edu.tecsup.grifo.producto.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.producto.PrecioProducto;
import pe.edu.tecsup.grifo.producto.Producto;

/**
 * Producto con su precio vigente. precioVigente es null si todavía no tiene precio. combustible es la clave del
 * catálogo (null en tienda y en un combustible sin enlazar); nombreCorto es el del catálogo o, si no hay, el nombre.
 */
public record ProductoResponse(Integer id, String codigo, String nombre, String tipo, String unidad,
        boolean activo, BigDecimal precioVigente, OffsetDateTime vigenteDesde, OffsetDateTime creadoEn,
        String letraRamal, String combustible, String nombreCorto) {

    public static ProductoResponse de(Producto producto, PrecioProducto vigente, String nombreCorto) {
        return new ProductoResponse(producto.getId(), producto.getCodigo(), producto.getNombre(),
                producto.getTipo(), producto.getUnidad(), producto.estaActivo(),
                vigente != null ? vigente.getPrecio() : null,
                vigente != null ? Fechas.enPeru(vigente.getVigenteDesde()) : null,
                Fechas.enPeru(producto.getCreadoEn()), producto.getLetraRamal(),
                producto.getCombustibleClave(), nombreCorto != null ? nombreCorto : producto.getNombre());
    }
}
