package pe.edu.tecsup.grifo.lectura;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.time.LocalDate;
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
import pe.edu.tecsup.grifo.producto.Producto;
import pe.edu.tecsup.grifo.producto.ProductoRepository;
import pe.edu.tecsup.grifo.prueba.Acceso;
import pe.edu.tecsup.grifo.tanque.Ramal;
import pe.edu.tecsup.grifo.tanque.RamalRepository;
import pe.edu.tecsup.grifo.tanque.Tanque;
import pe.edu.tecsup.grifo.tanque.TanqueRepository;
import pe.edu.tecsup.grifo.usuario.RolRepository;
import pe.edu.tecsup.grifo.usuario.Usuario;
import pe.edu.tecsup.grifo.usuario.UsuarioRepository;

/**
 * Pruebas de GRIFO-32. Criterios de aceptación:
 * 1. La lectura se registra por manguera, fecha y turno.
 * 2. Una lectura final menor que la inicial se rechaza con un mensaje claro.
 * 3. No se puede registrar dos veces la misma lectura de un turno.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class LecturaControllerTest {

    private static final String CLAVE = "clave-segura-123";
    private static final String BASE = "/api/v1/lecturas";
    private static final short MANANA = 1;
    private static final short TARDE = 2;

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
    private RamalRepository ramales;
    @Autowired
    private TanqueRepository tanques;
    @Autowired
    private IslaRepository islas;
    @Autowired
    private SurtidorRepository surtidores;
    @Autowired
    private MangueraRepository mangueras;

    private String operador;
    private String dueno;
    private Manguera manguera;
    private final LocalDate hoy = LocalDate.now(Fechas.ZONA);

    @BeforeEach
    void preparar() throws Exception {
        crearUsuario("prueba.operador", "OPERADOR");
        crearUsuario("prueba.dueno", "DUENO");
        operador = tokenDe("prueba.operador");
        dueno = tokenDe("prueba.dueno");

        Producto g90 = productos.save(new Producto("T-L-G90", "Gasohol 90", "COMBUSTIBLE", "GAL"));
        Tanque tanque = tanques.save(new Tanque(e01(), "T-L-TQ", g90, new BigDecimal("10000"), new BigDecimal("1500"),
                new BigDecimal("500")));
        Isla isla = islas.save(new Isla(e01(), "T-L-I", "Isla de prueba"));
        Surtidor surtidor = surtidores.save(new Surtidor(isla, (short) 1));
        manguera = mangueras.save(new Manguera(surtidor, ramales.save(new Ramal(tanque, (short) 1, "TL-R-1")),
                (short) 1));
    }

    // ---------- 1. por manguera, fecha y turno ----------

    @Test
    void elOperadorAbreElTurnoConLaLecturaInicial() throws Exception {
        abrir(operador, manguera.getId(), hoy, MANANA, "1500.250")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.turno").value("Mañana"))
                .andExpect(jsonPath("$.isla").value("T-L-I"))
                .andExpect(jsonPath("$.surtidor").value("S1-IT-L-I"))
                .andExpect(jsonPath("$.mangueraNumero").value(1))
                .andExpect(jsonPath("$.producto").value("Gasohol 90"))
                .andExpect(jsonPath("$.lecturaInicial").value(1500.25))
                .andExpect(jsonPath("$.cerrada").value(false))
                .andExpect(jsonPath("$.galonesDespachados").doesNotExist());
    }

    @Test
    void alCerrarElTurnoSeCalculanLosGalonesDespachados() throws Exception {
        int id = idDe(abrir(operador, manguera.getId(), hoy, MANANA, "1500.250"));
        cerrar(operador, id, "1820.750")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cerrada").value(true))
                .andExpect(jsonPath("$.galonesDespachados").value(320.5));
    }

    @Test
    void elDuenoConsultaLasLecturasDelDiaPorTurno() throws Exception {
        abrir(operador, manguera.getId(), hoy, MANANA, "100").andExpect(status().isCreated());
        abrir(operador, manguera.getId(), hoy, TARDE, "200").andExpect(status().isCreated());

        mvc.perform(get(BASE).param("fecha", hoy.toString()).param("turnoId", String.valueOf(TARDE))
                        .param("mangueraId", String.valueOf(manguera.getId()))
                        .header("Authorization", "Bearer " + dueno))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].turno").value("Tarde"));
    }

    // ---------- 2. la final no puede ser menor que la inicial ----------

    /** Valores límite: la final puede ser igual a la inicial (0 galones), pero no menor. */
    @ParameterizedTest(name = "inicial 1000 · final {0} → {1}")
    @CsvSource({"999.999, 422", "1000, 200", "1000.001, 200"})
    void laLecturaFinalNoPuedeSerMenorQueLaInicial(String lecturaFinal, int esperado) throws Exception {
        int id = idDe(abrir(operador, manguera.getId(), hoy, MANANA, "1000"));
        cerrar(operador, id, lecturaFinal).andExpect(status().is(esperado));
    }

    @Test
    void elMensajeDeLecturaMenorEsClaro() throws Exception {
        int id = idDe(abrir(operador, manguera.getId(), hoy, MANANA, "1000"));
        cerrar(operador, id, "900")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("La lectura final (900) no puede ser menor que la inicial (1000)"));
    }

    @Test
    void unaLecturaCerradaNoSeVuelveACerrar() throws Exception {
        int id = idDe(abrir(operador, manguera.getId(), hoy, MANANA, "1000"));
        cerrar(operador, id, "1100").andExpect(status().isOk());
        cerrar(operador, id, "1200").andExpect(status().isUnprocessableContent());
    }

    // ---------- 3. no se repite la lectura de un turno ----------

    @Test
    void noSeRegistraDosVecesLaMismaMangueraFechaYTurno() throws Exception {
        abrir(operador, manguera.getId(), hoy, MANANA, "1000").andExpect(status().isCreated());
        abrir(operador, manguera.getId(), hoy, MANANA, "1001")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Dato duplicado"));
        abrir(operador, manguera.getId(), hoy, TARDE, "1001").andExpect(status().isCreated());
    }

    // ---------- otras reglas ----------

    @Test
    void noSeRegistranLecturasDeUnaFechaFutura() throws Exception {
        abrir(operador, manguera.getId(), hoy.plusDays(1), MANANA, "1000").andExpect(status().isUnprocessableContent());
    }

    @Test
    void unaMangueraInactivaNoRegistraLecturas() throws Exception {
        manguera.actualizar(manguera.getTanque(), false);
        abrir(operador, manguera.getId(), hoy, MANANA, "1000").andExpect(status().isUnprocessableContent());
    }

    @Test
    void unTurnoOMangueraInexistentesDevuelven404() throws Exception {
        abrir(operador, manguera.getId(), hoy, (short) 99, "1000").andExpect(status().isNotFound());
        abrir(operador, 999999, hoy, MANANA, "1000").andExpect(status().isNotFound());
    }

    @Test
    void unaLecturaNegativaDevuelve400() throws Exception {
        abrir(operador, manguera.getId(), hoy, MANANA, "-1")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errores.lecturaInicial").exists());
    }

    @Test
    void elDuenoNoRegistraLecturas() throws Exception {
        abrir(dueno, manguera.getId(), hoy, MANANA, "1000").andExpect(status().isForbidden());
    }

    // ---------- utilidades ----------

    private void crearUsuario(String username, String rol) {
        usuarios.save(new Usuario(username, null, passwordEncoder.encode(CLAVE),
                roles.findByCodigo(rol).orElseThrow()));
    }

    private String tokenDe(String username) throws Exception {
        return Acceso.token(mvc, jdbc, username, CLAVE);
    }

    private ResultActions abrir(String token, int mangueraId, LocalDate fecha, short turno, String inicial)
            throws Exception {
        return mvc.perform(post(BASE).header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"mangueraId\":" + mangueraId + ",\"fecha\":\"" + fecha + "\",\"turnoId\":" + turno
                        + ",\"lecturaInicial\":" + inicial + "}"));
    }

    private ResultActions cerrar(String token, int id, String lecturaFinal) throws Exception {
        return mvc.perform(put(BASE + "/" + id + "/final").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"lecturaFinal\":" + lecturaFinal + "}"));
    }

    private static int idDe(ResultActions resultado) throws Exception {
        return JsonPath.read(resultado.andReturn().getResponse().getContentAsString(), "$.id");
    }

    /** La estación principal que crea la migración V2. */
    private Estacion e01() {
        return estaciones.findByCodigo("E01").orElseThrow();
    }
}
