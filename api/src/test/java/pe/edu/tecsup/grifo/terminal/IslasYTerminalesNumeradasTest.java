package pe.edu.tecsup.grifo.terminal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.prueba.Acceso;
import pe.edu.tecsup.grifo.usuario.RolRepository;
import pe.edu.tecsup.grifo.usuario.Usuario;
import pe.edu.tecsup.grifo.usuario.UsuarioRepository;

/**
 * Islas y terminales numeradas (V14, docs/v2/backend.md 4.1). Criterios:
 * 1. La isla n tiene las terminales 2n−1 y 2n, con números y nombres fijos.
 * 2. Las estaciones existentes reciben 6 islas y 12 terminales.
 * 3. Si ya hay una terminal con el código de su número, se adopta: conserva su historial y su credencial.
 * 4. Una estación nueva nace con sus islas; «Agregar isla» crea la siguiente con sus dos terminales.
 * 5. Solo se borra la última isla recién agregada; no hay terminales sueltas ni cambia el número.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class IslasYTerminalesNumeradasTest {

    private static final String CLAVE = "clave-segura-123";

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private MockMvc mvc;
    @Autowired
    private UsuarioRepository usuarios;
    @Autowired
    private RolRepository roles;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @PersistenceContext
    private EntityManager em;

    private String admin;

    @BeforeEach
    void preparar() throws Exception {
        usuarios.save(new Usuario("num.admin", null, passwordEncoder.encode(CLAVE),
                roles.findByCodigo("ADMIN").orElseThrow()));
        admin = JsonPath.read(mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"num.admin\",\"password\":\"" + CLAVE + "\"}"))
                .andReturn().getResponse().getContentAsString(), "$.token");
    }

    @Test
    void laEstacionPrincipalTieneSeisIslasYDoceTerminalesNumeradas() {
        List<Map<String, Object>> terminales = jdbc.queryForList("""
                SELECT t.numero, t.codigo, t.nombre, i.codigo AS isla, i.numero AS isla_numero
                FROM terminal t JOIN isla i ON i.id = t.isla_id
                WHERE t.estacion_id = ? AND t.numero IS NOT NULL ORDER BY t.numero""", Acceso.E01);

        assertThat(terminales).hasSize(12);
        assertThat(terminales).extracting(t -> t.get("isla")).containsExactly("I-01", "I-01", "I-02", "I-02",
                "I-03", "I-03", "I-04", "I-04", "I-05", "I-05", "I-06", "I-06");
        assertThat(terminales.getFirst()).containsEntry("numero", 1).containsEntry("codigo", "01")
                .containsEntry("nombre", "Isla 1 · Terminal A").containsEntry("isla_numero", 1);
        assertThat(terminales.get(11)).containsEntry("numero", 12).containsEntry("codigo", "12")
                .containsEntry("nombre", "Isla 6 · Terminal B");
    }

    @Test
    void asegurarIslasAdoptaLaTerminalExistenteYConservaSuCredencial() {
        jdbc.update("INSERT INTO terminal (estacion_id, codigo, nombre, credencial_hash) VALUES (?, '14', 'Vieja', ?)",
                Acceso.E01, "a".repeat(64));

        jdbc.queryForList("SELECT asegurar_islas(?::smallint, 7::smallint)", Acceso.E01);

        Map<String, Object> adoptada = jdbc.queryForMap("""
                SELECT t.numero, t.credencial_hash, i.codigo AS isla FROM terminal t JOIN isla i ON i.id = t.isla_id
                WHERE t.estacion_id = ? AND t.codigo = '14'""", Acceso.E01);
        assertThat(adoptada).containsEntry("numero", 14).containsEntry("isla", "I-07")
                .containsEntry("credencial_hash", "a".repeat(64));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM terminal WHERE estacion_id = ? AND numero = 13",
                Integer.class, Acceso.E01)).isEqualTo(1);
    }

    @Test
    void unaEstacionNuevaNaceConSusIslasYTerminales() throws Exception {
        int dos = idDe(crearEstacion("T-E2", "0091", ",\"cantidadIslas\":2"));
        int porDefecto = idDe(crearEstacion("T-E6", "0092", ""));
        assertThat(cuenta("isla", dos)).isEqualTo(2);
        assertThat(cuenta("terminal", dos)).isEqualTo(4);
        assertThat(cuenta("isla", porDefecto)).isEqualTo(6);
        assertThat(cuenta("terminal", porDefecto)).isEqualTo(12);
        crearEstacion("T-E9", "0093", ",\"cantidadIslas\":21").andExpect(status().isBadRequest());
    }

    @Test
    void agregarIslaCreaLaSiguienteConSusDosTerminales() throws Exception {
        agregarIsla().andExpect(status().isCreated())
                .andExpect(jsonPath("$.codigo").value("I-07"))
                .andExpect(jsonPath("$.numero").value(7));
        assertThat(jdbc.queryForList("""
                SELECT t.codigo FROM terminal t JOIN isla i ON i.id = t.isla_id
                WHERE t.estacion_id = ? AND i.codigo = 'I-07' ORDER BY t.numero""", String.class, Acceso.E01))
                .containsExactly("13", "14");
        agregarIsla().andExpect(jsonPath("$.codigo").value("I-08"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM isla WHERE estacion_id = ? AND numero = 7",
                Integer.class, Acceso.E01)).isEqualTo(1);
    }

    @Test
    void soloSePuedeBorrarLaUltimaIslaRecienAgregada() throws Exception {
        int siete = idDe(agregarIsla());
        int ocho = idDe(agregarIsla());
        mvc.perform(delete("/api/v1/islas/" + siete).header("Authorization", "Bearer " + admin))
                .andExpect(status().isUnprocessableContent());
        mvc.perform(delete("/api/v1/islas/" + ocho).header("Authorization", "Bearer " + admin))
                .andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM terminal WHERE estacion_id = ? AND numero IN (15, 16)",
                Integer.class, Acceso.E01)).isZero();
    }

    @Test
    void yaNoSeCreanTerminalesSueltas() throws Exception {
        mvc.perform(post("/api/v1/terminales").header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"estacionId\":1,\"codigo\":\"T-X\",\"nombre\":\"X\"}"))
                .andExpect(status().isMethodNotAllowed());
    }

    @Test
    void elNumeroDeUnaIslaNoCambia() throws Exception {
        int siete = idDe(agregarIsla());
        mvc.perform(put("/api/v1/islas/" + siete).header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"codigo\":\"I-99\",\"nombre\":\"Isla 7\",\"activo\":true}"))
                .andExpect(status().isUnprocessableContent());
        mvc.perform(put("/api/v1/islas/" + siete).header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nombre\":\"Isla norte\",\"activo\":true}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.nombre").value("Isla norte"))
                .andExpect(jsonPath("$.codigo").value("I-07"));
    }

    @Test
    void laIslaDeUnaTerminalNumeradaNoCambia() throws Exception {
        Map<String, Object> t1 = jdbc.queryForMap("SELECT id, isla_id FROM terminal WHERE estacion_id = ? AND numero = 1",
                Acceso.E01);
        Object islaDos = jdbc.queryForObject("SELECT id FROM isla WHERE estacion_id = ? AND numero = 2", Object.class,
                Acceso.E01);
        mvc.perform(put("/api/v1/terminales/" + t1.get("id")).header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nombre\":\"Caja\",\"islaId\":" + islaDos + ",\"activo\":true}"))
                .andExpect(status().isUnprocessableContent());
        mvc.perform(put("/api/v1/terminales/" + t1.get("id")).header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nombre\":\"Caja principal\",\"islaId\":" + t1.get("isla_id") + ",\"activo\":true}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.nombre").value("Caja principal"));
    }

    @Test
    void agregarIslaNoCambiaElNombreDeLasTerminalesExistentes() throws Exception {
        Map<String, Object> t3 = jdbc.queryForMap("SELECT id, isla_id FROM terminal WHERE estacion_id = ? AND numero = 3",
                Acceso.E01);
        mvc.perform(put("/api/v1/terminales/" + t3.get("id")).header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nombre\":\"Caja norte\",\"islaId\":" + t3.get("isla_id") + ",\"activo\":true}"))
                .andExpect(status().isOk());
        em.flush();  // en la prueba todo es una transacción: que el nombre nuevo llegue a la base
        agregarIsla().andExpect(status().isCreated());
        assertThat(jdbc.queryForObject("SELECT nombre FROM terminal WHERE id = ?", String.class, t3.get("id")))
                .isEqualTo("Caja norte");
    }

    private ResultActions agregarIsla() throws Exception {
        return mvc.perform(post("/api/v1/islas").header("Authorization", "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"estacionId\":" + Acceso.E01 + "}"));
    }

    private ResultActions crearEstacion(String codigo, String sunat, String extra) throws Exception {
        return mvc.perform(post("/api/v1/estaciones").header("Authorization", "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"codigo\":\"" + codigo
                        + "\",\"nombre\":\"Nueva\",\"direccion\":\"Av. 1\",\"codigoSunat\":\"" + sunat + "\"" + extra + "}"));
    }

    private int cuenta(String tabla, int estacion) {
        return jdbc.queryForObject("SELECT count(*) FROM " + tabla + " WHERE estacion_id = ? AND numero IS NOT NULL",
                Integer.class, estacion);
    }

    private static int idDe(ResultActions resultado) throws Exception {
        return ((Number) JsonPath.read(resultado.andReturn().getResponse().getContentAsString(), "$.id")).intValue();
    }
}
