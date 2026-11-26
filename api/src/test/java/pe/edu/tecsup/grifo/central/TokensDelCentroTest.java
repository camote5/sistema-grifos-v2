package pe.edu.tecsup.grifo.central;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/** La celda acepta los tokens del dueño que firma ms-central (docs/v2/backend.md 4.20). */
@SpringBootTest(properties = {"grifo.sede.codigo=E01", "grifo.sede.serie=1"})
@AutoConfigureMockMvc
@Import(CentroDePrueba.class)
@Transactional
class TokensDelCentroTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private jakarta.persistence.EntityManager em;

    private static String bearer(String token) {
        return "Bearer " + token;
    }

    @Test
    void el_dueno_del_centro_consulta_la_sede_con_su_token() throws Exception {
        mvc.perform(get("/api/v1/estaciones").header("Authorization", bearer(CentroDePrueba.token("ana", "DUENO"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].codigo").value("E01"));
        mvc.perform(get("/api/v1/auth/yo").header("Authorization", bearer(CentroDePrueba.token("ana", "DUENO"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rol").value("DUENO"));
    }

    @Test
    void la_celda_le_crea_una_cuenta_local_de_dueno_que_no_sirve_para_ingresar() throws Exception {
        mvc.perform(get("/api/v1/estaciones").header("Authorization", bearer(CentroDePrueba.token("ana", "DUENO"))))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/estaciones").header("Authorization", bearer(CentroDePrueba.token("ana", "DUENO"))))
                .andExpect(status().isOk());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM usuario u JOIN rol r ON r.id = u.rol_id"
                + " WHERE u.username = 'ana@centro' AND r.codigo = 'DUENO'", Integer.class)).isEqualTo(1);
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"ana@centro\",\"password\":\"\"}")).andExpect(status().is4xxClientError());
    }

    @Test
    void el_dueno_del_centro_bloquea_la_sede_y_queda_registrado_quien_fue() throws Exception {
        Short estacion = jdbc.queryForObject("SELECT id FROM estacion WHERE codigo = 'E01'", Short.class);
        mvc.perform(post("/api/v1/estaciones/" + estacion + "/bloqueo")
                .header("Authorization", bearer(CentroDePrueba.token("ana", "DUENO")))
                .contentType(MediaType.APPLICATION_JSON).content("{\"bloquear\":true,\"motivo\":\"Emergencia\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.bloqueada").value(true));
        em.flush();

        assertThat(jdbc.queryForObject("SELECT u.username FROM estacion e JOIN usuario u ON u.id = e.bloqueada_por"
                + " WHERE e.codigo = 'E01'", String.class)).isEqualTo("ana@centro");
    }

    @Test
    void el_dueno_del_centro_no_administra_la_sede() throws Exception {
        String token = bearer(CentroDePrueba.token("ana", "DUENO"));
        mvc.perform(get("/api/v1/usuarios").header("Authorization", token)).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/ventas").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                .content("{}")).andExpect(status().isForbidden());
    }

    @Test
    void del_centro_solo_se_acepta_el_rol_dueno() throws Exception {
        mvc.perform(get("/api/v1/estaciones").header("Authorization", bearer(CentroDePrueba.token("ana", "ADMIN"))))
                .andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM usuario WHERE username = 'ana@centro'", Integer.class)).isZero();
    }

    @Test
    void un_token_que_dice_ser_del_centro_pero_lo_firmo_otro_no_entra() throws Exception {
        mvc.perform(get("/api/v1/estaciones").header("Authorization", bearer(CentroDePrueba.falsificado("ana"))))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/estaciones").header("Authorization", bearer(CentroDePrueba.vencido("ana"))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void el_token_del_centro_no_trae_sesion_de_terminal_aunque_lo_diga() throws Exception {
        // con tid/sid la celda lo trataría como un operador en una terminal: /terminales/actual es de quien vende
        mvc.perform(get("/api/v1/terminales/actual").header("Authorization", bearer(CentroDePrueba.token("ana", "DUENO"))))
                .andExpect(status().isForbidden());
    }
}
