package pe.edu.tecsup.grifo.credito;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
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
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.facturacion.PseSimulado;
import pe.edu.tecsup.grifo.prueba.Escenario;
import pe.edu.tecsup.grifo.prueba.VentaJson;

/** Los comprobantes de una empresa por día, semana o mes, para su auditoría: XML, CDR y un resumen CSV. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class DescargaCreditoTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private PseSimulado pse;
    @PersistenceContext
    private EntityManager em;

    private Escenario e;
    private String admin;
    private String operador;
    private int cliente;
    private int unidad;

    @BeforeEach
    void preparar() throws Exception {
        pse.reiniciar();
        e = Escenario.preparar(jdbc, passwordEncoder);
        admin = Escenario.entrar(mvc, "v.admin");
        operador = Escenario.entrar(mvc, "v.operador");
        mvc.perform(post("/api/v1/cajas").header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON).content("{\"montoInicial\":100}"));
        cliente = jdbc.queryForObject("INSERT INTO cliente (ruc, razon_social, limite_credito) VALUES "
                + "('20601234565', 'Taxis de Prueba S.A.C.', 1000) RETURNING id", Integer.class);
        unidad = jdbc.queryForObject("INSERT INTO unidad_cliente (cliente_id, placa) VALUES (?, 'ABC123') RETURNING id",
                Integer.class, cliente);
    }

    @AfterEach
    void reiniciarPse() {
        pse.reiniciar();
    }

    private long vender(String importe) throws Exception {
        String venta = mvc.perform(post("/api/v1/ventas").header("Authorization", "Bearer " + operador)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VentaJson.factura("20601234565", "Taxis de Prueba S.A.C.").importe(e.manguera, importe)
                                .pago("CREDITO", importe).aCreditoDe(cliente).unidad(unidad, 7000).json()))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        em.flush();
        em.clear();
        return ((Number) JsonPath.read(venta, "$.comprobante.id")).longValue();
    }

    private static Map<String, byte[]> entradas(byte[] zip) throws Exception {
        Map<String, byte[]> resultado = new LinkedHashMap<>();
        try (ZipInputStream entrada = new ZipInputStream(new ByteArrayInputStream(zip))) {
            for (ZipEntry e = entrada.getNextEntry(); e != null; e = entrada.getNextEntry()) {
                resultado.put(e.getName(), entrada.readAllBytes());
            }
        }
        return resultado;
    }

    @Test
    void elZipTraeLosXmlYElResumenDelRango() throws Exception {
        long conArchivo = vender("33.00");
        vender("16.50");
        long antigua = vender("10.00");
        jdbc.update("UPDATE venta SET fecha_hora = now() - interval '60 days' WHERE id = "
                + "(SELECT venta_id FROM comprobante WHERE id = ?)", antigua);
        jdbc.update("INSERT INTO comprobante_archivo (comprobante_id, nombre, xml, firmado_en) "
                + "VALUES (?, '20131312955-01-F001-1', ?, now())", conArchivo, "<Invoice/>".getBytes());
        LocalDate hoy = Fechas.ahora().atZoneSameInstant(Fechas.ZONA).toLocalDate();

        byte[] zip = mvc.perform(get("/api/v1/clientes/" + cliente + "/comprobantes/descarga?desde=" + hoy.minusDays(6)
                        + "&hasta=" + hoy).header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition",
                        "attachment; filename=\"20601234565-" + hoy.minusDays(6) + "-" + hoy + ".zip\""))
                .andReturn().getResponse().getContentAsByteArray();
        Map<String, byte[]> contenido = entradas(zip);
        assertThat(contenido).containsKeys("resumen.csv", "20131312955-01-F001-1.xml");
        String csv = new String(contenido.get("resumen.csv"), StandardCharsets.UTF_8);
        assertThat(csv.lines()).hasSize(3);
        assertThat(csv.lines().findFirst().orElseThrow())
                .isEqualTo("fecha;comprobante;tipo;placa;kilometraje;combustibles;cantidad;unidad;total;a_credito;"
                        + "estado_sunat");
        assertThat(csv).contains(";ABC123;7000;Gasohol 90;2.000;gal;33.00;33.00;ACEPTADO");
    }

    @Test
    void unRangoDeMasDe31DiasSeRechaza() throws Exception {
        mvc.perform(get("/api/v1/clientes/" + cliente + "/comprobantes/descarga?desde=2026-10-01&hasta=2026-11-09")
                        .header("Authorization", "Bearer " + admin))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    void elOperadorNoDescarga() throws Exception {
        mvc.perform(get("/api/v1/clientes/" + cliente + "/comprobantes/descarga?desde=2026-11-01&hasta=2026-11-06")
                        .header("Authorization", "Bearer " + operador))
                .andExpect(status().isForbidden());
    }
}
