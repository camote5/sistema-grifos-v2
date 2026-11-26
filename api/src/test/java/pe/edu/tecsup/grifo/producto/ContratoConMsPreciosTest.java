package pe.edu.tecsup.grifo.producto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;
import pe.edu.tecsup.grifo.estacion.EstacionRepository;
import pe.edu.tecsup.grifo.prueba.Catalogo;

/**
 * M12: el sincronizador consume el JSON REAL que arma ms-precios (src/test/resources/precios/vigentes.json lo genera y
 * lo compara la prueba ContratoConLaApiTest de precios/): los nombres y tipos de los campos son los verdaderos.
 */
@SpringBootTest
@Transactional
class ContratoConMsPreciosTest {

    @Autowired JdbcTemplate jdbc;
    @Autowired PrecioProductoRepository precios;
    @Autowired ProductoRepository productos;
    @Autowired EstacionRepository estaciones;
    @Autowired ApplicationEventPublisher eventos;
    @Autowired PlatformTransactionManager tx;

    @Test
    void el_sincronizador_entiende_el_json_real_de_vigentes() throws IOException {
        String json = new String(new ClassPathResource("precios/vigentes.json").getInputStream().readAllBytes(),
                StandardCharsets.UTF_8);
        Catalogo.liberar(jdbc);
        String[][] habilitados = {{"001", "GLP"}, {"002", "GASOHOL_REGULAR"}, {"003", "GASOHOL_PREMIUM"},
                {"005", "DIESEL_B5_S50"}};
        for (String[] h : habilitados) {
            jdbc.update("INSERT INTO producto (codigo, nombre, tipo, unidad, combustible_clave)"
                    + " VALUES (?, ?, 'COMBUSTIBLE', 'GAL', ?)", h[0], "Combustible " + h[1], h[1]);
        }
        jdbc.update("UPDATE sincronizacion_precios SET version = 0 WHERE id = 1");
        RestClient.Builder constructor = RestClient.builder();
        MockRestServiceServer ms = MockRestServiceServer.bindTo(constructor).build();
        ms.expect(requestTo("http://precios.prueba:8082/api/v1/precios/vigentes?desdeVersion=0"))
                .andRespond(withSuccess(json, MediaType.APPLICATION_JSON));
        var sincronizador = new SincronizadorDePrecios(
                new ClientePrecios(constructor, "http://precios.prueba:8082", "clave"), precios, productos, estaciones,
                jdbc, eventos, tx);

        int aplicados = sincronizador.sincronizar();

        // E01 existe en la API (V2) y E02 no: 4 combustibles de E01 aplicados (los otros 3 no estan habilitados), E02 anotada como desconocida
        assertThat(aplicados).isEqualTo(4);
        assertThat(jdbc.queryForObject("SELECT pp.precio FROM precio_producto pp JOIN estacion e ON e.id = pp.estacion_id"
                + " JOIN producto p ON p.id = pp.producto_id WHERE e.codigo = 'E01' AND p.combustible_clave = 'GASOHOL_REGULAR'"
                + " AND pp.vigente_hasta IS NULL", BigDecimal.class)).isEqualByComparingTo("17.33");
        assertThat(jdbc.queryForObject("SELECT version FROM sincronizacion_precios WHERE id = 1", Long.class))
                .isEqualTo(14);
    }
}
