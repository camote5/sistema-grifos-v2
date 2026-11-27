package pe.edu.tecsup.grifo.precios.pronostico;

import static org.assertj.core.api.Assertions.assertThat;
import static pe.edu.tecsup.grifo.precios.pronostico.ArbolDeConocimiento.Resultado.BAJADA_POSIBLE;
import static pe.edu.tecsup.grifo.precios.pronostico.ArbolDeConocimiento.Resultado.BAJADA_PROBABLE;
import static pe.edu.tecsup.grifo.precios.pronostico.ArbolDeConocimiento.Resultado.NO_ESTIMABLE;
import static pe.edu.tecsup.grifo.precios.pronostico.ArbolDeConocimiento.Resultado.SIN_CAMBIO;
import static pe.edu.tecsup.grifo.precios.pronostico.ArbolDeConocimiento.Resultado.SUBIDA_POSIBLE;
import static pe.edu.tecsup.grifo.precios.pronostico.ArbolDeConocimiento.Resultado.SUBIDA_PROBABLE;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import pe.edu.tecsup.grifo.precios.pronostico.ArbolDeConocimiento.Entrada;
import pe.edu.tecsup.grifo.precios.pronostico.ArbolDeConocimiento.Evaluacion;
import pe.edu.tecsup.grifo.precios.pronostico.ArbolDeConocimiento.Resultado;
import pe.edu.tecsup.grifo.precios.pronostico.ArbolDeConocimiento.Umbrales;

/** Cada rama del árbol de reglas fijas, con los umbrales de la migración V5. */
class ArbolDeConocimientoTest {

    static final Umbrales U = new Umbrales(bd("4"), bd("1"), bd("1"), bd("0.5"));
    static final BigDecimal SIETE = bd("7.0");

    static BigDecimal bd(String v) {
        return new BigDecimal(v);
    }

    static Resultado resultado(String brent, String dolar, Long dias, BigDecimal intervalo) {
        return evaluar(brent, dolar, dias, intervalo).resultado();
    }

    static Evaluacion evaluar(String brent, String dolar, Long dias, BigDecimal intervalo) {
        return ArbolDeConocimiento.evaluar(new Entrada(brent == null ? null : bd(brent),
                dolar == null ? null : bd(dolar), dias, intervalo), U);
    }

    @Test
    void brent_sube_y_ya_toca_lista_es_subida_probable() {
        assertThat(resultado("6.1", "0.4", 6L, SIETE)).isEqualTo(SUBIDA_PROBABLE);   // 6 >= 7 - 1
        assertThat(resultado("4.1", "0", 9L, SIETE)).isEqualTo(SUBIDA_PROBABLE);
    }

    @Test
    void brent_sube_pero_aun_no_toca_lista_es_subida_posible() {
        assertThat(resultado("6.1", "0.4", 5L, SIETE)).isEqualTo(SUBIDA_POSIBLE);
    }

    @Test
    void sin_intervalo_medio_no_se_puede_asegurar_el_momento_y_queda_posible() {
        assertThat(resultado("6.1", "0.4", 6L, null)).isEqualTo(SUBIDA_POSIBLE);
        assertThat(resultado("-6.1", "0.4", null, null)).isEqualTo(BAJADA_POSIBLE);
    }

    @Test
    void brent_baja_es_bajada_probable_o_posible_segun_los_dias() {
        assertThat(resultado("-5", "0", 7L, SIETE)).isEqualTo(BAJADA_PROBABLE);
        assertThat(resultado("-5", "0", 2L, SIETE)).isEqualTo(BAJADA_POSIBLE);
    }

    @Test
    void el_umbral_es_estricto_exactamente_4_no_dispara_el_brent() {
        assertThat(resultado("4.0", "0", 9L, SIETE)).isEqualTo(SIN_CAMBIO);
        assertThat(resultado("-4.0", "0", 9L, SIETE)).isEqualTo(SIN_CAMBIO);
    }

    @Test
    void si_el_brent_no_dispara_manda_el_dolar() {
        assertThat(resultado("1", "1.5", 9L, SIETE)).isEqualTo(SUBIDA_POSIBLE);
        assertThat(resultado("1", "-1.5", 9L, SIETE)).isEqualTo(BAJADA_POSIBLE);
        assertThat(resultado("1", "1.0", 9L, SIETE)).isEqualTo(SIN_CAMBIO);
        assertThat(resultado("1", "0.4", 9L, SIETE)).isEqualTo(SIN_CAMBIO);
    }

    @Test
    void sin_brent_vigente_no_se_puede_estimar_y_su_condicion_queda_sin_dato() {
        Evaluacion e = evaluar(null, "3", 9L, SIETE);
        assertThat(e.resultado()).isEqualTo(NO_ESTIMABLE);
        assertThat(e.condiciones().get(0).cumple()).isNull();
        assertThat(e.condiciones().get(0).valorHoy()).isNull();
    }

    @Test
    void sin_dolar_y_sin_disparo_del_brent_tampoco_se_asegura_que_no_cambie() {
        assertThat(resultado("1", null, 9L, SIETE)).isEqualTo(NO_ESTIMABLE);
        // pero un Brent que dispara no necesita el dólar
        assertThat(resultado("5", null, 9L, SIETE)).isEqualTo(SUBIDA_PROBABLE);
    }

    @Test
    void las_condiciones_traen_el_texto_el_valor_de_hoy_y_si_se_cumple() {
        Evaluacion e = evaluar("6.1", "0.4", 6L, SIETE);
        assertThat(e.condiciones()).hasSize(3);
        assertThat(e.condiciones().get(0).texto()).isEqualTo("Brent: sube o baja más de 4 % en 3 días");
        assertThat(e.condiciones().get(0).valorHoy()).isEqualTo("+6.1 %");
        assertThat(e.condiciones().get(0).cumple()).isTrue();
        assertThat(e.condiciones().get(1).texto()).isEqualTo("Dólar: sube o baja más de 1 % en 7 días");
        assertThat(e.condiciones().get(1).valorHoy()).isEqualTo("+0.4 %");
        assertThat(e.condiciones().get(1).cumple()).isFalse();
        assertThat(e.condiciones().get(2).texto()).isEqualTo("Días desde la última lista ≥ 6");
        assertThat(e.condiciones().get(2).valorHoy()).isEqualTo("6 días de 7");
        assertThat(e.condiciones().get(2).cumple()).isTrue();
        assertThat(evaluar("-4.5", "0", 1L, SIETE).condiciones().get(0).valorHoy()).isEqualTo("-4.5 %");
    }

    @Test
    void sin_intervalo_la_condicion_de_dias_no_inventa_una_cifra() {
        Evaluacion e = evaluar("6.1", "0.4", 6L, null);
        assertThat(e.condiciones().get(2).texto()).isEqualTo("Días desde la última lista ≥ el intervalo habitual");
        assertThat(e.condiciones().get(2).cumple()).isNull();
    }

    @Test
    void los_titulos_son_los_del_resultado() {
        assertThat(SUBIDA_PROBABLE.titulo()).isEqualTo("Próxima lista: probable subida");
        assertThat(NO_ESTIMABLE.titulo()).isEqualTo("Próxima lista: no se puede estimar");
    }
}
