package pe.edu.tecsup.grifo.precios.lista;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import pe.edu.tecsup.grifo.precios.Recursos;

class LectorListaPetroperuTest {

    ListaLeida lista = new LectorListaPetroperu().leer(Recursos.leerRecurso("/fuentes/comb-84-2026.pdf"));

    @Test
    void lee_numero_y_vigencia() {
        assertThat(lista.numero()).isEqualTo("COMB-84-2026");
        assertThat(lista.vigenteDesde()).isEqualTo(LocalDate.of(2026, 11, 25));
    }

    @ParameterizedTest
    @CsvSource({
        "PAGINA_1, CALLAO,  GLP,               2.9500",
        "PAGINA_1, TALARA,  GLP,               3.6462",
        "PAGINA_1, CALLAO,  PREMIUM,           15.3353",
        "PAGINA_1, CALLAO,  REGULAR,           14.8217",
        "ADENDA_1, CALLAO,  DIESEL B5 UV S-50, 20.1072",
        "ADENDA_1, CALLAO,  GASOHOL PREMIUM,   16.3458",
        "ADENDA_1, CALLAO,  GASOHOL REGULAR,   15.6293",
        "ADENDA_1, CONCHAN, GASOHOL REGULAR,   15.6293"})
    void lee_cada_valor_en_su_columna(Tabla tabla, String planta, String columna, BigDecimal esperado) {
        assertThat(BuscadorDeColumna.valor(lista.valores(), tabla, planta, columna)).contains(esperado);
    }

    @Test
    void diesel_b5_uv_s50_no_se_confunde_con_diesel_b5_s50() {
        assertThat(BuscadorDeColumna.valor(lista.valores(), Tabla.ADENDA_1, "CALLAO", "DIESEL B5 S-50"))
                .contains(new BigDecimal("21.6766"));
        assertThat(BuscadorDeColumna.valor(lista.valores(), Tabla.ADENDA_1, "CALLAO", "DIESEL B5 UV S-50"))
                .contains(new BigDecimal("20.1072"));
    }

    @Test
    void una_columna_inexistente_no_da_valor() {
        assertThat(BuscadorDeColumna.valor(lista.valores(), Tabla.ADENDA_1, "CALLAO", "DIESEL INEXISTENTE")).isEmpty();
        assertThat(BuscadorDeColumna.valor(lista.valores(), Tabla.ADENDA_1, "NOEXISTE", "GASOHOL REGULAR")).isEmpty();
    }

    @Test
    void una_planta_sin_valor_en_la_columna_no_da_valor() {
        // ETEN no tiene Gasohol Premium en la adenda 1
        assertThat(BuscadorDeColumna.valor(lista.valores(), Tabla.ADENDA_1, "ETEN", "GASOHOL PREMIUM")).isEmpty();
    }

    @Test
    void lee_la_amazonia_con_plantas_de_varias_palabras_y_ignora_los_ceros() {
        assertThat(BuscadorDeColumna.valor(lista.valores(), Tabla.AMAZONIA, "PTO. MALDONADO", "GASOLINA PREMIUM"))
                .contains(new BigDecimal("16.0254"));
        assertThat(BuscadorDeColumna.valor(lista.valores(), Tabla.AMAZONIA, "PUCALLPA (AGUAYTIA)", "GASOLINA PREMIUM"))
                .isEmpty();   // 0.0000 es "sin precio", no un precio
        assertThat(lista.valores()).noneMatch(v -> v.valor().signum() <= 0);
    }

    @Test
    void un_pdf_sin_tablas_es_ilegible() {
        assertThatThrownBy(() -> new LectorListaPetroperu().leer(Recursos.pdfConTexto("Hola")))
                .isInstanceOf(ListaIlegibleException.class);
    }

    @Test
    void bytes_que_no_son_pdf_son_ilegibles() {
        assertThatThrownBy(() -> new LectorListaPetroperu().leer(new byte[] {1, 2, 3}))
                .isInstanceOf(ListaIlegibleException.class);
    }
}
