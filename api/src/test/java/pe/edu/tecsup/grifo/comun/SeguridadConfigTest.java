package pe.edu.tecsup.grifo.comun;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import pe.edu.tecsup.grifo.auth.LlaveDeFirma;

/**
 * La llave de firma RS256 (4.16): sin configurar se genera una; un PEM inválido impide arrancar, con un
 * mensaje que nombra la variable.
 */
class SeguridadConfigTest {

    @Test
    void sinLlaveSeGeneraUnaRsaDe2048Bits() throws Exception {
        LlaveDeFirma llave = new LlaveDeFirma("");
        assertThat(llave.llave().toRSAPublicKey().getModulus().bitLength()).isEqualTo(2048);
        assertThat(llave.llave().getKeyID()).isNotBlank();
        assertThat(llave.publica().getKeys().getFirst().isPrivate()).isFalse();
    }

    @Test
    void unPemInvalidoNoArranca() {
        assertThatThrownBy(() -> new LlaveDeFirma("-----BEGIN PRIVATE KEY-----\\nno-es-base64\\n-----END PRIVATE KEY-----"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("GRIFO_JWT_CLAVE_PRIVADA");
        assertThatThrownBy(() -> new LlaveDeFirma("texto cualquiera"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("GRIFO_JWT_CLAVE_PRIVADA");
    }
}
