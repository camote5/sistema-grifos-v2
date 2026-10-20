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
import pe.edu.tecsup.grifo.tanque.Tanque;
import pe.edu.tecsup.grifo.tanque.TanqueRepository;
import pe.edu.tecsup.grifo.usuario.RolRepository;
import pe.edu.tecsup.grifo.usuario.Usuario;
import pe.edu.tecsup.grifo.usuario.UsuarioRepository;

/**
 * Prueba de escenario de GRIFO-29: una jornada completa de inventario, por HTTP y contra la base.
 *
 * Grifo con dos tanques de 10 000 gal (mínimo 2 000, crítico 1 000), G90 y DB5, cada uno con dos
 * mangueras. Se sigue el stock y el nivel a lo largo del día del 14 de octubre de 2026, y al cierre
 * se mide cada tanque: G90 cuadra exacto y DB5 tiene un faltante. Los despachos van por SQL
 * porque su API es de GRIFO-38.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class JornadaInventarioTest {

    private static final String CLAVE = "clave-segura-123";
    private static final String DIA = "2026-10-14T";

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
    private int g90;
    private int db5;
    private int trabajador;
    private int[] manguerasG90;
    private int[] manguerasDb5;

    @BeforeEach
    void prepararElGrifo() throws Exception {
        usuarios.save(new Usuario("prueba.admin", null, passwordEncoder.encode(CLAVE),
                roles.findByCodigo("ADMIN").orElseThrow()));
        admin = JsonPath.read(mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"prueba.admin\",\"password\":\"" + CLAVE + "\"}"))
                .andReturn().getResponse().getContentAsString(), "$.token");
        g90 = tanque("T-J-G90", productos.save(new Producto("T-J-G90", "Gasohol 90", "COMBUSTIBLE", "GAL")));
        db5 = tanque("T-J-DB5", productos.save(new Producto("T-J-DB5", "Diésel B5", "COMBUSTIBLE", "GAL")));
        trabajador = jdbc.queryForObject("INSERT INTO trabajador (dni, nombres, apellidos) "
                + "VALUES ('99999904', 'Prueba', 'Jornada') RETURNING id", Integer.class);
        int isla = jdbc.queryForObject("INSERT INTO isla (estacion_id, codigo, nombre) VALUES ((SELECT id FROM estacion WHERE codigo = 'E01'), 'T-J-I', 'Isla') RETURNING id",
                Integer.class);
        int surtidor = jdbc.queryForObject("INSERT INTO surtidor (isla_id, codigo) VALUES (?, 'T-J-S') RETURNING id",
                Integer.class, isla);
        manguerasG90 = new int[] {manguera(surtidor, g90, 1), manguera(surtidor, g90, 2)};
        manguerasDb5 = new int[] {manguera(surtidor, db5, 3), manguera(surtidor, db5, 4)};
    }

    @Test
    void unaJornadaCompletaCuadraElStockYDetectaElFaltante() throws Exception {
        // 06:00 — llegan las cisternas
        recibir(g90, "G-0614-1", "6000", "06:00").andExpect(status().isCreated());
        recibir(db5, "G-0614-1", "5000", "06:00").andExpect(status().isCreated());
        // 06:30 — medición de apertura: lo que dice el stock teórico
        medir(g90, "6000", "06:30").andExpect(status().isCreated());
        medir(db5, "5000", "06:30").andExpect(status().isCreated());

        // Turno mañana: despachos por las dos mangueras de cada tanque
        despachar(manguerasG90[0], "1500.250", "09:00");
        despachar(manguerasG90[1], "1499.750", "11:00");
        despachar(manguerasDb5[0], "2000", "10:00");
        despachar(manguerasDb5[1], "1000", "13:00");
        stock(g90).andExpect(jsonPath("$.stockGal").value(3000)).andExpect(jsonPath("$.nivel").value("NORMAL"));
        stock(db5).andExpect(jsonPath("$.stockGal").value(2000)).andExpect(jsonPath("$.nivel").value("BAJO"));

        // Turno tarde: DB5 baja hasta el crítico; G90 recibe otra cisterna
        despachar(manguerasDb5[0], "1000", "16:00");
        recibir(g90, "G-0614-2", "4000", "17:00").andExpect(status().isCreated());
        stock(db5).andExpect(jsonPath("$.stockGal").value(1000)).andExpect(jsonPath("$.nivel").value("CRITICO"));
        stock(g90).andExpect(jsonPath("$.stockGal").value(7000)).andExpect(jsonPath("$.porcentaje").value(70.0));

        // Una tercera cisterna no entra: G90 solo tiene 3 000 gal libres
        recibir(g90, "G-0614-3", "3000.001", "18:00").andExpect(status().isUnprocessableContent());

        // 22:00 — medición de cierre: G90 cuadra exacto, a DB5 le faltan 12.5 gal
        medir(g90, "7000", "22:00").andExpect(status().isCreated());
        medir(db5, "987.5", "22:00").andExpect(status().isCreated());

        merma(g90).andExpect(jsonPath("$.teoricoGal").value(7000))
                .andExpect(jsonPath("$.mermaGal").value(0))
                .andExpect(jsonPath("$.porcentaje").value(0.00));
        // DB5: 5 000 − 4 000 = 1 000 teórico; medido 987.5; merma 12.5 = 1.25 %
        merma(db5).andExpect(jsonPath("$.inicialGal").value(5000))
                .andExpect(jsonPath("$.entradasGal").value(0))
                .andExpect(jsonPath("$.salidasGal").value(4000))
                .andExpect(jsonPath("$.mermaGal").value(12.5))
                .andExpect(jsonPath("$.porcentaje").value(1.25));

        // El listado de mermas trae los dos tanques del grifo
        mvc.perform(get("/api/v1/tanques/merma").param("fecha", "2026-10-14").header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$[?(@.tanque=='T-J-G90')].mermaGal").value(0.0))
                .andExpect(jsonPath("$[?(@.tanque=='T-J-DB5')].mermaGal").value(12.5));
    }

    @Test
    void laMermaDeUnDiaNoMezclaLasMedicionesDelSiguiente() throws Exception {
        recibir(g90, "G-0614-4", "5000", "06:00");
        medir(g90, "5000", "06:30");
        despachar(manguerasG90[0], "1000", "12:00");
        medir(g90, "3995", "22:00");
        // Al día siguiente se mide de nuevo, con otra diferencia
        jdbc.update("INSERT INTO medicion_tanque (tanque_id, fecha_hora, volumen_gal, origen) VALUES (?, ?, 3900, 'MANUAL')",
                g90, OffsetDateTime.parse("2026-10-15T06:00:00-05:00"));

        mvc.perform(get("/api/v1/tanques/" + g90 + "/merma").param("fecha", "2026-10-14")
                        .header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.hasta").value("2026-10-14T22:00:00-05:00"))
                .andExpect(jsonPath("$.mermaGal").value(5));
    }

    // ---------- utilidades ----------

    private int tanque(String codigo, Producto producto) {
        return tanques.save(new Tanque(e01(), codigo, producto, new BigDecimal("10000"), new BigDecimal("2000"),
                new BigDecimal("1000"))).getId();
    }

    private int manguera(int surtidor, int tanque, int numero) {
        return jdbc.queryForObject("INSERT INTO manguera (surtidor_id, tanque_id, numero) VALUES (?, ?, ?) RETURNING id",
                Integer.class, surtidor, tanque, numero);
    }

    private void despachar(int manguera, String galones, String hora) {
        BigDecimal gal = new BigDecimal(galones);
        jdbc.update("INSERT INTO despacho (uuid_dispositivo, manguera_id, trabajador_id, fecha_hora, galones, "
                        + "precio_unitario, monto) VALUES (?, ?, ?, ?, ?, 16.50, ?)",
                UUID.randomUUID(), manguera, trabajador, OffsetDateTime.parse(DIA + hora + ":00-05:00"), gal,
                gal.multiply(new BigDecimal("16.50")));
    }

    private ResultActions recibir(int tanque, String guia, String volumen, String hora) throws Exception {
        return mvc.perform(post("/api/v1/recepciones").header("Authorization", "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"tanqueId\":" + tanque + ",\"guiaRemision\":\""
                        + guia + "\",\"volumenGal\":" + volumen + ",\"fechaHora\":\"" + DIA + hora + ":00-05:00\"}"));
    }

    private ResultActions medir(int tanque, String volumen, String hora) throws Exception {
        return mvc.perform(post("/api/v1/mediciones").header("Authorization", "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"tanqueId\":" + tanque + ",\"volumenGal\":"
                        + volumen + ",\"fechaHora\":\"" + DIA + hora + ":00-05:00\"}"));
    }

    private ResultActions stock(int tanque) throws Exception {
        return mvc.perform(get("/api/v1/tanques/" + tanque + "/stock").header("Authorization", "Bearer " + admin));
    }

    private ResultActions merma(int tanque) throws Exception {
        return mvc.perform(get("/api/v1/tanques/" + tanque + "/merma").header("Authorization", "Bearer " + admin));
    }

    /** La estación principal que crea la migración V2. */
    private Estacion e01() {
        return estaciones.findByCodigo("E01").orElseThrow();
    }
}
