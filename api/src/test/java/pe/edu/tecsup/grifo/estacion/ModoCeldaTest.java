package pe.edu.tecsup.grifo.estacion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;

/**
 * Modo celda (docs/v2/backend.md 4.19): la API de una sola sede adopta la estación de su base al arrancar.
 * 1. Una base nueva pasa a llamarse como la sede y toma sus series.
 * 2. Nunca se cambia el código de una estación con movimientos ni una serie que ya emitió.
 * 3. Con más de una estación, la celda no arranca.
 */
@SpringBootTest
@Transactional
class ModoCeldaTest {

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager tx;

    private InicializadorDeCelda con(String codigo, String nombre, String direccion, String anexo, Integer serie) {
        return new InicializadorDeCelda(new ModoCelda(codigo, nombre, direccion, anexo, serie), jdbc, tx);
    }

    /** Deja la base como recién migrada: solo la estación E01, sin movimientos ni series usadas. */
    private void baseNueva() {
        jdbc.update("DELETE FROM estacion WHERE codigo <> 'E01'");
        jdbc.update("UPDATE serie_comprobante SET ultimo_numero = 0");
    }

    private List<String> series() {
        return jdbc.queryForList("SELECT btrim(serie) FROM serie_comprobante ORDER BY serie", String.class);
    }

    @Test
    void sin_codigo_no_hace_nada() {
        baseNueva();
        con("", null, null, null, null).adoptar();

        assertThat(jdbc.queryForObject("SELECT codigo FROM estacion", String.class)).isEqualTo("E01");
        assertThat(series()).containsExactly("B001", "BC01", "F001", "FC01");
    }

    @Test
    void adopta_la_estacion_unica_de_una_base_nueva() {
        baseNueva();
        con("E02", "Sede Norte", "Av. Túpac Amaru 4520, Comas", "0001", 2).adoptar();

        assertThat(jdbc.queryForMap("SELECT codigo, nombre, direccion, codigo_sunat FROM estacion"))
                .containsEntry("codigo", "E02").containsEntry("nombre", "Sede Norte")
                .containsEntry("direccion", "Av. Túpac Amaru 4520, Comas").containsEntry("codigo_sunat", "0001");
    }

    @Test
    void asigna_las_series_de_su_numero_si_aun_no_emitio() {
        baseNueva();
        con("E02", null, null, null, 2).adoptar();

        assertThat(series()).containsExactly("B002", "BC02", "F002", "FC02");
    }

    @Test
    void con_la_misma_configuracion_no_cambia_nada() {
        baseNueva();
        InicializadorDeCelda celda = con("E02", "Sede Norte", null, "0001", 2);
        celda.adoptar();
        celda.adoptar();

        assertThat(jdbc.queryForObject("SELECT count(*) FROM estacion", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT codigo FROM estacion", String.class)).isEqualTo("E02");
        assertThat(series()).containsExactly("B002", "BC02", "F002", "FC02");
    }

    @Test
    void el_codigo_se_normaliza_a_mayusculas() {
        baseNueva();
        con(" e02 ", null, null, null, null).adoptar();

        assertThat(jdbc.queryForObject("SELECT codigo FROM estacion", String.class)).isEqualTo("E02");
    }

    @Test
    void no_arranca_si_hay_mas_de_una_estacion() {
        baseNueva();
        jdbc.update("INSERT INTO estacion (codigo, nombre, direccion, codigo_sunat) VALUES ('T-E09', 'Otra', 'x', '0009')");

        assertThatThrownBy(() -> con("E01", null, null, null, null).adoptar())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("2 estaciones").hasMessageContaining("E01").hasMessageContaining("T-E09");
    }

    @Test
    void no_cambia_el_codigo_de_una_estacion_con_movimientos() {
        baseNueva();
        conUnaCaja();

        assertThatThrownBy(() -> con("E02", null, null, null, null).adoptar())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("E01").hasMessageContaining("ya tiene movimientos");
        assertThat(jdbc.queryForObject("SELECT codigo FROM estacion", String.class)).isEqualTo("E01");
    }

    @Test
    void no_cambia_una_serie_que_ya_emitio() {
        baseNueva();
        jdbc.update("UPDATE serie_comprobante SET ultimo_numero = 5 WHERE serie = 'B001'");

        assertThatThrownBy(() -> con("E01", null, null, null, 2).adoptar())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("B001").hasMessageContaining("ya emitió");
        assertThat(series()).containsExactly("B001", "BC01", "F001", "FC01");
    }

    @Test
    void una_estacion_con_movimientos_y_su_mismo_codigo_arranca_igual() {
        baseNueva();
        conUnaCaja();
        jdbc.update("UPDATE serie_comprobante SET ultimo_numero = 5 WHERE serie = 'B001'");

        con("E01", "Otro nombre", null, null, 1).adoptar();

        // con movimientos no se pisan los datos que ya puso el administrador
        assertThat(jdbc.queryForObject("SELECT nombre FROM estacion", String.class)).isEqualTo("Estación principal");
        assertThat(series()).containsExactly("B001", "BC01", "F001", "FC01");
    }

    /** Un turno de caja en la estación: ya hubo operación. */
    private void conUnaCaja() {
        Integer rol = jdbc.queryForObject("SELECT id FROM rol WHERE codigo = 'OPERADOR'", Integer.class);
        Integer usuario = jdbc.queryForObject("INSERT INTO usuario (username, password_hash, rol_id)"
                + " VALUES ('celda.operador', '!', ?) RETURNING id", Integer.class, rol);
        Integer turno = jdbc.queryForObject("SELECT id FROM turno ORDER BY id LIMIT 1", Integer.class);
        jdbc.update("INSERT INTO turno_caja (estacion_id, operador_id, turno_id, fecha, monto_inicial)"
                + " SELECT e.id, ?, ?, current_date, 0 FROM estacion e", usuario, turno);
    }
}
