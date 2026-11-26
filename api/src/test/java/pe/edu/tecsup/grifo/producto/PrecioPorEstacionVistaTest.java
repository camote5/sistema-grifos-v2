package pe.edu.tecsup.grifo.producto;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.prueba.Escenario;

/** I6: el administrador y el dueño ven el precio de cada estación (solo lectura) y el historial ya no mezcla estaciones. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class PrecioPorEstacionVistaTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwordEncoder;

    Escenario e;
    String admin;

    @BeforeEach
    void preparar() throws Exception {
        e = Escenario.preparar(jdbc, passwordEncoder);
        admin = "Bearer " + Escenario.entrar(mvc, "v.admin");
    }

    private void precioDeEstacion(short estacion, String precio, String desde, String hasta) {
        jdbc.update("INSERT INTO precio_producto (producto_id, estacion_id, precio, vigente_desde, vigente_hasta,"
                + " registrado_por, version_precios) VALUES (?, ?, ?, now() - ?::interval, "
                + (hasta == null ? "NULL" : "now() - ?::interval") + ", ?, 7)",
                hasta == null ? new Object[] {e.producto, estacion, new BigDecimal(precio), desde, e.admin}
                        : new Object[] {e.producto, estacion, new BigDecimal(precio), desde, hasta, e.admin});
    }

    @Test
    void cada_estacion_muestra_su_precio_o_el_de_la_empresa_con_su_origen() throws Exception {
        precioDeEstacion(e.estacion, "21.50", "1 hour", null);
        mvc.perform(get("/api/v1/productos/" + e.producto + "/precios-por-estacion").header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.estacionCodigo=='" + e.estacionCodigo + "')].precio").value(21.50))
                .andExpect(jsonPath("$[?(@.estacionCodigo=='" + e.estacionCodigo + "')].origen").value("ESTACION"))
                .andExpect(jsonPath("$[?(@.estacionCodigo=='" + e.estacionCodigo + "')].estacionId").value((int) e.estacion))
                .andExpect(jsonPath("$[?(@.estacionCodigo=='" + e.estacionCodigo + "')].estacionNombre")
                        .value("Estación de prueba"))
                // E01 (la sembrada) no tiene precio propio: cae al de toda la empresa (16.50)
                .andExpect(jsonPath("$[?(@.estacionCodigo=='E01')].precio").value(16.50))
                .andExpect(jsonPath("$[?(@.estacionCodigo=='E01')].origen").value("EMPRESA"));
    }

    @Test
    void solo_el_administrador_y_el_dueno_lo_ven() throws Exception {
        String operador = "Bearer " + Escenario.entrar(mvc, "v.operador");
        mvc.perform(get("/api/v1/productos/" + e.producto + "/precios-por-estacion").header("Authorization", operador))
                .andExpect(status().isForbidden());
        String dueno = "Bearer " + Escenario.entrar(mvc, "v.dueno");
        mvc.perform(get("/api/v1/productos/" + e.producto + "/precios-por-estacion").header("Authorization", dueno))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/productos/999999/precios-por-estacion").header("Authorization", admin))
                .andExpect(status().isNotFound());
    }

    @Test
    void el_historial_sin_estacion_es_solo_el_de_la_empresa_y_con_estacion_es_el_de_ella() throws Exception {
        precioDeEstacion(e.estacion, "20.00", "3 hours", "1 hour");
        precioDeEstacion(e.estacion, "21.50", "1 hour", null);
        mvc.perform(get("/api/v1/productos/" + e.producto + "/precios").header("Authorization", admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].precio").value(16.50));
        mvc.perform(get("/api/v1/productos/" + e.producto + "/precios").param("estacionId", String.valueOf(e.estacion))
                .header("Authorization", admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].precio").value(21.50)).andExpect(jsonPath("$[0].vigente").value(true))
                .andExpect(jsonPath("$[1].precio").value(20.00));
        mvc.perform(get("/api/v1/productos/" + e.producto + "/precios").param("estacionId", "32000")
                .header("Authorization", admin)).andExpect(status().isNotFound());
    }
}
