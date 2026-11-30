package pe.edu.tecsup.grifo.reporte;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * El esquema de la analítica (V24, docs/v2/backend.md 4.16). Criterios:
 * 1. Existen las vistas que leen los reportes y el pronóstico (V32: despacho_de_tanque), sin hashes ni credenciales.
 * 2. El rol grifo_analitica lee esas vistas y nada más: ni las tablas de public ni escribir.
 */
@SpringBootTest
@Transactional
class EsquemaDeAnaliticaTest {

    static final List<String> VISTAS = List.of("comprobante", "despacho", "despacho_de_tanque", "estacion", "isla",
            "manguera", "novedad", "operador",
            "pago_venta", "producto", "serie_comprobante", "surtidor", "tanque", "terminal", "turno", "turno_caja", "usuario",
            "venta", "venta_detalle");

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void existenLasVistasDeLaAnalitica() {
        assertThat(jdbc.queryForList("SELECT table_name FROM information_schema.views WHERE table_schema = 'analitica' "
                + "ORDER BY table_name", String.class)).containsExactlyElementsOf(VISTAS);
    }

    @Test
    void ningunaVistaExponeDatosSensibles() {
        assertThat(jdbc.queryForList("SELECT table_name || '.' || column_name FROM information_schema.columns "
                + "WHERE table_schema = 'analitica' AND column_name ~ '(hash|secreto|credencial|pin|dni|xml|cdr|"
                + "password|documento|cliente)'", String.class)).isEmpty();
        assertThat(jdbc.queryForList("SELECT column_name FROM information_schema.columns WHERE table_schema = 'analitica' "
                + "AND table_name = 'usuario' ORDER BY ordinal_position", String.class))
                .containsExactly("id", "username", "rol", "activo");
    }

    @Test
    void elRolDeAnaliticaSoloLeeSusVistas() {
        jdbc.execute("SET LOCAL ROLE grifo_analitica");
        assertThat(jdbc.queryForObject("SELECT count(*) >= 0 FROM analitica.venta", Boolean.class)).isTrue();
        assertThatThrownBy(() -> jdbc.queryForObject("SELECT count(*) FROM public.usuario", Long.class))
                .isInstanceOf(DataAccessException.class).rootCause().hasMessageContaining("permission denied");
    }

    @Test
    void elRolDeAnaliticaNoEscribe() {
        jdbc.execute("SET LOCAL ROLE grifo_analitica");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM analitica.venta"))
                .isInstanceOf(DataAccessException.class).rootCause().hasMessageContaining("permission denied");
    }

    @Test
    void elRolDeAnaliticaNoCreaTablas() {
        jdbc.execute("SET LOCAL ROLE grifo_analitica");
        assertThatThrownBy(() -> jdbc.execute("CREATE TABLE analitica.intrusa (id int)"))
                .isInstanceOf(DataAccessException.class).rootCause().hasMessageContaining("permission denied");
    }
}
