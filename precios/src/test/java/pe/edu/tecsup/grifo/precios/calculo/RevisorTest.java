package pe.edu.tecsup.grifo.precios.calculo;

import static org.assertj.core.api.Assertions.assertThat;
import static pe.edu.tecsup.grifo.precios.calculo.CalculadoraTest.INICIAL;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class RevisorTest {

    private static BigDecimal d(String v) {
        return v == null ? null : new BigDecimal(v);
    }

    private Revision revisar(String costo, String precio, String vigente, String hoy, String anterior) {
        return new Revisor().revisar(new EntradaRevision(d(costo), d(precio), d(vigente), d(hoy), d(anterior), INICIAL));
    }

    @Test
    void aprueba_un_cambio_normal() {
        Revision r = revisar("15.6293", "17.33", "17.10", "0", "15.40");
        assertThat(r.aprobado()).isTrue();
        assertThat(r.motivo()).isNull();
    }

    @Test
    void retiene_sin_dato() {
        Revision r = revisar(null, "17.33", "17.10", "0", "15.40");
        assertThat(r.aprobado()).isFalse();
        assertThat(r.motivo()).isEqualTo("Dato presente: la lista no trae valor para la planta");
    }

    @Test
    void retiene_bajo_el_piso() {
        Revision r = revisar("15.6293", "16.00", "16.00", "0", "15.40");
        assertThat(r.aprobado()).isFalse();
        assertThat(r.motivo()).startsWith("Piso");
    }

    @Test
    void el_piso_exacto_pasa() {
        // 15.6293 + 0.20 + 0.30 = 16.1293: un precio de 16.13 cumple
        assertThat(revisar("15.6293", "16.13", null, null, null).aprobado()).isTrue();
    }

    @Test
    void retiene_un_salto_de_lista() {
        Revision r = revisar("18.00", "19.70", "19.00", "0", "15.40");
        assertThat(r.aprobado()).isFalse();
        assertThat(r.motivo()).startsWith("Salto de la lista");
    }

    @Test
    void una_baja_grande_de_la_lista_tambien_se_retiene() {
        assertThat(revisar("13.00", "14.70", "17.00", "0", "15.40").motivo()).startsWith("Salto de la lista");
    }

    @Test
    void retiene_un_cambio_grande() {
        Revision r = revisar("15.6293", "17.33", "16.20", "0", "15.40");
        assertThat(r.aprobado()).isFalse();
        assertThat(r.motivo()).startsWith("Cambio por publicación");
        assertThat(r.motivo()).isEqualTo("Cambio por publicación: S/ 1.13 supera el máximo de S/ 1.00");
    }

    @Test
    void retiene_si_el_dia_ya_cambio_mucho() {
        Revision r = revisar("15.6293", "17.33", "17.00", "1.20", "15.40");
        assertThat(r.aprobado()).isFalse();
        assertThat(r.motivo()).startsWith("Cambio en el día");
    }

    @Test
    void el_limite_exacto_pasa() {
        assertThat(revisar("15.6293", "17.33", "16.33", "0", "15.40").aprobado()).isTrue();     // 1.00 = máximo
        assertThat(revisar("15.6293", "17.33", "17.00", "1.17", "15.40").aprobado()).isTrue();  // 1.17 + 0.33 = 1.50
    }

    @Test
    void el_primer_precio_solo_mira_piso_y_dato() {
        assertThat(revisar("15.6293", "17.33", null, null, null).aprobado()).isTrue();
        assertThat(revisar("15.6293", "16.00", null, null, null).motivo()).startsWith("Piso");
        assertThat(revisar(null, "17.33", null, null, null).motivo()).startsWith("Dato presente");
    }

    @Test
    void sin_costo_anterior_no_hay_salto_de_lista() {
        assertThat(revisar("18.00", "19.70", "19.00", "0", null).aprobado()).isTrue();
    }

    @Test
    void la_primera_regla_que_falla_da_el_motivo() {
        // bajo el piso Y salto de lista: gana el piso
        assertThat(revisar("18.00", "16.00", "19.00", "0", "15.40").motivo()).startsWith("Piso");
    }
}
