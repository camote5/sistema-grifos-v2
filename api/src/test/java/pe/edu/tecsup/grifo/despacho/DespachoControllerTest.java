package pe.edu.tecsup.grifo.despacho;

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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.estacion.Estacion;
import pe.edu.tecsup.grifo.estacion.EstacionRepository;
import pe.edu.tecsup.grifo.isla.Isla;
import pe.edu.tecsup.grifo.isla.IslaRepository;
import pe.edu.tecsup.grifo.isla.Manguera;
import pe.edu.tecsup.grifo.isla.MangueraRepository;
import pe.edu.tecsup.grifo.isla.Surtidor;
import pe.edu.tecsup.grifo.isla.SurtidorRepository;
import pe.edu.tecsup.grifo.producto.PrecioProducto;
import pe.edu.tecsup.grifo.producto.PrecioProductoRepository;
import pe.edu.tecsup.grifo.producto.Producto;
import pe.edu.tecsup.grifo.producto.ProductoRepository;
import pe.edu.tecsup.grifo.prueba.Acceso;
import pe.edu.tecsup.grifo.tanque.Tanque;
import pe.edu.tecsup.grifo.tanque.TanqueRepository;
import pe.edu.tecsup.grifo.usuario.RolRepository;
import pe.edu.tecsup.grifo.usuario.Usuario;
import pe.edu.tecsup.grifo.usuario.UsuarioRepository;

