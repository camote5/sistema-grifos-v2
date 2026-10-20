package pe.edu.tecsup.grifo.isla;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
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
 * Pruebas de GRIFO-31. Criterios de aceptación:
 * 1. Se pueden registrar islas, sus surtidores y las mangueras de cada uno.
 * 2. Cada manguera indica qué producto despacha y de qué tanque toma combustible.
 * 3. No se permiten códigos de isla o surtidor repetidos.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class IslaControllerTest {

    private static final String CLAVE = "clave-segura-123";
    private static final String BASE = "/api/v1/islas";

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
    private Tanque tanqueG90;
    private Tanque tanqueDiesel;

    @BeforeEach
    void preparar() throws Exception {
        crearUsuario("prueba.admin", "ADMIN");
        crearUsuario("prueba.operador", "OPERADOR");
        admin = tokenDe("prueba.admin");
        operador = tokenDe("prueba.operador");
        tanqueG90 = tanque("T-TQ-G90", "T-G90", "Gasohol 90");
        tanqueDiesel = tanque("T-TQ-DB5", "T-DB5", "Diésel B5");
    }

    // ---------- 1 y 2. estructura completa ----------

    @Test
    void seRegistraUnaIslaConSurtidorYManguerasQueIndicanTanqueYProducto() throws Exception {
        int isla = idDe(crearIsla("t-i1", "Isla 1"));
        int surtidor = idDe(crearSurtidor(isla, "t-s1"), "$.surtidores[0].id");
        crearManguera(isla, surtidor, 1, tanqueG90.getId()).andExpect(status().isCreated());
        crearManguera(isla, surtidor, 2, tanqueDiesel.getId()).andExpect(status().isCreated());

        mvc.perform(get(BASE + "/" + isla).header("Authorization", "Bearer " + operador))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.codigo").value("T-I1"))
                .andExpect(jsonPath("$.surtidores[0].codigo").value("T-S1"))
                .andExpect(jsonPath("$.surtidores[0].mangueras.length()").value(2))
                .andExpect(jsonPath("$.surtidores[0].mangueras[0].numero").value(1))
                .andExpect(jsonPath("$.surtidores[0].mangueras[0].tanqueCodigo").value("T-TQ-G90"))
                .andExpect(jsonPath("$.surtidores[0].mangueras[0].productoNombre").value("Gasohol 90"))
                .andExpect(jsonPath("$.surtidores[0].mangueras[1].productoNombre").value("Diésel B5"));
    }

    @Test
    void elListadoPuedeMostrarSoloLasIslasActivas() throws Exception {
        idDe(crearIsla("T-ACT", "Activa"));
        int inactiva = idDe(crearIsla("T-INA", "Inactiva"));
        mvc.perform(put(BASE + "/" + inactiva).header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"nombre\":\"Inactiva\",\"activo\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activo").value(false));

        mvc.perform(get(BASE).param("soloActivas", "true").header("Authorization", "Bearer " + operador))
                .andExpect(jsonPath("$[?(@.codigo=='T-ACT')]").isNotEmpty())
                .andExpect(jsonPath("$[?(@.codigo=='T-INA')]").isEmpty());
    }

    @Test
    void sePuedeCambiarElTanqueDeUnaMangueraYDesactivarla() throws Exception {
        int isla = idDe(crearIsla("T-I2", "Isla 2"));
        int surtidor = idDe(crearSurtidor(isla, "T-S2"), "$.surtidores[0].id");
        int manguera = idDe(crearManguera(isla, surtidor, 1, tanqueG90.getId()),
                "$.surtidores[0].mangueras[0].id");

        mvc.perform(put(BASE + "/" + isla + "/surtidores/" + surtidor + "/mangueras/" + manguera)
                        .header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tanqueId\":" + tanqueDiesel.getId() + ",\"activo\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.surtidores[0].mangueras[0].productoNombre").value("Diésel B5"))
                .andExpect(jsonPath("$.surtidores[0].mangueras[0].activo").value(false));
    }

    @Test
    void sePuedeDesactivarUnSurtidor() throws Exception {
        int isla = idDe(crearIsla("T-I3", "Isla 3"));
        int surtidor = idDe(crearSurtidor(isla, "T-S3"), "$.surtidores[0].id");
        mvc.perform(put(BASE + "/" + isla + "/surtidores/" + surtidor).header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"activo\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.surtidores[0].activo").value(false));
    }

    // ---------- 3. códigos y números únicos ----------

    @Test
    void noSePuedeRepetirElCodigoDeIsla() throws Exception {
        crearIsla("T-REP", "Una").andExpect(status().isCreated());
        crearIsla("t-rep", "Otra").andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Dato duplicado"));
    }

    @Test
    void noSePuedeRepetirElCodigoDeSurtidorNiEnOtraIsla() throws Exception {
        int isla1 = idDe(crearIsla("T-IA", "A"));
        int isla2 = idDe(crearIsla("T-IB", "B"));
        crearSurtidor(isla1, "T-SX").andExpect(status().isCreated());
        crearSurtidor(isla2, "T-SX").andExpect(status().isConflict());
    }

    @Test
    void elNumeroDeMangueraEsUnicoPorSurtidor() throws Exception {
        int isla = idDe(crearIsla("T-IM", "M"));
        int s1 = idDe(crearSurtidor(isla, "T-SM1"), "$.surtidores[0].id");
        int s2 = idDe(crearSurtidor(isla, "T-SM2"), "$.surtidores[1].id");
        crearManguera(isla, s1, 1, tanqueG90.getId()).andExpect(status().isCreated());
        crearManguera(isla, s1, 1, tanqueDiesel.getId()).andExpect(status().isConflict());
        crearManguera(isla, s2, 1, tanqueG90.getId()).andExpect(status().isCreated());
    }

    /** Valores límite del número de manguera: de 1 a 8. */
    @ParameterizedTest(name = "manguera {0} → {1}")
    @CsvSource({"0, 400", "1, 201", "8, 201", "9, 400"})
    void valoresLimiteDelNumeroDeManguera(int numero, int esperado) throws Exception {
        int isla = idDe(crearIsla("T-IL", "Límites"));
        int surtidor = idDe(crearSurtidor(isla, "T-SL"), "$.surtidores[0].id");
        crearManguera(isla, surtidor, numero, tanqueG90.getId()).andExpect(status().is(esperado));
    }

    // ---------- reglas e integridad ----------

    @Test
    void unaMangueraNoSeConectaAUnTanqueInactivo() throws Exception {
        int isla = idDe(crearIsla("T-IT", "T"));
        int surtidor = idDe(crearSurtidor(isla, "T-ST"), "$.surtidores[0].id");
        tanqueDiesel.desactivar();
        crearManguera(isla, surtidor, 1, tanqueDiesel.getId())
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.title").value("Operación no permitida"));
    }

    @Test
    void unTanqueInexistenteDevuelve404() throws Exception {
        int isla = idDe(crearIsla("T-IN", "N"));
        int surtidor = idDe(crearSurtidor(isla, "T-SN"), "$.surtidores[0].id");
        crearManguera(isla, surtidor, 1, 999999).andExpect(status().isNotFound());
    }

    @Test
    void unSurtidorDeOtraIslaDevuelve404() throws Exception {
        int isla1 = idDe(crearIsla("T-IO1", "1"));
        int isla2 = idDe(crearIsla("T-IO2", "2"));
        int surtidor = idDe(crearSurtidor(isla1, "T-SO"), "$.surtidores[0].id");
        crearManguera(isla2, surtidor, 1, tanqueG90.getId()).andExpect(status().isNotFound());
    }

    @Test
    void elOperadorConsultaPeroNoConfigura() throws Exception {
        mvc.perform(get(BASE).header("Authorization", "Bearer " + operador)).andExpect(status().isOk());
        mvc.perform(post(BASE).header("Authorization", "Bearer " + operador).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"estacionId\":" + Acceso.E01 + ",\"codigo\":\"T-NO\",\"nombre\":\"No\"}"))
                .andExpect(status().isForbidden());
    }

    // ---------- utilidades ----------

    private void crearUsuario(String username, String rol) {
        usuarios.save(new Usuario(username, null, passwordEncoder.encode(CLAVE),
                roles.findByCodigo(rol).orElseThrow()));
    }

    private Tanque tanque(String codigo, String codigoProducto, String nombreProducto) {
        Producto producto = productos.save(new Producto(codigoProducto, nombreProducto, "COMBUSTIBLE", "GAL"));
        return tanques.save(new Tanque(e01(), codigo, producto, new BigDecimal("10000"), new BigDecimal("1500"),
                new BigDecimal("500")));
    }

    private String tokenDe(String username) throws Exception {
        return Acceso.token(mvc, jdbc, username, CLAVE);
    }

    private ResultActions crearIsla(String codigo, String nombre) throws Exception {
        return mvc.perform(post(BASE).header("Authorization", "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"estacionId\":" + Acceso.E01 + ",\"codigo\":\"" + codigo + "\",\"nombre\":\"" + nombre
                        + "\"}"));
    }

    private ResultActions crearSurtidor(int isla, String codigo) throws Exception {
        return mvc.perform(post(BASE + "/" + isla + "/surtidores").header("Authorization", "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"codigo\":\"" + codigo + "\"}"));
    }

    private ResultActions crearManguera(int isla, int surtidor, int numero, int tanqueId) throws Exception {
        return mvc.perform(post(BASE + "/" + isla + "/surtidores/" + surtidor + "/mangueras")
                .header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                .content("{\"numero\":" + numero + ",\"tanqueId\":" + tanqueId + "}"));
    }

    private static int idDe(ResultActions resultado) throws Exception {
        return idDe(resultado, "$.id");
    }

    private static int idDe(ResultActions resultado, String ruta) throws Exception {
        return JsonPath.read(resultado.andReturn().getResponse().getContentAsString(), ruta);
    }

    /** La estación principal que crea la migración V2. */
    private Estacion e01() {
        return estaciones.findByCodigo("E01").orElseThrow();
    }
}
