package pe.edu.tecsup.grifo.terminal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jayway.jsonpath.JsonPath;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import pe.edu.tecsup.grifo.prueba.Acceso;

/**
 * Canjes simultáneos del mismo código (V14, docs/v2/backend.md 4.1), con transacciones reales: un
 * doble clic en «Activar terminal» no puede dejar al equipo con una credencial que ya no sirve.
 * Solo un canje entrega la credencial; los demás encuentran la solicitud ya usada.
 *
 * Sin @Transactional: cada petición hace su commit, como en producción. Borra al final lo que creó.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ActivacionConcurrenteTest {

    private static final String CLAVE = "clave-segura-123";
    private static final int CANJES = 8;

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;

    private int terminal;
    private int admin;

    @BeforeEach
    void preparar() {
        admin = jdbc.queryForObject("INSERT INTO usuario (username, password_hash, rol_id) "
                + "SELECT 'conc.admin', ?, id FROM rol WHERE codigo = 'ADMIN' RETURNING id", Integer.class,
                passwordEncoder.encode(CLAVE));
        terminal = jdbc.queryForObject("SELECT id FROM terminal WHERE estacion_id = ? AND numero = 10", Integer.class,
                Acceso.E01);
    }

    @AfterEach
    void limpiar() {
        jdbc.update("DELETE FROM sesion_terminal WHERE terminal_id = ?", terminal);
        jdbc.update("DELETE FROM solicitud_activacion WHERE terminal_id = ? OR resuelta_por = ?", terminal, admin);
        jdbc.update("UPDATE terminal SET credencial_hash = NULL, activada_en = NULL WHERE id = ?", terminal);
        jdbc.update("DELETE FROM usuario WHERE id = ?", admin);
    }

    @Test
    void soloUnCanjeSimultaneoEntregaLaCredencial() throws Exception {
        String token = JsonPath.read(mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"conc.admin\",\"password\":\"" + CLAVE + "\"}"))
                .andReturn().getResponse().getContentAsString(), "$.token");
        String solicitud = mvc.perform(post("/api/v1/activacion/solicitudes").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"referencia\":\"PC doble clic\"}"))
                .andReturn().getResponse().getContentAsString();
        Number id = JsonPath.read(solicitud, "$.solicitudId");
        String codigo = JsonPath.read(mvc.perform(post("/api/v1/terminales/activaciones/" + id + "/aprobar")
                        .header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"terminalId\":" + terminal + "}"))
                .andReturn().getResponse().getContentAsString(), "$.codigo");
        String canje = "{\"solicitudId\":" + id + ",\"secreto\":\"" + JsonPath.read(solicitud, "$.secreto")
                + "\",\"codigo\":\"" + codigo + "\"}";

        CountDownLatch salida = new CountDownLatch(1);
        ExecutorService hilos = Executors.newFixedThreadPool(CANJES);
        List<Future<Integer>> estados = new ArrayList<>();
        for (int i = 0; i < CANJES; i++) {
            estados.add(hilos.submit(() -> {
                salida.await();
                return mvc.perform(post("/api/v1/activacion/canje").contentType(MediaType.APPLICATION_JSON)
                        .content(canje)).andReturn().getResponse().getStatus();
            }));
        }
        salida.countDown();
        long exitosos = 0;
        for (Future<Integer> estado : estados) {
            exitosos += estado.get() == 200 ? 1 : 0;
        }
        hilos.shutdown();

        assertThat(exitosos).isEqualTo(1);
    }
}
