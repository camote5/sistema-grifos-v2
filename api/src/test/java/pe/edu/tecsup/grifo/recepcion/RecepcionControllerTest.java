package pe.edu.tecsup.grifo.recepcion;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.estacion.Estacion;
import pe.edu.tecsup.grifo.estacion.EstacionRepository;
import pe.edu.tecsup.grifo.producto.Producto;
import pe.edu.tecsup.grifo.producto.ProductoRepository;
import pe.edu.tecsup.grifo.prueba.Acceso;
import pe.edu.tecsup.grifo.tanque.Tanque;
import pe.edu.tecsup.grifo.tanque.TanqueRepository;
import pe.edu.tecsup.grifo.usuario.RolRepository;
import pe.edu.tecsup.grifo.usuario.Usuario;
import pe.edu.tecsup.grifo.usuario.UsuarioRepository;

/**
 * Pruebas de GRIFO-25: recepción de cisternas. Criterios de aceptación:
 * 1. Se registra el ingreso de combustible a un tanque con su volumen y su guía de remisión.
 * 2. No se registra en tanques inactivos, con fecha futura ni dos veces la misma guía en un tanque.
 * 3. Todos los roles consultan; solo ADMIN registra.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class RecepcionControllerTest {

    private static final String CLAVE = "clave-segura-123";
    private static final String BASE = "/api/v1/recepciones";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private EstacionRepository estaciones;
    @Autowired
    private UsuarioRepository usuarios;
    @Autowired
    private RolRepository roles;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private ProductoRepository productos;
    @Autowired
    private TanqueRepository tanques;

    private String admin;
    private String operador;
    private String dueno;
    private int tanque;
    private int otroTanque;

    @BeforeEach
    void preparar() throws Exception {
        crearUsuario("prueba.admin", "ADMIN");
        crearUsuario("prueba.operador", "OPERADOR");
        crearUsuario("prueba.dueno", "DUENO");
        admin = tokenDe("prueba.admin");
        operador = tokenDe("prueba.operador");
        dueno = tokenDe("prueba.dueno");
        Producto diesel = productos.save(new Producto("T-DB5", "Diésel B5", "COMBUSTIBLE", "GAL"));
        tanque = crearTanque("T-TQ1", diesel);
        otroTanque = crearTanque("T-TQ2", diesel);
    }

    // ---------- 1. registro ----------

    @Test
    void elAdminRegistraLaDescargaDeUnaCisterna() throws Exception {
        mvc.perform(registrar(admin, tanque, "t001-00012345", "3500.5", null))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.tanque").value("T-TQ1"))
                .andExpect(jsonPath("$.producto").value("Diésel B5"))
                .andExpect(jsonPath("$.guiaRemision").value("T001-00012345"))
                .andExpect(jsonPath("$.volumenGal").value(3500.5))
                .andExpect(jsonPath("$.fechaHora").value(Matchers.endsWith("-05:00")))
                .andExpect(jsonPath("$.registradoPor").isNumber());
    }

    @Test
    void sePuedeRegistrarUnaRecepcionPasadaConSuHora() throws Exception {
        mvc.perform(registrar(admin, tanque, "T001-1", "1000", "\"2026-10-01T07:30:00-05:00\""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.fechaHora").value("2026-10-01T07:30:00-05:00"));
    }

    @Test
    void faltanDatosDevuelve400() throws Exception {
        mvc.perform(post(BASE).header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errores.tanqueId").exists())
                .andExpect(jsonPath("$.errores.guiaRemision").exists())
                .andExpect(jsonPath("$.errores.volumenGal").exists());
    }

    /**
     * Valores límite del volumen: mayor que cero, hasta 3 decimales y 9 enteros (400), y sin superar
     * el espacio libre del tanque vacío de 10 000 gal (422, GRIFO-26).
     */
    @ParameterizedTest(name = "volumen {0} → {1}")
    @CsvSource({"0, 400", "-1, 400", "0.0001, 400", "0.001, 201", "10000, 201", "10000.001, 422",
            "999999999.999, 422", "1000000000, 400"})
    void valoresLimiteDelVolumen(String volumen, int esperado) throws Exception {
        mvc.perform(registrar(admin, tanque, "T-LIM", volumen, null)).andExpect(status().is(esperado));
    }

    // ---------- 2. reglas ----------

    @Test
    void noSeRegistraEnUnTanqueInactivoNiInexistente() throws Exception {
        Tanque inactivo = tanques.findById(otroTanque).orElseThrow();
        inactivo.desactivar();
        mvc.perform(registrar(admin, otroTanque, "T001-2", "500", null))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("El tanque T-TQ2 está inactivo"));
        mvc.perform(registrar(admin, 999999, "T001-2", "500", null))
                .andExpect(status().isNotFound());
    }

    @Test
    void noSeRegistraConFechaFutura() throws Exception {
        String manana = "\"" + Fechas.ahora().plusDays(1) + "\"";
        mvc.perform(registrar(admin, tanque, "T001-3", "500", manana))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    void laMismaGuiaNoSeRepiteEnUnTanquePeroSiEnOtro() throws Exception {
        mvc.perform(registrar(admin, tanque, "T001-9", "2000", null)).andExpect(status().isCreated());
        mvc.perform(registrar(admin, tanque, "t001-9", "2000", null))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("La guía T001-9 ya se registró en el tanque T-TQ1"));
        mvc.perform(registrar(admin, otroTanque, "T001-9", "1500", null)).andExpect(status().isCreated());
    }

    // ---------- consulta ----------

    @Test
    void cualquierRolConsultaLasRecepcionesDeHoy() throws Exception {
        int id = idDe(registrar(admin, tanque, "T001-4", "800", null));
        mvc.perform(get(BASE).header("Authorization", "Bearer " + operador))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.guiaRemision=='T001-4')]").isNotEmpty());
        mvc.perform(get(BASE + "/" + id).header("Authorization", "Bearer " + dueno))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.volumenGal").value(800));
    }

    @Test
    void elListadoFiltraPorRangoDeFechasYPorTanque() throws Exception {
        mvc.perform(registrar(admin, tanque, "T-OCT01", "100", "\"2026-10-01T10:00:00-05:00\""));
        mvc.perform(registrar(admin, otroTanque, "T-OCT02", "200", "\"2026-10-02T23:59:00-05:00\""));
        mvc.perform(registrar(admin, tanque, "T-OCT03", "300", "\"2026-10-03T00:00:00-05:00\""));

        mvc.perform(get(BASE).param("desde", "2026-10-01").param("hasta", "2026-10-02")
                        .header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$[?(@.guiaRemision=='T-OCT01')]").isNotEmpty())
                .andExpect(jsonPath("$[?(@.guiaRemision=='T-OCT02')]").isNotEmpty())
                .andExpect(jsonPath("$[?(@.guiaRemision=='T-OCT03')]").isEmpty());
        mvc.perform(get(BASE).param("desde", "2026-10-01").param("hasta", "2026-10-03")
                        .param("tanqueId", String.valueOf(tanque)).header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$[?(@.guiaRemision=='T-OCT02')]").isEmpty())
                .andExpect(jsonPath("$[0].guiaRemision").value("T-OCT03"));
    }

    @Test
    void unRangoInvertidoDevuelve422() throws Exception {
        mvc.perform(get(BASE).param("desde", LocalDate.of(2026, 10, 5).toString()).param("hasta", "2026-10-01")
                        .header("Authorization", "Bearer " + admin))
                .andExpect(status().isUnprocessableContent());
    }

    // ---------- 3. solo ADMIN registra ----------

    @Test
    void niElOperadorNiElDuenoRegistranRecepciones() throws Exception {
        mvc.perform(registrar(operador, tanque, "T001-5", "500", null)).andExpect(status().isForbidden());
        mvc.perform(registrar(dueno, tanque, "T001-5", "500", null)).andExpect(status().isForbidden());
    }

    // ---------- utilidades ----------

    private void crearUsuario(String username, String rol) {
        usuarios.save(new Usuario(username, null, passwordEncoder.encode(CLAVE),
                roles.findByCodigo(rol).orElseThrow()));
    }

    private int crearTanque(String codigo, Producto producto) {
        return tanques.save(new Tanque(e01(), codigo, producto, new BigDecimal("10000"), new BigDecimal("2000"),
                new BigDecimal("1000"))).getId();
    }

    private String tokenDe(String username) throws Exception {
        return Acceso.token(mvc, jdbc, username, CLAVE);
    }

    private RequestBuilder registrar(String token, int tanqueId, String guia, String volumen, String fechaHora) {
        return post(BASE).header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"tanqueId\":" + tanqueId + ",\"guiaRemision\":\"" + guia + "\",\"volumenGal\":" + volumen
                        + (fechaHora != null ? ",\"fechaHora\":" + fechaHora : "") + "}");
    }

    private int idDe(RequestBuilder creacion) throws Exception {
        return JsonPath.read(mvc.perform(creacion).andReturn().getResponse().getContentAsString(), "$.id");
    }

    /** La estación principal que crea la migración V2. */
    private Estacion e01() {
        return estaciones.findByCodigo("E01").orElseThrow();
    }
}
