package pe.edu.tecsup.grifo.central;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

/** Sin GRIFO_CENTRAL_URL la API no conoce ningún centro: ni acepta sus tokens ni late. */
@SpringBootTest
@AutoConfigureMockMvc
class SinCentroTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokensDelCentro tokens;
    @Autowired
    private ClienteCentral cliente;

    @Test
    void sin_centro_configurado_un_token_del_centro_no_entra() throws Exception {
        assertThat(tokens.activo()).isFalse();
        assertThat(cliente.activo()).isFalse();
        mvc.perform(get("/api/v1/estaciones").header("Authorization", "Bearer " + CentroDePrueba.token("ana", "DUENO")))
                .andExpect(status().isUnauthorized());
    }
}
