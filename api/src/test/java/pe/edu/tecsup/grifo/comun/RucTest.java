package pe.edu.tecsup.grifo.comun;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;

/** Validación del RUC: formato, prefijo de contribuyente y dígito verificador (módulo 11). */
class RucTest {

    @ParameterizedTest(name = "{0} → {1}")
    @CsvSource({
            "20131312955, true",   // RUC de SUNAT
            "20600000005, true",
            "10400000005, true",   // persona natural con negocio
            "20555555556, true",
            "20131312954, false",  // dígito verificador alterado
            "20600000006, false",
            "30131312955, false",  // prefijo que no existe
            "2013131295,  false",  // 10 dígitos
            "201313129550, false", // 12 dígitos
            "2013131295A, false",
    })
    void validaFormatoPrefijoYDigitoVerificador(String ruc, boolean esperado) {
        assertThat(Ruc.esValido(ruc)).isEqualTo(esperado);
    }

    @ParameterizedTest
    @NullAndEmptySource
    void vacioONuloNoEsValido(String ruc) {
        assertThat(Ruc.esValido(ruc)).isFalse();
    }
}
