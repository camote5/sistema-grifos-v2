package pe.edu.tecsup.grifo.monitoreo;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.AfterEach;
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
import pe.edu.tecsup.grifo.facturacion.PseSimulado;
import pe.edu.tecsup.grifo.prueba.Escenario;
import pe.edu.tecsup.grifo.prueba.Playa;
import pe.edu.tecsup.grifo.prueba.VentaJson;

/**
 * Pruebas del monitoreo en vivo (v2, docs/v2/backend.md 4.8). Criterios: el dueño ve por estación
 * las ventas de hoy, quién tiene caja abierta y en qué terminal está ahora, los tanques y la cola
 * de SUNAT, con alertas listas para mostrar. El operador no accede.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class MonitoreoControllerTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private PseSimulado pse;

    private Escenario e;
    private String operador;
    private String dueno;

    @BeforeEach
    void preparar() throws Exception {
        pse.reiniciar();
        e = Escenario.preparar(jdbc, passwordEncoder);
        operador = Escenario.entrar(mvc, "v.operador");
        dueno = Escenario.entrar(mvc, "v.dueno");
        mvc.perform(post("/api/v1/cajas").header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON).content("{\"montoInicial\":50}"));
        mvc.perform(post("/api/v1/ventas").header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON)
                .content(VentaJson.boleta().galones(e.manguera, "10").pago("EFECTIVO", "165.00").json()));
        pse.cambiarModo(PseSimulado.Modo.SIN_CONEXION);
        mvc.perform(post("/api/v1/ventas").header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON)
                .content(VentaJson.boleta().galones(e.manguera, "2").pago("EFECTIVO", "33.00").json()));
    }

    @AfterEach
    void reiniciarPse() {
        pse.reiniciar();
    }

    @Test
    void elDuenoVeLaEstacionEnVivo() throws Exception {
        mvc.perform(get("/api/v1/monitoreo/estaciones/" + e.estacion).header("Authorization", "Bearer " + dueno))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.codigo").value(e.estacionCodigo))
                .andExpect(jsonPath("$.hoy.ventas").value(2))
                .andExpect(jsonPath("$.hoy.total").value(198.00))
                .andExpect(jsonPath("$.hoy.galones").value(12.000))
                .andExpect(jsonPath("$.hoy.ultimaVenta").isNotEmpty())
                .andExpect(jsonPath("$.cajasAbiertas[?(@.operador == 'v.operador')].terminalActual").value("V-T1"))
                .andExpect(jsonPath("$.cajasAbiertas[?(@.operador == 'v.operador')].efectivoEsperado").value(248.00))
                .andExpect(jsonPath("$.terminales[?(@.codigo == 'V-T1')].ocupante").value("v.operador"))
                .andExpect(jsonPath("$.tanques[?(@.tanque == 'V-TQ')].nivel").value("CRITICO"))
                .andExpect(jsonPath("$.comprobantes.enCola").value(1))
                .andExpect(jsonPath("$.alertas", Matchers.hasItem(
                        "Gasohol 90 (V-TQ) sin stock según el sistema: revisa si falta registrar una recepción")))
                .andExpect(jsonPath("$.hoy.porMedioDePago.EFECTIVO").value(198.00))
                .andExpect(jsonPath("$.hoy.ayerMismaHora").value(0))
                .andExpect(jsonPath("$.hoy.variacion").isEmpty())
                .andExpect(jsonPath("$.islas[?(@.codigo == 'V-I1')].total").value(198.00))
                .andExpect(jsonPath("$.islas[?(@.codigo == 'V-I1')].operadores[0]").value("Rosa Quispe"))
                .andExpect(jsonPath("$.islas[?(@.codigo == 'V-I1')].surtidoresOperativos").value(1))
                .andExpect(jsonPath("$.ultimasVentas.length()").value(2))
                .andExpect(jsonPath("$.ultimasVentas[0].operador").value("Rosa Quispe"))
                .andExpect(jsonPath("$.ultimasVentas[0].isla").value("V-I1"))
                .andExpect(jsonPath("$.ultimasVentas[0].medioPago").value("EFECTIVO"))
                .andExpect(jsonPath("$.ultimasVentas[0].unidad").value("GAL"))
                .andExpect(jsonPath("$.cajasAbiertas[0].operadorNombre").value("Rosa Quispe"));
    }

    @Test
    void conStockLaAlertaDelTanqueSigueDiciendoSuNivel() throws Exception {
        // 12 gal vendidos y 112 recibidos: stock 100 de 10 000, bajo el crítico (500) pero con stock
        mvc.perform(post("/api/v1/recepciones").header("Authorization", "Bearer " + Escenario.entrar(mvc, "v.admin"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"tanqueId\":" + e.tanque + ",\"guiaRemision\":\"G-1\",\"volumenGal\":112}"))
                .andExpect(status().isCreated());
        mvc.perform(get("/api/v1/monitoreo/estaciones/" + e.estacion).header("Authorization", "Bearer " + dueno))
                .andExpect(jsonPath("$.tanques[?(@.tanque == 'V-TQ')].nivel").value("CRITICO"))
                .andExpect(jsonPath("$.alertas", Matchers.hasItem("Gasohol 90 (V-TQ) al 1.0 %: nivel crítico")));
    }

    @Test
    void laVentaRecienteIndicaSuUnidadONullSiMezclaUnidades() throws Exception {
        int gnv = jdbc.queryForObject("INSERT INTO producto (codigo, nombre, tipo, unidad) "
                + "VALUES ('V-GNV', 'GNV', 'COMBUSTIBLE', 'M3') RETURNING id", Integer.class);
        jdbc.update("INSERT INTO precio_producto (producto_id, precio, vigente_desde, registrado_por) "
                + "VALUES (?, 2.00, now() - interval '1 day', ?)", gnv, e.admin);
        int tanque = jdbc.queryForObject("INSERT INTO tanque (estacion_id, codigo, producto_id, capacidad_gal, "
                + "nivel_minimo_gal, nivel_critico_gal) VALUES (?, 'V-TQ-GNV', ?, 3000, 600, 200) RETURNING id",
                Integer.class, e.estacion, gnv);
        int manguera = Playa.manguera(jdbc, jdbc.queryForObject("SELECT surtidor_id FROM manguera WHERE id = ?",
                Integer.class, e.manguera), tanque);
        mvc.perform(post("/api/v1/ventas").header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON)
                .content(VentaJson.boleta().galones(manguera, "5").pago("EFECTIVO", "10.00").json()));
        estacion().andExpect(jsonPath("$.ultimasVentas[0].unidad").value("M3"));

        long ventaId = jdbc.queryForObject("SELECT max(id) FROM venta", Long.class);
        int tienda = jdbc.queryForObject("INSERT INTO producto (codigo, nombre, tipo, unidad) "
                + "VALUES ('V-AGUA', 'Agua', 'TIENDA', 'UND') RETURNING id", Integer.class);
        jdbc.update("INSERT INTO venta_detalle (venta_id, producto_id, cantidad, precio_unitario, importe) "
                + "VALUES (?, ?, 1, 3.00, 3.00)", ventaId, tienda);
        estacion().andExpect(jsonPath("$.ultimasVentas[0].unidad").isEmpty());
    }

    @Test
    void elResumenEjecutivoConsolidaLasEstaciones() throws Exception {
        mvc.perform(get("/api/v1/monitoreo/resumen").header("Authorization", "Bearer " + dueno))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estaciones").isNumber())
                .andExpect(jsonPath("$.total").isNumber())
                .andExpect(jsonPath("$.detalle[?(@.codigo == '" + e.estacionCodigo + "')].hoy.total").value(198.00))
                .andExpect(jsonPath("$.porMedioDePago.EFECTIVO").isNumber());
    }

    @Test
    void alSalirElOperadorYaNoApareceEnUnaTerminal() throws Exception {
        mvc.perform(post("/api/v1/auth/salir").header("Authorization", "Bearer " + operador));
        mvc.perform(get("/api/v1/monitoreo/estaciones").header("Authorization", "Bearer " + dueno))
                .andExpect(jsonPath("$[?(@.codigo == '" + e.estacionCodigo + "')].cajasAbiertas[?(@.operador == 'v.operador')].terminalActual")
                        .value(Matchers.contains(Matchers.nullValue())));
    }

    @Test
    void elOperadorNoAccedeAlMonitoreo() throws Exception {
        mvc.perform(get("/api/v1/monitoreo/estaciones").header("Authorization", "Bearer " + operador))
                .andExpect(status().isForbidden());
    }

    // ---------- alertas de los envíos a SUNAT (docs/v2/backend.md 4.8) ----------

    private void comprobanteEnCola(String cambio) {
        jdbc.update("UPDATE comprobante SET " + cambio + " WHERE estado IN ('PENDIENTE', 'ENVIADO') AND serie_id IN "
                + "(SELECT id FROM serie_comprobante WHERE estacion_id = ?)", e.estacion);
    }

    private org.springframework.test.web.servlet.ResultActions estacion() throws Exception {
        return mvc.perform(get("/api/v1/monitoreo/estaciones/" + e.estacion).header("Authorization", "Bearer " + dueno));
    }

    @Test
    void laColaSoloAlertaDespuesDeUnaHora() throws Exception {
        comprobanteEnCola("fecha_emision = now() - interval '40 minutes'");
        estacion().andExpect(jsonPath("$.alertas", Matchers.not(Matchers.hasItem(Matchers.containsString("sin enviar")))));

        comprobanteEnCola("fecha_emision = now() - interval '61 minutes'");
        estacion().andExpect(jsonPath("$.alertas",
                Matchers.hasItem("1 comprobante(s) sin enviar a SUNAT desde hace más de 1 hora")));
    }

    @Test
    void alertaDePlazoYDeDuda() throws Exception {
        comprobanteEnCola("fecha_emision = now() - interval '8 days', estado = 'ENVIADO', en_duda_desde = now()");
        estacion()
                .andExpect(jsonPath("$.alertas",
                        Matchers.hasItem("1 comprobante(s) ya vencieron su plazo de envío a SUNAT")))
                .andExpect(jsonPath("$.alertas",
                        Matchers.hasItem("1 comprobante(s) en duda ante SUNAT: no se pudo confirmar si llegaron")))
                .andExpect(jsonPath("$.alertas", Matchers.not(Matchers.hasItem(Matchers.containsString("certificado")))));
    }
}
