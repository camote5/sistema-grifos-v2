package pe.edu.tecsup.grifo.precios.comun;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** M7: con la API configurada y sin clave de servicio, el servicio falla cerrado y lo dice claro al arrancar. */
@ExtendWith(OutputCaptureExtension.class)
class VigilanteDeConfiguracionTest {

    @Test
    void con_url_de_la_api_y_clave_vacia_registra_un_error(CapturedOutput salida) {
        boolean sana = new VigilanteDeConfiguracion("http://api:8081", "  ").revisar();
        assertThat(sana).isFalse();
        assertThat(salida.getAll()).contains("GRIFO_PRECIOS_CLAVE_SERVICIO").contains("ERROR");
    }

    @Test
    void con_clave_o_sin_url_no_dice_nada(CapturedOutput salida) {
        assertThat(new VigilanteDeConfiguracion("http://api:8081", "clave").revisar()).isTrue();
        assertThat(new VigilanteDeConfiguracion("", "").revisar()).isTrue();
        assertThat(salida.getAll()).doesNotContain("GRIFO_PRECIOS_CLAVE_SERVICIO");
    }
}
