package pe.edu.tecsup.grifo.facturacion.sunat;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

/** El CDR (constancia de recepción) que devuelve SUNAT, dentro de un zip. */
class CdrTest {

    @Test
    void leeAceptado() {
        Cdr cdr = Cdr.leer(SunatDePrueba.zipCdr("0", "La Boleta numero B001-4, ha sido aceptada", List.of()));
        assertThat(cdr.codigo()).isEqualTo("0");
        assertThat(cdr.descripcion()).isEqualTo("La Boleta numero B001-4, ha sido aceptada");
        assertThat(cdr.notas()).isEmpty();
    }

    @Test
    void leeObservaciones() {
        Cdr cdr = Cdr.leer(SunatDePrueba.zipCdr("0", "aceptada",
                List.of("4252 - El dato ingresado como atributo @listName es incorrecto", "4287 - Otro dato")));
        assertThat(cdr.notas()).hasSize(2).first().asString().startsWith("4252");
    }
}
