package pe.edu.tecsup.grifo.isla;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.List;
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
import pe.edu.tecsup.grifo.prueba.Acceso;
import pe.edu.tecsup.grifo.prueba.Escenario;
import pe.edu.tecsup.grifo.prueba.Playa;

/**
 * Surtidores y mangueras numerados (docs/v2/backend.md 4.13). Criterios:
 * 1. «Agregar surtidor» crea el siguiente de la isla (S2-I1) y reserva sus 6 números de manguera.
 * 2. Una manguera nueva toma el primer número libre del bloque de su surtidor; máximo 6 por surtidor.
 * 3. Solo se conecta a un ramal libre, activo y de la estación.
 * 4. Reasignar el ramal se permite siempre, aunque tenga ventas: la manguera conserva su código y vende
 *    el combustible del ramal nuevo.
 * 5. Solo se quita el último surtidor de la isla (nunca el S1), sin mangueras y dentro del plazo.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class SurtidoresYManguerasNumeradosTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;

    private Escenario e;
    private String admin;
    private int isla;
    private int s1;

    @BeforeEach
    void preparar() throws Exception {
        e = Escenario.preparar(jdbc, passwordEncoder);
        admin = Escenario.entrar(mvc, "v.admin");
        jdbc.queryForList("SELECT asegurar_islas(?::smallint, 1::smallint)", e.estacion);
        isla = jdbc.queryForObject("SELECT id FROM isla WHERE estacion_id = ? AND numero = 1", Integer.class, e.estacion);
        s1 = jdbc.queryForObject("SELECT id FROM surtidor WHERE isla_id = ? AND numero = 1", Integer.class, isla);
    }

    @Test
    void agregarSurtidorCreaElSiguienteConSuBloque() throws Exception {
        agregarSurtidor().andExpect(status().isCreated())
                .andExpect(jsonPath("$.surtidores[*].codigo", contains("S1-I1", "S2-I1")))
                .andExpect(jsonPath("$.surtidores[*].numero", contains(1, 2)));
    }

    @Test
    void lasManguerasTomanElPrimerNumeroLibreDeSuBloque() throws Exception {
        for (int i = 0; i < 4; i++) {
            conectar(s1, Playa.ramal(jdbc, e.tanque)).andExpect(status().isCreated());
        }
        int s2 = id(agregarSurtidor(), "$.surtidores[1].id");
        conectar(s2, Playa.ramal(jdbc, e.tanque)).andExpect(status().isCreated());
        conectar(s1, Playa.ramal(jdbc, e.tanque)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.surtidores[0].mangueras[*].codigo",
                        contains("M-1-1", "M-2-1", "M-3-1", "M-4-1", "M-5-1")))
                .andExpect(jsonPath("$.surtidores[1].mangueras[*].codigo", contains("M-7-1")));
    }

    @Test
    void laSeptimaMangueraDelSurtidorSeRechaza() throws Exception {
        int primera = 0;
        for (int i = 0; i < 6; i++) {
            int ramal = Playa.ramal(jdbc, e.tanque);
            String respuesta = conectar(s1, ramal).andExpect(status().isCreated()).andReturn().getResponse()
                    .getContentAsString();
            if (i == 0) {
                primera = JsonPath.read(respuesta, "$.surtidores[0].mangueras[0].id");
                actualizar(primera, ramal, false).andExpect(status().isOk());
            }
        }
        conectar(s1, Playa.ramal(jdbc, e.tanque)).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("El surtidor S1-I1 ya tiene sus 6 mangueras"));
    }

    @Test
    void unRamalOcupadoNoSeConectaAOtraManguera() throws Exception {
        int ramal = Playa.ramal(jdbc, e.tanque);
        conectar(s1, ramal).andExpect(status().isCreated());
        conectar(s1, ramal).andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("El ramal " + codigo(ramal) + " ya alimenta la manguera M-1-1"));
    }

    @Test
    void reasignarCambiaRamalTanqueYPrecioYConservaElCodigo() throws Exception {
        int regular = Playa.ramal(jdbc, e.tanque);
        int manguera = id(conectar(s1, regular), "$.surtidores[0].mangueras[0].id");
        jdbc.update("""
                INSERT INTO despacho (uuid_dispositivo, manguera_id, trabajador_id, fecha_hora, galones, precio_unitario,
                                      monto, sincronizado_en)
                VALUES (gen_random_uuid(), ?, (SELECT trabajador_id FROM usuario WHERE id = ?), now(), 2, 16.50, 33, now())
                """, manguera, e.operador);
        int premium = premium();
        actualizar(manguera, premium, true).andExpect(status().isOk())
                .andExpect(jsonPath("$.surtidores[0].mangueras[0].codigo").value("M-1-1"))
                .andExpect(jsonPath("$.surtidores[0].mangueras[0].ramalCodigo").value("P-R-1"))
                .andExpect(jsonPath("$.surtidores[0].mangueras[0].productoNombre").value("Premium"));
        assertThat(jdbc.queryForObject("SELECT tanque_id FROM despacho WHERE manguera_id = ?", Integer.class, manguera))
                .isEqualTo(e.tanque);
        List<String> historial = jdbc.queryForList("SELECT descripcion FROM historial_configuracion "
                + "WHERE entidad = 'MANGUERA' AND entidad_id = ?", String.class, manguera);
        assertThat(historial).contains("Manguera M-1-1 reasignada de " + codigo(regular) + " a P-R-1");
    }

    @Test
    void reactivarSinSuRamalLibreSeRechaza() throws Exception {
        int ramal = Playa.ramal(jdbc, e.tanque);
        int primera = id(conectar(s1, ramal), "$.surtidores[0].mangueras[0].id");
        actualizar(primera, ramal, false).andExpect(status().isOk());
        conectar(s1, ramal).andExpect(status().isCreated());
        actualizar(primera, ramal, true).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("El ramal " + codigo(ramal)
                        + " ya alimenta la manguera M-2-1; reasígnala primero"));
    }

    @Test
    void reactivarSobreUnRamalRetiradoOTanqueInactivoSeRechaza() throws Exception {
        int ramal = Playa.ramal(jdbc, e.tanque);
        int manguera = id(conectar(s1, ramal), "$.surtidores[0].mangueras[0].id");
        actualizar(manguera, ramal, false).andExpect(status().isOk());
        int tanque = jdbc.queryForObject("INSERT INTO tanque (estacion_id, codigo, producto_id, capacidad_gal, "
                + "nivel_minimo_gal, nivel_critico_gal) VALUES (?, 'SM-TQ2', ?, 10000, 1500, 500) RETURNING id",
                Integer.class, e.estacion, e.producto);
        int otro = Playa.ramal(jdbc, tanque);
        mvc.perform(delete("/api/v1/tanques/" + e.tanque + "/ramales/" + ramal).header("Authorization", "Bearer " + admin))
                .andExpect(status().isNoContent());
        actualizar(manguera, ramal, true).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("El ramal " + codigo(ramal) + " está retirado"));
        // Con un ramal activo pero su tanque desactivado mientras la manguera estaba inactiva.
        actualizar(manguera, otro, false).andExpect(status().isOk());
        mvc.perform(put("/api/v1/tanques/" + tanque).header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nivelMinimoGal\":1500,\"nivelCriticoGal\":500,\"activo\":false}"))
                .andExpect(status().isOk());
        actualizar(manguera, otro, true).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("El tanque SM-TQ2 está inactivo"));
    }

    @Test
    void noSeConectaAUnRamalRetiradoNiDeOtraEstacion() throws Exception {
        int retirado = Playa.ramal(jdbc, e.tanque);
        jdbc.update("UPDATE ramal SET activo = false WHERE id = ?", retirado);
        conectar(s1, retirado).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("El ramal " + codigo(retirado) + " está retirado"));
        int tanqueE01 = jdbc.queryForObject("INSERT INTO tanque (estacion_id, codigo, producto_id, capacidad_gal, "
                + "nivel_minimo_gal, nivel_critico_gal) VALUES (?, 'SM-TQ', ?, 10000, 1500, 500) RETURNING id",
                Integer.class, Acceso.E01, e.producto);
        int ajeno = Playa.ramal(jdbc, tanqueE01);
        conectar(s1, ajeno).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("El ramal " + codigo(ajeno) + " no es de la estación "
                        + e.estacionCodigo));
    }

    @Test
    void soloSeQuitaElUltimoSurtidorSinManguerasYNuncaElS1() throws Exception {
        int s2 = id(agregarSurtidor(), "$.surtidores[1].id");
        int s3 = id(agregarSurtidor(), "$.surtidores[2].id");
        quitar(s2).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Solo se puede quitar el último surtidor de la isla (S3-I1)"));
        quitar(s3).andExpect(status().isOk());
        conectar(s2, Playa.ramal(jdbc, e.tanque)).andExpect(status().isCreated());
        quitar(s2).andExpect(status().isUnprocessableContent());
        quitar(s1).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("El surtidor S1-I1 no se quita: toda isla tiene su S1"));
    }

    // ---------- utilidades ----------

    private ResultActions agregarSurtidor() throws Exception {
        return mvc.perform(post("/api/v1/islas/" + isla + "/surtidores").header("Authorization", "Bearer " + admin));
    }

    private ResultActions quitar(int surtidor) throws Exception {
        return mvc.perform(delete("/api/v1/islas/" + isla + "/surtidores/" + surtidor)
                .header("Authorization", "Bearer " + admin));
    }

    private ResultActions conectar(int surtidor, int ramal) throws Exception {
        return mvc.perform(post("/api/v1/islas/" + isla + "/surtidores/" + surtidor + "/mangueras")
                .header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                .content("{\"ramalId\":" + ramal + "}"));
    }

    private ResultActions actualizar(int manguera, int ramal, boolean activo) throws Exception {
        int surtidor = jdbc.queryForObject("SELECT surtidor_id FROM manguera WHERE id = ?", Integer.class, manguera);
        return mvc.perform(put("/api/v1/islas/" + isla + "/surtidores/" + surtidor + "/mangueras/" + manguera)
                .header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                .content("{\"ramalId\":" + ramal + ",\"activo\":" + activo + "}"));
    }

    /** Ramal P-R-1 de un tanque de Premium de la estación del escenario. */
    private int premium() {
        int producto = jdbc.queryForObject("INSERT INTO producto (codigo, nombre, tipo, unidad, letra_ramal) "
                + "VALUES ('SM-PRE', 'Premium', 'COMBUSTIBLE', 'GAL', 'P') RETURNING id", Integer.class);
        jdbc.update("INSERT INTO precio_producto (producto_id, precio, vigente_desde, registrado_por) "
                + "VALUES (?, 19.90, now() - interval '1 day', ?)", producto, e.admin);
        int tanque = jdbc.queryForObject("INSERT INTO tanque (estacion_id, codigo, producto_id, capacidad_gal, "
                + "nivel_minimo_gal, nivel_critico_gal) VALUES (?, 'SM-TQP', ?, 10000, 1500, 500) RETURNING id",
                Integer.class, e.estacion, producto);
        return Playa.ramal(jdbc, tanque);
    }

    private String codigo(int ramal) {
        return jdbc.queryForObject("SELECT codigo FROM ramal WHERE id = ?", String.class, ramal);
    }

    private static int id(ResultActions respuesta, String ruta) throws Exception {
        return JsonPath.read(respuesta.andReturn().getResponse().getContentAsString(), ruta);
    }
}
