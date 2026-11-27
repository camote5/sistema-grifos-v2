package pe.edu.tecsup.grifo.precios.pronostico;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.Test;

/**
 * El repaso: el árbol se evalúa con las señales de la víspera de cada lista pasada y se compara con lo que la lista
 * hizo de verdad. La «probabilidad» es esa tasa de acierto, y solo con 5 listas repasadas o más.
 */
class RepasoTest extends PruebaDePanorama {

    static final String REGULAR = "GASOHOL REGULAR";

    /** Siembra {@code n} listas, una por semana y la última 6 días antes de AHORA; el Brent sube 5 % antes de cada una. */
    void listas(int n, String... cambioDeCadaLista) {
        for (int i = 0; i < n; i++) {
            OffsetDateTime vigente = AHORA.minusDays(6).minusWeeks(n - 1 - i);
            long l = lista("COMB-" + (80 + i) + "-2026", vigente);
            BigDecimal base = new BigDecimal("10.0");
            for (int k = 1; k <= i; k++) {
                BigDecimal cambio = new BigDecimal(k - 1 < cambioDeCadaLista.length ? cambioDeCadaLista[k - 1] : "2.0");
                base = base.multiply(BigDecimal.ONE.add(cambio.movePointLeft(2)));
            }
            valor(l, "ADENDA_1", "CALLAO", REGULAR, base.setScale(4, java.math.RoundingMode.HALF_UP).toPlainString());
            valor(l, "ADENDA_1", "CALLAO", "GASOHOL PREMIUM", "20.0000");
            senal("BRENT", "100", vigente.minusDays(3).minusHours(1));
            senal("BRENT", "105", vigente.minusHours(1));
        }
        senal("BRENT", "100", AHORA.minusDays(3));
        senal("BRENT", "105", AHORA);
        senal("TC_VENTA", "3.700", AHORA.minusDays(7));
        senal("TC_VENTA", "3.705", AHORA);
    }

    @Test
    void el_repaso_no_usa_senales_que_aun_no_se_conocian() {
        listas(7);
        // el Brent de la víspera de las listas se «leyó» recién ahora: el repaso no podía conocerlo entonces
        jdbc.update("UPDATE senal SET leida_en = ? WHERE tipo = 'BRENT' AND fecha_dato < ?", AHORA.minusHours(2),
                AHORA.minusDays(10));
        Panorama.Pronostico f = hoy().pronostico();
        assertThat(f.repasadas()).isLessThan(6);
    }

    @Test
    void sin_listas_no_hay_nada_que_repasar_ni_division_por_cero() {
        Panorama.Pronostico f = hoy().pronostico();
        assertThat(f.repasadas()).isZero();
        assertThat(f.aciertos()).isZero();
        assertThat(f.aciertoPct()).isNull();
    }

    @Test
    void con_una_lista_no_hay_repaso() {
        listas(1);
        assertThat(hoy().pronostico().repasadas()).isZero();
    }

    @Test
    void con_cuatro_repasadas_se_cuentan_pero_no_hay_porcentaje() {
        listas(5);   // 5 listas: 4 repasables (cada una frente a su anterior)
        Panorama.Pronostico f = hoy().pronostico();
        assertThat(f.repasadas()).isEqualTo(4);
        assertThat(f.aciertos()).isEqualTo(4);
        assertThat(f.aciertoPct()).isNull();   // nunca «100 %» con 4 casos
    }

    @Test
    void con_seis_repasadas_sale_el_porcentaje_real_con_su_fallo() {
        listas(7, "2.0", "2.0", "-2.0", "2.0", "2.0", "2.0");   // la lista 4 bajó: el árbol anunció subida y falló
        Panorama.Pronostico f = hoy().pronostico();
        assertThat(f.repasadas()).isEqualTo(6);
        assertThat(f.aciertos()).isEqualTo(5);
        assertThat(f.aciertoPct()).isEqualByComparingTo("83");
    }

