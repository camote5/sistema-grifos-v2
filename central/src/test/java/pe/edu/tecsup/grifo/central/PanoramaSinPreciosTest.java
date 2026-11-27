package pe.edu.tecsup.grifo.central;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.client.MockRestServiceServer;
import pe.edu.tecsup.grifo.central.precios.ClienteDePrecios;

/** Sin la dirección de ms-precios el panorama dice «no disponible» y no llama a nadie. */
@TestPropertySource(properties = "grifo.central.precios.url=")
class PanoramaSinPreciosTest extends PruebaCentral {

    @Autowired private ClienteDePrecios cliente;

    @Test
    void sin_url_de_ms_precios_no_esta_disponible_y_no_llama_a_nadie() throws Exception {
        MockRestServiceServer precios = MockRestServiceServer.bindTo(cliente.constructor()).build();
        cliente.reconstruir();
        mvc.perform(get("/api/v1/precios/panorama").header("Authorization", dueno())).andExpect(status().isOk())
                .andExpect(jsonPath("$.disponible").value(false))
                .andExpect(jsonPath("$.alertas.length()").value(0))
                .andExpect(jsonPath("$.pronostico").value((Object) null));
        precios.verify();   // sin ninguna petición esperada: si hubiera llamado, la prueba falla
    }
}
