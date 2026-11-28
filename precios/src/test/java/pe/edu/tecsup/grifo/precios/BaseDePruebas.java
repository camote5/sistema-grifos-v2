package pe.edu.tecsup.grifo.precios;

import org.springframework.jdbc.core.JdbcTemplate;

/** Deja vacías las tablas que llenan las pruebas; conserva los datos iniciales de la migración. */
public final class BaseDePruebas {

    private BaseDePruebas() {
    }

    public static void limpiar(JdbcTemplate jdbc) {
        jdbc.execute("DELETE FROM precio_emergencia");
        jdbc.execute("DELETE FROM evento_salida");
        jdbc.execute("DELETE FROM precio_publicado");
        jdbc.execute("DELETE FROM calculo");
        jdbc.execute("DELETE FROM valor_lista");
        jdbc.execute("DELETE FROM lista_petroperu");
        jdbc.execute("DELETE FROM senal");
        jdbc.execute("DELETE FROM revision_fuente");
        jdbc.execute("DELETE FROM shedlock");
        // lo que las pruebas pueden cambiar de los datos iniciales
        jdbc.execute("UPDATE fuente_producto SET columna = 'DIESEL B5 UV S-50'"
                + " WHERE producto_id = (SELECT id FROM producto WHERE codigo = 'DIESEL_B5_S50')");
        jdbc.execute("UPDATE parametro SET flete = 0.20, margen = 1.50, margen_minimo = 0.30, redondeo = 0.01,"
                + " max_cambio = 1.00, max_cambio_dia = 1.50, max_salto_lista = 12");
        jdbc.execute("UPDATE sede SET activa = true, planta = 'CALLAO'");
    }
}
