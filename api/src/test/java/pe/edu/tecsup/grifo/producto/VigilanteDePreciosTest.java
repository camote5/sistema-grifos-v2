package pe.edu.tecsup.grifo.producto;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.web.client.RestClient;

/** M7: con GRIFO_PRECIOS_URL y sin clave de servicio, la API no sincroniza (falla cerrado) y lo dice claro al arrancar. */
@ExtendWith(OutputCaptureExtension.class)
class VigilanteDePreciosTest {

    @Test
    void con_url_y_clave_vacia_registra_un_error_y_el_cliente_no_se_activa(CapturedOutput salida) {
        assertThat(new VigilanteDePrecios("http://precios:8082", "").revisar()).isFalse();
        assertThat(salida.getAll()).contains("GRIFO_PRECIOS_CLAVE_SERVICIO").contains("ERROR");
        assertThat(new ClientePrecios(RestClient.builder(), "http://precios:8082", " ").activo()).isFalse();
    }

    @Test
    void con_clave_o_sin_url_no_dice_nada(CapturedOutput salida) {
        assertThat(new VigilanteDePrecios("http://precios:8082", "clave").revisar()).isTrue();
        assertThat(new VigilanteDePrecios("", "").revisar()).isTrue();
        assertThat(salida.getAll()).doesNotContain("GRIFO_PRECIOS_CLAVE_SERVICIO");
        assertThat(new ClientePrecios(RestClient.builder(), "http://precios:8082", "clave").activo()).isTrue();
    }
}
