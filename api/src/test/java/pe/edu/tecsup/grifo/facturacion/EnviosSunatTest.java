package pe.edu.tecsup.grifo.facturacion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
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
import pe.edu.tecsup.grifo.prueba.Escenario;
import pe.edu.tecsup.grifo.prueba.VentaJson;

/**
 * Descargas del XML y del CDR, resumen de envíos a SUNAT y búsqueda por número
 * (docs/superpowers/specs/2026-11-03-emisor-see-sunat-design.md 6.6 y 6.8). Solo ADMIN y DUENO.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class EnviosSunatTest {

    private static final String BASE = "/api/v1/comprobantes";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private PseSimulado pse;
    @Autowired
    private EmisorComprobantes emisor;

    private Escenario e;
    private String operador;
    private String admin;
    private String dueno;

    @BeforeEach
    void preparar() throws Exception {
        pse.reiniciar();
        e = Escenario.preparar(jdbc, passwordEncoder);
        operador = Escenario.entrar(mvc, "v.operador");
        admin = Escenario.entrar(mvc, "v.admin");
        dueno = Escenario.entrar(mvc, "v.dueno");
        mvc.perform(post("/api/v1/cajas").header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON).content("{\"montoInicial\":100}"));
    }

    @AfterEach
    void reiniciarPse() {
        pse.reiniciar();
    }

    private long vender() throws Exception {
        String venta = mvc.perform(post("/api/v1/ventas").header("Authorization", "Bearer " + operador)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VentaJson.boleta().galones(e.manguera, "2").pago("EFECTIVO", "33.00").json()))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(venta, "$.comprobante.id")).longValue();
    }

    private String numeroDe(long id) {
        return jdbc.queryForObject("SELECT serie || '-' || numero FROM comprobante WHERE id = ?", String.class, id);
    }

    @Test
    void adminDescargaXmlYCdr() throws Exception {
        long id = vender();
        jdbc.update("INSERT INTO comprobante_archivo (comprobante_id, nombre, xml, firmado_en, cdr, cdr_en) "
                + "VALUES (?, '20131312955-03-B001-4', ?, now(), ?, now())", id,
                "<Invoice/>".getBytes(StandardCharsets.UTF_8), new byte[] {80, 75, 3, 4});

        byte[] xml = mvc.perform(get(BASE + "/" + id + "/xml").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"20131312955-03-B001-4.xml\""))
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(xml).isEqualTo("<Invoice/>".getBytes(StandardCharsets.UTF_8));
        mvc.perform(get(BASE + "/" + id + "/cdr").header("Authorization", "Bearer " + dueno))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition",
                        "attachment; filename=\"R-20131312955-03-B001-4.zip\""));

        long sinArchivo = vender();
        mvc.perform(get(BASE + "/" + sinArchivo + "/xml").header("Authorization", "Bearer " + admin))
                .andExpect(status().isNotFound());
    }

    @Test
    void operadorNoDescarga() throws Exception {
        long id = vender();
        for (String ruta : new String[] {"/" + id + "/xml", "/" + id + "/cdr", "/envios"}) {
            mvc.perform(get(BASE + ruta).header("Authorization", "Bearer " + operador))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void envioResumeColaDudaYPlazos() throws Exception {
        long factura = vender();
        long boleta = vender();
        long rechazada = vender();
        long enDuda = vender();
        long vencida = vender();
        long rechazadaAntigua = vender();
        // Emitida al mediodía de hace 3 días (hora de Lima): su plazo vence a la medianoche de hoy.
        String haceTresDias = "(date_trunc('day', now() AT TIME ZONE 'America/Lima') - interval '3 days' "
                + "+ interval '12 hours') AT TIME ZONE 'America/Lima'";
        jdbc.update("UPDATE comprobante SET tipo = '01', cliente_tipo_doc = '6', cliente_num_doc = '20601234565', "
                + "cliente_nombre = 'Transportes Andinos', estado = 'PENDIENTE', "
                + "fecha_emision = " + haceTresDias + " WHERE id = ?", factura);
        jdbc.update("UPDATE comprobante SET estado = 'PENDIENTE', fecha_emision = now() - interval '10 days' "
                + "WHERE id = ?", vencida);
        jdbc.update("UPDATE comprobante SET estado = 'RECHAZADO', codigo_respuesta = '2335', "
                + "fecha_emision = now() - interval '20 days' WHERE id = ?", rechazadaAntigua);
        jdbc.update("UPDATE comprobante SET estado = 'PENDIENTE' WHERE id = ?", boleta);
        jdbc.update("UPDATE comprobante SET estado = 'RECHAZADO', codigo_respuesta = '2017', "
                + "mensaje_respuesta = 'El numero de RUC del receptor no es valido', "
                + "fecha_emision = now() - interval '1 day' WHERE id = ?", rechazada);
        jdbc.update("UPDATE comprobante SET estado = 'ENVIADO', en_duda_desde = now() WHERE id = ?", enDuda);

        mvc.perform(get(BASE + "/envios?estacionId=" + e.estacion).header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enCola").value(4))
                .andExpect(jsonPath("$.enDuda").value(1))
                .andExpect(jsonPath("$.sinFirmar").value(0))
                .andExpect(jsonPath("$.faltaCertificado").value(false))
                .andExpect(jsonPath("$.vencenPronto.length()").value(1))
                .andExpect(jsonPath("$.vencenPronto[0].id").value(factura))
                .andExpect(jsonPath("$.vencidos.length()").value(1))
                .andExpect(jsonPath("$.vencidos[0].id").value(vencida))
                .andExpect(jsonPath("$.rechazadosSinResolver").value(2))
                .andExpect(jsonPath("$.faltanDatosEmpresa").value(false))
                .andExpect(jsonPath("$.rechazadosRecientes.length()").value(1))
                .andExpect(jsonPath("$.rechazadosRecientes[0].codigo").value("2017"))
                .andExpect(jsonPath("$.rechazadosRecientes[0].mensaje")
                        .value("El numero de RUC del receptor no es valido"));
    }

    private String causaEspera(long id) {
        return jdbc.queryForObject("SELECT causa_espera FROM comprobante WHERE id = ?", String.class, id);
    }

    @Test
    void sinConexionGuardaLaCausaYLaEntregaYAceptarLaLimpia() throws Exception {
        pse.cambiarModo(PseSimulado.Modo.SIN_CONEXION);
        long id = vender();
        assertThat(causaEspera(id)).isEqualTo("SIN_RESPUESTA");
        mvc.perform(get(BASE + "/envios?estacionId=" + e.estacion).header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.causas.length()").value(1))
                .andExpect(jsonPath("$.causas[0].causa").value("SIN_RESPUESTA"))
                .andExpect(jsonPath("$.causas[0].cantidad").value(1))
                .andExpect(jsonPath("$.causas[0].mensaje").value("Sin conexión con el PSE (simulado)"))
                .andExpect(jsonPath("$.causas[0].ejemplo").value(
                        jdbc.queryForObject("SELECT serie || '-' || lpad(numero::text, 8, '0') FROM comprobante "
                                + "WHERE id = ?", String.class, id)));

        pse.cambiarModo(PseSimulado.Modo.ACEPTAR);
        mvc.perform(post(BASE + "/" + id + "/reintentar").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk());
        emisor.intentar(id);
        assertThat(causaEspera(id)).isNull();
        mvc.perform(get(BASE + "/envios?estacionId=" + e.estacion).header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.causas.length()").value(0));
    }

    @Test
    void sinDatosDeLaEmpresaLaCausaEsFaltanDatosEmpresa() throws Exception {
        jdbc.update("DELETE FROM empresa");
        long id = vender();
        assertThat(causaEspera(id)).isEqualTo("FALTAN_DATOS_EMPRESA");
        mvc.perform(get(BASE + "/envios?estacionId=" + e.estacion).header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.causas[0].causa").value("FALTAN_DATOS_EMPRESA"));
    }

    @Test
    void enColaSinIntentarSaleComoSinIntentarYSeOrdenaPorCantidad() throws Exception {
        long a = vender();
        long b = vender();
        pse.cambiarModo(PseSimulado.Modo.SIN_CONEXION);
        long c = vender();
        jdbc.update("UPDATE comprobante SET estado = 'PENDIENTE', intentos = 0, causa_espera = NULL "
                + "WHERE id IN (?, ?)", a, b);
        mvc.perform(get(BASE + "/envios?estacionId=" + e.estacion).header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.enCola").value(3))
                .andExpect(jsonPath("$.causas.length()").value(2))
                .andExpect(jsonPath("$.causas[0].causa").value("SIN_INTENTAR"))
                .andExpect(jsonPath("$.causas[0].cantidad").value(2))
                .andExpect(jsonPath("$.causas[0].mensaje").isNotEmpty())
                .andExpect(jsonPath("$.causas[1].causa").value("SIN_RESPUESTA"))
                .andExpect(jsonPath("$.causas[1].cantidad").value(1));
        assertThat(causaEspera(c)).isEqualTo("SIN_RESPUESTA");
    }

    @Test
    void buscaPorNumero() throws Exception {
        long id = vender();
        String numero = numeroDe(id);
        String serie = numero.substring(0, 4);
        int correlativo = Integer.parseInt(numero.substring(5));
        for (String buscado : new String[] {numero, serie + "-" + String.format("%08d", correlativo)}) {
            mvc.perform(get(BASE + "?numero=" + buscado).header("Authorization", "Bearer " + admin))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(1))
                    .andExpect(jsonPath("$[0].id").value(id));
        }
        mvc.perform(get(BASE + "?numero=" + serie + "-99999999").header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.length()").value(0));
    }
}
