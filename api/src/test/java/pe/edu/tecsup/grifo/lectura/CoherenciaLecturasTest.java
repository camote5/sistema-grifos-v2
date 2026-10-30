package pe.edu.tecsup.grifo.lectura;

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
 * Pruebas de GRIFO-33: el contómetro de una manguera solo avanza. Criterios de aceptación:
 * 1. Una lectura inicial no puede ser menor que la final del turno anterior de la misma manguera
 *    (o que su inicial, si ese turno sigue abierto), aunque el turno anterior sea del día previo.
 * 2. Si ya existe un turno posterior, ninguna lectura puede superar su inicial.
 * 3. La regla es por manguera: otra manguera no se ve afectada.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class CoherenciaLecturasTest {

    private static final String CLAVE = "clave-segura-123";
    private static final String BASE = "/api/v1/lecturas";
    private static final short MANANA = 1;
    private static final short TARDE = 2;
    private static final short NOCHE = 3;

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
    private RamalRepository ramales;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private TanqueRepository tanques;
    @Autowired
    private IslaRepository islas;
    @Autowired
    private SurtidorRepository surtidores;
    @Autowired
    private MangueraRepository mangueras;

    private String operador;
    private int manguera;
    private int otraManguera;
    private final LocalDate hoy = LocalDate.now(Fechas.ZONA);
    private final LocalDate ayer = hoy.minusDays(1);

    @BeforeEach
    void preparar() throws Exception {
        usuarios.save(new Usuario("prueba.operador", null, passwordEncoder.encode(CLAVE),
                roles.findByCodigo("OPERADOR").orElseThrow()));
        operador = Acceso.token(mvc, jdbc, "prueba.operador", CLAVE);

        Producto g90 = productos.save(new Producto("T-C-G90", "Gasohol 90", "COMBUSTIBLE", "GAL"));
        Tanque tanque = tanques.save(new Tanque(e01(), "T-C-TQ", g90, new BigDecimal("10000"), new BigDecimal("1500"),
                new BigDecimal("500")));
        Surtidor surtidor = surtidores.save(new Surtidor(islas.save(new Isla(e01(), "T-C-I", "Isla de prueba")), (short) 1));
        manguera = mangueras.save(new Manguera(surtidor, ramales.save(new Ramal(tanque, (short) 1, "TC-R-1")),
                (short) 1)).getId();
        otraManguera = mangueras.save(new Manguera(surtidor, ramales.save(new Ramal(tanque, (short) 2, "TC-R-2")),
                (short) 2)).getId();
    }

    // ---------- 1. no menor que el turno anterior ----------

    /** Valores límite contra la final del turno anterior (1500). */
    @ParameterizedTest(name = "inicial {0} tras una final de 1500 → {1}")
    @CsvSource({"1499.999, 422", "1500, 201", "1500.001, 201"})
    void laInicialNoBajaDeLaFinalDelTurnoAnterior(String inicial, int esperado) throws Exception {
        cerrar(idDe(abrir(manguera, ayer, MANANA, "1000")), "1500").andExpect(status().isOk());
        abrir(manguera, ayer, TARDE, inicial).andExpect(status().is(esperado));
    }

    @Test
    void elMensajeIndicaElTurnoAnteriorYSuLectura() throws Exception {
        cerrar(idDe(abrir(manguera, ayer, MANANA, "1000")), "1500");
        abrir(manguera, ayer, TARDE, "1400")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("La lectura inicial (1400) no puede ser menor que la lectura "
                        + "final del turno anterior (1500, turno Mañana del " + ayer + ")"));
    }

    @Test
    void elTurnoAnteriorPuedeSerLaNocheDelDiaPrevio() throws Exception {
        cerrar(idDe(abrir(manguera, ayer, NOCHE, "1800")), "2000");
        abrir(manguera, hoy, MANANA, "1999.999").andExpect(status().isUnprocessableContent());
        abrir(manguera, hoy, MANANA, "2000").andExpect(status().isCreated());
    }

    @Test
    void siElTurnoAnteriorSigueAbiertoSeComparaConSuInicial() throws Exception {
        abrir(manguera, ayer, MANANA, "1000").andExpect(status().isCreated());
        abrir(manguera, ayer, TARDE, "999")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("La lectura inicial (999) no puede ser menor que la lectura "
                        + "inicial del turno anterior (1000, turno Mañana del " + ayer + ")"));
        abrir(manguera, ayer, TARDE, "1000").andExpect(status().isCreated());
    }

    // ---------- 2. no mayor que el turno siguiente ----------

    @Test
    void alRegistrarUnTurnoAtrasadoNoSuperaElSiguiente() throws Exception {
        abrir(manguera, ayer, TARDE, "3000").andExpect(status().isCreated());
        abrir(manguera, ayer, MANANA, "3000.001")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("La lectura inicial (3000.001) no puede ser mayor que la "
                        + "lectura inicial del turno siguiente (3000, turno Tarde del " + ayer + ")"));
        int id = idDe(abrir(manguera, ayer, MANANA, "2500"));

        cerrar(id, "3000.001").andExpect(status().isUnprocessableContent());
        cerrar(id, "3000").andExpect(status().isOk());
    }

    // ---------- 3. por manguera ----------

    @Test
    void laReglaNoMezclaMangueras() throws Exception {
        cerrar(idDe(abrir(manguera, ayer, MANANA, "1000")), "1500");
        abrir(otraManguera, ayer, TARDE, "10").andExpect(status().isCreated());
    }

    @Test
    void laPrimeraLecturaDeUnaMangueraNoTieneReferencia() throws Exception {
        abrir(manguera, ayer, NOCHE, "0").andExpect(status().isCreated());
    }

    // ---------- utilidades ----------

    private ResultActions abrir(int mangueraId, LocalDate fecha, short turno, String inicial) throws Exception {
        return mvc.perform(post(BASE).header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"mangueraId\":" + mangueraId + ",\"fecha\":\"" + fecha + "\",\"turnoId\":" + turno
                        + ",\"lecturaInicial\":" + inicial + "}"));
    }

    private ResultActions cerrar(int id, String lecturaFinal) throws Exception {
        return mvc.perform(put(BASE + "/" + id + "/final").header("Authorization", "Bearer " + operador)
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
