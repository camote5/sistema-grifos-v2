package pe.edu.tecsup.grifo.precios.web;

import org.springframework.jdbc.core.JdbcTemplate;

/** Deja la base sin listas, cálculos ni precios (las pruebas que parten de cero). */
final class BaseDeListas {

    private BaseDeListas() {
    }

    static void vaciar(JdbcTemplate jdbc) {
        jdbc.execute("DELETE FROM evento_salida");
        jdbc.execute("DELETE FROM precio_publicado");
        jdbc.execute("DELETE FROM calculo");
        jdbc.execute("DELETE FROM valor_lista");
        jdbc.execute("DELETE FROM lista_petroperu");
        jdbc.execute("DELETE FROM senal");
    }
}