    @Test
    void un_cambio_menor_al_minimo_cuenta_como_estable_y_el_arbol_que_anuncio_subida_falla() {
        listas(7, "0.3", "0.3", "0.3", "0.3", "0.3", "0.3");   // +0.3 % < 0.5 %: estable
        Panorama.Pronostico f = hoy().pronostico();
        assertThat(f.repasadas()).isEqualTo(6);
        assertThat(f.aciertos()).isZero();
        assertThat(f.aciertoPct()).isEqualByComparingTo("0");
    }

    @Test
    void una_lista_sin_senales_de_su_vispera_no_se_repasa() {
        listas(7);
        jdbc.update("DELETE FROM senal WHERE fecha_dato < ?", AHORA.minusDays(20));   // sin historial de las más viejas
        Panorama.Pronostico f = hoy().pronostico();
        assertThat(f.repasadas()).isLessThan(6);
    }

    @Test
    void el_rango_sale_con_tres_casos_pasados_de_la_misma_hoja_y_no_con_dos() {
        listas(4);   // casos: lista 1 (posible: aún sin intervalo), listas 2 y 3 (probable) = 2 de la hoja de hoy
        Panorama.Pronostico f4 = hoy().pronostico();
        assertThat(f4.resultado()).isEqualTo("SUBIDA_PROBABLE");
        assertThat(f4.rangoMin()).isNull();
        assertThat(f4.rangoMax()).isNull();
        assertThat(f4.productoDelRango()).isNull();

        baseVacia();
        listas(5);   // ahora 3 casos «probables»: listas 2, 3 y 4
        Panorama.Pronostico f5 = hoy().pronostico();
        assertThat(f5.rangoMin()).isNotNull();
        assertThat(f5.rangoMax()).isNotNull();
        assertThat(f5.productoDelRango()).isEqualTo("Gasohol Regular");
        // los cambios reales de Regular entre listas: 10 -> 10.2 -> 10.404 -> 10.612 -> 10.824 (+0.20, +0.20, +0.21, +0.21)
        assertThat(f5.rangoMin()).isEqualByComparingTo("0.20");
        assertThat(f5.rangoMax()).isEqualByComparingTo("0.21");
    }

    @Test
    void sin_el_valor_del_producto_de_referencia_no_hay_rango() {
        listas(6);
        jdbc.update("DELETE FROM valor_lista WHERE columna = ?", REGULAR);
        assertThat(hoy().pronostico().rangoMin()).isNull();
    }

    @Test
    void sin_gasohol_regular_en_el_catalogo_no_hay_rango_y_no_hay_error() {
        listas(6);
        jdbc.update("UPDATE producto SET codigo = 'GASOHOL_REGULAR_X' WHERE codigo = 'GASOHOL_REGULAR'");
        try {
            Panorama.Pronostico f = hoy().pronostico();
            assertThat(f.resultado()).isEqualTo("SUBIDA_PROBABLE");
            assertThat(f.rangoMin()).isNull();
            assertThat(f.rangoMax()).isNull();
            assertThat(f.productoDelRango()).isNull();
        } finally {
            jdbc.update("UPDATE producto SET codigo = 'GASOHOL_REGULAR' WHERE codigo = 'GASOHOL_REGULAR_X'");
        }
    }

    @Test
    void si_gasohol_regular_no_es_automatico_no_hay_rango() {
        listas(6);
        jdbc.update("UPDATE producto SET modo = 'MANUAL' WHERE codigo = 'GASOHOL_REGULAR'");
        try {
            assertThat(hoy().pronostico().rangoMin()).isNull();
        } finally {
            jdbc.update("UPDATE producto SET modo = 'AUTOMATICO' WHERE codigo = 'GASOHOL_REGULAR'");
        }
    }

    @Test
    void el_rango_sigue_a_gasohol_regular_aunque_otro_combustible_vaya_antes_por_codigo() {
        listas(6);
        // DIESEL_B5_S50 es automático, por galón y va antes que GASOHOL_REGULAR: no debe elegirse
        assertThat(hoy().pronostico().productoDelRango()).isEqualTo("Gasohol Regular");
    }
}
