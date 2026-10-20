package pe.edu.tecsup.grifo.inventario;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;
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
 * Pruebas de GRIFO-26: stock por tanque. Criterios de aceptación:
 * 1. El stock es lo recibido de las cisternas menos lo despachado por las mangueras del tanque.
 * 2. Indica si el tanque está en nivel normal, bajo (mínimo) o crítico.
 * 3. Una recepción no puede superar el espacio libre del tanque.
 *
 * Los despachos se insertan con SQL porque su API es de GRIFO-38. Todos los tanques de prueba
 * tienen 10 000 gal de capacidad, mínimo 2 000 y crítico 1 000.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class StockControllerTest {

    private static final String CLAVE = "clave-segura-123";
    private static final String BASE = "/api/v1/tanques";

    @Autowired
    private MockMvc mvc;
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
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private StockService servicio;

    private String admin;
    private String operador;
    private int tanque;
    private int otroTanque;
    private int trabajador;
    private int surtidor;

    @BeforeEach
    void preparar() throws Exception {
        crearUsuario("prueba.admin", "ADMIN");
        crearUsuario("prueba.operador", "OPERADOR");
        admin = tokenDe("prueba.admin");
        operador = tokenDe("prueba.operador");
        Producto g90 = productos.save(new Producto("T-G90", "Gasohol 90", "COMBUSTIBLE", "GAL"));
        tanque = crearTanque("T-TQ1", g90);
        otroTanque = crearTanque("T-TQ2", g90);
        trabajador = jdbc.queryForObject("INSERT INTO trabajador (dni, nombres, apellidos) "
                + "VALUES ('99999901', 'Prueba', 'Operador') RETURNING id", Integer.class);
        int isla = jdbc.queryForObject("INSERT INTO isla (estacion_id, codigo, nombre) VALUES ((SELECT id FROM estacion WHERE codigo = 'E01'), 'T-I1', 'Isla prueba') RETURNING id",
                Integer.class);
        surtidor = jdbc.queryForObject("INSERT INTO surtidor (isla_id, codigo) VALUES (?, 'T-S1') RETURNING id",
                Integer.class, isla);
    }

    // ---------- 1. recepciones menos despachos ----------

    @Test
    void unTanqueSinMovimientosEstaVacioYEnNivelCritico() throws Exception {
        mvc.perform(get(BASE + "/" + tanque + "/stock").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tanque").value("T-TQ1"))
                .andExpect(jsonPath("$.producto").value("Gasohol 90"))
                .andExpect(jsonPath("$.stockGal").value(0))
                .andExpect(jsonPath("$.espacioLibreGal").value(10000))
                .andExpect(jsonPath("$.porcentaje").value(0))
                .andExpect(jsonPath("$.nivel").value("CRITICO"));
    }

    @Test
    void elStockEsLoRecibidoMenosLoDespachadoPorTodasSusMangueras() throws Exception {
        int manguera1 = crearManguera(tanque, 1);
        int manguera2 = crearManguera(tanque, 2);
        int mangueraOtroTanque = crearManguera(otroTanque, 3);
        mvc.perform(recibir(tanque, "T-G1", "5000")).andExpect(status().isCreated());
        mvc.perform(recibir(tanque, "T-G2", "3000")).andExpect(status().isCreated());
        mvc.perform(recibir(otroTanque, "T-G3", "4000")).andExpect(status().isCreated());
        despachar(manguera1, "1200.5");
        despachar(manguera2, "300");
        despachar(mangueraOtroTanque, "999");

        mvc.perform(get(BASE + "/" + tanque + "/stock").header("Authorization", "Bearer " + operador))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recibidoGal").value(8000))
                .andExpect(jsonPath("$.despachadoGal").value(1500.5))
                .andExpect(jsonPath("$.stockGal").value(6499.5))
                .andExpect(jsonPath("$.espacioLibreGal").value(3500.5))
                .andExpect(jsonPath("$.porcentaje").value(65.0))
                .andExpect(jsonPath("$.nivel").value("NORMAL"));
    }

    @Test
    void elListadoTraeElStockDeCadaTanqueYFiltraLosActivos() throws Exception {
        mvc.perform(recibir(otroTanque, "T-G4", "2500")).andExpect(status().isCreated());
        tanques.findById(tanque).orElseThrow().desactivar();
        tanques.flush();

        mvc.perform(get(BASE + "/stock").header("Authorization", "Bearer " + operador))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.tanque=='T-TQ1')].activo").value(false))
                .andExpect(jsonPath("$[?(@.tanque=='T-TQ2')].stockGal").value(2500.0));
        mvc.perform(get(BASE + "/stock").param("soloActivos", "true").header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$[?(@.tanque=='T-TQ1')]").isEmpty())
                .andExpect(jsonPath("$[?(@.tanque=='T-TQ2')]").isNotEmpty());
    }

    @Test
    void elStockDeUnTanqueInexistenteDevuelve404() throws Exception {
        mvc.perform(get(BASE + "/999999/stock").header("Authorization", "Bearer " + admin))
                .andExpect(status().isNotFound());
    }

    @Test
    void elStockTeoricoEnUnInstanteSoloCuentaLoOcurridoHastaEntonces() throws Exception {
        int manguera = crearManguera(tanque, 1);
        mvc.perform(recibir(tanque, "T-G5", "4000", "2026-10-01T08:00:00-05:00")).andExpect(status().isCreated());
        despachar(manguera, "500", OffsetDateTime.parse("2026-10-01T12:00:00-05:00"));

        assertThat(servicio.calcularStock(tanque, OffsetDateTime.parse("2026-10-01T07:59:59-05:00")).stockGal())
                .isEqualByComparingTo("0");
        assertThat(servicio.calcularStock(tanque, OffsetDateTime.parse("2026-10-01T08:00:00-05:00")).stockGal())
                .isEqualByComparingTo("4000");
        assertThat(servicio.calcularStock(tanque, OffsetDateTime.parse("2026-10-01T12:00:00-05:00")).stockGal())
                .isEqualByComparingTo("3500");
    }

    // ---------- 2. nivel de alerta ----------

    /** Valores límite del nivel con mínimo 2 000 y crítico 1 000: en el borde ya alerta. */
    @ParameterizedTest(name = "stock {0} → {1}")
    @CsvSource({"999.999, CRITICO", "1000, CRITICO", "1000.001, BAJO", "2000, BAJO", "2000.001, NORMAL",
            "10000, NORMAL"})
    void valoresLimiteDelNivel(String stock, String nivel) throws Exception {
        mvc.perform(recibir(tanque, "T-NIV", stock)).andExpect(status().isCreated());
        mvc.perform(get(BASE + "/" + tanque + "/stock").header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.nivel").value(nivel));
    }

    // ---------- 3. la recepción respeta el espacio libre ----------

    @Test
    void unaRecepcionNoPuedeSuperarElEspacioLibre() throws Exception {
        int manguera = crearManguera(tanque, 1);
        mvc.perform(recibir(tanque, "T-E1", "9000")).andExpect(status().isCreated());
        despachar(manguera, "500");

        mvc.perform(recibir(tanque, "T-E2", "1500.001"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail")
                        .value("La recepción de 1500.001 gal supera el espacio libre del tanque T-TQ1 (1500 gal)"));
        mvc.perform(recibir(tanque, "T-E3", "1500")).andExpect(status().isCreated());
        mvc.perform(get(BASE + "/" + tanque + "/stock").header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.porcentaje").value(100.0));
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

    private int crearManguera(int tanqueId, int numero) {
        return jdbc.queryForObject("INSERT INTO manguera (surtidor_id, tanque_id, numero) VALUES (?, ?, ?) RETURNING id",
                Integer.class, surtidor, tanqueId, numero);
    }

    private void despachar(int mangueraId, String galones) {
        despachar(mangueraId, galones, OffsetDateTime.now().minusMinutes(1));
    }

    private void despachar(int mangueraId, String galones, OffsetDateTime fechaHora) {
        BigDecimal gal = new BigDecimal(galones);
        jdbc.update("INSERT INTO despacho (uuid_dispositivo, manguera_id, trabajador_id, fecha_hora, galones, "
                        + "precio_unitario, monto) VALUES (?, ?, ?, ?, ?, 16.50, ?)",
                UUID.randomUUID(), mangueraId, trabajador, fechaHora, gal, gal.multiply(new BigDecimal("16.50")));
    }

    private String tokenDe(String username) throws Exception {
        return Acceso.token(mvc, jdbc, username, CLAVE);
    }

    private RequestBuilder recibir(int tanqueId, String guia, String volumen) {
        return recibir(tanqueId, guia, volumen, null);
    }

    private RequestBuilder recibir(int tanqueId, String guia, String volumen, String fechaHora) {
        return post("/api/v1/recepciones").header("Authorization", "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"tanqueId\":" + tanqueId + ",\"guiaRemision\":\"" + guia + "\",\"volumenGal\":" + volumen
                        + (fechaHora != null ? ",\"fechaHora\":\"" + fechaHora + "\"" : "") + "}");
    }

    /** La estación principal que crea la migración V2. */
    private Estacion e01() {
        return estaciones.findByCodigo("E01").orElseThrow();
    }
}
