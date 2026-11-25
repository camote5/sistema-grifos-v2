package pe.edu.tecsup.grifo.producto;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.prueba.Escenario;

/** Con ms-precios configurado: el aviso interno exige la clave de servicio y el cambio manual de precio se cierra. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@TestPropertySource(properties = {"grifo.precios.url=http://precios.prueba:8082",
        "grifo.precios.clave-servicio=clave-de-servicio-de-pruebas"})
class AvisoDePreciosControllerTest {

    static final String AVISO = "/api/v1/interno/precios/aviso";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwordEncoder;
    @MockitoBean SincronizadorDePrecios sincronizador;

    Escenario e;

    @BeforeEach
    void preparar() {
        e = Escenario.preparar(jdbc, passwordEncoder);
    }

    @Test
    void el_aviso_exige_la_clave_de_servicio() throws Exception {
        mvc.perform(post(AVISO).contentType(MediaType.APPLICATION_JSON).content("{\"version\":9}"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        mvc.perform(post(AVISO).header("X-Grifo-Servicio", "otra").contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":9}")).andExpect(status().isUnauthorized());
        verifyNoInteractions(sincronizador);

        mvc.perform(post(AVISO).header("X-Grifo-Servicio", "clave-de-servicio-de-pruebas")
                .contentType(MediaType.APPLICATION_JSON).content("{\"version\":9}"))
                .andExpect(status().isAccepted());
        verify(sincronizador).sincronizarEnSegundoPlano();
    }

    @Test
    void el_aviso_no_acepta_un_token_de_usuario_en_lugar_de_la_clave() throws Exception {
        String admin = Escenario.entrar(mvc, "v.admin");
        mvc.perform(post(AVISO).header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":9}")).andExpect(status().isUnauthorized());
    }

    @Test
    void con_ms_precios_activo_el_cambio_manual_es_409() throws Exception {
        String admin = Escenario.entrar(mvc, "v.admin");
        mvc.perform(put("/api/v1/productos/" + e.producto + "/precio").header("Authorization", "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"precio\":17.25}"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Los precios los publica ms-precios"));
    }

    @Test
    void m12_el_aviso_con_el_cuerpo_real_que_envia_ms_precios_se_acepta() throws Exception {
        String cuerpo = new String(new org.springframework.core.io.ClassPathResource("precios/aviso.json")
                .getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        mvc.perform(post(AVISO).header("X-Grifo-Servicio", "clave-de-servicio-de-pruebas")
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo)).andExpect(status().isAccepted());
        verify(sincronizador).sincronizarEnSegundoPlano();
    }
}
