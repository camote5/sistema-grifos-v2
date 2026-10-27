package pe.edu.tecsup.grifo.isla;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.prueba.Escenario;

/**
 * Modelo de ramales, surtidores numerados y tanque en cada despacho (V15, docs/v2/backend.md 4.13):
 * 1. Toda isla nace con su surtidor S1.
 * 2. Un ramal alimenta a lo sumo una manguera activa.
 * 3. Cada despacho guarda el tanque del que salió.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ModeloRamalesTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;

    private Escenario e;

    @BeforeEach
    void preparar() {
        e = Escenario.preparar(jdbc, passwordEncoder);
    }

    @Test
    void agregarIslaCreaSuSurtidorS1() throws Exception {
        String respuesta = mvc.perform(post("/api/v1/islas").header("Authorization", "Bearer " + Escenario.entrar(mvc, "v.admin"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"estacionId\":" + e.estacion + "}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        int numero = JsonPath.read(respuesta, "$.numero");
        assertThat((Integer) JsonPath.read(respuesta, "$.surtidores.length()")).isEqualTo(1);
        assertThat((Integer) JsonPath.read(respuesta, "$.surtidores[0].numero")).isEqualTo(1);
        assertThat((String) JsonPath.read(respuesta, "$.surtidores[0].codigo")).isEqualTo("S1-I" + numero);
    }

    @Test
    void dosManguerasActivasNoCompartenRamal() {
        Integer ramal = jdbc.queryForObject("SELECT ramal_id FROM manguera WHERE id = ?", Integer.class, e.manguera);
        Integer surtidor = jdbc.queryForObject("SELECT surtidor_id FROM manguera WHERE id = ?", Integer.class,
                e.mangueraOtraIsla);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO manguera (surtidor_id, tanque_id, ramal_id, numero) "
                + "VALUES (?, ?, ?, 2)", surtidor, e.tanque, ramal)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void elDespachoGuardaElTanqueDeSuManguera() {
        Long despacho = jdbc.queryForObject("""
                INSERT INTO despacho (uuid_dispositivo, manguera_id, trabajador_id, fecha_hora, galones,
                                      precio_unitario, monto, sincronizado_en)
                VALUES (gen_random_uuid(), ?, (SELECT trabajador_id FROM usuario WHERE id = ?), now(), 1, 16.50, 16.50,
                        now()) RETURNING id""", Long.class, e.manguera, e.operador);
        assertThat(jdbc.queryForObject("SELECT tanque_id FROM despacho WHERE id = ?", Integer.class, despacho))
                .isEqualTo(e.tanque);
    }
}
