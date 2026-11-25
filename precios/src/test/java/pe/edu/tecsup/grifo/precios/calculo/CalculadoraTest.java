package pe.edu.tecsup.grifo.precios.calculo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class CalculadoraTest {

    static final Parametro INICIAL = new Parametro(new BigDecimal("0.20"), new BigDecimal("1.50"),
            new BigDecimal("0.30"), new BigDecimal("0.01"), new BigDecimal("1.00"), new BigDecimal("1.50"),
            new BigDecimal("12"));

    @Test
    void el_glp_se_convierte_de_kg_a_galon() {
        assertThat(Calculadora.aGalon(new BigDecimal("2.9500"), "KG", new BigDecimal("2.0400")))
                .isEqualByComparingTo("6.0180");
    }

    @Test
    void lo_que_ya_viene_por_galon_no_cambia() {
        assertThat(Calculadora.aGalon(new BigDecimal("15.6293"), "GAL", new BigDecimal("2.0400")))
                .isEqualByComparingTo("15.6293");
    }

    @Test
    void una_unidad_desconocida_es_un_error() {
        assertThatThrownBy(() -> Calculadora.aGalon(BigDecimal.ONE, "LT", BigDecimal.ONE))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void el_precio_suma_flete_y_margen_y_redondea_hacia_arriba() {
        assertThat(Calculadora.precio(new BigDecimal("15.6293"), INICIAL)).isEqualByComparingTo("17.33");
        assertThat(Calculadora.precio(new BigDecimal("15.6293"), INICIAL.conRedondeo("0.10")))
                .isEqualByComparingTo("17.40");
    }

    @Test
    void un_valor_exacto_no_sube() {
        assertThat(Calculadora.precio(new BigDecimal("15.4500"), INICIAL)).isEqualByComparingTo("17.15");
        assertThat(Calculadora.precio(new BigDecimal("15.4000"), INICIAL.conRedondeo("0.10")))
                .isEqualByComparingTo("17.10");
    }

    @Test
    void el_precio_tiene_escala_2() {
        assertThat(Calculadora.precio(new BigDecimal("15.6293"), INICIAL).scale()).isEqualTo(2);
    }
}
