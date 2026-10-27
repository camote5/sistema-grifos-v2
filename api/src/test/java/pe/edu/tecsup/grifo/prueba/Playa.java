package pe.edu.tecsup.grifo.prueba;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Surtidores, ramales y mangueras armados con SQL para las pruebas, con la numeración de V15:
 * surtidor S<n>-I<isla>, manguera en el bloque de su surtidor, ramal <letra>-R-<n> por combustible.
 */
public final class Playa {

    private Playa() {
    }

    /** Agrega el surtidor siguiente de la isla (S1 si no tiene) y devuelve su id. */
    public static int surtidor(JdbcTemplate jdbc, int isla) {
        return jdbc.queryForObject("""
                INSERT INTO surtidor (isla_id, numero, codigo)
                SELECT ?, x.n, 'S' || x.n || '-I' || codigo_isla_corto(?::smallint)
                FROM (SELECT coalesce(max(numero), 0) + 1 AS n FROM surtidor WHERE isla_id = ?) AS x
                RETURNING id""", Integer.class, isla, isla, isla);
    }

    /** Agrega un ramal al tanque, con el número siguiente de su combustible en la estación. */
    public static int ramal(JdbcTemplate jdbc, int tanque) {
        return jdbc.queryForObject("""
                INSERT INTO ramal (estacion_id, tanque_id, numero, codigo)
                SELECT t.estacion_id, t.id, x.n, coalesce(p.letra_ramal, 'X' || p.id) || '-R-' || x.n
                FROM tanque t JOIN producto p ON p.id = t.producto_id,
                     LATERAL (SELECT coalesce(max(r.numero), 0) + 1 AS n FROM ramal r JOIN tanque o ON o.id = r.tanque_id
                              WHERE r.estacion_id = t.estacion_id AND o.producto_id = t.producto_id) AS x
                WHERE t.id = ?
                RETURNING id""", Integer.class, tanque);
    }

    /** Agrega al surtidor la manguera siguiente de su bloque, conectada a un ramal nuevo del tanque. */
    public static int manguera(JdbcTemplate jdbc, int surtidor, int tanque) {
        int ramal = ramal(jdbc, tanque);
        return jdbc.queryForObject("""
                INSERT INTO manguera (surtidor_id, tanque_id, ramal_id, numero)
                SELECT s.id, ?, ?, coalesce((SELECT max(numero) FROM manguera WHERE surtidor_id = s.id),
                                            6 * (s.numero - 1)) + 1
                FROM surtidor s WHERE s.id = ?
                RETURNING id""", Integer.class, tanque, ramal, surtidor);
    }
}
