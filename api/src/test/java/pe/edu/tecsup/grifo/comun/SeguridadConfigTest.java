package pe.edu.tecsup.grifo.comun;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Pruebas unitarias de GRIFO-22 sobre la clave de firma: HS256 exige al menos 32 bytes, y la API
 * no arranca con una clave más corta. Valores límite: 31 y 32 bytes, y la ñ, que ocupa 2 bytes.
 */
class SeguridadConfigTest {

    @ParameterizedTest(name = "{0} caracteres ASCII → {1}")
    @CsvSource({"31, RECHAZA", "32, ACEPTA", "64, ACEPTA"})
    void laClaveDebeTenerAlMenos32Bytes(int largo, String esperado) {
        String secreto = "a".repeat(largo);

        if (esperado.equals("ACEPTA")) {
            assertThatCode(() -> new SeguridadConfig(secreto)).doesNotThrowAnyException();
        } else {
            assertThatThrownBy(() -> new SeguridadConfig(secreto))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("al menos 32 bytes");
        }
    }

    @Test
    void seCuentanBytesNoCaracteres() {
        // 16 eñes son 16 caracteres pero 32 bytes en UTF-8.
        assertThatCode(() -> new SeguridadConfig("ñ".repeat(16))).doesNotThrowAnyException();
        assertThatThrownBy(() -> new SeguridadConfig("ñ".repeat(15) + "a")).isInstanceOf(IllegalStateException.class);
    }
}
