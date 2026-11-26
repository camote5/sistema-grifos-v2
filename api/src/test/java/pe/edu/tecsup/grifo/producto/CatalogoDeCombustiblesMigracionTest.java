package pe.edu.tecsup.grifo.producto;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/** Migración V30: catálogo oficial de combustibles y enlace de los productos existentes. */
@SpringBootTest
@Transactional
class CatalogoDeCombustiblesMigracionTest {

    @Autowired
    JdbcTemplate jdbc;

    private void insertar(String codigo, String nombre, String tipo, String unidad, String letra, boolean activo) {
        jdbc.update("INSERT INTO producto (codigo, nombre, tipo, unidad, letra_ramal, activo) VALUES (?, ?, ?, ?, ?, ?)",
                codigo, nombre, tipo, unidad, letra, activo);
    }

    private String clave(String codigo) {
        return jdbc.queryForObject("SELECT combustible_clave FROM producto WHERE codigo = ?", String.class, codigo);
    }

    @Test
    void el_catalogo_tiene_las_ocho_claves_en_orden() {
        assertThat(jdbc.queryForList("SELECT clave FROM combustible ORDER BY orden", String.class)).containsExactly(
                "GLP", "GASOHOL_REGULAR", "GASOHOL_PREMIUM", "GNV", "DIESEL_B5_S50",
                "GASOLINA_REGULAR", "GASOLINA_PREMIUM", "DIESEL_B5_S50_ADITIVADO");
        assertThat(jdbc.queryForMap("SELECT codigo, nombre_corto, unidad, letra_ramal FROM combustible WHERE clave = 'DIESEL_B5_S50_ADITIVADO'"))
                .containsEntry("codigo", "008").containsEntry("nombre_corto", "Diésel Plus")
                .containsEntry("unidad", "GAL").containsEntry("letra_ramal", "M");
    }

    @Test
    void enlaza_por_nombre_y_pone_el_nombre_oficial_sin_tocar_codigo_ni_letra() {
        jdbc.update("UPDATE producto SET combustible_clave = NULL");
        insertar("ZZ-9", "Diésel B5", "COMBUSTIBLE", "GAL", "Q", true);
        jdbc.queryForObject("SELECT enlazar_combustibles()", Integer.class);
        assertThat(jdbc.queryForMap("SELECT combustible_clave, nombre, codigo, letra_ramal FROM producto WHERE codigo = 'ZZ-9'"))
                .containsEntry("combustible_clave", "DIESEL_B5_S50").containsEntry("nombre", "Diésel B5 S-50")
                .containsEntry("codigo", "ZZ-9").containsEntry("letra_ramal", "Q");
    }

    @Test
    void un_combustible_desconocido_queda_sin_clave() {
        insertar("ZZ-1", "Gasohol 90", "COMBUSTIBLE", "GAL", "Q", true);
        jdbc.queryForObject("SELECT enlazar_combustibles()", Integer.class);
        assertThat(clave("ZZ-1")).isNull();
        assertThat(jdbc.queryForObject("SELECT nombre FROM producto WHERE codigo = 'ZZ-1'", String.class)).isEqualTo("Gasohol 90");
    }

    @Test
    void la_unidad_debe_coincidir() {
        jdbc.update("UPDATE producto SET combustible_clave = NULL");
        insertar("ZZ-2", "Diesel", "COMBUSTIBLE", "M3", "Q", true);
        jdbc.queryForObject("SELECT enlazar_combustibles()", Integer.class);
        assertThat(clave("ZZ-2")).isNull();
    }

    @Test
    void dos_con_el_mismo_nombre_enlaza_el_activo_de_menor_id() {
        jdbc.update("UPDATE producto SET combustible_clave = NULL");
        insertar("ZZ-3", "Regular", "COMBUSTIBLE", "GAL", "Q", false);
        insertar("ZZ-4", "Regular", "COMBUSTIBLE", "GAL", "W", true);
        insertar("ZZ-5", "Regular", "COMBUSTIBLE", "GAL", "V", true);
        jdbc.queryForObject("SELECT enlazar_combustibles()", Integer.class);
        assertThat(clave("ZZ-4")).isEqualTo("GASOHOL_REGULAR");
        assertThat(clave("ZZ-3")).isNull();
        assertThat(clave("ZZ-5")).isNull();
    }

    @Test
    void no_reenlaza_una_clave_ya_tomada() {
        jdbc.update("UPDATE producto SET combustible_clave = NULL");
        insertar("ZZ-6", "GLP", "COMBUSTIBLE", "GAL", "Q", true);
        jdbc.queryForObject("SELECT enlazar_combustibles()", Integer.class);
        insertar("ZZ-7", "GLP vehicular", "COMBUSTIBLE", "GAL", "W", true);
        jdbc.queryForObject("SELECT enlazar_combustibles()", Integer.class);
        assertThat(clave("ZZ-6")).isEqualTo("GLP");
        assertThat(clave("ZZ-7")).isNull();
    }

    @Test
    void la_tienda_no_se_enlaza() {
        jdbc.update("UPDATE producto SET combustible_clave = NULL");
        insertar("ZZ-8", "Premium", "TIENDA", "UND", null, true);
        jdbc.queryForObject("SELECT enlazar_combustibles()", Integer.class);
        assertThat(clave("ZZ-8")).isNull();
    }

    @Test
    void la_vista_de_analitica_expone_la_clave() {
        jdbc.queryForList("SELECT combustible_clave FROM analitica.producto");
    }
}
