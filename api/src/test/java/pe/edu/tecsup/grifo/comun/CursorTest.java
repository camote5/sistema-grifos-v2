package pe.edu.tecsup.grifo.comun;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Base64;
import org.junit.jupiter.api.Test;

class CursorTest {

    @Test
    void laIdaYVueltaConservaLaClaveYElId() {
        Cursor original = new Cursor("2026-11-20T10:15:30.123456-05:00", 42L);
        Cursor leido = Cursor.decodificar(original.codificar());
        assertThat(leido).isEqualTo(original);
    }

    @Test
    void codificaEnBase64UrlSinRelleno() {
        String texto = new Cursor("a", 1L).codificar();
        assertThat(texto).doesNotContain("=", "+", "/");
        assertThat(new String(Base64.getUrlDecoder().decode(texto))).isEqualTo("a|1");
    }

    @Test
    void uncursorIlegibleSeRechazaConUnaReglaDeNegocio() {
        String sinSeparador = Base64.getUrlEncoder().withoutPadding().encodeToString("sinbarra".getBytes());
        String idNoNumerico = Base64.getUrlEncoder().withoutPadding().encodeToString("a|x".getBytes());
        for (String malo : new String[] {"xyz", "", sinSeparador, idNoNumerico}) {
            assertThatThrownBy(() -> Cursor.decodificar(malo))
                    .isInstanceOf(ReglaDeNegocioException.class)
                    .hasMessage("El cursor no es válido");
        }
    }
}
