package pe.edu.tecsup.grifo.caja;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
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
 * Pruebas de la caja por operador (v2, docs/v2/backend.md 4.6). Criterios:
 * 1. El operador abre una sola caja, desde una terminal, en la estación de esa terminal.
 * 2. El efectivo esperado = fondo + ventas en efectivo + ingresos - egresos (sin ventas anuladas
 *    ni pagos con tarjeta, billetera o crédito).
 * 3. Solo el administrador cierra; la diferencia es contado - esperado; cerrada ya no vende.
 * 4. La caja muestra en qué terminal trabajó el operador.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class CajaControllerTest {

    private static final String BASE = "/api/v1/cajas";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;

    private Escenario e;
    private String operador;
    private String admin;

    @BeforeEach
    void preparar() throws Exception {
        e = Escenario.preparar(jdbc, passwordEncoder);
        operador = Escenario.entrar(mvc, "v.operador");
        admin = Escenario.entrar(mvc, "v.admin");
    }

    @Test
    void elOperadorAbreUnaSolaCajaEnLaEstacionDeSuTerminal() throws Exception {
        abrir(operador, "150.00")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.estado").value("ABIERTO"))
                .andExpect(jsonPath("$.estacionCodigo").value(e.estacionCodigo))
                .andExpect(jsonPath("$.operador").value("v.operador"))
                .andExpect(jsonPath("$.montoInicial").value(150.00))
                .andExpect(jsonPath("$.efectivoEsperado").value(150.00))
                .andExpect(jsonPath("$.turno").isNotEmpty())
                .andExpect(jsonPath("$.terminales[0].codigo").value("V-T1"));
        abrir(operador, "10.00").andExpect(status().isConflict());
        mvc.perform(get(BASE + "/actual").header("Authorization", "Bearer " + operador))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.montoInicial").value(150.00));
    }

    @Test
    void elEfectivoEsperadoSoloCuentaEfectivoYMovimientos() throws Exception {
        int caja = idDe(abrir(operador, "100.00"));
        vender(VentaJson.boleta().galones(e.manguera, "10").pago("EFECTIVO", "100.00").pago("TARJETA", "65.00"));
        vender(VentaJson.boleta().galones(e.manguera, "2").pago("BILLETERA", "33.00"));
        movimiento(operador, caja, "EGRESO", "20.00", "Compra de bolsas").andExpect(status().isCreated());
        movimiento(admin, caja, "INGRESO", "50.00", "Sencillo adicional").andExpect(status().isCreated());

        mvc.perform(get(BASE + "/" + caja).header("Authorization", "Bearer " + operador))
                .andExpect(jsonPath("$.resumen.ventas").value(2))
                .andExpect(jsonPath("$.resumen.total").value(198.00))
                .andExpect(jsonPath("$.resumen.galones").value(12.000))
                .andExpect(jsonPath("$.resumen.porMedioDePago.EFECTIVO").value(100.00))
                .andExpect(jsonPath("$.resumen.porMedioDePago.TARJETA").value(65.00))
                .andExpect(jsonPath("$.resumen.porMedioDePago.BILLETERA").value(33.00))
                .andExpect(jsonPath("$.resumen.porMedioDePago.CREDITO").value(0))
                // 100 de fondo + 100 en efectivo + 50 de ingreso - 20 de egreso
                .andExpect(jsonPath("$.efectivoEsperado").value(230.00))
                .andExpect(jsonPath("$.movimientos.length()").value(2));
    }

    @Test
    void elAdministradorCierraConLaDiferenciaYLaCajaCerradaYaNoVende() throws Exception {
        int caja = idDe(abrir(operador, "100.00"));
        vender(VentaJson.boleta().galones(e.manguera, "10").pago("EFECTIVO", "165.00"));

        cerrar(operador, caja, "265.00").andExpect(status().isForbidden());
        cerrar(admin, caja, "260.50")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("CERRADO"))
                .andExpect(jsonPath("$.efectivoEsperado").value(265.00))
                .andExpect(jsonPath("$.efectivoContado").value(260.50))
                .andExpect(jsonPath("$.diferencia").value(-4.50))
                .andExpect(jsonPath("$.cerradoPor").value("v.admin"));
        cerrar(admin, caja, "260.50").andExpect(status().isUnprocessableContent());

        vender(VentaJson.boleta().galones(e.manguera, "1").pago("EFECTIVO", "16.50"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Abre tu caja antes de vender"));
        movimiento(operador, caja, "EGRESO", "1.00", "Tarde").andExpect(status().isUnprocessableContent());
    }

    @Test
    void elOperadorEntregaSuCajaYYaNoVendeHastaQueElAdministradorLaCierre() throws Exception {
        int caja = idDe(abrir(operador, "100.00"));
        vender(VentaJson.boleta().galones(e.manguera, "10").pago("EFECTIVO", "165.00"));

        mvc.perform(post(BASE + "/actual/entrega").header("Authorization", "Bearer " + operador)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"efectivoDeclarado\":265.00,\"observacion\":\"Fin de turno\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("ENTREGADO"))
                .andExpect(jsonPath("$.efectivoDeclarado").value(265.00))
                .andExpect(jsonPath("$.entregadoEn").isNotEmpty())
                .andExpect(jsonPath("$.efectivoEsperado").value(265.00));
        vender(VentaJson.boleta().galones(e.manguera, "1").pago("EFECTIVO", "16.50"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Abre tu caja antes de vender"));
        mvc.perform(get("/api/v1/monitoreo/estaciones/" + e.estacion).header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.cajasPorCerrar").value(1));

        cerrar(admin, caja, "264.00")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("CERRADO"))
                .andExpect(jsonPath("$.efectivoDeclarado").value(265.00))
                .andExpect(jsonPath("$.efectivoContado").value(264.00))
                .andExpect(jsonPath("$.diferencia").value(-1.00))
                .andExpect(jsonPath("$.operadorNombre").value("Rosa Quispe"));
    }

    @Test
    void unaVentaAnuladaNoEntraEnElEfectivoEsperado() throws Exception {
        int caja = idDe(abrir(operador, "0"));
        String venta = vender(VentaJson.boleta().galones(e.manguera, "10").pago("EFECTIVO", "165.00"))
                .andReturn().getResponse().getContentAsString();
        int comprobante = JsonPath.read(venta, "$.comprobante.id");
        mvc.perform(post("/api/v1/comprobantes/" + comprobante + "/nota-credito").header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"motivo\":\"01\",\"descripcion\":\"Cliente desistió\"}"))
                .andExpect(status().isCreated());

        mvc.perform(get(BASE + "/" + caja).header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.resumen.ventas").value(0))
                .andExpect(jsonPath("$.resumen.anuladas").value(1))
                .andExpect(jsonPath("$.efectivoEsperado").value(0.00));
    }

    @Test
    void elOperadorSoloVeSuCajaYElDuenoVeTodas() throws Exception {
        int caja = idDe(abrir(operador, "100.00"));
        String otro = Escenario.entrar(mvc, "v.operador2");
        mvc.perform(get(BASE + "/" + caja).header("Authorization", "Bearer " + otro)).andExpect(status().isForbidden());
        mvc.perform(get(BASE).header("Authorization", "Bearer " + otro))
                .andExpect(jsonPath("$[?(@.id == " + caja + ")]").isEmpty());
        mvc.perform(get(BASE).param("estado", "ABIERTO").header("Authorization", "Bearer " + Escenario.entrar(mvc, "v.dueno")))
                .andExpect(jsonPath("$[?(@.id == " + caja + ")].operador").value("v.operador"));
    }

    @Test
    void lasCajasSeFiltranPorFechaEstadoYEstacion() throws Exception {
        int caja = idDe(abrir(operador, "0"));
        String hoy = java.time.LocalDate.now(pe.edu.tecsup.grifo.comun.Fechas.ZONA).toString();
        mvc.perform(get(BASE).param("fecha", hoy).param("estado", "ABIERTO")
                        .param("estacionId", String.valueOf(e.estacion)).header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == " + caja + ")]").exists());
        mvc.perform(get(BASE).param("fecha", "2020-01-01").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == " + caja + ")]").isEmpty());
    }

    @Test
    void elDuenoNoAbreCajasPorqueNoTrabajaEnUnaTerminal() throws Exception {
        abrir(Escenario.entrar(mvc, "v.dueno"), "100.00").andExpect(status().isForbidden());
    }

    // ---------- utilidades ----------

    private ResultActions abrir(String token, String monto) throws Exception {
        return mvc.perform(post(BASE).header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"montoInicial\":" + monto + "}"));
    }

    private ResultActions cerrar(String token, int caja, String contado) throws Exception {
        return mvc.perform(post(BASE + "/" + caja + "/cierre").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"efectivoContado\":" + contado + ",\"observacion\":\"Cierre de turno\"}"));
    }

    private ResultActions movimiento(String token, int caja, String tipo, String monto, String motivo)
            throws Exception {
        return mvc.perform(post(BASE + "/" + caja + "/movimientos").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"tipo\":\"" + tipo + "\",\"monto\":" + monto + ",\"motivo\":\"" + motivo + "\"}"));
    }

    private ResultActions vender(VentaJson venta) throws Exception {
        return mvc.perform(post("/api/v1/ventas").header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON).content(venta.json()));
    }

    private static int idDe(ResultActions resultado) throws Exception {
        return JsonPath.read(resultado.andReturn().getResponse().getContentAsString(), "$.id");
    }
}
