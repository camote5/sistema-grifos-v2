package pe.edu.tecsup.grifo.producto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.prueba.Escenario;
import pe.edu.tecsup.grifo.prueba.VentaJson;

/**
 * Precio por estación (V29): la venta, la cotización y el panel de la terminal cobran el precio de la estación de su
 * terminal; sin precio de estación, el de toda la empresa. El escenario trae 16.50 para toda la empresa.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class PrecioPorEstacionTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private PrecioProductoRepository precios;

    private Escenario e;
    private String operador;

    @BeforeEach
    void preparar() throws Exception {
        e = Escenario.preparar(jdbc, passwordEncoder);
        operador = Escenario.entrar(mvc, "v.operador");
    }

    private void precioDeEstacion(short estacion, String precio) {
        jdbc.update("INSERT INTO precio_producto (producto_id, estacion_id, precio, vigente_desde, registrado_por)"
                + " VALUES (?, ?, ?, now() - interval '1 hour', ?)", e.producto, estacion, new BigDecimal(precio),
                e.admin);
    }

    private short otraEstacion() {
        return jdbc.queryForObject("SELECT id FROM estacion WHERE id <> ? ORDER BY id LIMIT 1", Short.class,
                e.estacion);
    }

    private ResultActions cotizar() throws Exception {
        return mvc.perform(post("/api/v1/ventas/cotizacion").header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"items\":[{\"mangueraId\":" + e.manguera + ",\"galones\":\"10.000\"}]}"));
    }

    private ResultActions vender(String total) throws Exception {
        mvc.perform(post("/api/v1/cajas").header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON).content("{\"montoInicial\":200}"));
        return mvc.perform(post("/api/v1/ventas").header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON)
                .content(VentaJson.boleta().galones(e.manguera, "10.000").pago("EFECTIVO", total).json()));
    }

    @Test
    void unaVentaUsaElPrecioDeLaEstacionDeSuTerminal() throws Exception {
        precioDeEstacion(e.estacion, "21.50");
        precioDeEstacion(otraEstacion(), "99.00");   // el de otra estación no cuenta
        vender("215.00").andExpect(status().isCreated())
                .andExpect(jsonPath("$.items[0].precioUnitario").value(21.50))
                .andExpect(jsonPath("$.total").value(215.00));
    }

    @Test
    void sinPrecioDeEstacionUsaElDeLaEmpresa() throws Exception {
        precioDeEstacion(otraEstacion(), "99.00");
        vender("165.00").andExpect(status().isCreated())
                .andExpect(jsonPath("$.items[0].precioUnitario").value(16.50));
    }

    @Test
    void laCotizacionYLaVentaCoinciden() throws Exception {
        precioDeEstacion(e.estacion, "21.50");
        cotizar().andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].precio").value(21.50))
                .andExpect(jsonPath("$.total").value(215.00));
        vender("215.00").andExpect(jsonPath("$.total").value(215.00));
    }

    @Test
    void laTerminalVeLosPreciosDeSuEstacion() throws Exception {
        precioDeEstacion(e.estacion, "21.50");
        mvc.perform(get("/api/v1/terminales/actual").header("Authorization", "Bearer " + operador))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.combustibles[0].precio").value(21.50))
                .andExpect(jsonPath("$.surtidores[0].mangueras[0].precio").value(21.50));
    }

    @Test
    void puedeHaberUnVigentePorEstacionYUnoDeEmpresa() {
        precioDeEstacion(e.estacion, "21.50");
        precioDeEstacion(otraEstacion(), "22.50");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM precio_producto WHERE producto_id = ?"
                + " AND vigente_hasta IS NULL", Integer.class, e.producto)).isEqualTo(3);
        // pero no dos de la misma estación ni dos de la empresa
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> precioDeEstacion(e.estacion, "23.50"))
                .isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
    }

    @Test
    void noPuedeHaberDosVigentesDeLaEmpresa() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO precio_producto (producto_id, precio, vigente_desde, registrado_por) VALUES (?, 17, now(), ?)",
                e.producto, e.admin)).isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
    }

    @Test
    void elRepositorioElijeLaEstacionYSiNoLaEmpresa() {
        precioDeEstacion(e.estacion, "21.50");
        var ahora = java.time.OffsetDateTime.now();
        assertThat(precios.buscarVigenteEn(e.producto, e.estacion, ahora)).get()
                .extracting(PrecioProducto::getPrecio).isEqualTo(new BigDecimal("21.50"));
        assertThat(precios.buscarVigenteEn(e.producto, otraEstacion(), ahora)).get()
                .extracting(PrecioProducto::getPrecio).isEqualTo(new BigDecimal("16.50"));
        assertThat(precios.vigentesDeEstacion(java.util.List.of(e.producto), e.estacion))
                .extracting(PrecioProducto::getPrecio).containsExactly(new BigDecimal("21.50"));
        assertThat(precios.vigentesDeEstacion(java.util.List.of(e.producto), otraEstacion()))
                .extracting(PrecioProducto::getPrecio).containsExactly(new BigDecimal("16.50"));
    }
}
