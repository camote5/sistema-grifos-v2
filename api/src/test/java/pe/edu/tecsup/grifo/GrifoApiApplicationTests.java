package pe.edu.tecsup.grifo;

import static org.assertj.core.api.Assertions.assertThat;

import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Comprueba que la API arranca y que Flyway dejó el modelo de GRIFO-12 aplicado.
 * Necesita la base de datos: en local, datos/docker-compose.yml.
 */
@SpringBootTest
class GrifoApiApplicationTests {

    @Autowired
    private DataSource dataSource;

    @Test
    void elContextoArranca() {
        assertThat(dataSource).isNotNull();
    }

    @Test
    void lasMigracionesCrearonElModelo() {
        var jdbc = new JdbcTemplate(dataSource);
        Integer tablas = jdbc.queryForObject(
                "select count(*) from information_schema.tables where table_schema = 'public' and table_name not like 'flyway%'",
                Integer.class);
        // 28 de la V1, más empresa, estacion, terminal y sesion_terminal (V2), serie_comprobante (V3)
        // analisis_ia (V4), documento_verificado (V8), historial_configuracion (V10), solicitud_activacion (V14),
        // programacion_turno e ingreso_rechazado (V16), comprobante_archivo (V18), unidad_cliente,
        // unidad_cliente_producto, movimiento_credito, devolucion_credito, documento_adjunto,
        // historial_linea_credito y corte_credito (V19), intento_login (V23), sesion_renovacion (V26),
        // sincronizacion_precios (V29), sincronizacion_central, evento_salida y orden_del_centro (V31),
        // contrato_trabajador (V33), novedad (V36).
        assertThat(tablas).isEqualTo(57);

        Integer roles = jdbc.queryForObject("select count(*) from rol", Integer.class);
        assertThat(roles).isEqualTo(4);
    }
}