/**
 * Pruebas de la API de despachos (GRIFO-38). Criterios de aceptación:
 * 1. La app envía el despacho y la API confirma su registro con precio y monto calculados.
 * 2. Reenviar el mismo uuidDispositivo no duplica el despacho (sincronización segura).
 * 3. El precio es el vigente a la hora del despacho, no el de ahora.
 * 4. Solo registra quien está vinculado a un trabajador activo, en una manguera activa.
 *
 * Precios de prueba: 16.50 del 1 al 10 de octubre de 2026 (sin incluir el 10) y 17.00 desde el 10.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class DespachoControllerTest {

    private static final String CLAVE = "clave-segura-123";
    private static final String BASE = "/api/v1/despachos";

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
    private PrecioProductoRepository precios;
    @Autowired
    private TanqueRepository tanques;
    @Autowired
    private IslaRepository islas;
    @Autowired
    private SurtidorRepository surtidores;
    @Autowired
    private MangueraRepository mangueras;
    @Autowired
    private DespachoRepository despachos;
    @Autowired
    private JdbcTemplate jdbc;

    private String operador;
    private String dueno;
    private String admin;
    private int trabajador;
    private Manguera manguera;

    @BeforeEach
    void preparar() throws Exception {
        int idOperador = crearUsuario("prueba.operador", "OPERADOR");
        crearUsuario("prueba.dueno", "DUENO");
        int idAdmin = crearUsuario("prueba.admin", "ADMIN");
        trabajador = jdbc.queryForObject("INSERT INTO trabajador (dni, nombres, apellidos) "
                + "VALUES ('99999903', 'Rosa', 'Quispe') RETURNING id", Integer.class);
        jdbc.update("UPDATE usuario SET trabajador_id = ? WHERE id = ?", trabajador, idOperador);
        operador = tokenDe("prueba.operador");
        dueno = tokenDe("prueba.dueno");
        admin = tokenDe("prueba.admin");

        Producto g90 = productos.save(new Producto("T-D-G90", "Gasohol 90", "COMBUSTIBLE", "GAL"));
        PrecioProducto anterior = new PrecioProducto(g90, new BigDecimal("16.50"),
                OffsetDateTime.parse("2026-10-01T00:00:00-05:00"), idAdmin);
        anterior.cerrar(OffsetDateTime.parse("2026-10-10T00:00:00-05:00"));
        precios.saveAndFlush(anterior);
        precios.save(new PrecioProducto(g90, new BigDecimal("17.00"), OffsetDateTime.parse("2026-10-10T00:00:00-05:00"),
                idAdmin));
        Tanque tanque = tanques.save(new Tanque(e01(), "T-D-TQ", g90, new BigDecimal("10000"), new BigDecimal("1500"),
                new BigDecimal("500")));
        Surtidor surtidor = surtidores.save(new Surtidor(islas.save(new Isla(e01(), "T-D-I", "Isla 1")), "T-D-S"));
        manguera = mangueras.save(new Manguera(surtidor, tanque, (short) 2));
    }

    // ---------- 1. registro y confirmación ----------

    @Test
    void elOperadorRegistraUnDespachoYLaApiCalculaPrecioYMonto() throws Exception {
        UUID uuid = UUID.randomUUID();
        despachar(operador, uuid, manguera.getId(), "3.333", null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.uuidDispositivo").value(uuid.toString()))
                .andExpect(jsonPath("$.mangueraNumero").value(2))
                .andExpect(jsonPath("$.surtidor").value("T-D-S"))
                .andExpect(jsonPath("$.isla").value("T-D-I"))
                .andExpect(jsonPath("$.producto").value("Gasohol 90"))
                .andExpect(jsonPath("$.trabajadorId").value(trabajador))
                .andExpect(jsonPath("$.trabajador").value("Rosa Quispe"))
                .andExpect(jsonPath("$.galones").value(3.333))
                .andExpect(jsonPath("$.precioUnitario").value(17.00))
                .andExpect(jsonPath("$.monto").value(56.66))
                .andExpect(jsonPath("$.sincronizadoEn").exists());
    }

    @Test
    void faltanDatosDevuelve400() throws Exception {
        mvc.perform(post(BASE).header("Authorization", "Bearer " + operador)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errores.uuidDispositivo").exists())
                .andExpect(jsonPath("$.errores.mangueraId").exists())
                .andExpect(jsonPath("$.errores.galones").exists());
    }

    /** Valores límite de los galones: mayor que cero, hasta 5 enteros y 3 decimales. */
    @ParameterizedTest(name = "galones {0} → {1}")
    @CsvSource({"0, 400", "-1, 400", "0.0001, 400", "0.001, 201", "99999.999, 201", "100000, 400"})
    void valoresLimiteDeLosGalones(String galones, int esperado) throws Exception {
        despachar(operador, UUID.randomUUID(), manguera.getId(), galones, null).andExpect(status().is(esperado));
    }

    // ---------- 2. reenvío seguro ----------

    @Test
    void reenviarElMismoUuidDevuelveElDespachoGuardadoSinDuplicarlo() throws Exception {
        UUID uuid = UUID.randomUUID();
        int id = idDe(despachar(operador, uuid, manguera.getId(), "10", null).andExpect(status().isCreated()));

        despachar(operador, uuid, manguera.getId(), "10", null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.galones").value(10));
        despachar(operador, uuid, manguera.getId(), "99", null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.galones").value(10));
        assertThat(despachos.findAll().stream().filter(d -> d.getUuidDispositivo().equals(uuid))).hasSize(1);
    }

    // ---------- 3. precio vigente a la hora del despacho ----------

    @ParameterizedTest(name = "despacho a las {0} → precio {1}")
    @CsvSource({
            "2026-10-05T12:00:00-05:00,        16.50, 165.00",
            "2026-10-09T23:59:59.999999-05:00, 16.50, 165.00",
            "2026-10-10T00:00:00-05:00,        17.00, 170.00",
    })
    void elPrecioEsElVigenteALaHoraDelDespacho(String fechaHora, double precio, double monto) throws Exception {
        despachar(operador, UUID.randomUUID(), manguera.getId(), "10", fechaHora)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.precioUnitario").value(precio))
                .andExpect(jsonPath("$.monto").value(monto));
    }

    @Test
    void sinPrecioVigenteALaHoraDelDespachoSeRechaza() throws Exception {
        despachar(operador, UUID.randomUUID(), manguera.getId(), "10", "2026-09-30T23:59:59-05:00")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("El producto Gasohol 90 no tenía precio vigente a esa hora"));
    }

    @Test
    void unaHoraFuturaSoloSeAceptaDentroDelMargenDelReloj() throws Exception {
        String dentro = Fechas.ahora().plusMinutes(4).toString();
        String fuera = Fechas.ahora().plusMinutes(6).toString();
        despachar(operador, UUID.randomUUID(), manguera.getId(), "5", dentro).andExpect(status().isCreated());
        despachar(operador, UUID.randomUUID(), manguera.getId(), "5", fuera).andExpect(status().isUnprocessableContent());
    }

    // ---------- 4. trabajador y manguera ----------

    @Test
    void unUsuarioSinTrabajadorNoRegistraDespachos() throws Exception {
        despachar(admin, UUID.randomUUID(), manguera.getId(), "5", null)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(
                        "Tu usuario no está vinculado a un trabajador; pide al administrador que lo vincule"));
    }

    @Test
    void unTrabajadorInactivoNoRegistraDespachos() throws Exception {
        jdbc.update("UPDATE trabajador SET activo = false WHERE id = ?", trabajador);
        despachar(operador, UUID.randomUUID(), manguera.getId(), "5", null)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("El trabajador Rosa Quispe está inactivo"));
    }

    @Test
    void unaMangueraInactivaOInexistenteNoRegistraDespachos() throws Exception {
        manguera.actualizar(manguera.getTanque(), false);
        mangueras.flush();
        despachar(operador, UUID.randomUUID(), manguera.getId(), "5", null).andExpect(status().isUnprocessableContent());
        despachar(operador, UUID.randomUUID(), 999999, "5", null).andExpect(status().isNotFound());
    }

    @Test
    void elDuenoConsultaPeroNoRegistra() throws Exception {
        despachar(operador, UUID.randomUUID(), manguera.getId(), "8", "2026-10-05T09:00:00-05:00");
        despachar(dueno, UUID.randomUUID(), manguera.getId(), "8", null).andExpect(status().isForbidden());

        mvc.perform(get(BASE).param("fecha", "2026-10-05").param("trabajadorId", String.valueOf(trabajador))
                        .header("Authorization", "Bearer " + dueno))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].monto").value(132.00));
        mvc.perform(get(BASE).param("fecha", "2026-10-06").header("Authorization", "Bearer " + dueno))
                .andExpect(jsonPath("$[?(@.isla=='T-D-I')]").isEmpty());
    }

    @Test
    void unDespachoInexistenteDevuelve404() throws Exception {
        mvc.perform(get(BASE + "/999999999").header("Authorization", "Bearer " + dueno))
                .andExpect(status().isNotFound());
    }

    // ---------- utilidades ----------

    private int crearUsuario(String username, String rol) {
        return usuarios.save(new Usuario(username, null, passwordEncoder.encode(CLAVE),
                roles.findByCodigo(rol).orElseThrow())).getId();
    }

    private String tokenDe(String username) throws Exception {
        return Acceso.token(mvc, jdbc, username, CLAVE);
    }

    private ResultActions despachar(String token, UUID uuid, int mangueraId, String galones, String fechaHora)
            throws Exception {
        return mvc.perform(post(BASE).header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"uuidDispositivo\":\"" + uuid + "\",\"mangueraId\":" + mangueraId + ",\"galones\":"
                        + galones + (fechaHora != null ? ",\"fechaHora\":\"" + fechaHora + "\"" : "") + "}"));
    }

    private static int idDe(ResultActions resultado) throws Exception {
        return JsonPath.read(resultado.andReturn().getResponse().getContentAsString(), "$.id");
    }

    /** La estación principal que crea la migración V2. */
    private Estacion e01() {
        return estaciones.findByCodigo("E01").orElseThrow();
    }
}
