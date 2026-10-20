package pe.edu.tecsup.grifo.facturacion;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import pe.edu.tecsup.grifo.comun.ReglaDeNegocioException;

/** Formato del documento del cliente según su tipo (catálogo 06 de SUNAT). */
class DocumentoClienteTest {

    @ParameterizedTest(name = "{0} {1} → {2}")
    @CsvSource({
            "DNI,       12345678,    true",
            "DNI,       1234567,     false",
            "DNI,       123456789,   false",
            "DNI,       1234567A,    false",
            "RUC,       20131312955, true",
            "RUC,       20131312954, false",
            "CE,        001234567,   true",
            "CE,        12345,       false",
            "PASAPORTE, AB1234567,   true",
            "PASAPORTE, AB-123,      false",
            "NINGUNO,   ,            true",
    })
    void validaElNumeroSegunElTipo(DocumentoCliente tipo, String numero, boolean valido) {
        if (valido) {
            assertThatCode(() -> tipo.validar(numero)).doesNotThrowAnyException();
        } else {
            assertThatThrownBy(() -> tipo.validar(numero)).isInstanceOf(ReglaDeNegocioException.class);
        }
    }
}
