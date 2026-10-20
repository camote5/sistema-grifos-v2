package pe.edu.tecsup.grifo.inventario;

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
 * Pruebas de GRIFO-27: mediciones físicas y merma por tanque. Criterios de aceptación:
 * 1. Se registra la medición física de un tanque (solo ADMIN), sin superar su capacidad.
 * 2. La merma es el inventario teórico menos el medido, en galones y en porcentaje.
 * 3. Sin mediciones, la respuesta indica que no hay datos suficientes.
 *
 * El escenario base es del 1 de octubre de 2026 en un tanque de 10 000 gal: entran 5 000 gal a
 * las 08:00 y salen 1 000 a las 10:00, así que a las 12:00 el teórico es 4 000.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class MermaControllerTest {

    private static final String CLAVE = "clave-segura-123";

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

    private String admin;
    private String operador;
    private int tanque;
    private int manguera;
    private int trabajador;

    @BeforeEach
    void preparar() throws Exception {
        crearUsuario("prueba.admin", "ADMIN");
        crearUsuario("prueba.operador", "OPERADOR");
        admin = tokenDe("prueba.admin");
        operador = tokenDe("prueba.operador");
        Producto g95 = productos.save(new Producto("T-G95", "Gasohol 95", "COMBUSTIBLE", "GAL"));
        tanque = tanques.save(new Tanque(e01(), "T-TQ1", g95, new BigDecimal("10000"), new BigDecimal("2000"),
                new BigDecimal("1000"))).getId();
        trabajador = jdbc.queryForObject("INSERT INTO trabajador (dni, nombres, apellidos) "
                + "VALUES ('99999902', 'Prueba', 'Operador') RETURNING id", Integer.class);
        int isla = jdbc.queryForObject("INSERT INTO isla (estacion_id, codigo, nombre) VALUES ((SELECT id FROM estacion WHERE codigo = 'E01'), 'T-I1', 'Isla prueba') RETURNING id",
                Integer.class);
        int surtidor = jdbc.queryForObject("INSERT INTO surtidor (isla_id, codigo) VALUES (?, 'T-S1') RETURNING id",
                Integer.class, isla);
        manguera = jdbc.queryForObject("INSERT INTO manguera (surtidor_id, tanque_id, numero) VALUES (?, ?, 1) "
                + "RETURNING id", Integer.class, surtidor, tanque);
    }

    // ---------- 1. mediciones ----------

    @Test
    void elAdminRegistraUnaMedicionManual() throws Exception {
        mvc.perform(medir(admin, tanque, "3980.25", "2026-10-01T12:00:00-05:00"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.tanque").value("T-TQ1"))
                .andExpect(jsonPath("$.volumenGal").value(3980.25))
                .andExpect(jsonPath("$.origen").value("MANUAL"))
                .andExpect(jsonPath("$.fechaHora").value("2026-10-01T12:00:00-05:00"));

        mvc.perform(get("/api/v1/mediciones").param("desde", "2026-10-01").param("tanqueId", String.valueOf(tanque))
                        .header("Authorization", "Bearer " + operador))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].volumenGal").value(3980.25));
    }

    /** Valores límite de la medición en un tanque de 10 000 gal. */
    @ParameterizedTest(name = "medición {0} → {1}")
    @CsvSource({"-0.001, 400", "0, 201", "10000, 201", "10000.001, 422", "0.0001, 400"})
    void valoresLimiteDeLaMedicion(String volumen, int esperado) throws Exception {
        mvc.perform(medir(admin, tanque, volumen, null)).andExpect(status().is(esperado));
    }

    @Test
    void noSeMideUnTanqueInexistenteNiConFechaFutura() throws Exception {
        mvc.perform(medir(admin, 999999, "100", null)).andExpect(status().isNotFound());
        mvc.perform(medir(admin, tanque, "100", Fechas.ahora().plusHours(1).toString()))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    void elOperadorNoRegistraMediciones() throws Exception {
        mvc.perform(medir(operador, tanque, "100", null)).andExpect(status().isForbidden());
    }

    // ---------- 2. merma ----------

    @Test
    void conUnaMedicionLaMermaEsElTeoricoMenosLoMedido() throws Exception {
        escenarioBase();
        mvc.perform(medir(admin, tanque, "3980", "2026-10-01T12:00:00-05:00")).andExpect(status().isCreated());

        mvc.perform(get("/api/v1/tanques/" + tanque + "/merma").header("Authorization", "Bearer " + operador))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.calculada").value(true))
                .andExpect(jsonPath("$.desde").doesNotExist())
                .andExpect(jsonPath("$.hasta").value("2026-10-01T12:00:00-05:00"))
                .andExpect(jsonPath("$.inicialGal").value(0))
                .andExpect(jsonPath("$.entradasGal").value(5000))
                .andExpect(jsonPath("$.salidasGal").value(1000))
                .andExpect(jsonPath("$.teoricoGal").value(4000))
                .andExpect(jsonPath("$.medidoGal").value(3980))
                .andExpect(jsonPath("$.mermaGal").value(20))
                .andExpect(jsonPath("$.porcentaje").value(0.50));
    }

    @Test
    void conDosMedicionesElPeriodoEmpiezaEnLaAnterior() throws Exception {
        escenarioBase();
        mvc.perform(medir(admin, tanque, "3980", "2026-10-01T12:00:00-05:00"));
        mvc.perform(recibir("T-G2", "2000", "2026-10-01T13:00:00-05:00")).andExpect(status().isCreated());
        despachar("500", "2026-10-01T14:00:00-05:00");
        mvc.perform(medir(admin, tanque, "5470", "2026-10-01T18:00:00-05:00"));

        // teórico = 3 980 + 2 000 - 500 = 5 480; merma = 10; 10 / 5 480 = 0.18 %
        mvc.perform(get("/api/v1/tanques/" + tanque + "/merma").header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.desde").value("2026-10-01T12:00:00-05:00"))
                .andExpect(jsonPath("$.inicialGal").value(3980))
                .andExpect(jsonPath("$.entradasGal").value(2000))
                .andExpect(jsonPath("$.salidasGal").value(500))
                .andExpect(jsonPath("$.teoricoGal").value(5480))
                .andExpect(jsonPath("$.mermaGal").value(10))
                .andExpect(jsonPath("$.porcentaje").value(0.18));
    }

    @Test
    void siSeMideMasDeLoTeoricoLaMermaEsNegativa() throws Exception {
        escenarioBase();
        mvc.perform(medir(admin, tanque, "4012.5", "2026-10-01T12:00:00-05:00"));
        mvc.perform(get("/api/v1/tanques/" + tanque + "/merma").header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.mermaGal").value(-12.5))
                .andExpect(jsonPath("$.porcentaje").value(-0.31));
    }

    @Test
    void conFechaSeUsaLaUltimaMedicionHastaElCierreDeEseDia() throws Exception {
        escenarioBase();
        mvc.perform(medir(admin, tanque, "3980", "2026-10-01T23:59:59-05:00"));
        mvc.perform(medir(admin, tanque, "3900", "2026-10-02T00:00:00-05:00"));

        mvc.perform(get("/api/v1/tanques/" + tanque + "/merma").param("fecha", "2026-10-01")
                        .header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.hasta").value("2026-10-01T23:59:59-05:00"))
                .andExpect(jsonPath("$.mermaGal").value(20));
        mvc.perform(get("/api/v1/tanques/" + tanque + "/merma").header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.hasta").value("2026-10-02T00:00:00-05:00"))
                .andExpect(jsonPath("$.mermaGal").value(80));
    }

    @Test
    void sinInventarioTeoricoNoHayPorcentaje() throws Exception {
        mvc.perform(medir(admin, tanque, "0", "2026-10-01T12:00:00-05:00"));
        mvc.perform(get("/api/v1/tanques/" + tanque + "/merma").header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.mermaGal").value(0))
                .andExpect(jsonPath("$.porcentaje").doesNotExist());
    }

    // ---------- 3. sin datos suficientes ----------

    @Test
    void sinMedicionesNoHayDatosSuficientes() throws Exception {
        escenarioBase();
        mvc.perform(get("/api/v1/tanques/" + tanque + "/merma").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.calculada").value(false))
                .andExpect(jsonPath("$.mensaje")
                        .value("No hay datos suficientes: el tanque T-TQ1 no tiene mediciones físicas"))
                .andExpect(jsonPath("$.mermaGal").doesNotExist());
    }

    @Test
    void elListadoTraeLaMermaDeCadaTanqueActivo() throws Exception {
        escenarioBase();
        mvc.perform(medir(admin, tanque, "3980", "2026-10-01T12:00:00-05:00"));
        mvc.perform(get("/api/v1/tanques/merma").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.tanque=='T-TQ1')].mermaGal").value(20.0));
    }

    @Test
    void laMermaDeUnTanqueInexistenteDevuelve404() throws Exception {
        mvc.perform(get("/api/v1/tanques/999999/merma").header("Authorization", "Bearer " + admin))
                .andExpect(status().isNotFound());
    }

    // ---------- utilidades ----------

    private void escenarioBase() throws Exception {
        mvc.perform(recibir("T-G1", "5000", "2026-10-01T08:00:00-05:00")).andExpect(status().isCreated());
        despachar("1000", "2026-10-01T10:00:00-05:00");
    }

    private void crearUsuario(String username, String rol) {
        usuarios.save(new Usuario(username, null, passwordEncoder.encode(CLAVE),
                roles.findByCodigo(rol).orElseThrow()));
    }

    private void despachar(String galones, String fechaHora) {
        BigDecimal gal = new BigDecimal(galones);
        jdbc.update("INSERT INTO despacho (uuid_dispositivo, manguera_id, trabajador_id, fecha_hora, galones, "
                        + "precio_unitario, monto) VALUES (?, ?, ?, ?, ?, 18.10, ?)",
                UUID.randomUUID(), manguera, trabajador, OffsetDateTime.parse(fechaHora), gal,
                gal.multiply(new BigDecimal("18.10")));
    }

    private String tokenDe(String username) throws Exception {
        return Acceso.token(mvc, jdbc, username, CLAVE);
    }

    private RequestBuilder recibir(String guia, String volumen, String fechaHora) {
        return post("/api/v1/recepciones").header("Authorization", "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"tanqueId\":" + tanque + ",\"guiaRemision\":\"" + guia + "\",\"volumenGal\":" + volumen
                        + ",\"fechaHora\":\"" + fechaHora + "\"}");
    }

    private RequestBuilder medir(String token, int tanqueId, String volumen, String fechaHora) {
        return post("/api/v1/mediciones").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"tanqueId\":" + tanqueId + ",\"volumenGal\":" + volumen
                        + (fechaHora != null ? ",\"fechaHora\":\"" + fechaHora + "\"" : "") + "}");
    }

    /** La estación principal que crea la migración V2. */
    private Estacion e01() {
        return estaciones.findByCodigo("E01").orElseThrow();
    }
}
