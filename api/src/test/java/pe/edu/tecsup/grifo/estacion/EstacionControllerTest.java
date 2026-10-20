package pe.edu.tecsup.grifo.estacion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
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
import pe.edu.tecsup.grifo.producto.Producto;
import pe.edu.tecsup.grifo.producto.ProductoRepository;
import pe.edu.tecsup.grifo.prueba.Acceso;
import pe.edu.tecsup.grifo.tanque.Tanque;
import pe.edu.tecsup.grifo.tanque.TanqueRepository;
import pe.edu.tecsup.grifo.usuario.RolRepository;
import pe.edu.tecsup.grifo.usuario.Usuario;
import pe.edu.tecsup.grifo.usuario.UsuarioRepository;

/**
 * Pruebas de estaciones y empresa (v2). Criterios:
 * 1. El administrador registra estaciones; código y código SUNAT no se repiten.
 * 2. Islas y tanques pertenecen a una estación: su código se repite entre estaciones, no dentro.
 * 3. Una manguera solo se conecta a un tanque de la misma estación.
 * 4. Los datos de la empresa exigen un RUC válido.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class EstacionControllerTest {

    private static final String CLAVE = "clave-segura-123";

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
    private EstacionRepository estaciones;
    @Autowired
    private ProductoRepository productos;
    @Autowired
    private TanqueRepository tanques;
    @PersistenceContext
    private EntityManager em;

    private String admin;
    private String operador;

    @BeforeEach
    void preparar() throws Exception {
        for (String rol : new String[] {"ADMIN", "OPERADOR"}) {
            usuarios.save(new Usuario("prueba." + rol.toLowerCase(), null, passwordEncoder.encode(CLAVE),
                    roles.findByCodigo(rol).orElseThrow()));
        }
        admin = Acceso.token(mvc, jdbc, "prueba.admin", CLAVE);
        operador = Acceso.token(mvc, jdbc, "prueba.operador", CLAVE);
    }

    // ---------- 1. estaciones ----------

    @Test
    void elAdministradorRegistraUnaEstacionYTodosLaConsultan() throws Exception {
        crearEstacion("t-e02", "0007")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.codigo").value("T-E02"))
                .andExpect(jsonPath("$.codigoSunat").value("0007"))
                .andExpect(jsonPath("$.activo").value(true));

        mvc.perform(get("/api/v1/estaciones").header("Authorization", "Bearer " + operador))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.codigo == 'E01')].codigoSunat").value("0000"))
                .andExpect(jsonPath("$[?(@.codigo == 'T-E02')]").exists());
    }

    @Test
    void unaEstacionNuevaNaceConSusCuatroSeriesSinRepetirLasDeOtras() throws Exception {
        int e02 = idDe(crearEstacion("T-E02", "0007"));
        int e03 = idDe(crearEstacion("T-E03", "0008"));
        em.flush();
        java.util.List<String> deE02 = jdbc.queryForList(
                "SELECT tipo || ':' || serie FROM serie_comprobante WHERE estacion_id = ? ORDER BY tipo, serie",
                String.class, e02);
        assertThat(deE02).hasSize(4);
        assertThat(deE02.get(0)).matches("01:F\\d{3}");
        assertThat(deE02.get(1)).matches("03:B\\d{3}");
        assertThat(deE02.subList(2, 4)).allMatch(s -> s.matches("07:(BC|FC)\\d{2}"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM serie_comprobante WHERE estacion_id IN (?, ?)",
                Integer.class, e02, e03)).isEqualTo(8);
        assertThat(jdbc.queryForObject("SELECT count(DISTINCT serie) FROM serie_comprobante", Integer.class))
                .isEqualTo(jdbc.queryForObject("SELECT count(*) FROM serie_comprobante", Integer.class));
    }

    @Test
    void elCodigoYElCodigoSunatNoSeRepiten() throws Exception {
        crearEstacion("T-E02", "0007").andExpect(status().isCreated());
        crearEstacion("T-E02", "0008").andExpect(status().isConflict());
        crearEstacion("T-E03", "0007").andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Otra estación ya usa el código de establecimiento SUNAT 0007"));
    }

    @Test
    void elCodigoSunatTieneCuatroDigitos() throws Exception {
        crearEstacion("T-E02", "07").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errores.codigoSunat").exists());
    }

    @Test
    void elOperadorNoRegistraEstaciones() throws Exception {
        mvc.perform(post("/api/v1/estaciones").header("Authorization", "Bearer " + operador)
                        .contentType(MediaType.APPLICATION_JSON).content(cuerpoEstacion("T-E02", "0007")))
                .andExpect(status().isForbidden());
    }

    // ---------- 2 y 3. islas, tanques y mangueras por estación ----------

    @Test
    void elMismoCodigoDeIslaSePuedeUsarEnOtraEstacionPeroNoEnLaMisma() throws Exception {
        int e02 = idDe(crearEstacion("T-E02", "0007"));
        crearIsla(Acceso.E01, "T-IX").andExpect(status().isCreated());
        crearIsla(e02, "T-IX").andExpect(status().isCreated())
                .andExpect(jsonPath("$.estacionCodigo").value("T-E02"));
        crearIsla(e02, "T-IX").andExpect(status().isConflict());
    }

    @Test
    void enUnaEstacionInactivaNoSeRegistranIslas() throws Exception {
        int e02 = idDe(crearEstacion("T-E02", "0007"));
        mvc.perform(put("/api/v1/estaciones/" + e02).header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nombre\":\"Cerrada\",\"direccion\":\"Av. Dos 456\",\"activo\":false}"))
                .andExpect(status().isOk());
        crearIsla(e02, "T-IY").andExpect(status().isUnprocessableContent());
    }

    @Test
    void unaMangueraNoSeConectaAUnTanqueDeOtraEstacion() throws Exception {
        int e02 = idDe(crearEstacion("T-E02", "0007"));
        Producto g90 = productos.save(new Producto("T-E-G90", "Gasohol 90", "COMBUSTIBLE", "GAL"));
        Tanque deE01 = tanques.save(new Tanque(estaciones.findByCodigo("E01").orElseThrow(), "T-E-TQ", g90,
                new BigDecimal("10000"), new BigDecimal("1500"), new BigDecimal("500")));
        String isla = mvc.perform(post("/api/v1/islas").header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"estacionId\":" + e02 + ",\"codigo\":\"T-IZ\",\"nombre\":\"Isla\"}"))
                .andReturn().getResponse().getContentAsString();
        int islaId = JsonPath.read(isla, "$.id");
        String conSurtidor = mvc.perform(post("/api/v1/islas/" + islaId + "/surtidores")
                        .header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"codigo\":\"T-SZ\"}"))
                .andReturn().getResponse().getContentAsString();
        int surtidor = JsonPath.read(conSurtidor, "$.surtidores[0].id");

        mvc.perform(post("/api/v1/islas/" + islaId + "/surtidores/" + surtidor + "/mangueras")
                        .header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"numero\":1,\"tanqueId\":" + deE01.getId() + "}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("El tanque T-E-TQ no es de la estación T-E02"));
    }

    // ---------- 4. empresa ----------

    @Test
    void laEmpresaExigeUnRucValido() throws Exception {
        guardarEmpresa("20131312954").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("El RUC 20131312954 no es válido"));
        guardarEmpresa("2013131295").andExpect(status().isBadRequest());
    }

    @Test
    void laEmpresaSeRegistraUnaVezYLuegoSeActualiza() throws Exception {
        jdbc.update("DELETE FROM empresa");
        mvc.perform(get("/api/v1/empresa").header("Authorization", "Bearer " + operador))
                .andExpect(status().isNotFound());
        guardarEmpresa("20131312955").andExpect(status().isOk())
                .andExpect(jsonPath("$.razonSocial").value("Grifos del Sur S.A.C."));
        guardarEmpresa("20600000005").andExpect(status().isOk());

        mvc.perform(get("/api/v1/empresa").header("Authorization", "Bearer " + operador))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ruc").value("20600000005"));
        em.flush();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM empresa", Integer.class))
                .isEqualTo(1);
    }

    // ---------- utilidades ----------

    private ResultActions crearEstacion(String codigo, String codigoSunat) throws Exception {
        return mvc.perform(post("/api/v1/estaciones").header("Authorization", "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON).content(cuerpoEstacion(codigo, codigoSunat)));
    }

    private static String cuerpoEstacion(String codigo, String codigoSunat) {
        return "{\"codigo\":\"" + codigo + "\",\"nombre\":\"Estación " + codigo + "\",\"direccion\":\"Av. Dos 456\","
                + "\"codigoSunat\":\"" + codigoSunat + "\"}";
    }

    private ResultActions crearIsla(int estacionId, String codigo) throws Exception {
        return mvc.perform(post("/api/v1/islas").header("Authorization", "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"estacionId\":" + estacionId + ",\"codigo\":\"" + codigo + "\",\"nombre\":\"Isla\"}"));
    }

    private ResultActions guardarEmpresa(String ruc) throws Exception {
        return mvc.perform(put("/api/v1/empresa").header("Authorization", "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"ruc\":\"" + ruc + "\",\"razonSocial\":\"Grifos del Sur S.A.C.\","
                        + "\"direccionFiscal\":\"Av. Principal 100, Lima\",\"ubigeo\":\"150101\"}"));
    }

    private int idDe(ResultActions resultado) throws Exception {
        return JsonPath.read(resultado.andReturn().getResponse().getContentAsString(), "$.id");
    }
}
