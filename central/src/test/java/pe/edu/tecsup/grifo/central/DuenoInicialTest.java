package pe.edu.tecsup.grifo.central;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import pe.edu.tecsup.grifo.central.dueno.DuenoInicial;

class DuenoInicialTest extends PruebaCentral {

    @Autowired DuenoInicial inicial;

    @Test
    void sinNingunDuenoSeCreaElDeLaConfiguracion() {
        jdbc.execute("DELETE FROM dueno");
        inicial.crearSiFalta("  Propietario ", "clave-inicial-larga", "Ana Dueña");

        assertThat(jdbc.queryForObject("SELECT username || '|' || nombre FROM dueno", String.class))
                .isEqualTo("propietario|Ana Dueña");
        assertThat(claves.matches("clave-inicial-larga", jdbc.queryForObject("SELECT password_hash FROM dueno", String.class)))
                .isTrue();
    }

    @Test
    void siYaHayUnDuenoNoSeTocaNada() {
        inicial.crearSiFalta("otro", "clave-inicial-larga", "Otro");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM dueno", Integer.class)).isEqualTo(1);
    }

    @Test
    void sinContrasenaOConUnaCortaNoSeCrea() {
        jdbc.execute("DELETE FROM dueno");
        inicial.crearSiFalta("propietario", "", "Ana");
        inicial.crearSiFalta("propietario", "corta", "Ana");
        inicial.crearSiFalta("", "clave-inicial-larga", "Ana");
        inicial.crearSiFalta("propietario", "a".repeat(73), "Ana");            // bcrypt no admite más de 72 bytes
        inicial.crearSiFalta("u".repeat(34), "clave-inicial-larga", "Ana");    // no cabe en la cuenta espejo de una sede
        assertThat(jdbc.queryForObject("SELECT count(*) FROM dueno", Integer.class)).isZero();
    }
}
