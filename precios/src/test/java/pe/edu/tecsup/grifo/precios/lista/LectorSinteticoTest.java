package pe.edu.tecsup.grifo.precios.lista;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import pe.edu.tecsup.grifo.precios.PdfSintetico;

/**
 * Variantes del diseño de COMB-84: si el PDF cambia, el lector no inventa un precio plausible (falla cerrado).
 * Control: el diseño sin cambios se lee bien.
 */
class LectorSinteticoTest {

    static final String REGULAR = "GASOHOL REGULAR";
    static final String PREMIUM = "GASOHOL PREMIUM";

    private ListaLeida leer(PdfSintetico pdf) {
        return new LectorListaPetroperu().leer(pdf.pdf());
    }

    private static java.util.Optional<BigDecimal> valor(ListaLeida l, String columna) {
        return BuscadorDeColumna.valor(l.valores(), Tabla.ADENDA_1, "CALLAO", columna);
    }

    private PdfSintetico base() {
        return PdfSintetico.nuevo().columna(300, REGULAR).columna(400, PREMIUM)
                .valor("CALLAO", 300, "15.6293").valor("CALLAO", 400, "16.3458");
    }

    @Test
    void control_el_diseno_sin_cambios_se_lee_bien() {
        ListaLeida l = leer(base());
        assertThat(l.numero()).isEqualTo("COMB-99-2026");
        assertThat(valor(l, REGULAR)).contains(new BigDecimal("15.6293"));
        assertThat(valor(l, PREMIUM)).contains(new BigDecimal("16.3458"));
    }

    @Test
    void columnas_en_otro_orden_se_leen_por_su_nombre_no_por_su_posicion() {
        ListaLeida l = leer(PdfSintetico.nuevo().columna(300, PREMIUM).columna(400, REGULAR)
                .valor("CALLAO", 300, "16.3458").valor("CALLAO", 400, "15.6293"));
        assertThat(valor(l, REGULAR)).contains(new BigDecimal("15.6293"));
        assertThat(valor(l, PREMIUM)).contains(new BigDecimal("16.3458"));
    }

    @Test
    void una_columna_desplazada_deja_la_lista_ilegible() {
        // los valores quedan 30 pt a la derecha de sus encabezados: se superponen menos de la mitad
        assertThatThrownBy(() -> leer(PdfSintetico.nuevo().columna(300, REGULAR).columna(400, PREMIUM)
                .valor("CALLAO", 330, "15.6293").valor("CALLAO", 430, "16.3458")))
                .isInstanceOf(ListaIlegibleException.class);
    }

    @Test
    void un_valor_entre_dos_encabezados_deja_la_lista_ilegible() {
        assertThatThrownBy(() -> leer(PdfSintetico.nuevo().columna(300, REGULAR).columna(400, PREMIUM)
                .valor("CALLAO", 350, "15.6293")))
                .isInstanceOf(ListaIlegibleException.class);
    }

    @Test
    void un_encabezado_perdido_no_manda_sus_valores_a_la_columna_vecina() {
        assertThatThrownBy(() -> leer(PdfSintetico.nuevo().columna(300, REGULAR)
                .valor("CALLAO", 300, "15.6293").valor("CALLAO", 400, "16.3458")))
                .isInstanceOf(ListaIlegibleException.class);
    }

    @Test
    void encabezados_pegados_que_se_funden_dejan_la_lista_ilegible() {
        // 3 pt entre los dos encabezados: se agrupan en una sola columna que recibe los dos valores
        assertThatThrownBy(() -> leer(PdfSintetico.nuevo().columna(300, REGULAR).columna(343, PREMIUM)
                .valor("CALLAO", 300, "15.6293").valor("CALLAO", 343, "16.3458")))
                .isInstanceOf(ListaIlegibleException.class);
    }

