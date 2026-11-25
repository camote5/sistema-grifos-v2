package pe.edu.tecsup.grifo.venta;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.prueba.Escenario;

/**
 * Cotización de una venta (v2, docs/v2/backend.md 4.3): la terminal pregunta cuánto costaría y no calcula dinero.
 * Mismas reglas que la venta y no guarda nada. Precio de prueba: 16.50 por galón.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class CotizacionTest {

    private static final String BASE = "/api/v1/ventas/cotizacion";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;

    private Escenario e;
    private String operador;

    @BeforeEach
    void preparar() throws Exception {
        e = Escenario.preparar(jdbc, passwordEncoder);
        operador = Escenario.entrar(mvc, "v.operador");
    }

    @Test
    void porImporteCalculaLosGalonesConTresDecimales() throws Exception {
        cotizar("{\"items\":[{\"mangueraId\":" + e.manguera + ",\"importe\":\"100.00\"}]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(100.00))
                .andExpect(jsonPath("$.items[0].galones").value(6.061))
                .andExpect(jsonPath("$.items[0].importe").value(100.00))
                .andExpect(jsonPath("$.items[0].precio").value(16.50))
                .andExpect(jsonPath("$.items[0].mangueraId").value(e.manguera))
                .andExpect(jsonPath("$.items[0].productoId").value(e.producto))
                .andExpect(jsonPath("$.items[0].producto").isNotEmpty())
                .andExpect(jsonPath("$.items[0].unidad").isNotEmpty());
    }

    @Test
    void porGalonesCalculaElImporteConDosDecimales() throws Exception {
        cotizar("{\"items\":[{\"mangueraId\":" + e.manguera + ",\"galones\":\"5.000\"}]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(82.50))
                .andExpect(jsonPath("$.items[0].galones").value(5.000))
                .andExpect(jsonPath("$.items[0].importe").value(82.50));
    }

    @Test
    void conGalonesEImporteOConNingunoRespondeConElMensajeDeLaVenta() throws Exception {
        String mensaje = "En cada despacho indica los galones o el importe, no ambos";
        cotizar("{\"items\":[{\"mangueraId\":" + e.manguera + ",\"galones\":\"1\",\"importe\":\"10\"}]}")
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.detail").value(mensaje));
        cotizar("{\"items\":[{\"mangueraId\":" + e.manguera + "}]}")
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.detail").value(mensaje));
    }

    @Test
    void unaMangueraDeOtraIslaDaElMismoErrorQueAlVender() throws Exception {
        cotizar("{\"items\":[{\"mangueraId\":" + e.mangueraOtraIsla + ",\"importe\":\"10\"}]}")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(
                        org.hamcrest.Matchers.containsString("esta terminal atiende la isla")));
    }

    @Test
    void noGuardaNadaNiDescuentaStock() throws Exception {
        long despachos = contar("SELECT count(*) FROM despacho");
        long ventas = contar("SELECT count(*) FROM venta");
        long cajas = contar("SELECT count(*) FROM turno_caja");
        cotizar("{\"items\":[{\"mangueraId\":" + e.manguera + ",\"galones\":\"10\"}]}").andExpect(status().isOk());
        assertThat(contar("SELECT count(*) FROM despacho")).isEqualTo(despachos);
        assertThat(contar("SELECT count(*) FROM venta")).isEqualTo(ventas);
        assertThat(contar("SELECT count(*) FROM turno_caja")).isEqualTo(cajas);
        mvc.perform(get("/api/v1/tanques/" + e.tanque + "/stock").header("Authorization", "Bearer " + operador))
                .andExpect(jsonPath("$.despachadoGal").value(0));
    }

    private ResultActions cotizar(String cuerpo) throws Exception {
        return mvc.perform(post(BASE).header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo));
    }

    private long contar(String sql) {
        return jdbc.queryForObject(sql, Long.class);
    }
}
