package pe.edu.tecsup.grifo.producto.dto;

import pe.edu.tecsup.grifo.producto.Combustible;

/** Un combustible del catálogo oficial; habilitado si ya existe un producto con su clave (activo o no). */
public record CombustibleResponse(String clave, String codigo, String nombre, String nombreCorto, String unidad,
        String letraRamal, boolean habilitado, Integer productoId) {

    public static CombustibleResponse de(Combustible c, Integer productoId) {
        return new CombustibleResponse(c.getClave(), c.getCodigo(), c.getNombre(), c.getNombreCorto(), c.getUnidad(),
                c.getLetraRamal(), productoId != null, productoId);
    }
}
