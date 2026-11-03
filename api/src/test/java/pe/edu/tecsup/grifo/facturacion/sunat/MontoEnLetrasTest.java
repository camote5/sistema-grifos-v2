package pe.edu.tecsup.grifo.facturacion.sunat;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/** Leyenda 1000 del catálogo 52 de SUNAT: el importe total en letras. */
class MontoEnLetrasTest {

    private static String letras(String monto) {
        return MontoEnLetras.deSoles(new BigDecimal(monto));
    }

    @Test
    void montosComunes() {
        assertThat(letras("120.50")).isEqualTo("CIENTO VEINTE CON 50/100 SOLES");
        assertThat(letras("1.00")).isEqualTo("UNO CON 00/100 SOLES");
        assertThat(letras("1001.05")).isEqualTo("MIL UNO CON 05/100 SOLES");
        assertThat(letras("21500.00")).isEqualTo("VEINTIUN MIL QUINIENTOS CON 00/100 SOLES");
    }

    @Test
    void casosDeLaLengua() {
        assertThat(letras("100.00")).isEqualTo("CIEN CON 00/100 SOLES");
        assertThat(letras("16.00")).isEqualTo("DIECISEIS CON 00/100 SOLES");
        assertThat(letras("45.46")).isEqualTo("CUARENTA Y CINCO CON 46/100 SOLES");
        assertThat(letras("0.80")).isEqualTo("CERO CON 80/100 SOLES");
        assertThat(letras("1000000.00")).isEqualTo("UN MILLON CON 00/100 SOLES");
        assertThat(letras("2350781.10"))
                .isEqualTo("DOS MILLONES TRESCIENTOS CINCUENTA MIL SETECIENTOS OCHENTA Y UNO CON 10/100 SOLES");
    }
}
