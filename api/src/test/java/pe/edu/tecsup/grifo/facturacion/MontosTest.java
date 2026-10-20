package pe.edu.tecsup.grifo.facturacion;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Duration;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Desglose del IGV y espera entre reintentos: tablas de valores esperados. */
class MontosTest {

    private static final BigDecimal IGV = new BigDecimal("0.18");

    /** gravada = total ÷ 1.18 a 2 decimales; IGV = total - gravada, así siempre suman el total. */
    @ParameterizedTest(name = "S/ {0} → gravada {1} + IGV {2}")
    @CsvSource({
            "165.00, 139.83, 25.17",
            "20.00,  16.95,  3.05",
            "0.01,   0.01,   0.00",
            "1.18,   1.00,   0.18",
            "699.99, 593.21, 106.78",
            "9999999.99, 8474576.26, 1525423.73",
    })
    void elIgvSeDesglosaYSumaExactamenteElTotal(String total, String gravada, String igv) {
        Montos.Desglose desglose = Montos.desglosar(new BigDecimal(total), IGV);
        assertThat(desglose.gravada()).isEqualByComparingTo(gravada);
        assertThat(desglose.igv()).isEqualByComparingTo(igv);
        assertThat(desglose.gravada().add(desglose.igv())).isEqualByComparingTo(total);
    }

    @ParameterizedTest(name = "intento {0} → espera {1} s")
    @CsvSource({"1, 30", "2, 60", "3, 120", "4, 240", "7, 1920", "8, 3600", "20, 3600"})
    void laEsperaEntreReintentosCreceHastaUnaHora(int intento, long segundos) {
        assertThat(EmisorComprobantes.espera(intento)).isEqualTo(Duration.ofSeconds(segundos));
    }
}
