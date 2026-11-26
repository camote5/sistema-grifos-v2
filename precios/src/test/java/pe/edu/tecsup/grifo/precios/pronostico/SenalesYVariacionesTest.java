package pe.edu.tecsup.grifo.precios.pronostico;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.Test;

/** Variación de las señales y su vigencia; el panorama sin datos suficientes (Review Focus 1 y 2). */
class SenalesYVariacionesTest extends PruebaDePanorama {

    @Test
    void la_variacion_compara_con_el_valor_de_hace_n_dias_a_un_decimal_half_up() {
        senal("BRENT", "200", AHORA.minusDays(3));
        senal("BRENT", "209.1", AHORA);          // 4.55 % -> 4.6
        senal("TC_VENTA", "3.5000", AHORA.minusDays(7));
        senal("TC_VENTA", "3.4825", AHORA);      // -0.5 %
        Panorama p = hoy();
        assertThat(senal(p, "BRENT").variacionPct()).isEqualByComparingTo("4.6");
        assertThat(senal(p, "BRENT").dias()).isEqualTo(3);
        assertThat(senal(p, "BRENT").valor()).isEqualByComparingTo("209.10");
        assertThat(senal(p, "BRENT").vigente()).isTrue();
        assertThat(senal(p, "TC_VENTA").variacionPct()).isEqualByComparingTo("-0.5");
        assertThat(senal(p, "TC_VENTA").dias()).isEqualTo(7);
    }

    @Test
    void usa_el_dato_mas_cercano_a_hace_n_dias_con_un_dia_de_tolerancia() {
        senal("BRENT", "100", AHORA.minusDays(3).minusHours(20));   // dentro de la tolerancia
        senal("BRENT", "104", AHORA);
        assertThat(senal(hoy(), "BRENT").variacionPct()).isEqualByComparingTo("4.0");
    }

    @Test
    void sin_dato_en_la_ventana_la_variacion_es_nula() {
        senal("BRENT", "100", AHORA.minusDays(5));   // fuera de 3 d +- 1 d
        senal("BRENT", "104", AHORA);
        senal("WTI", "90", AHORA.minusHours(2));
        senal("WTI", "91", AHORA);
        assertThat(senal(hoy(), "BRENT").variacionPct()).isNull();
        assertThat(senal(hoy(), "WTI").variacionPct()).isNull();   // solo horas de historial
    }

    @Test
    void una_division_por_cero_no_revienta_el_panorama() {
        senal("BRENT", "0", AHORA.minusDays(3));
        senal("BRENT", "90", AHORA);
        assertThat(senal(hoy(), "BRENT").variacionPct()).isNull();
    }

    @Test
    void un_ultimo_dato_de_mas_de_48_horas_no_es_vigente() {
        senal("BRENT", "90", AHORA.minusDays(3).minusHours(1));
        senal("BRENT", "99", AHORA.minusHours(49));
        senal("TC_VENTA", "3.5", AHORA.minusHours(47));
        Panorama p = hoy();
        assertThat(senal(p, "BRENT").vigente()).isFalse();
        assertThat(senal(p, "TC_VENTA").vigente()).isTrue();
        assertThat(senal(p, "BRENT").valor()).isEqualByComparingTo("99.00");
    }

    @Test
    void una_senal_ausente_se_informa_sin_valor_y_no_vigente() {
        Panorama p = hoy();
        assertThat(p.senales()).extracting(Panorama.Senal::tipo).containsExactly("BRENT", "WTI", "TC_VENTA");
        assertThat(senal(p, "BRENT").valor()).isNull();
        assertThat(senal(p, "BRENT").vigente()).isFalse();
        assertThat(senal(p, "BRENT").variacionPct()).isNull();
    }

    @Test
    void con_una_sola_lista_y_senales_de_horas_no_hay_porcentaje_ni_rango() {
        long l = lista("COMB-84-2026", AHORA.minusDays(1));
        valor(l, "ADENDA_1", "CALLAO", "GASOHOL REGULAR", "12.0000");
        senal("BRENT", "90", AHORA.minusHours(3));
        senal("BRENT", "91", AHORA);
        Panorama.Pronostico f = hoy().pronostico();
        assertThat(f.resultado()).isEqualTo("NO_ESTIMABLE");
        assertThat(f.aciertoPct()).isNull();
        assertThat(f.repasadas()).isZero();
        assertThat(f.aciertos()).isZero();
        assertThat(f.rangoMin()).isNull();
        assertThat(f.rangoMax()).isNull();
    }

    @Test
    void senales_viejas_dejan_las_condiciones_sin_dato_y_el_pronostico_no_estimable() {
        senal("BRENT", "80", AHORA.minusDays(8));
        senal("BRENT", "100", AHORA.minusDays(5));     // un +25 % que ya no es de hoy
        senal("TC_VENTA", "3.4", AHORA.minusDays(9));
        senal("TC_VENTA", "3.6", AHORA.minusDays(5));
        Panorama.Pronostico f = hoy().pronostico();
        assertThat(f.resultado()).isEqualTo("NO_ESTIMABLE");
        assertThat(f.titulo()).isEqualTo("Próxima lista: no se puede estimar");
        assertThat(f.condiciones()).extracting(Panorama.Condicion::cumple).containsOnlyNulls();
        assertThat(f.condiciones().get(0).valorHoy()).isNull();
    }

    @Test
    void el_pronostico_de_hoy_sigue_el_arbol_con_las_senales_vigentes() {
        lista("COMB-82-2026", AHORA.minusDays(20));
        lista("COMB-83-2026", AHORA.minusDays(13));
        lista("COMB-84-2026", AHORA.minusDays(6));        // intervalo medio 7, van 6 días
        senal("BRENT", "88.9", AHORA.minusDays(3));
        senal("BRENT", "94.3", AHORA);                    // +6.1 %
        senal("TC_VENTA", "3.700", AHORA.minusDays(7));
        senal("TC_VENTA", "3.715", AHORA);                // +0.4 %
        Panorama.Pronostico f = hoy().pronostico();
        assertThat(f.resultado()).isEqualTo("SUBIDA_PROBABLE");
        assertThat(f.condiciones()).extracting(Panorama.Condicion::cumple).containsExactly(true, false, true);
        assertThat(f.condiciones().get(0).valorHoy()).isEqualTo("+6.1 %");
        assertThat(f.condiciones().get(2).valorHoy()).isEqualTo("6 días de 7");
    }

    @Test
    void con_una_sola_lista_la_condicion_de_dias_queda_sin_dato_y_la_subida_solo_posible() {
        lista("COMB-84-2026", AHORA.minusDays(6));
        senal("BRENT", "88.9", AHORA.minusDays(3));
        senal("BRENT", "94.3", AHORA);
        Panorama.Pronostico f = hoy().pronostico();
        assertThat(f.resultado()).isEqualTo("SUBIDA_POSIBLE");
        assertThat(f.condiciones().get(2).cumple()).isNull();
    }

    @Test
    void generado_en_es_el_momento_pedido() {
        OffsetDateTime generado = hoy().generadoEn();
        assertThat(generado.toInstant()).isEqualTo(AHORA.toInstant());
        assertThat(BigDecimal.ONE).isNotNull();
    }
}
