package pe.edu.tecsup.grifo.facturacion;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Toma el siguiente número de una serie. El UPDATE bloquea la fila de la serie hasta el fin de la
 * transacción de la venta: si dos ventas piden número a la vez, la segunda espera y recibe el
 * siguiente. Si la venta falla y se revierte, el número también se revierte y no queda un hueco.
 */
@Component
public class Correlativos {

    private final JdbcTemplate jdbc;

    public Correlativos(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public int siguiente(Short serieId) {
        List<Integer> numero = jdbc.queryForList("""
                UPDATE serie_comprobante SET ultimo_numero = ultimo_numero + 1
                WHERE id = ? AND activa RETURNING ultimo_numero""", Integer.class, serieId);
        if (numero.isEmpty()) {
            throw new IllegalStateException("La serie " + serieId + " no está activa");
        }
        return numero.getFirst();
    }
}
