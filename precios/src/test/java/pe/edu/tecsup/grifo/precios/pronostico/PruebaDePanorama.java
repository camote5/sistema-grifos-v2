package pe.edu.tecsup.grifo.precios.pronostico;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import pe.edu.tecsup.grifo.precios.BaseDePruebas;

/** Base de las pruebas del panorama: base vacía y ayudas para sembrar señales, listas y precios. */
@SpringBootTest
abstract class PruebaDePanorama {

    static final OffsetDateTime AHORA = OffsetDateTime.parse("2026-11-26T10:00:00-05:00");

    @Autowired JdbcTemplate jdbc;
    @Autowired ServicioDePanorama panorama;

    @BeforeEach
    void baseVacia() {
        BaseDePruebas.limpiar(jdbc);
    }

    Panorama hoy() {
        return panorama.panorama(new pe.edu.tecsup.grifo.precios.web.IntervencionDto(java.util.List.of(),
                java.util.List.of()), AHORA);
    }

    void senal(String tipo, String valor, OffsetDateTime fecha) {
        jdbc.update("INSERT INTO senal (tipo, valor, fuente, fecha_dato, leida_en) VALUES (?, ?, 'PRUEBA', ?, ?)",
                tipo, new BigDecimal(valor), fecha, fecha);
    }

    /** Una lista leída que rige desde {@code vigente}; devuelve su id. */
    long lista(String numero, OffsetDateTime vigente) {
        return jdbc.queryForObject("INSERT INTO lista_petroperu (numero, url, vigente_desde, huella, estado, leida_en)"
                + " VALUES (?, ?, ?, ?, 'LEIDA', ?) RETURNING id", Long.class, numero, "https://prueba/" + numero,
                vigente, "h-" + numero, vigente.minusDays(1));
    }

    void valor(long lista, String tabla, String planta, String columna, String valor) {
        jdbc.update("INSERT INTO valor_lista (lista_id, tabla, planta, columna, valor) VALUES (?, ?, ?, ?, ?)",
                lista, tabla, planta, columna, new BigDecimal(valor));
    }

    Panorama.Senal senal(Panorama p, String tipo) {
        return p.senales().stream().filter(s -> s.tipo().equals(tipo)).findFirst().orElseThrow();
    }

    Panorama.Alerta alerta(Panorama p, String tipo) {
        return p.alertas().stream().filter(a -> a.tipo().equals(tipo)).findFirst().orElse(null);
    }
}
