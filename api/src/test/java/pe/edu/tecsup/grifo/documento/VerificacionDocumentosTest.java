package pe.edu.tecsup.grifo.documento;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.documento.ConsultaDocumento.Respuesta;
import pe.edu.tecsup.grifo.facturacion.PseSimulado;
import pe.edu.tecsup.grifo.prueba.Escenario;
import pe.edu.tecsup.grifo.prueba.VentaJson;

/**
 * Verificación de DNI y RUC con RENIEC y SUNAT (docs/v2/backend.md 4.10). Criterios:
 * 1. Un documento verificado se guarda y no se vuelve a consultar hasta que vence.
 * 2. Si el proveedor no responde, se usa lo guardado aunque haya vencido.
 * 3. El comprobante lleva el nombre oficial, no el que escribió el operador.
 * 4. No se emite a un documento inexistente ni a un RUC que no esté ACTIVO; NO HABIDO solo avisa.
 * 5. Sin proveedor y con un documento nunca verificado: la factura espera, la boleta sale PENDIENTE
 *    y el reintento la resuelve; si el documento no existe, el monitoreo lo alerta.
 * 6. Un cliente de crédito solo se registra con un RUC verificado y ACTIVO.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class VerificacionDocumentosTest {

    private static final String DNI = "41234567";
    private static final String RUC = "20100070970";
    private static final String DOCUMENTO = "/api/v1/clientes/documento/";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private PseSimulado pse;
    @Autowired
    private ConsultaSimulada proveedor;
    @Autowired
    private VerificacionDocumentos verificacion;

    private Escenario e;
    private String operador;

    @BeforeEach
    void preparar() throws Exception {
        e = Escenario.preparar(jdbc, passwordEncoder);
        operador = Escenario.entrar(mvc, "v.operador");
        mvc.perform(post("/api/v1/cajas").header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON).content("{\"montoInicial\":0}"))
                .andExpect(status().isCreated());
    }

    @BeforeEach
    @AfterEach
    void reiniciarSimuladores() {
        pse.reiniciar();
        proveedor.reiniciar();
    }

    // ---------- 1 y 2. caché ----------

    @Test
    void unDocumentoVerificadoNoSeVuelveAConsultar() throws Exception {
        consultar(DNI).andExpect(jsonPath("$.verificacion").value("VERIFICADO"))
                .andExpect(jsonPath("$.nombre").value("PERSONA DE PRUEBA " + DNI));
        consultar(DNI).andExpect(jsonPath("$.nombre").value("PERSONA DE PRUEBA " + DNI));
        vender(VentaJson.boleta().galones(e.manguera, "1").pago("EFECTIVO", "16.50").cliente("DNI", DNI, null))
                .andExpect(status().isCreated());
        assertThat(proveedor.consultas()).isEqualTo(1);
    }

    @Test
    void unaVerificacionVencidaSeRenueva() throws Exception {
        consultar(RUC);
        jdbc.update("UPDATE documento_verificado SET verificado_en = now() - interval '31 days' WHERE numero = ?", RUC);
        proveedor.registrar(RUC, Respuesta.ruc("TRANSPORTES RENOVADOS S.A.C.", "JR. NUEVO 45, LIMA", "ACTIVO",
                "HABIDO"));
        consultar(RUC).andExpect(jsonPath("$.nombre").value("TRANSPORTES RENOVADOS S.A.C."))
                .andExpect(jsonPath("$.direccion").value("JR. NUEVO 45, LIMA"));
        assertThat(proveedor.consultas()).isEqualTo(2);
    }

    @Test
    void loVerificadoPorOtroProveedorSeVuelveAVerificar() throws Exception {
        jdbc.update("INSERT INTO documento_verificado (tipo_doc, numero, nombre, verificado_en, fuente) "
                + "VALUES ('1', ?, 'NOMBRE DE OTRO PROVEEDOR', now(), 'OTRO')", DNI);
        consultar(DNI).andExpect(jsonPath("$.nombre").value("PERSONA DE PRUEBA " + DNI));
        assertThat(proveedor.consultas()).isEqualTo(1);
    }

    @Test
    void sinProveedorSeUsaLoGuardadoAunqueHayaVencido() throws Exception {
        consultar(RUC);
        jdbc.update("UPDATE documento_verificado SET verificado_en = now() - interval '31 days' WHERE numero = ?", RUC);
        proveedor.sinConexion(true);
        consultar(RUC).andExpect(jsonPath("$.verificacion").value("VERIFICADO"))
                .andExpect(jsonPath("$.nombre").value("EMPRESA DE PRUEBA " + RUC + " S.A.C."));
        vender(VentaJson.factura(RUC, null).galones(e.manguera, "1").pago("EFECTIVO", "16.50"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.comprobante.clienteVerificacion").value("VERIFICADO"));
    }

    // ---------- 3. nombre oficial ----------

    @Test
    void elComprobanteLlevaElNombreOficialYNoElEscrito() throws Exception {
        proveedor.registrar(DNI, Respuesta.dni("TORRES QUISPE ANA MARIA"));
        vender(VentaJson.boleta().galones(e.manguera, "1").pago("EFECTIVO", "16.50").cliente("DNI", DNI, "Otro Nombre"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.comprobante.clienteNombre").value("TORRES QUISPE ANA MARIA"))
                .andExpect(jsonPath("$.comprobante.clienteVerificacion").value("VERIFICADO"));
    }

    // ---------- 4. inexistentes, de baja y no habidos ----------

    @Test
    void noSeEmiteAUnDocumentoInexistente() throws Exception {
        proveedor.registrar(DNI, Respuesta.noExiste());
        consultar(DNI).andExpect(jsonPath("$.valido").value(false))
                .andExpect(jsonPath("$.mensaje").value("No existe en RENIEC"));
        vender(VentaJson.boleta().galones(e.manguera, "1").pago("EFECTIVO", "16.50").cliente("DNI", DNI, "Ana"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("El DNI " + DNI + " no existe en RENIEC"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM documento_verificado WHERE numero = ?", Long.class, DNI))
                .isZero();
    }

    @Test
    void noSeFacturaAUnRucDeBaja() throws Exception {
        proveedor.registrar(RUC, Respuesta.ruc("EMPRESA CERRADA S.A.C.", null, "BAJA DE OFICIO", "HABIDO"));
        consultar(RUC).andExpect(jsonPath("$.valido").value(false))
                .andExpect(jsonPath("$.estadoSunat").value("BAJA DE OFICIO"))
                .andExpect(jsonPath("$.mensaje").value("SUNAT: BAJA DE OFICIO; no se le puede emitir comprobantes"));
        vender(VentaJson.factura(RUC, null).galones(e.manguera, "1").pago("EFECTIVO", "16.50"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(
                        "El RUC " + RUC + " figura en SUNAT como BAJA DE OFICIO; no se le puede emitir comprobantes"));
    }

    @Test
    void unRucNoHabidoSoloAvisa() throws Exception {
        proveedor.registrar(RUC, Respuesta.ruc("EMPRESA NO UBICADA S.A.C.", "AV. SIN NUMERO, LIMA", "ACTIVO",
                "NO HABIDO"));
        consultar(RUC).andExpect(jsonPath("$.valido").value(true))
                .andExpect(jsonPath("$.mensaje").value("SUNAT: condición NO HABIDO"));
        vender(VentaJson.factura(RUC, null).galones(e.manguera, "1").pago("EFECTIVO", "16.50"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.comprobante.clienteNombre").value("EMPRESA NO UBICADA S.A.C."))
                .andExpect(jsonPath("$.comprobante.clienteDireccion").value("AV. SIN NUMERO, LIMA"));
    }

    // ---------- 5. proveedor caído con un documento nuevo ----------

    @Test
    void sinProveedorLaFacturaEsperaYLaBoletaSalePendiente() throws Exception {
        proveedor.sinConexion(true);
        consultar(RUC).andExpect(jsonPath("$.valido").value(true))
                .andExpect(jsonPath("$.verificacion").value("SIN_SERVICIO"))
                .andExpect(jsonPath("$.mensaje").value("Sin conexión con SUNAT: la factura espera la verificación"));
        vender(VentaJson.factura(RUC, "Escrita a mano SAC").galones(e.manguera, "1").pago("EFECTIVO", "16.50"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(
                        "No se pudo verificar el RUC con SUNAT; intenta de nuevo en un momento o emite una boleta"));

        vender(VentaJson.boleta().galones(e.manguera, "1").pago("EFECTIVO", "16.50").cliente("DNI", DNI, null))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Indica el nombre del cliente"));
        vender(VentaJson.boleta().galones(e.manguera, "1").pago("EFECTIVO", "16.50").cliente("DNI", DNI, "Ana Torres"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.comprobante.clienteNombre").value("Ana Torres"))
                .andExpect(jsonPath("$.comprobante.clienteVerificacion").value("PENDIENTE"));

        assertThat(verificacion.reintentarPendientes(50)).isZero();
        proveedor.sinConexion(false);
        assertThat(verificacion.reintentarPendientes(50)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT cliente_verificacion FROM comprobante WHERE cliente_num_doc = ?",
                String.class, DNI)).isEqualTo("VERIFICADO");
    }

    @Test
    void unaBoletaPendienteConDocumentoInexistenteSeAlerta() throws Exception {
        proveedor.sinConexion(true);
        vender(VentaJson.boleta().galones(e.manguera, "1").pago("EFECTIVO", "16.50").cliente("DNI", DNI, "Ana Torres"))
                .andExpect(status().isCreated());
        proveedor.sinConexion(false);
        proveedor.registrar(DNI, Respuesta.noExiste());
        assertThat(verificacion.reintentarPendientes(50)).isEqualTo(1);

        String dueno = Escenario.entrar(mvc, "v.dueno");
        mvc.perform(get("/api/v1/monitoreo/estaciones/" + e.estacion).header("Authorization", "Bearer " + dueno))
                .andExpect(jsonPath("$.alertas", Matchers.hasItem("1 comprobante(s) de la última semana se emitieron "
                        + "a un documento que RENIEC o SUNAT no reconoce")));
    }

    // ---------- 6. clientes de crédito ----------

    @Test
    void unClienteDeCreditoSoloSeRegistraConUnRucVerificadoYActivo() throws Exception {
        String admin = Escenario.entrar(mvc, "v.admin");
        proveedor.registrar(RUC, Respuesta.noExiste());
        registrar(admin, RUC).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("El RUC " + RUC + " no existe en SUNAT"));

        proveedor.registrar(RUC, Respuesta.ruc("EMPRESA CERRADA S.A.C.", null, "SUSPENSION TEMPORAL", "HABIDO"));
        registrar(admin, RUC).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(
                        "El RUC " + RUC + " figura en SUNAT como SUSPENSION TEMPORAL; no se le puede dar crédito"));

        // Otro RUC, nunca verificado: sin proveedor no hay con qué verificarlo.
        String nuevo = "20555555556";
        proveedor.sinConexion(true);
        registrar(admin, nuevo).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("No se pudo verificar el RUC con SUNAT; intenta en unos minutos"));

        proveedor.sinConexion(false);
        String creado = registrar(admin, nuevo).andExpect(status().isCreated()).andReturn().getResponse()
                .getContentAsString();
        assertThat((String) JsonPath.read(creado, "$.razonSocial")).isEqualTo("EMPRESA DE PRUEBA " + nuevo + " S.A.C.");
        assertThat((String) JsonPath.read(creado, "$.direccion")).isEqualTo("AV. DE PRUEBA 123, LIMA");
    }

    private ResultActions consultar(String numero) throws Exception {
        return mvc.perform(get(DOCUMENTO + numero).header("Authorization", "Bearer " + operador))
                .andExpect(status().isOk());
    }

    private ResultActions vender(VentaJson venta) throws Exception {
        return mvc.perform(post("/api/v1/ventas").header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON).content(venta.json()));
    }

    private ResultActions registrar(String admin, String ruc) throws Exception {
        return mvc.perform(post("/api/v1/clientes").header("Authorization", "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"ruc\":\"" + ruc + "\",\"limiteCredito\":500}"));
    }
}
