package pe.edu.tecsup.grifo.producto;

import static org.assertj.core.api.Assertions.assertThat;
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
import pe.edu.tecsup.grifo.prueba.Acceso;
import pe.edu.tecsup.grifo.prueba.Catalogo;
import pe.edu.tecsup.grifo.usuario.RolRepository;
import pe.edu.tecsup.grifo.usuario.Usuario;
import pe.edu.tecsup.grifo.usuario.UsuarioRepository;

/**
 * Pruebas de GRIFO-24: productos y precio vigente. Criterios de aceptación:
 * 1. Se pueden crear, listar y editar productos.
 * 2. Al cambiar un precio, el anterior queda en el historial y solo uno queda vigente.
 * 3. Solo ADMIN modifica productos y precios.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ProductoControllerTest {

    private static final String CLAVE = "clave-segura-123";
    private static final String BASE = "/api/v1/productos";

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
    private PrecioProductoRepository precios;

    private String admin;
    private String operador;
    private String dueno;

    @BeforeEach
    void prepararUsuarios() throws Exception {
        Catalogo.liberar(jdbc);
        crearUsuario("prueba.admin", "ADMIN");
        crearUsuario("prueba.operador", "OPERADOR");
        crearUsuario("prueba.dueno", "DUENO");
        admin = tokenDe("prueba.admin");
        operador = tokenDe("prueba.operador");
        dueno = tokenDe("prueba.dueno");
    }

    // ---------- 1. crear, listar y editar ----------

    @Test
    void elAdminCreaUnProductoConSuPrecioInicial() throws Exception {
        mvc.perform(crearCombustible("GASOHOL_REGULAR", "16.50"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.codigo").value("002"))
                .andExpect(jsonPath("$.precioVigente").value(16.50))
                .andExpect(jsonPath("$.activo").value(true));
    }

    @Test
    void elGnvSeRegistraPorMetroCubico() throws Exception {
        mvc.perform(crearCombustible("GNV", "1.65"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.unidad").value("M3"))
                .andExpect(jsonPath("$.precioVigente").value(1.65));
    }

    @Test
    void unProductoPuedeCrearseSinPrecio() throws Exception {
        mvc.perform(crear("T-AGUA", "Agua 625 ml", "TIENDA", "UND", null))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.precioVigente").doesNotExist());
    }

    @Test
    void cualquierRolConsultaLosProductosConSuPrecioVigente() throws Exception {
        int id = idDe(crearCombustible("DIESEL_B5_S50", "17.20"));

        mvc.perform(get(BASE).header("Authorization", "Bearer " + operador))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.codigo=='005')].precioVigente").value(17.20));
        mvc.perform(get(BASE + "/" + id).header("Authorization", "Bearer " + operador))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nombre").value("Diésel B5 S-50"));
    }

    @Test
    void elListadoFiltraPorTipoYPorActivos() throws Exception {
        mvc.perform(crearCombustible("GASOHOL_PREMIUM", "18.10")).andExpect(status().isCreated());
        int galleta = idDe(crear("T-GALL", "Galletas", "TIENDA", "UND", "2.50"));
        mvc.perform(editar(galleta, "Galletas", false)).andExpect(status().isOk());

        mvc.perform(get(BASE).param("tipo", "TIENDA").param("soloActivos", "true")
                        .header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$[?(@.codigo=='T-GALL')]").isEmpty());
        mvc.perform(get(BASE).param("tipo", "COMBUSTIBLE").header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$[?(@.codigo=='003')]").isNotEmpty())
                .andExpect(jsonPath("$[?(@.tipo=='TIENDA')]").isEmpty());
    }

    @Test
    void elAdminEditaElNombreYDesactivaElProducto() throws Exception {
        int id = idDe(crear("T-GLP", "GLP", "TIENDA", "UND", "8.90"));
        mvc.perform(editar(id, "Gas licuado de petróleo", false))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nombre").value("Gas licuado de petróleo"))
                .andExpect(jsonPath("$.activo").value(false))
                .andExpect(jsonPath("$.precioVigente").value(8.90));
    }

    @Test
    void noSePuedeRepetirElCodigo() throws Exception {
        mvc.perform(crear("T-REP", "Producto", "TIENDA", "UND", null)).andExpect(status().isCreated());
        mvc.perform(crear("t-rep", "Otro", "TIENDA", "UND", null))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Dato duplicado"));
    }

    @Test
    void unProductoInexistenteDevuelve404() throws Exception {
        mvc.perform(get(BASE + "/999999").header("Authorization", "Bearer " + admin))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("No encontrado"));
    }

    @Test
    void tipoYUnidadInvalidosDevuelven400() throws Exception {
        mvc.perform(crear("T-X", "X", "LUBRICANTE", "LITRO", null))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errores.tipo").exists())
                .andExpect(jsonPath("$.errores.unidad").exists());
    }

    // ---------- 2. precio vigente e historial ----------

    @Test
    void alCambiarElPrecioElAnteriorQuedaEnElHistorialYSoloUnoEsVigente() throws Exception {
        int id = idDe(crearCombustible("GASOHOL_PREMIUM", "19.00"));

        mvc.perform(cambiarPrecio(dueno, id, "19.40"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.precioVigente").value(19.40));
        mvc.perform(cambiarPrecio(dueno, id, "19.80")).andExpect(status().isOk());

        mvc.perform(get(BASE + "/" + id + "/precios").header("Authorization", "Bearer " + operador))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].precio").value(19.80))
                .andExpect(jsonPath("$[0].vigente").value(true))
                .andExpect(jsonPath("$[1].vigente").value(false))
                .andExpect(jsonPath("$[2].precio").value(19.00));

        assertThat(precios.countByProductoIdAndVigenteHastaIsNull(id)).isEqualTo(1);
    }

    @Test
    void elPrimerPrecioDeUnProductoSinPrecioQuedaVigente() throws Exception {
        int id = idDe(crear("T-NUEVO", "Lubricante", "TIENDA", "UND", null));
        mvc.perform(cambiarPrecio(dueno, id, "45.00"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.precioVigente").value(45.00));
    }

    /** Valores límite del precio: debe ser mayor que cero y tener como máximo 2 decimales. */
    @ParameterizedTest(name = "precio {0} → {1}")
    @CsvSource({"0, 400", "-1, 400", "0.001, 400", "0.01, 200", "99999999.99, 200"})
    void valoresLimiteDelPrecio(String precio, int esperado) throws Exception {
        int id = idDe(crear("T-LIM", "Límite", "TIENDA", "UND", null));
        mvc.perform(cambiarPrecio(dueno, id, precio)).andExpect(status().is(esperado));
    }

    /** Cambiar un precio es del dueño (03/12/26): al administrador la API le responde 403. */
    @Test
    void elAdministradorNoCambiaPrecios() throws Exception {
        int id = idDe(crearCombustible("GASOHOL_PREMIUM", "19.00"));
        mvc.perform(cambiarPrecio(admin, id, "19.40")).andExpect(status().isForbidden());
        mvc.perform(get(BASE + "/" + id).header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.precioVigente").value(19.00));
    }

    // ---------- 3. solo ADMIN modifica ----------

    @Test
    void unOperadorNoPuedeCrearProductosNiCambiarPrecios() throws Exception {
        int id = idDe(crear("T-PROT", "Protegido", "TIENDA", "UND", "1.00"));
        mvc.perform(post(BASE).header("Authorization", "Bearer " + operador)
                        .contentType(MediaType.APPLICATION_JSON).content(cuerpo("T-NO", "No", "TIENDA", "UND", null)))
                .andExpect(status().isForbidden());
        mvc.perform(cambiarPrecio(operador, id, "0.50")).andExpect(status().isForbidden());
    }

    // ---------- utilidades ----------

    private void crearUsuario(String username, String rol) {
        usuarios.save(new Usuario(username, null, passwordEncoder.encode(CLAVE),
                roles.findByCodigo(rol).orElseThrow()));
    }

    private String tokenDe(String username) throws Exception {
        return Acceso.token(mvc, jdbc, username, CLAVE);
    }

    private RequestBuilder crear(String codigo, String nombre, String tipo, String unidad, String precio) {
        return post(BASE).header("Authorization", "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo(codigo, nombre, tipo, unidad, precio));
    }

    /** Un combustible solo se habilita desde el catálogo: la clave pone código, nombre, unidad y letra. */
    private RequestBuilder crearCombustible(String clave, String precio) {
        return post(BASE).header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                .content("{\"tipo\":\"COMBUSTIBLE\",\"combustible\":\"" + clave + "\",\"precio\":" + precio + "}");
    }

    private RequestBuilder editar(int id, String nombre, boolean activo) {
        return put(BASE + "/" + id).header("Authorization", "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"nombre\":\"" + nombre + "\",\"activo\":" + activo + "}");
    }

    private RequestBuilder cambiarPrecio(String token, int id, String precio) {
        return put(BASE + "/" + id + "/precio").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"precio\":" + precio + "}");
    }

    private int idDe(RequestBuilder creacion) throws Exception {
        return JsonPath.read(mvc.perform(creacion).andReturn().getResponse().getContentAsString(), "$.id");
    }

    private static String cuerpo(String codigo, String nombre, String tipo, String unidad, String precio) {
        return "{\"codigo\":\"" + codigo + "\",\"nombre\":\"" + nombre + "\",\"tipo\":\"" + tipo
                + "\",\"unidad\":\"" + unidad + "\"" + (precio != null ? ",\"precio\":" + precio : "") + "}";
    }
}
