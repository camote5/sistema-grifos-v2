package pe.edu.tecsup.grifo.isla.dto;

import java.time.OffsetDateTime;
import java.util.List;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.isla.Isla;
import pe.edu.tecsup.grifo.isla.Manguera;
import pe.edu.tecsup.grifo.isla.Surtidor;

/** Isla con su estructura completa: surtidores y, en cada uno, sus mangueras. */
public record IslaResponse(Short id, Short estacionId, String estacionCodigo, String codigo, String nombre, boolean activo,
        List<SurtidorResponse> surtidores, OffsetDateTime creadoEn, Short numero) {

    public record SurtidorResponse(Integer id, String codigo, boolean activo, List<MangueraResponse> mangueras,
            OffsetDateTime creadoEn, Short numero) {

        public static SurtidorResponse de(Surtidor s) {
            return new SurtidorResponse(s.getId(), s.getCodigo(), s.estaActivo(),
                    s.getMangueras().stream().map(MangueraResponse::de).toList(), Fechas.enPeru(s.getCreadoEn()),
                    s.getNumero());
        }
    }

    /** La manguera indica de qué tanque toma combustible y, por tanto, qué producto despacha. */
    public record MangueraResponse(Integer id, Short numero, boolean activo, Integer tanqueId,
            String tanqueCodigo, Integer productoId, String productoCodigo, String productoNombre,
            OffsetDateTime creadoEn, String codigo, Integer ramalId, String ramalCodigo) {

        public static MangueraResponse de(Manguera m) {
            var tanque = m.getTanque();
            var producto = tanque.getProducto();
            return new MangueraResponse(m.getId(), m.getNumero(), m.estaActiva(), tanque.getId(),
                    tanque.getCodigo(), producto.getId(), producto.getCodigo(), producto.getNombre(),
                    Fechas.enPeru(m.getCreadoEn()), m.getCodigo(), m.getRamal().getId(), m.getRamal().getCodigo());
        }
    }

    public static IslaResponse de(Isla isla) {
        return new IslaResponse(isla.getId(), isla.getEstacion().getId(), isla.getEstacion().getCodigo(),
                isla.getCodigo(), isla.getNombre(), isla.estaActiva(),
                isla.getSurtidores().stream().map(SurtidorResponse::de).toList(), Fechas.enPeru(isla.getCreadoEn()),
                isla.getNumero());
    }
}
