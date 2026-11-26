package pe.edu.tecsup.grifo.producto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** En modo celda, la API pide a ms-precios solo los precios de su sede (docs/v2/backend.md 4.19). */
class PreciosDeLaCeldaTest {

    private static final String URL = "http://precios.prueba:8082";
    private static final String CUERPO = "{\"version\":7,\"precios\":[{\"sede\":\"E02\",\"producto\":\"GLP\","
            + "\"precio\":7.72,\"version\":7,\"vigenteDesde\":\"2026-11-25T00:00:00-05:00\",\"origen\":\"AUTOMATICO\"}]}";

    @Test
    void en_modo_celda_pide_los_precios_de_su_sede() {
        RestClient.Builder constructor = RestClient.builder();
        MockRestServiceServer servidor = MockRestServiceServer.bindTo(constructor).build();
        servidor.expect(requestTo(URL + "/api/v1/precios/vigentes?desdeVersion=3&sede=E02"))
                .andExpect(header("X-Grifo-Servicio", "clave")).andRespond(withSuccess(CUERPO, MediaType.APPLICATION_JSON));

        var respuesta = new ClientePrecios(constructor, URL, "clave", "E02").vigentes(3);

        servidor.verify();
        assertThat(respuesta.precios()).singleElement().extracting(ClientePrecios.PrecioRemoto::sede).isEqualTo("E02");
    }

    @Test
    void sin_modo_celda_pide_como_antes() {
        RestClient.Builder constructor = RestClient.builder();
        MockRestServiceServer servidor = MockRestServiceServer.bindTo(constructor).build();
        servidor.expect(requestTo(URL + "/api/v1/precios/vigentes?desdeVersion=3"))
                .andRespond(withSuccess(CUERPO, MediaType.APPLICATION_JSON));

        new ClientePrecios(constructor, URL, "clave").vigentes(3);

        servidor.verify();
    }
}
