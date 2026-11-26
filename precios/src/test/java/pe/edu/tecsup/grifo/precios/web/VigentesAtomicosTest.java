package pe.edu.tecsup.grifo.precios.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * I1: las filas y la versión de {@code vigentes} salen de UNA sola foto de la base. Si una publicación se confirma
 * mientras se arma la respuesta, la versión no puede ser mayor que la de las filas que lleva: la API guardaría una
 * versión que nunca recibió y no la volvería a pedir.
 */
class VigentesAtomicosTest extends PruebaWeb {

    @Autowired PlatformTransactionManager transacciones;

    /** Consultas de prueba: el gancho corre justo después de leer las filas y antes de leer la versión. */
    private Runnable gancho = () -> { };
    private Consultas consultas;

    @BeforeEach
    void consultasConGancho() {
        consultas = new Consultas(jdbc, transacciones, 60) {
            @Override
            void despuesDeLeerLasFilas() {
                gancho.run();
            }
        };
    }

    @Test
    void una_publicacion_que_se_confirma_a_mitad_de_la_respuesta_no_adelanta_la_version() {
        long antes = jdbc.queryForObject("SELECT max(version) FROM precio_publicado", Long.class);
        List<Long> yaLasTiene = jdbc.queryForList("SELECT version FROM precio_publicado ORDER BY version", Long.class);
        long corte = yaLasTiene.get(5);
        // justo después de leer las filas, otra transacción publica y confirma un precio nuevo
        // (en otro hilo: es otra conexión y otra transacción, como la de otra réplica)
        gancho = () -> java.util.concurrent.CompletableFuture.runAsync(() -> jdbc.update(
                "INSERT INTO precio_publicado (sede_id, producto_id, precio, version, vigente_desde, origen)"
                + " SELECT s.id, p.id, 2.10, nextval('version_precios'), now() - interval '1 minute', 'MANUAL'"
                + " FROM sede s, producto p WHERE s.codigo = 'E01' AND p.codigo = '004'")).join();

        PreciosVigentes respuesta = consultas.vigentes(corte, null);

        long mayorDeLasFilas = respuesta.precios().stream().mapToLong(PrecioVigente::version).max().orElse(corte);
        assertThat(respuesta.version()).isEqualTo(mayorDeLasFilas).isEqualTo(antes);
        gancho = () -> { };
        // y lo publicado a mitad de camino se entrega en la siguiente consulta
        PreciosVigentes siguiente = consultas.vigentes(respuesta.version(), null);
        assertThat(siguiente.precios()).extracting(PrecioVigente::producto).containsExactly("004");
        assertThat(siguiente.version()).isGreaterThan(antes);
    }
}