    @Test
    void encabezados_tan_pegados_que_el_pdf_los_une_en_una_palabra_no_dan_valor() {
        ListaLeida l = leer(PdfSintetico.nuevo().columna(300, REGULAR).columna(340, PREMIUM)
                .valor("CALLAO", 300, "15.6293"));
        assertThat(valor(l, REGULAR)).isEmpty();
        assertThat(valor(l, PREMIUM)).isEmpty();
    }

    @Test
    void dos_valores_en_la_misma_columna_dejan_la_lista_ilegible() {
        // el encabezado largo hace una columna ancha donde caben dos valores
        assertThatThrownBy(() -> leer(PdfSintetico.nuevo().columna(300, "ENCABEZADOMUYLARGODELACOLUMNAANCHA REGULAR")
                .columna(500, PREMIUM)
                .valor("CALLAO", 300, "15.6293").valor("CALLAO", 360, "99.9999").valor("CALLAO", 500, "16.3458")))
                .isInstanceOf(ListaIlegibleException.class);
    }

    @Test
    void una_columna_extra_con_nombre_mas_largo_no_le_quita_el_valor_a_la_exacta() {
        ListaLeida l = leer(PdfSintetico.nuevo().columna(300, REGULAR).columna(400, "GASOHOL REGULAR 90")
                .valor("CALLAO", 300, "15.6293").valor("CALLAO", 400, "14.0000"));
        assertThat(valor(l, REGULAR)).contains(new BigDecimal("15.6293"));
    }

    @Test
    void dos_columnas_igual_de_cercanas_no_dan_valor() {
        // «GASOHOL REGULAR» podria ser la de 90 o la de 84: ninguna es exacta, no se adivina
        ListaLeida l = leer(PdfSintetico.nuevo().columna(300, "GASOHOL REGULAR 90").columna(400, "GASOHOL REGULAR 84")
                .valor("CALLAO", 300, "15.6293").valor("CALLAO", 400, "14.0000"));
        assertThat(valor(l, REGULAR)).isEmpty();
        assertThat(valor(l, "GASOHOL REGULAR 84")).contains(new BigDecimal("14.0000"));
    }

    @Test
    void una_planta_repetida_en_la_tabla_no_da_valor() {
        ListaLeida l = leer(base().valor("PISCO", 300, "15.8332").valor("CALLAO", 300, "10.0000"));
        // CALLAO aparece dos veces con valores distintos: no se sabe cual vale
        assertThat(valor(l, REGULAR)).isEmpty();
        assertThat(BuscadorDeColumna.valor(l.valores(), Tabla.ADENDA_1, "PISCO", REGULAR))
                .contains(new BigDecimal("15.8332"));
    }

    @Test
    void encabezados_fundidos_con_un_solo_valor_tambien_dejan_la_lista_ilegible() {
        assertThatThrownBy(() -> leer(PdfSintetico.nuevo().columna(300, REGULAR).columna(343, PREMIUM)
                .valor("CALLAO", 300, "15.6293")))
                .isInstanceOf(ListaIlegibleException.class);
    }

    @Test
    void nombres_demasiado_largos_para_la_base_dejan_la_lista_ilegible() {
        String larga = "X".repeat(250);
        assertThatThrownBy(() -> leer(PdfSintetico.nuevo().columna(300, REGULAR)
                .valor(larga, 300, "15.6293")))
                .isInstanceOf(ListaIlegibleException.class);
    }

    @Test
    void BuscadorDeColumna_con_valores_duplicados_de_una_misma_columna_no_adivina() {
        List<ValorLista> valores = List.of(
                new ValorLista(Tabla.ADENDA_1, "CALLAO", "GASOHOL REGULAR", new BigDecimal("15.6293")),
                new ValorLista(Tabla.ADENDA_1, "CALLAO", "GASOHOL REGULAR", new BigDecimal("14.0000")));
        assertThat(BuscadorDeColumna.valor(valores, Tabla.ADENDA_1, "CALLAO", "GASOHOL REGULAR")).isEmpty();
    }
}
