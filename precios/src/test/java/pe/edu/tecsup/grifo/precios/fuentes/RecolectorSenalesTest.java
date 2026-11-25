package pe.edu.tecsup.grifo.precios.fuentes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpStatus.INTERNAL_SERVER_ERROR;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import pe.edu.tecsup.grifo.precios.BaseDePruebas;
import pe.edu.tecsup.grifo.precios.Recursos;
import pe.edu.tecsup.grifo.precios.precio.SenalRepository;

@SpringBootTest
class RecolectorSenalesTest {

    static final String SUNAT = "https://api.apis.net.pe/v1/tipo-cambio-sunat";
    static final String BCRP = "https://estadisticas.bcrp.gob.pe/estadisticas/series/api/PD04637PD-PD04638PD/json";
    static final String ER_API = "https://open.er-api.com/v6/latest/USD";
    static final String PETROLEO_DEMO = "https://api.oilpriceapi.com/v1/demo/prices";
    static final String PETROLEO_CON_CLAVE = "https://api.oilpriceapi.com/v1/prices/latest?by_code=BRENT_CRUDE_USD";

    @Autowired JdbcTemplate jdbc;
    @Autowired SenalRepository senales;

    MockRestServiceServer servidor;
    RecolectorSenales recolector;

    @BeforeEach
    void preparar() {
        BaseDePruebas.limpiar(jdbc);
        recolector = nuevo("");
    }

    private RecolectorSenales nuevo(String claveOilPrice) {
        RestClient.Builder constructor = RestClient.builder();
        servidor = MockRestServiceServer.bindTo(constructor).build();
        return new RecolectorSenales(new ClienteFuentes(constructor), senales, SUNAT, BCRP, ER_API, PETROLEO_DEMO,
                PETROLEO_CON_CLAVE, claveOilPrice);
    }

    private static String json(String nombre) {
        return new String(Recursos.leerRecurso("/fuentes/" + nombre), StandardCharsets.UTF_8);
    }

    private BigDecimal ultimo(String tipo) {
        return jdbc.queryForObject("SELECT valor FROM senal WHERE tipo = ? ORDER BY id DESC LIMIT 1",
                BigDecimal.class, tipo);
    }

    private String fuente(String tipo) {
        return jdbc.queryForObject("SELECT fuente FROM senal WHERE tipo = ? ORDER BY id DESC LIMIT 1",
                String.class, tipo);
    }

    @Test
    void usa_sunat_si_responde() {
        servidor.expect(requestTo(SUNAT)).andRespond(withSuccess(json("sunat.json"), APPLICATION_JSON));
        recolector.tipoDeCambio();
        assertThat(ultimo("TC_VENTA")).isEqualByComparingTo("3.479");
        assertThat(ultimo("TC_COMPRA")).isEqualByComparingTo("3.470");
        assertThat(fuente("TC_VENTA")).isEqualTo("SUNAT");
        assertThat(jdbc.queryForObject("SELECT fecha_dato FROM senal WHERE tipo = 'TC_VENTA'", OffsetDateTime.class)
                .toInstant()).isEqualTo(OffsetDateTime.parse("2026-11-25T00:00:00-05:00").toInstant());
        servidor.verify();
    }

    @Test
    void si_sunat_falla_usa_bcrp_con_el_ultimo_periodo_con_valores() {
        servidor.expect(requestTo(SUNAT)).andRespond(withStatus(INTERNAL_SERVER_ERROR));
        servidor.expect(requestTo(BCRP)).andRespond(withSuccess(json("bcrp.json"), APPLICATION_JSON));
        recolector.tipoDeCambio();
        assertThat(ultimo("TC_COMPRA")).isEqualByComparingTo("3.44971428571429");
        assertThat(ultimo("TC_VENTA")).isEqualByComparingTo("3.452");
        assertThat(fuente("TC_VENTA")).isEqualTo("BCRP");
        assertThat(jdbc.queryForObject("SELECT fecha_dato FROM senal WHERE tipo = 'TC_VENTA'", OffsetDateTime.class)
                .toInstant()).isEqualTo(OffsetDateTime.parse("2026-11-23T00:00:00-05:00").toInstant());
    }

