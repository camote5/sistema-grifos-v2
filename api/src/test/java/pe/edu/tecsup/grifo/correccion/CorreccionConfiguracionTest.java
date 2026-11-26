package pe.edu.tecsup.grifo.correccion;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import org.hamcrest.Matchers;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.prueba.Acceso;
import pe.edu.tecsup.grifo.usuario.RolRepository;
import pe.edu.tecsup.grifo.usuario.Usuario;
import pe.edu.tecsup.grifo.usuario.UsuarioRepository;

/**
 * Corregir errores de configuración (docs/v2/backend.md, 4.11):
 * 1. Isla, surtidor, manguera, tanque y producto se modifican o eliminan en la primera hora.
 * 2. Pasada la hora o con movimientos, solo se activan o desactivan.
 * 3. Se elimina de abajo hacia arriba: nada con dependientes.
 * 4. Cada alta, modificación y eliminación queda en el historial, con quién y los datos.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class CorreccionConfiguracionTest {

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
    private EntityManager entityManager;

    private String admin;
    private String operador;
    private int producto;
    private int tanque;
    private int isla;
    private int surtidor;
    private int manguera;

    @BeforeEach
    void preparar() throws Exception {
        usuarios.save(new Usuario("prueba.admin", null, passwordEncoder.encode(CLAVE),
                roles.findByCodigo("ADMIN").orElseThrow()));
        usuarios.save(new Usuario("prueba.operador", null, passwordEncoder.encode(CLAVE),
                roles.findByCodigo("OPERADOR").orElseThrow()));
        admin = Acceso.token(mvc, jdbc, "prueba.admin", CLAVE);
        operador = Acceso.token(mvc, jdbc, "prueba.operador", CLAVE);

        // Un combustible sin clave del catálogo (anterior a V30): la API ya no los crea, y solo así se le corrigen
        // código y unidad. Uno enlazado al catálogo no cambia esos datos (CatalogoDeCombustiblesTest).
        producto = jdbc.queryForObject("INSERT INTO producto (codigo, nombre, tipo, unidad, letra_ramal) "
                + "VALUES ('T-GNV', 'GNV', 'COMBUSTIBLE', 'GAL', 'N') RETURNING id", Integer.class);
        jdbc.update("INSERT INTO precio_producto (producto_id, precio, vigente_desde, registrado_por) VALUES "
                + "(?, 1.65, now(), (SELECT id FROM usuario WHERE username = 'prueba.admin'))", producto);
        tanque = idDe(enviar(post("/api/v1/tanques"), "{\"estacionId\":" + Acceso.E01 + ",\"codigo\":\"T-TQ1\","
                + "\"productoId\":" + producto + ",\"capacidadGal\":5000,\"nivelMinimoGal\":800,\"nivelCriticoGal\":300,\"ramales\":2}"));
        // La isla siguiente de la estación (V14): I-07, «Isla 7».
        isla = idDe(enviar(post("/api/v1/islas"), "{\"estacionId\":" + Acceso.E01 + "}"));
        // La isla nace con S1 (V15); se agrega S2, que es el que se corrige y elimina.
        String conSurtidor = mvc.perform(post("/api/v1/islas/" + isla + "/surtidores").header("Authorization", "Bearer " + admin))
                .andReturn().getResponse().getContentAsString();
        surtidor = JsonPath.read(conSurtidor, "$.surtidores[1].id");
        String conManguera = enviar(post(rutaSurtidor() + "/mangueras"), "{\"ramalId\":" + ramal(1) + "}")
                .andReturn().getResponse().getContentAsString();
        manguera = JsonPath.read(conManguera, "$.surtidores[1].mangueras[0].id");
    }

    // ---------- 1. dentro de la primera hora ----------

    @Test
    void unErrorDeRegistroSeCorrigeDentroDeLaPrimeraHora() throws Exception {
        enviar(put("/api/v1/productos/" + producto), "{\"codigo\":\"T-GNV2\",\"unidad\":\"M3\",\"nombre\":\"GNV vehicular\",\"activo\":true}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.codigo").value("T-GNV2"))
                .andExpect(jsonPath("$.unidad").value("M3"))
                .andExpect(jsonPath("$.creadoEn").exists());
        enviar(put("/api/v1/tanques/" + tanque), "{\"codigo\":\"T-TQ9\",\"capacidadGal\":6000,"
                + "\"nivelMinimoGal\":800,\"nivelCriticoGal\":300,\"activo\":true}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.codigo").value("T-TQ9"))
                .andExpect(jsonPath("$.capacidadGal").value(6000));
        // El código de una isla numerada no se corrige (V14); su nombre sí.
        enviar(put("/api/v1/islas/" + isla), "{\"nombre\":\"Isla norte\",\"activo\":true}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.codigo").value("I-07"))
                .andExpect(jsonPath("$.nombre").value("Isla norte"));
        // El código del surtidor y el número de la manguera los pone el sistema (V15); el ramal se reasigna.
        enviar(put(rutaSurtidor()), "{\"activo\":true}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.surtidores[1].codigo").value("S2-I7"));
        enviar(put(rutaManguera()), "{\"ramalId\":" + ramal(2) + ",\"activo\":true}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.surtidores[1].mangueras[0].numero").value(7))
                .andExpect(jsonPath("$.surtidores[1].mangueras[0].ramalCodigo").value("N-R-2"));
    }

    // ---------- 2. pasada la hora o con movimientos ----------

    @Test
    void pasadaLaHoraSoloSeActivaODesactiva() throws Exception {
        jdbc.update("UPDATE isla SET creado_en = now() - interval '61 minutes' WHERE id = ?", isla);
        entityManager.clear();  // la prueba comparte la transacción: que la isla se lea de nuevo

        enviar(put("/api/v1/islas/" + isla), "{\"nombre\":\"Otro nombre\",\"activo\":true}")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("La isla I-07 se registró hace más de 60 minutos: solo se puede desactivar"));
        enviar(put("/api/v1/islas/" + isla), "{\"nombre\":\"Isla 7\",\"activo\":false}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activo").value(false));
        mvc.perform(delete("/api/v1/islas/" + isla).header("Authorization", "Bearer " + admin))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    void conMovimientosNoSeCorrigeAunqueEsteDentroDeLaHora() throws Exception {
        jdbc.update("INSERT INTO medicion_tanque (tanque_id, volumen_gal, origen) VALUES (?, 1200, 'MANUAL')", tanque);

        enviar(put("/api/v1/tanques/" + tanque), "{\"capacidadGal\":9000,\"nivelMinimoGal\":800,"
                + "\"nivelCriticoGal\":300,\"activo\":true}")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("El tanque T-TQ1 ya tiene movimientos: solo se puede desactivar"));
        // El tanque mueve también a su producto: ya no se le cambia la unidad.
        enviar(put("/api/v1/productos/" + producto), "{\"unidad\":\"M3\",\"nombre\":\"GNV\",\"activo\":true}")
                .andExpect(status().isUnprocessableContent());
        // Los niveles de alerta sí se ajustan siempre.
        enviar(put("/api/v1/tanques/" + tanque), "{\"nivelMinimoGal\":900,\"nivelCriticoGal\":300,\"activo\":true}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nivelMinimoGal").value(900));
    }

    // ---------- 3. eliminar de abajo hacia arriba ----------

    @Test
    void seEliminaDeAbajoHaciaArriba() throws Exception {
        mvc.perform(delete("/api/v1/islas/" + isla).header("Authorization", "Bearer " + admin))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("La isla I-07 tiene mangueras: elimínalos primero"));
        mvc.perform(delete("/api/v1/tanques/" + tanque).header("Authorization", "Bearer " + admin))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("El tanque T-TQ1 tiene mangueras conectadas: elimínalos primero"));

        mvc.perform(delete(rutaManguera()).header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.surtidores[1].mangueras.length()").value(0));
        mvc.perform(delete(rutaSurtidor()).header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.surtidores.length()").value(1));
        mvc.perform(delete("/api/v1/islas/" + isla).header("Authorization", "Bearer " + admin))
                .andExpect(status().isNoContent());
        mvc.perform(delete("/api/v1/tanques/" + tanque).header("Authorization", "Bearer " + admin))
                .andExpect(status().isNoContent());
        mvc.perform(delete("/api/v1/productos/" + producto).header("Authorization", "Bearer " + admin))
                .andExpect(status().isNoContent());

        mvc.perform(get("/api/v1/islas/" + isla).header("Authorization", "Bearer " + admin))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/productos/" + producto).header("Authorization", "Bearer " + admin))
                .andExpect(status().isNotFound());
    }

    @Test
    void soloElAdministradorCorrigeYElimina() throws Exception {
        mvc.perform(delete(rutaManguera()).header("Authorization", "Bearer " + operador))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/historial-configuracion").header("Authorization", "Bearer " + operador))
                .andExpect(status().isForbidden());
    }

    // ---------- 4. historial ----------

    @Test
    void cadaCambioQuedaEnElHistorialConQuienYLosDatos() throws Exception {
        enviar(put("/api/v1/islas/" + isla), "{\"nombre\":\"Isla norte\",\"activo\":true}");
        mvc.perform(delete(rutaManguera()).header("Authorization", "Bearer " + admin));

        mvc.perform(get("/api/v1/historial-configuracion").param("entidad", "ISLA").param("entidadId", "" + isla)
                        .header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].accion").value("MODIFICAR"))
                .andExpect(jsonPath("$[0].usuario").value("prueba.admin"))
                .andExpect(jsonPath("$[0].antes.nombre").value("Isla 7"))
                .andExpect(jsonPath("$[0].despues.nombre").value("Isla norte"))
                .andExpect(jsonPath("$[1].accion").value("CREAR"));
        mvc.perform(get("/api/v1/historial-configuracion").param("entidad", "MANGUERA")
                        .header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$[0].accion").value("ELIMINAR"))
                .andExpect(jsonPath("$[0].antes.tanque").value("T-TQ1"))
                .andExpect(jsonPath("$[0].despues").value(Matchers.nullValue()));
    }

    @Test
    void unCambioSinDiferenciasNoSeRegistra() throws Exception {
        enviar(put("/api/v1/islas/" + isla), "{\"nombre\":\"Isla 7\",\"activo\":true}").andExpect(status().isOk());

        mvc.perform(get("/api/v1/historial-configuracion").param("entidad", "ISLA").param("entidadId", "" + isla)
                        .header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.length()").value(1));
    }

    private String rutaSurtidor() {
        return "/api/v1/islas/" + isla + "/surtidores/" + surtidor;
    }

    private String rutaManguera() {
        return rutaSurtidor() + "/mangueras/" + manguera;
    }

    /** Ramal n del tanque de la prueba (N-R-n). */
    private int ramal(int numero) {
        return jdbc.queryForObject("SELECT id FROM ramal WHERE tanque_id = ? AND numero = ?", Integer.class, tanque, numero);
    }

    private ResultActions enviar(MockHttpServletRequestBuilder peticion, String cuerpo) throws Exception {
        return mvc.perform(peticion.header("Authorization", "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo));
    }

    private static int idDe(ResultActions resultado) throws Exception {
        return JsonPath.read(resultado.andReturn().getResponse().getContentAsString(), "$.id");
    }
}
