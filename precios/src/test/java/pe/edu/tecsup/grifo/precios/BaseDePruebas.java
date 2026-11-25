package pe.edu.tecsup.grifo.precios;

import org.springframework.jdbc.core.JdbcTemplate;

/** Deja vacías las tablas que llenan las pruebas; conserva los datos iniciales de la migración. */
public final class BaseDePruebas {

    private BaseDePruebas() {
    }

    public static void limpiar(JdbcTemplate jdbc) {
        jdbc.execute("DELETE FROM evento_salida");
        jdbc.execute("DELETE FROM precio_publicado");
        jdbc.execute("DELETE FROM calculo");
        jdbc.execute("DELETE FROM valor_lista");
        jdbc.execute("DELETE FROM lista_petroperu");
        jdbc.execute("DELETE FROM senal");
    }
}
