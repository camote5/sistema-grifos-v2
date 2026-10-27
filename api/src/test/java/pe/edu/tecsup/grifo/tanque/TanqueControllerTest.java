package pe.edu.tecsup.grifo.tanque;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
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
import pe.edu.tecsup.grifo.producto.Producto;
import pe.edu.tecsup.grifo.producto.ProductoRepository;
import pe.edu.tecsup.grifo.prueba.Acceso;
import pe.edu.tecsup.grifo.usuario.RolRepository;
import pe.edu.tecsup.grifo.usuario.Usuario;
import pe.edu.tecsup.grifo.usuario.UsuarioRepository;

/**
 * Pruebas de GRIFO-23: tanques de combustible. Criterios de aceptación:
 * 1. El administrador registra tanques con su producto, capacidad y niveles de alerta.
 * 2. Un tanque guarda solo combustible y sus niveles cumplen crítico < mínimo < capacidad.
 * 3. Todos los roles consultan; solo ADMIN crea y edita.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class TanqueControllerTest {

    private static final String CLAVE = "clave-segura-123";
    private static final String BASE = "/api/v1/tanques";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private UsuarioRepository usuarios;
    @Autowired
    private RolRepository roles;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private ProductoRepository productos;

    private String admin;
    private String operador;
    private int combustible;
    private int tienda;

    @BeforeEach
    void preparar() throws Exception {
        crearUsuario("prueba.admin", "ADMIN");
        crearUsuario("prueba.operador", "OPERADOR");
        admin = tokenDe("prueba.admin");
        operador = tokenDe("prueba.operador");
        combustible = productos.save(combustible("T-G90", "Gasohol 90", "GAL", "A")).getId();
        tienda = productos.save(new Producto("T-AGUA", "Agua 625 ml", "TIENDA", "UND")).getId();
    }

    // ---------- 1. registro y consulta ----------

    @Test
    void elAdminRegistraUnTanqueConSuProducto() throws Exception {
        mvc.perform(crear("t-tq1", combustible, "5000", "1000", "500"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.codigo").value("T-TQ1"))
                .andExpect(jsonPath("$.productoCodigo").value("T-G90"))
                .andExpect(jsonPath("$.productoNombre").value("Gasohol 90"))
                .andExpect(jsonPath("$.capacidadGal").value(5000))
                .andExpect(jsonPath("$.activo").value(true));
    }

    @Test
    void cualquierRolConsultaLosTanques() throws Exception {
        int id = idDe(crear("T-TQ2", combustible, "8000", "1500", "800"));

        mvc.perform(get(BASE).header("Authorization", "Bearer " + operador))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.codigo=='T-TQ2')].nivelMinimoGal").value(1500));
        mvc.perform(get(BASE + "/" + id).header("Authorization", "Bearer " + operador))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nivelCriticoGal").value(800));
    }

    @Test
    void elAdminEditaLosNivelesYDesactivaElTanque() throws Exception {
        int id = idDe(crear("T-TQ3", combustible, "5000", "1000", "500"));
        mvc.perform(editar(admin, id, "1200", "600", false))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nivelMinimoGal").value(1200))
                .andExpect(jsonPath("$.nivelCriticoGal").value(600))
                .andExpect(jsonPath("$.capacidadGal").value(5000))
                .andExpect(jsonPath("$.activo").value(false));

        mvc.perform(get(BASE).param("soloActivos", "true").header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$[?(@.codigo=='T-TQ3')]").isEmpty());
    }

    @Test
    void noSePuedeRepetirElCodigo() throws Exception {
        mvc.perform(crear("T-REP", combustible, "5000", "1000", "500")).andExpect(status().isCreated());
        mvc.perform(crear("t-rep", combustible, "3000", "600", "300"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Dato duplicado"));
    }

    @Test
    void unTanqueOProductoInexistenteDevuelve404() throws Exception {
        mvc.perform(get(BASE + "/999999").header("Authorization", "Bearer " + admin))
                .andExpect(status().isNotFound());
        mvc.perform(crear("T-SINP", 999999, "5000", "1000", "500"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("No encontrado"));
    }

    @Test
    void faltanDatosDevuelve400() throws Exception {
        mvc.perform(post(BASE).header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"codigo\":\"T-X\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errores.productoId").exists())
                .andExpect(jsonPath("$.errores.capacidadGal").exists());
    }

    // ---------- 2. reglas del tanque ----------

    @Test
    void unTanqueNoPuedeGuardarUnProductoDeTienda() throws Exception {
        mvc.perform(crear("T-TIENDA", tienda, "5000", "1000", "500"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.title").value("Operación no permitida"));
    }

    /**
     * Valores límite de los niveles con capacidad 5000: crítico < mínimo < capacidad.
     * Justo en el borde (igualdad) se rechaza; un milésimo antes se acepta.
     */
    @ParameterizedTest(name = "capacidad {0}, mínimo {1}, crítico {2} → {3}")
    @CsvSource({
            "5000, 1000,     500,      201",
            "5000, 4999.999, 4999.998, 201",
            "5000, 0.001,    0,        201",
            "5000, 5000,     500,      422",
            "5000, 6000,     500,      422",
            "5000, 1000,     1000,     422",
            "5000, 1000,     1500,     422",
            "0,    0,        0,        400",
            "5000, 1000,     -1,       400",
            "5000, 1000.0001, 500,     400",
    })
    void valoresLimiteDeLosNiveles(String capacidad, String minimo, String critico, int esperado) throws Exception {
        mvc.perform(crear("T-LIM", combustible, capacidad, minimo, critico)).andExpect(status().is(esperado));
    }

    @Test
    void alEditarLosNivelesSeRespetaLaCapacidad() throws Exception {
        int id = idDe(crear("T-TQ4", combustible, "5000", "1000", "500"));
        mvc.perform(editar(admin, id, "5000", "500", true))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("El nivel mínimo (5000 gal) debe ser menor que la capacidad (5000 gal)"));
        mvc.perform(editar(admin, id, "1000", "1000", true))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("El nivel crítico (1000 gal) debe ser menor que el nivel mínimo (1000 gal)"));
    }

    @Test
    void elTanqueMideEnLaUnidadDeSuCombustible() throws Exception {
        int gnv = productos.save(combustible("T-GNV", "GNV", "M3", "B")).getId();
        int id = idDe(crear("T-TQ-GNV", gnv, "3000", "600", "200"));
        mvc.perform(get(BASE + "/" + id).header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.unidad").value("M3"));
        mvc.perform(editar(admin, id, "3000", "200", true))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("El nivel mínimo (3000 m³) debe ser menor que la capacidad (3000 m³)"));
    }

    // ---------- 3. solo ADMIN modifica ----------

    @Test
    void unOperadorNoPuedeCrearNiEditarTanques() throws Exception {
        int id = idDe(crear("T-PROT", combustible, "5000", "1000", "500"));
        mvc.perform(post(BASE).header("Authorization", "Bearer " + operador)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo("T-NO", combustible, "5000", "1000", "500")))
                .andExpect(status().isForbidden());
        mvc.perform(editar(operador, id, "1200", "600", true)).andExpect(status().isForbidden());
    }

    // ---------- utilidades ----------

    private void crearUsuario(String username, String rol) {
        usuarios.save(new Usuario(username, null, passwordEncoder.encode(CLAVE),
                roles.findByCodigo(rol).orElseThrow()));
    }

    private String tokenDe(String username) throws Exception {
        return Acceso.token(mvc, jdbc, username, CLAVE);
    }

    private RequestBuilder crear(String codigo, int productoId, String capacidad, String minimo, String critico) {
        return post(BASE).header("Authorization", "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo(codigo, productoId, capacidad, minimo, critico));
    }

    private RequestBuilder editar(String token, int id, String minimo, String critico, boolean activo) {
        return put(BASE + "/" + id).header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"nivelMinimoGal\":" + minimo + ",\"nivelCriticoGal\":" + critico
                        + ",\"activo\":" + activo + "}");
    }

    private int idDe(RequestBuilder creacion) throws Exception {
        return JsonPath.read(mvc.perform(creacion).andReturn().getResponse().getContentAsString(), "$.id");
    }

    private static Producto combustible(String codigo, String nombre, String unidad, String letra) {
        Producto producto = new Producto(codigo, nombre, "COMBUSTIBLE", unidad);
        producto.asignarLetraRamal(letra);
        return producto;
    }

    private static String cuerpo(String codigo, int productoId, String capacidad, String minimo, String critico) {
        return "{\"estacionId\":" + Acceso.E01 + ",\"codigo\":\"" + codigo + "\",\"productoId\":" + productoId + ",\"capacidadGal\":" + capacidad
                + ",\"nivelMinimoGal\":" + minimo + ",\"nivelCriticoGal\":" + critico + ",\"ramales\":1}";
    }
}
