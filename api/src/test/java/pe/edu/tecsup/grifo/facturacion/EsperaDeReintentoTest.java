package pe.edu.tecsup.grifo.facturacion;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;

/** La espera antes de reintentar nunca es menor que lo que puede durar un intento contra el proveedor. */
class EsperaDeReintentoTest {

    @Test
    void laEsperaCubreElIntentoMasLargo() {
        assertThat(EmisorComprobantes.espera(1, Duration.ZERO)).isEqualTo(Duration.ofSeconds(30));
        assertThat(EmisorComprobantes.espera(1, Duration.ofSeconds(75))).isEqualTo(Duration.ofSeconds(90));
        assertThat(EmisorComprobantes.espera(3, Duration.ofSeconds(75))).isEqualTo(Duration.ofSeconds(120));
        assertThat(EmisorComprobantes.espera(9, Duration.ofSeconds(75))).isEqualTo(Duration.ofHours(1));
    }
}
