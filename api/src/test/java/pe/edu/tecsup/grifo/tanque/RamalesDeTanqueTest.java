package pe.edu.tecsup.grifo.tanque;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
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
import pe.edu.tecsup.grifo.prueba.Escenario;

/**
 * Ramales de cada tanque (docs/v2/backend.md 4.13). Criterios:
 * 1. El tanque declara cuántos ramales tiene; cada uno recibe un código fijo <letra>-R-<n>, con n
 *    correlativo por combustible en la estación aunque haya varios tanques.
 * 2. Subir la cantidad agrega los siguientes números; nadie se renumera. Bajarla no: se retira un ramal libre.
 * 3. Un ramal retirado no se reutiliza; uno que alimenta una manguera activa no se retira.
 * 4. Un combustible nuevo exige una letra libre; el de un tanque con ramales no se corrige.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class RamalesDeTanqueTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;

    private Escenario e;
    private String admin;
    private int premium;

    @BeforeEach
    void preparar() throws Exception {
        e = Escenario.preparar(jdbc, passwordEncoder);
        admin = Escenario.entrar(mvc, "v.admin");
        premium = crearCombustible("RT-PRE", "Premium", "P");
    }

    @Test
    void unTanqueNaceConSusRamalesNumeradosPorCombustible() throws Exception {
        crearTanque("RT-1", premium, 3).andExpect(status().isCreated())
                .andExpect(jsonPath("$.ramales[*].codigo", contains("P-R-1", "P-R-2", "P-R-3")));
        crearTanque("RT-2", premium, 2).andExpect(status().isCreated())
                .andExpect(jsonPath("$.ramales[*].codigo", contains("P-R-4", "P-R-5")));
    }

    @Test
    void subirRamalesTomaElSiguienteNumeroSinRenumerar() throws Exception {
        int primero = id(crearTanque("RT-1", premium, 3));
        int segundo = id(crearTanque("RT-2", premium, 2));
        cambiarRamales(primero, 4).andExpect(status().isOk())
                .andExpect(jsonPath("$.ramales[*].codigo", contains("P-R-1", "P-R-2", "P-R-3", "P-R-6")));
        mvc.perform(get("/api/v1/tanques/" + segundo).header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.ramales[*].codigo", contains("P-R-4", "P-R-5")));
    }

    @Test
    void bajarLaCantidadSeRechaza() throws Exception {
        int tanque = id(crearTanque("RT-1", premium, 3));
        cambiarRamales(tanque, 2).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Para quitar ramales, retira uno libre"));
    }

    @Test
    void retirarUnRamalLibreLoDesactivaYNoSeReutiliza() throws Exception {
        int tanque = id(crearTanque("RT-1", premium, 3));
        mvc.perform(delete("/api/v1/tanques/" + tanque + "/ramales/" + ramal("P-R-3"))
                .header("Authorization", "Bearer " + admin)).andExpect(status().isNoContent());
        cambiarRamales(tanque, 3).andExpect(status().isOk())
                .andExpect(jsonPath("$.ramales[?(@.activo == true)].codigo", contains("P-R-1", "P-R-2", "P-R-4")))
                .andExpect(jsonPath("$.ramales[?(@.activo == false)].codigo", contains("P-R-3")));
    }

    @Test
    void noSeRetiraUnRamalConMangueraActiva() throws Exception {
        int tanque = id(crearTanque("RT-1", premium, 1));
        conectar("P-R-1", tanque);
        mvc.perform(delete("/api/v1/tanques/" + tanque + "/ramales/" + ramal("P-R-1"))
                        .header("Authorization", "Bearer " + admin))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("El ramal P-R-1 alimenta la manguera M-2-V-I1: no se retira"));
    }

    @Test
    void elListadoDeLibresExcluyeOcupadosRetiradosYDeTanqueInactivo() throws Exception {
        int activo = id(crearTanque("RT-1", premium, 3));
        conectar("P-R-1", activo);
        mvc.perform(delete("/api/v1/tanques/" + activo + "/ramales/" + ramal("P-R-2"))
                .header("Authorization", "Bearer " + admin)).andExpect(status().isNoContent());
        int inactivo = id(crearTanque("RT-2", premium, 1));
        mvc.perform(put("/api/v1/tanques/" + inactivo).header("Authorization", "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"nivelMinimoGal\":1500,\"nivelCriticoGal\":500,\"activo\":false}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/ramales").param("estacionId", String.valueOf(e.estacion)).param("soloLibres", "true")
                        .header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].codigo", hasItem("P-R-3")))
                .andExpect(jsonPath("$[*].codigo", not(hasItems("P-R-1"))))
                .andExpect(jsonPath("$[*].codigo", not(hasItems("P-R-2"))))
                .andExpect(jsonPath("$[*].codigo", not(hasItems("P-R-4"))));
    }

    @Test
    void noSeCorrigeElCombustibleDeUnTanqueConRamales() throws Exception {
        int tanque = id(crearTanque("RT-1", premium, 1));
        int regular = crearCombustible("RT-REG", "Regular", "R");
        mvc.perform(put("/api/v1/tanques/" + tanque).header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"productoId\":" + regular
                                + ",\"nivelMinimoGal\":1500,\"nivelCriticoGal\":500,\"activo\":true}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(
                        "El tanque RT-1 ya tiene ramales de Premium: no se cambia su combustible"));
    }

    @Test
    void noSeDesactivaUnTanqueQueAlimentaMangueras() throws Exception {
        int tanque = id(crearTanque("RT-1", premium, 1));
        conectar("P-R-1", tanque);
        mvc.perform(put("/api/v1/tanques/" + tanque).header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nivelMinimoGal\":1500,\"nivelCriticoGal\":500,\"activo\":false}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("El tanque RT-1 alimenta M-2-V-I1: reasígnalas primero"));
    }

    @Test
    void unCombustibleNuevoExigeLetraLibre() throws Exception {
        producto("RT-SIN", "Diésel", null).andExpect(status().isBadRequest());
        producto("RT-OTRO", "Premium 2", "P").andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("La letra P ya es de los ramales de Premium"));
        producto("RT-TIENDA", "Aceite", null, "TIENDA", "UND").andExpect(status().isCreated());
    }

    // ---------- utilidades ----------

    private int crearCombustible(String codigo, String nombre, String letra) throws Exception {
        return id(producto(codigo, nombre, letra).andExpect(status().isCreated()));
    }

    private ResultActions producto(String codigo, String nombre, String letra) throws Exception {
        return producto(codigo, nombre, letra, "COMBUSTIBLE", "GAL");
    }

    private ResultActions producto(String codigo, String nombre, String letra, String tipo, String unidad)
            throws Exception {
        return mvc.perform(post("/api/v1/productos").header("Authorization", "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"codigo\":\"" + codigo + "\",\"nombre\":\"" + nombre
                        + "\",\"tipo\":\"" + tipo + "\",\"unidad\":\"" + unidad + "\""
                        + (letra == null ? "" : ",\"letraRamal\":\"" + letra + "\"") + "}"));
    }

    private ResultActions crearTanque(String codigo, int producto, int ramales) throws Exception {
        return mvc.perform(post("/api/v1/tanques").header("Authorization", "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"estacionId\":" + e.estacion + ",\"codigo\":\"" + codigo
                        + "\",\"productoId\":" + producto + ",\"capacidadGal\":10000,\"nivelMinimoGal\":1500,"
                        + "\"nivelCriticoGal\":500,\"ramales\":" + ramales + "}"));
    }

    private ResultActions cambiarRamales(int tanque, int ramales) throws Exception {
        return mvc.perform(put("/api/v1/tanques/" + tanque).header("Authorization", "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"nivelMinimoGal\":1500,\"nivelCriticoGal\":500,\"activo\":true,\"ramales\":" + ramales + "}"));
    }

    private int ramal(String codigo) {
        return jdbc.queryForObject("SELECT id FROM ramal WHERE estacion_id = ? AND codigo = ?", Integer.class,
                e.estacion, codigo);
    }

    /** Conecta al ramal una manguera nueva en el surtidor de la isla 1 del escenario (será la M-2). */
    private void conectar(String codigo, int tanque) {
        jdbc.update("INSERT INTO manguera (surtidor_id, tanque_id, ramal_id, numero) "
                + "SELECT surtidor_id, ?, ?, 2 FROM manguera WHERE id = ?", tanque, ramal(codigo), e.manguera);
    }

    private static int id(ResultActions respuesta) throws Exception {
        return JsonPath.read(respuesta.andReturn().getResponse().getContentAsString(), "$.id");
    }
}
