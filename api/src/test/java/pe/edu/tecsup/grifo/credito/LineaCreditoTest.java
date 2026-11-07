package pe.edu.tecsup.grifo.credito;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.LocalDate;
import org.hamcrest.Matchers;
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

/** Estado de la línea con historial, corte del día 1 (al terminar ese día) y alerta del monitoreo. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class LineaCreditoTest {

    private static final LocalDate OCTUBRE = LocalDate.of(2026, 10, 1);
    private static final LocalDate NOVIEMBRE = LocalDate.of(2026, 11, 1);

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private LineaCreditoService lineas;
    @PersistenceContext
    private EntityManager em;

    private Escenario e;
    private String admin;
    private int cliente;

    @BeforeEach
    void preparar() throws Exception {
        e = Escenario.preparar(jdbc, passwordEncoder);
        admin = Escenario.entrar(mvc, "v.admin");
        cliente = jdbc.queryForObject("INSERT INTO cliente (ruc, razon_social, limite_credito) VALUES "
                + "('20601234565', 'Taxis de Prueba S.A.C.', 1000) RETURNING id", Integer.class);
    }

    private void sincronizar() {
        em.flush();
        em.clear();
    }

    private void movimiento(LocalDate periodo, String tipo, String monto) {
        jdbc.update("INSERT INTO movimiento_credito (cliente_id, periodo, tipo, monto, fecha) VALUES (?, ?, ?, ?, now())",
                cliente, periodo, tipo, new java.math.BigDecimal(monto));
    }

    private String estado() {
        sincronizar();
        return jdbc.queryForObject("SELECT estado_linea FROM cliente WHERE id = ?", String.class, cliente);
    }

    private int corte(LocalDate hoy) {
        int suspendidas = lineas.ejecutarCorte(hoy);
        sincronizar();
        return suspendidas;
    }

    private ResultActions cambiar(String json) throws Exception {
        ResultActions r = mvc.perform(post("/api/v1/clientes/" + cliente + "/linea")
                .header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON).content(json));
        sincronizar();
        return r;
    }

    @Test
    void elCorteSuspendeAQuienNoPago() {
        movimiento(OCTUBRE, "CONSUMO", "300.00");
        assertThat(corte(LocalDate.of(2026, 11, 2))).isEqualTo(1);
        assertThat(estado()).isEqualTo("SUSPENDIDA");
        assertThat(jdbc.queryForObject("SELECT estado_motivo FROM cliente WHERE id = ?", String.class, cliente))
                .isEqualTo("Falta de pago del período 10/2026");
    }

    @Test
    void elCorteNoTocaAQuienPago() {
        movimiento(OCTUBRE, "CONSUMO", "300.00");
        movimiento(OCTUBRE, "PAGO", "300.00");
        corte(LocalDate.of(2026, 11, 2));
        assertThat(estado()).isEqualTo("ACTIVA");
    }

    @Test
    void elCorteDelDiaUnoNoCorre() {
        movimiento(OCTUBRE, "CONSUMO", "300.00");
        assertThat(corte(LocalDate.of(2026, 11, 1))).isZero();
        assertThat(estado()).isEqualTo("ACTIVA");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM corte_credito WHERE mes = ?", Long.class, NOVIEMBRE))
                .isZero();
    }

    @Test
    void elCorteEsIdempotente() {
        movimiento(OCTUBRE, "CONSUMO", "300.00");
        corte(LocalDate.of(2026, 11, 2));
        assertThat(corte(LocalDate.of(2026, 11, 2))).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM historial_linea_credito WHERE cliente_id = ?", Long.class,
                cliente)).isEqualTo(1);
    }

    @Test
    void reactivacionManualSobreviveAlReinicio() throws Exception {
        movimiento(OCTUBRE, "CONSUMO", "300.00");
        corte(LocalDate.of(2026, 11, 2));
        cambiar("{\"estado\":\"ACTIVA\",\"motivo\":\"Pagará el viernes\"}").andExpect(status().isOk());
        corte(LocalDate.of(2026, 11, 3));
        assertThat(estado()).isEqualTo("ACTIVA");
        corte(LocalDate.of(2026, 12, 2));
        assertThat(estado()).isEqualTo("SUSPENDIDA");
    }

    @Test
    void primerCorteTrasElDespliegue() {
        movimiento(NOVIEMBRE, "SALDO_INICIAL", "500.00");
        assertThat(corte(LocalDate.of(2026, 11, 6))).isZero();
        assertThat(estado()).isEqualTo("ACTIVA");
    }

    @Test
    void adminDeshabilitaConMotivoYQuedaEnElHistorial() throws Exception {
        cambiar("{\"estado\":\"DESHABILITADA\",\"motivo\":\"Contrato terminado\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("DESHABILITADA"));
        mvc.perform(get("/api/v1/clientes/" + cliente + "/linea").header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.motivo").value("Contrato terminado"))
                .andExpect(jsonPath("$.porSistema").value(false))
                .andExpect(jsonPath("$.historial[0].estadoNuevo").value("DESHABILITADA"))
                .andExpect(jsonPath("$.historial[0].motivo").value("Contrato terminado"));
    }

    @Test
    void cambiarElLimiteQuedaEnElHistorial() throws Exception {
        cambiar("{\"limite\":2000,\"motivo\":\"Nueva flota\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.limite").value(2000))
                .andExpect(jsonPath("$.historial[0].limiteAnterior").value(1000))
                .andExpect(jsonPath("$.historial[0].limiteNuevo").value(2000));
    }

    @Test
    void sinMotivoEs400() throws Exception {
        cambiar("{\"estado\":\"SUSPENDIDA\"}").andExpect(status().isBadRequest());
    }

    @Test
    void elOperadorNoCambiaLaLinea() throws Exception {
        String operador = Escenario.entrar(mvc, "v.operador");
        mvc.perform(get("/api/v1/clientes/" + cliente + "/linea").header("Authorization", "Bearer " + operador))
                .andExpect(status().isForbidden());
    }

    @Test
    void monitoreoAvisaLasSuspendidasPorFaltaDePago() throws Exception {
        jdbc.update("UPDATE cliente SET estado_linea = 'SUSPENDIDA', estado_por_sistema = true WHERE id = ?", cliente);
        String dueno = Escenario.entrar(mvc, "v.dueno");
        mvc.perform(get("/api/v1/monitoreo/estaciones/" + e.estacion).header("Authorization", "Bearer " + dueno))
                .andExpect(jsonPath("$.alertas",
                        Matchers.hasItem(Matchers.matchesPattern("\\d+ línea\\(s\\) de crédito suspendida\\(s\\) por falta de pago"))));
    }

    @Test
    void cambiarElLimiteDesdeLaFichaQuedaEnElHistorial() throws Exception {
        mvc.perform(put("/api/v1/clientes/" + cliente).header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"razonSocial\":\"Taxis de Prueba S.A.C.\",\"limiteCredito\":2000,\"activo\":true}"))
                .andExpect(status().isOk());
        sincronizar();
        assertThat(jdbc.queryForMap("SELECT limite_anterior, limite_nuevo, motivo, por IS NOT NULL AS con_autor "
                + "FROM historial_linea_credito WHERE cliente_id = ?", cliente))
                .containsEntry("limite_anterior", new java.math.BigDecimal("1000.00"))
                .containsEntry("limite_nuevo", new java.math.BigDecimal("2000.00"))
                .containsEntry("motivo", "Cambio desde la ficha del cliente")
                .containsEntry("con_autor", true);
    }
}
