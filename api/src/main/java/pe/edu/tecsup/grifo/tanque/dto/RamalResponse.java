package pe.edu.tecsup.grifo.tanque.dto;

import pe.edu.tecsup.grifo.isla.Manguera;
import pe.edu.tecsup.grifo.tanque.Ramal;

/** Ramal con la manguera activa que alimenta (null si está libre). */
public record RamalResponse(Integer id, String codigo, Short numero, Integer tanqueId, String tanqueCodigo,
        Integer productoId, String productoNombre, boolean activo, Integer mangueraId, String mangueraCodigo) {

    public static RamalResponse de(Ramal r, Manguera manguera) {
        var tanque = r.getTanque();
        return new RamalResponse(r.getId(), r.getCodigo(), r.getNumero(), tanque.getId(), tanque.getCodigo(),
                tanque.getProducto().getId(), tanque.getProducto().getNombre(), r.estaActivo(),
                manguera == null ? null : manguera.getId(), manguera == null ? null : manguera.getCodigo());
    }
}
