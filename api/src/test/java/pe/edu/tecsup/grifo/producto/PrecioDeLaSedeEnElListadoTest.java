package pe.edu.tecsup.grifo.producto;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.prueba.Escenario;

/**
 * En modo celda el panel muestra el precio que la sede cobra: el suyo (el que publica ms-precios) y, solo si no lo
 * tiene, el de toda la empresa. El escenario trae 16.50 para toda la empresa.
 */
@SpringBootTest(properties = {"grifo.sede.codigo=E01", "grifo.sede.serie=1"})
@AutoConfigureMockMvc
@Transactional
class PrecioDeLaSedeEnElListadoTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;

    private Escenario e;
    private String admin;

    @BeforeEach
    void preparar() throws Exception {
        e = Escenario.preparar(jdbc, passwordEncoder);
        admin = Escenario.entrar(mvc, "v.admin");
    }

    private void precioDeLaSede(String precio) {
        jdbc.update("INSERT INTO estacion (codigo, nombre, direccion, codigo_sunat) VALUES ('E01', 'Sede', 'Av. 1', '0001')"
                + " ON CONFLICT (codigo) DO NOTHING");
        jdbc.update("INSERT INTO precio_producto (producto_id, estacion_id, precio, vigente_desde, registrado_por)"
                + " VALUES (?, (SELECT id FROM estacion WHERE codigo = 'E01'), ?, now() - interval '1 hour', ?)",
                e.producto, new BigDecimal(precio), e.admin);
    }

    @Test
    void el_listado_muestra_el_precio_de_la_sede_y_no_el_de_la_empresa() throws Exception {
        precioDeLaSede("17.33");

        mvc.perform(get("/api/v1/productos").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == " + e.producto + ")].precioVigente").value(17.33));
    }

    @Test
    void el_detalle_muestra_el_precio_de_la_sede() throws Exception {
        precioDeLaSede("17.33");

        mvc.perform(get("/api/v1/productos/" + e.producto).header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.precioVigente").value(17.33));
    }

    @Test
    void el_historial_sin_estacion_es_el_de_la_sede() throws Exception {
        precioDeLaSede("17.33");

        mvc.perform(get("/api/v1/productos/" + e.producto + "/precios").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].precio").value(17.33));
    }

    @Test
    void sin_precio_propio_la_sede_muestra_el_de_la_empresa() throws Exception {
        mvc.perform(get("/api/v1/productos/" + e.producto).header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.precioVigente").value(16.50));
    }

    @Test
    void el_historial_de_la_sede_no_mezcla_el_de_la_empresa() throws Exception {
        precioDeLaSede("17.33");

        mvc.perform(get("/api/v1/productos/" + e.producto + "/precios").header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.length()").value(1));
    }

    /** Si no, el panel diría «nuevo precio» y la sede seguiría cobrando el suyo. */
    @Test
    void con_precio_propio_la_sede_no_admite_el_cambio_manual() throws Exception {
        precioDeLaSede("17.33");

        mvc.perform(put("/api/v1/productos/" + e.producto + "/precio").header("Authorization", "Bearer " + Escenario.entrar(mvc, "v.dueno"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"precio\":19.40}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Esta sede cobra el precio que publica el centro: no se cambia aquí"));
        mvc.perform(get("/api/v1/productos/" + e.producto).header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.precioVigente").value(17.33));
    }

    @Test
    void sin_precio_propio_la_sede_si_admite_el_cambio_manual() throws Exception {
        mvc.perform(put("/api/v1/productos/" + e.producto + "/precio").header("Authorization", "Bearer " + Escenario.entrar(mvc, "v.dueno"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"precio\":19.40}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.precioVigente").value(19.40));
    }
}
