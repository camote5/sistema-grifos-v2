package pe.edu.tecsup.grifo.estacion;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.prueba.Acceso;
import pe.edu.tecsup.grifo.usuario.RolRepository;
import pe.edu.tecsup.grifo.usuario.Usuario;
import pe.edu.tecsup.grifo.usuario.UsuarioRepository;

/** Con GRIFO_SEDE_CODIGO definido, la API es de una sola sede: no admite más estaciones. */
@SpringBootTest(properties = {"grifo.sede.codigo=E01", "grifo.sede.serie=1"})
@AutoConfigureMockMvc
@Transactional
class ModoCeldaActivoTest {

    private static final String CLAVE = "clave-segura-123";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private UsuarioRepository usuarios;
    @Autowired
    private RolRepository roles;
    @Autowired
    private PasswordEncoder passwordEncoder;

    @Test
    void en_modo_celda_no_se_crean_mas_estaciones() throws Exception {
        usuarios.save(new Usuario("celda.admin", null, passwordEncoder.encode(CLAVE),
                roles.findByCodigo("ADMIN").orElseThrow()));
        String admin = Acceso.token(mvc, jdbc, "celda.admin", CLAVE);

        mvc.perform(post("/api/v1/estaciones").header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"codigo\":\"T-E05\",\"nombre\":\"Otra\",\"direccion\":\"Av. 1\",\"codigoSunat\":\"0005\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail")
                        .value("Esta instalación es de una sola sede (E01): no admite más estaciones"));
    }
}
