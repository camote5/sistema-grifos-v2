package pe.edu.tecsup.grifo.isla;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import static org.hamcrest.Matchers.contains;

import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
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
import pe.edu.tecsup.grifo.estacion.Estacion;
import pe.edu.tecsup.grifo.estacion.EstacionRepository;
import pe.edu.tecsup.grifo.producto.Producto;
import pe.edu.tecsup.grifo.producto.ProductoRepository;
import pe.edu.tecsup.grifo.prueba.Acceso;
import pe.edu.tecsup.grifo.prueba.Playa;
import pe.edu.tecsup.grifo.tanque.Tanque;
import pe.edu.tecsup.grifo.tanque.TanqueRepository;
import pe.edu.tecsup.grifo.usuario.RolRepository;
import pe.edu.tecsup.grifo.usuario.Usuario;
import pe.edu.tecsup.grifo.usuario.UsuarioRepository;

/**
 * Pruebas de GRIFO-31. Criterios de aceptación:
 * 1. Se pueden registrar islas, sus surtidores y las mangueras de cada uno.
 * 2. Cada manguera indica qué producto despacha y de qué tanque toma combustible.
 * 3. Cada isla nueva toma el número siguiente (V14); códigos de surtidor y números de manguera los pone el
 *    sistema (V15, 4.13).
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
        int isla = idDe(crearIsla());
        int surtidor = s1(isla);
        crearManguera(isla, surtidor, ramal(tanqueG90)).andExpect(status().isCreated());
        crearManguera(isla, surtidor, ramal(tanqueDiesel)).andExpect(status().isCreated());

        mvc.perform(get(BASE + "/" + isla).header("Authorization", "Bearer " + operador))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.codigo").value("I-07"))
                .andExpect(jsonPath("$.surtidores[0].codigo").value("S1-I7"))
                .andExpect(jsonPath("$.surtidores[0].mangueras.length()").value(2))
                .andExpect(jsonPath("$.surtidores[0].mangueras[0].numero").value(1))
                .andExpect(jsonPath("$.surtidores[0].mangueras[0].codigo").value("M-1-7"))
                .andExpect(jsonPath("$.surtidores[0].mangueras[0].tanqueCodigo").value("T-TQ-G90"))
                .andExpect(jsonPath("$.surtidores[0].mangueras[0].productoNombre").value("Gasohol 90"))
                .andExpect(jsonPath("$.surtidores[0].mangueras[1].productoNombre").value("Diésel B5"));
    }

    @Test
    void elListadoPuedeMostrarSoloLasIslasActivas() throws Exception {
        idDe(crearIsla());
        int inactiva = idDe(crearIsla());
        // Las nuevas son I-07 (activa) e I-08, que se desactiva.
        mvc.perform(put(BASE + "/" + inactiva).header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"nombre\":\"Inactiva\",\"activo\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activo").value(false));

        mvc.perform(get(BASE).param("soloActivas", "true").header("Authorization", "Bearer " + operador))
                .andExpect(jsonPath("$[?(@.codigo=='I-07')]").isNotEmpty())
                .andExpect(jsonPath("$[?(@.codigo=='I-08')]").isEmpty());
    }

    @Test
    void sePuedeCambiarElTanqueDeUnaMangueraYDesactivarla() throws Exception {
        int isla = idDe(crearIsla());
        int surtidor = s1(isla);
        int manguera = idDe(crearManguera(isla, surtidor, ramal(tanqueG90)), "$.surtidores[0].mangueras[0].id");

        mvc.perform(put(BASE + "/" + isla + "/surtidores/" + surtidor + "/mangueras/" + manguera)
                        .header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ramalId\":" + ramal(tanqueDiesel) + ",\"activo\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.surtidores[0].mangueras[0].productoNombre").value("Diésel B5"))
                .andExpect(jsonPath("$.surtidores[0].mangueras[0].activo").value(false));
    }

    @Test
    void sePuedeDesactivarUnSurtidor() throws Exception {
        int isla = idDe(crearIsla());
        int surtidor = s1(isla);
        mvc.perform(put(BASE + "/" + isla + "/surtidores/" + surtidor).header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"activo\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.surtidores[0].activo").value(false));
    }

    // ---------- 3. códigos y números únicos ----------

    @Test
    void cadaIslaNuevaTomaElNumeroSiguienteSinRepetirCodigo() throws Exception {
        crearIsla().andExpect(status().isCreated()).andExpect(jsonPath("$.codigo").value("I-07"));
        crearIsla().andExpect(status().isCreated()).andExpect(jsonPath("$.codigo").value("I-08"));
    }

    @Test
    void elCodigoDelSurtidorLoPoneElSistemaYNoSeRepiteEnOtraIsla() throws Exception {
        int isla1 = idDe(crearIsla());
        int isla2 = idDe(crearIsla());
        crearSurtidor(isla1).andExpect(status().isCreated()).andExpect(jsonPath("$.surtidores[1].codigo").value("S2-I7"));
        crearSurtidor(isla2).andExpect(status().isCreated()).andExpect(jsonPath("$.surtidores[1].codigo").value("S2-I8"));
    }

    @Test
    void elNumeroDeMangueraLoPoneElSistemaSinRepetirEnLaIsla() throws Exception {
        int isla = idDe(crearIsla());
        int s1 = s1(isla);
        int s2 = idDe(crearSurtidor(isla), "$.surtidores[1].id");
        crearManguera(isla, s1, ramal(tanqueG90)).andExpect(status().isCreated());
        crearManguera(isla, s1, ramal(tanqueDiesel)).andExpect(status().isCreated());
        crearManguera(isla, s2, ramal(tanqueG90)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.surtidores[0].mangueras[*].numero", contains(1, 2)))
                .andExpect(jsonPath("$.surtidores[1].mangueras[*].numero", contains(7)));
    }

    @Test
    void sinRamalLaMangueraNoSeRegistra() throws Exception {
        int isla = idDe(crearIsla());
        mvc.perform(post(BASE + "/" + isla + "/surtidores/" + s1(isla) + "/mangueras")
                        .header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
    }

    // ---------- reglas e integridad ----------

    @Test
    void unaMangueraNoSeConectaAUnTanqueInactivo() throws Exception {
        int isla = idDe(crearIsla());
        int surtidor = s1(isla);
        int ramal = ramal(tanqueDiesel);
        tanqueDiesel.desactivar();
        crearManguera(isla, surtidor, ramal)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.title").value("Operación no permitida"));
    }

    @Test
    void unRamalInexistenteDevuelve404() throws Exception {
        int isla = idDe(crearIsla());
        crearManguera(isla, s1(isla), 999999).andExpect(status().isNotFound());
    }

    @Test
    void unSurtidorDeOtraIslaDevuelve404() throws Exception {
        int isla1 = idDe(crearIsla());
        int isla2 = idDe(crearIsla());
        crearManguera(isla2, s1(isla1), ramal(tanqueG90)).andExpect(status().isNotFound());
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

    /** Agrega la isla siguiente de la estación principal: I-07, I-08… (V14). */
    private ResultActions crearIsla() throws Exception {
        return mvc.perform(post(BASE).header("Authorization", "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"estacionId\":" + Acceso.E01 + "}"));
    }

    private ResultActions crearSurtidor(int isla) throws Exception {
        return mvc.perform(post(BASE + "/" + isla + "/surtidores").header("Authorization", "Bearer " + admin));
    }

    /** El surtidor S1 con que nace toda isla (V15). */
    private int s1(int isla) {
        return jdbc.queryForObject("SELECT id FROM surtidor WHERE isla_id = ? AND numero = 1", Integer.class, isla);
    }

    /** Un ramal nuevo del tanque. */
    private int ramal(Tanque tanque) {
        return Playa.ramal(jdbc, tanque.getId());
    }

    private ResultActions crearManguera(int isla, int surtidor, int ramalId) throws Exception {
        return mvc.perform(post(BASE + "/" + isla + "/surtidores/" + surtidor + "/mangueras")
                .header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                .content("{\"ramalId\":" + ramalId + "}"));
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
