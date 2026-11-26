package pe.edu.tecsup.grifo.prueba;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Deja libre el catálogo de combustibles (V30) para una prueba con transacción: la base puede traer productos con
 * claves, códigos (001 a 008) o letras de ramal del catálogo, y habilitar un combustible chocaría con ellos. Los
 * cambios se revierten con la transacción de la prueba.
 */
public final class Catalogo {

    private Catalogo() {
    }

    public static void liberar(JdbcTemplate jdbc) {
        jdbc.update("UPDATE producto SET combustible_clave = NULL WHERE combustible_clave IS NOT NULL");
        jdbc.update("UPDATE producto SET letra_ramal = NULL WHERE letra_ramal IS NOT NULL");
        jdbc.update("UPDATE producto SET codigo = 'APARTADO-' || id WHERE codigo IN "
                + "('001','002','003','004','005','006','007','008')");
    }
}
