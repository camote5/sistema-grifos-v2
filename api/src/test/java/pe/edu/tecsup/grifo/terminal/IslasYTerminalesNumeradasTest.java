package pe.edu.tecsup.grifo.terminal;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.prueba.Acceso;

/**
 * Islas y terminales numeradas (V14, docs/v2/backend.md 4.1). Criterios:
 * 1. La isla n tiene las terminales 2n−1 y 2n, con números y nombres fijos.
 * 2. Las estaciones existentes reciben 6 islas y 12 terminales.
 * 3. Si ya hay una terminal con el código de su número, se adopta: conserva su historial y su credencial.
 */
@SpringBootTest
@Transactional
class IslasYTerminalesNumeradasTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void laEstacionPrincipalTieneSeisIslasYDoceTerminalesNumeradas() {
        List<Map<String, Object>> terminales = jdbc.queryForList("""
                SELECT t.numero, t.codigo, t.nombre, i.codigo AS isla, i.numero AS isla_numero
                FROM terminal t JOIN isla i ON i.id = t.isla_id
                WHERE t.estacion_id = ? AND t.numero IS NOT NULL ORDER BY t.numero""", Acceso.E01);

        assertThat(terminales).hasSize(12);
        assertThat(terminales).extracting(t -> t.get("isla")).containsExactly("I-01", "I-01", "I-02", "I-02",
                "I-03", "I-03", "I-04", "I-04", "I-05", "I-05", "I-06", "I-06");
        assertThat(terminales.getFirst()).containsEntry("numero", 1).containsEntry("codigo", "01")
                .containsEntry("nombre", "Isla 1 · Terminal A").containsEntry("isla_numero", 1);
        assertThat(terminales.get(11)).containsEntry("numero", 12).containsEntry("codigo", "12")
                .containsEntry("nombre", "Isla 6 · Terminal B");
    }

    @Test
    void asegurarIslasAdoptaLaTerminalExistenteYConservaSuCredencial() {
        jdbc.update("INSERT INTO terminal (estacion_id, codigo, nombre, credencial_hash) VALUES (?, '14', 'Vieja', ?)",
                Acceso.E01, "a".repeat(64));

        jdbc.queryForList("SELECT asegurar_islas(?::smallint, 7::smallint)", Acceso.E01);

        Map<String, Object> adoptada = jdbc.queryForMap("""
                SELECT t.numero, t.credencial_hash, i.codigo AS isla FROM terminal t JOIN isla i ON i.id = t.isla_id
                WHERE t.estacion_id = ? AND t.codigo = '14'""", Acceso.E01);
        assertThat(adoptada).containsEntry("numero", 14).containsEntry("isla", "I-07")
                .containsEntry("credencial_hash", "a".repeat(64));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM terminal WHERE estacion_id = ? AND numero = 13",
                Integer.class, Acceso.E01)).isEqualTo(1);
    }
}
