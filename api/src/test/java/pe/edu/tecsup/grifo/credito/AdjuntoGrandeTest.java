package pe.edu.tecsup.grifo.credito;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import pe.edu.tecsup.grifo.prueba.Escenario;

/**
 * Un adjunto de más de 5 MB lo corta Tomcat antes de llegar al controlador: con el servidor real (MockMvc no
 * aplica el límite) la respuesta es 413 con un mensaje en español. Transacciones reales; prefijo "g".
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
class AdjuntoGrandeTest {

    @LocalServerPort
    private int puerto;
    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;

    private Escenario e;
    private String admin;

    @BeforeEach
    void preparar() throws Exception {
        e = Escenario.preparar(jdbc, passwordEncoder, "g", false);
        admin = Escenario.entrar(mvc, "g.admin");
    }

    @AfterEach
    void limpiar() {
        e.limpiar(jdbc);
    }

    @Test
    void archivoDeMasDe5MbResponde413EnEspanol() throws Exception {
        byte[] grande = new byte[5 * 1024 * 1024 + 512 * 1024];
        System.arraycopy("%PDF".getBytes(), 0, grande, 0, 4);
        String limite = "----limite-de-prueba";
        ByteArrayOutputStream cuerpo = new ByteArrayOutputStream();
        cuerpo.write(("--" + limite + "\r\nContent-Disposition: form-data; name=\"archivo\"; filename=\"grande.pdf\"\r\n"
                + "Content-Type: application/pdf\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        cuerpo.write(grande);
        cuerpo.write(("\r\n--" + limite + "--\r\n").getBytes(StandardCharsets.UTF_8));

        HttpResponse<String> respuesta = HttpClient.newHttpClient().send(HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + puerto + "/api/v1/clientes/1/pagos/1/documentos"))
                .header("Authorization", "Bearer " + admin)
                .header("Content-Type", "multipart/form-data; boundary=" + limite)
                .POST(HttpRequest.BodyPublishers.ofByteArray(cuerpo.toByteArray())).build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));

        assertThat(respuesta.statusCode()).isEqualTo(413);
        assertThat((String) JsonPath.read(respuesta.body(), "$.detail")).isEqualTo("El archivo pesa más de 5 MB");
    }
}