    @Test
    void si_bcrp_falla_usa_er_api_solo_con_venta() {
        servidor.expect(requestTo(SUNAT)).andRespond(withStatus(INTERNAL_SERVER_ERROR));
        servidor.expect(requestTo(BCRP)).andRespond(withStatus(INTERNAL_SERVER_ERROR));
        servidor.expect(requestTo(ER_API)).andRespond(withSuccess(json("er-api.json"), APPLICATION_JSON));
        recolector.tipoDeCambio();
        assertThat(ultimo("TC_VENTA")).isEqualByComparingTo("3.472691");
        assertThat(fuente("TC_VENTA")).isEqualTo("ER_API");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM senal WHERE tipo = 'TC_COMPRA'", Integer.class)).isZero();
    }

    @Test
    void una_respuesta_rota_de_sunat_tambien_pasa_al_respaldo() {
        servidor.expect(requestTo(SUNAT)).andRespond(withSuccess("<html>mantenimiento</html>", APPLICATION_JSON));
        servidor.expect(requestTo(BCRP)).andRespond(withSuccess(json("bcrp.json"), APPLICATION_JSON));
        recolector.tipoDeCambio();
        assertThat(fuente("TC_VENTA")).isEqualTo("BCRP");
    }

    @Test
    void si_todas_fallan_no_guarda_nada_ni_lanza() {
        servidor.expect(requestTo(SUNAT)).andRespond(withStatus(INTERNAL_SERVER_ERROR));
        servidor.expect(requestTo(BCRP)).andRespond(withStatus(INTERNAL_SERVER_ERROR));
        servidor.expect(requestTo(ER_API)).andRespond(withStatus(INTERNAL_SERVER_ERROR));
        recolector.tipoDeCambio();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM senal", Integer.class)).isZero();
    }

    @Test
    void guarda_brent_y_wti_del_demo() {
        servidor.expect(requestTo(PETROLEO_DEMO)).andRespond(withSuccess(json("oilprice.json"), APPLICATION_JSON));
        recolector.petroleo();
        assertThat(ultimo("BRENT")).isEqualByComparingTo("93.16");
        assertThat(fuente("BRENT")).isEqualTo("OILPRICEAPI");
        assertThat(ultimo("WTI")).isEqualByComparingTo("83.18");
        assertThat(jdbc.queryForObject("SELECT fecha_dato FROM senal WHERE tipo = 'BRENT'", OffsetDateTime.class)
                .toInstant()).isEqualTo(OffsetDateTime.parse("2026-11-25T15:46:09Z").toInstant());
    }

    @Test
    void con_clave_usa_la_url_con_clave_y_la_cabecera_authorization() {
        recolector = nuevo("clave-de-prueba");
        servidor.expect(requestTo(PETROLEO_CON_CLAVE))
                .andExpect(header("Authorization", "Token clave-de-prueba"))
                .andRespond(withSuccess("{\"status\":\"success\",\"data\":{\"code\":\"BRENT_CRUDE_USD\","
                        + "\"price\":91.50,\"updated_at\":\"2026-11-25T16:00:00Z\"}}", APPLICATION_JSON));
        recolector.petroleo();
        assertThat(ultimo("BRENT")).isEqualByComparingTo("91.50");
        servidor.verify();
    }

    @Test
    void si_el_petroleo_falla_no_guarda_nada_ni_lanza() {
        servidor.expect(requestTo(PETROLEO_DEMO)).andRespond(withStatus(INTERNAL_SERVER_ERROR));
        recolector.petroleo();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM senal", Integer.class)).isZero();
    }
}
