package pe.edu.tecsup.grifo.producto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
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
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.prueba.Acceso;
import pe.edu.tecsup.grifo.prueba.Catalogo;
import pe.edu.tecsup.grifo.prueba.Escenario;
import pe.edu.tecsup.grifo.prueba.VentaJson;
import pe.edu.tecsup.grifo.usuario.RolRepository;
import pe.edu.tecsup.grifo.usuario.Usuario;
import pe.edu.tecsup.grifo.usuario.UsuarioRepository;

/**
 * Un combustible solo se habilita desde el catálogo oficial (V30): código, nombre, unidad y letra salen de él, y
 * un combustible ya enlazado no cambia esos datos. Un combustible anterior al catálogo se enlaza sin perder su
 * código ni su letra de ramal.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class CatalogoDeCombustiblesTest {

    private static final String CLAVE = "clave-segura-123";
    private static final String BASE = "/api/v1/productos";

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
    private ProductoRepository productos;

    private String admin;
    private String dueno;
    private String operador;

    @BeforeEach
    void preparar() throws Exception {
        Catalogo.liberar(jdbc);
        crearUsuario("prueba.admin", "ADMIN");
        crearUsuario("prueba.dueno", "DUENO");
        crearUsuario("prueba.operador", "OPERADOR");
        admin = Acceso.token(mvc, jdbc, "prueba.admin", CLAVE);
        dueno = Acceso.token(mvc, jdbc, "prueba.dueno", CLAVE);
        operador = Acceso.token(mvc, jdbc, "prueba.operador", CLAVE);
    }

    @Test
    void el_catalogo_lista_ocho_y_marca_los_habilitados() throws Exception {
        int glp = id(habilitar("GLP").andExpect(status().isCreated()));

        mvc.perform(get("/api/v1/combustibles/catalogo").header("Authorization", "Bearer " + dueno))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(8))
                .andExpect(jsonPath("$[0].clave").value("GLP"))
                .andExpect(jsonPath("$[0].codigo").value("001"))
                .andExpect(jsonPath("$[0].nombre").value("GLP vehicular"))
                .andExpect(jsonPath("$[0].nombreCorto").value("GLP"))
                .andExpect(jsonPath("$[0].unidad").value("GAL"))
                .andExpect(jsonPath("$[0].letraRamal").value("G"))
                .andExpect(jsonPath("$[0].habilitado").value(true))
                .andExpect(jsonPath("$[0].productoId").value(glp))
                .andExpect(jsonPath("$[3].clave").value("GNV"))
                .andExpect(jsonPath("$[3].unidad").value("M3"))
                .andExpect(jsonPath("$[7].clave").value("DIESEL_B5_S50_ADITIVADO"))
                .andExpect(jsonPath("$[?(@.habilitado == true)].clave", Matchers.contains("GLP")))
                .andExpect(jsonPath("$[1].productoId").doesNotExist());
    }

    @Test
    void habilitar_toma_todo_del_catalogo() throws Exception {
        mvc.perform(post(BASE).header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tipo\":\"COMBUSTIBLE\",\"combustible\":\"GASOLINA_REGULAR\","
                                + "\"nombre\":\"Inventado\",\"codigo\":\"XX\",\"letraRamal\":\"Z\",\"unidad\":\"M3\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.codigo").value("006"))
                .andExpect(jsonPath("$.nombre").value("Gasolina Regular"))
                .andExpect(jsonPath("$.unidad").value("GAL"))
                .andExpect(jsonPath("$.letraRamal").value("E"))
                .andExpect(jsonPath("$.combustible").value("GASOLINA_REGULAR"))
                .andExpect(jsonPath("$.nombreCorto").value("Gasolina Regular"));
    }

    @Test
    void habilitar_con_el_precio_del_cuerpo_cuando_no_hay_ms_precios() throws Exception {
        mvc.perform(post(BASE).header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tipo\":\"COMBUSTIBLE\",\"combustible\":\"GLP\",\"precio\":8.90}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.precioVigente").value(8.90));
    }

    @Test
    void sin_clave_es_400() throws Exception {
        mvc.perform(post(BASE).header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tipo\":\"COMBUSTIBLE\",\"codigo\":\"XX\",\"nombre\":\"Libre\",\"letraRamal\":\"Z\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errores.combustible").value("Elige el combustible del catálogo"));
    }

    @Test
    void una_clave_inexistente_es_400() throws Exception {
        habilitar("KEROSENE").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errores.combustible").value("Elige el combustible del catálogo"));
    }

    @Test
    void habilitar_dos_veces_es_409() throws Exception {
        habilitar("GASOLINA_REGULAR").andExpect(status().isCreated());
        habilitar("GASOLINA_REGULAR").andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Gasolina Regular ya está habilitado"));
    }

    @Test
    void si_el_codigo_del_catalogo_ya_lo_usa_otro_producto_es_409_y_no_crea_nada() throws Exception {
        mvc.perform(post(BASE).header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"codigo\":\"007\",\"nombre\":\"Galletas de soda\",\"tipo\":\"TIENDA\","
                                + "\"unidad\":\"UND\"}"))
                .andExpect(status().isCreated());

        habilitar("GASOLINA_PREMIUM").andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", Matchers.containsString("Galletas de soda")));

        assertThat(productos.findByCombustibleClave("GASOLINA_PREMIUM")).isEmpty();
    }

    @Test
    void si_la_letra_ya_la_usa_otro_combustible_es_409() throws Exception {
        combustibleLibre("T-OTRO", "Gasohol 90", "E", "GAL");

        habilitar("GASOLINA_REGULAR").andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", Matchers.containsString("Gasohol 90")));

        assertThat(productos.findByCombustibleClave("GASOLINA_REGULAR")).isEmpty();
    }

    @Test
    void tienda_sigue_libre_y_no_admite_clave() throws Exception {
        mvc.perform(post(BASE).header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"codigo\":\"T-AGUA\",\"nombre\":\"Agua 625 ml\",\"tipo\":\"TIENDA\","
                                + "\"unidad\":\"UND\",\"precio\":2.50}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.codigo").value("T-AGUA"))
                .andExpect(jsonPath("$.nombre").value("Agua 625 ml"))
                .andExpect(jsonPath("$.nombreCorto").value("Agua 625 ml"))
                .andExpect(jsonPath("$.combustible").doesNotExist())
                .andExpect(jsonPath("$.precioVigente").value(2.50));
        mvc.perform(post(BASE).header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"codigo\":\"T-GAS\",\"nombre\":\"Gas\",\"tipo\":\"TIENDA\",\"unidad\":\"UND\","
                                + "\"combustible\":\"GLP\"}"))
                .andExpect(status().isBadRequest());
        // Una tienda sin código sigue siendo un dato obligatorio.
        mvc.perform(post(BASE).header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nombre\":\"Sin código\",\"tipo\":\"TIENDA\",\"unidad\":\"UND\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void un_combustible_con_clave_no_cambia_de_nombre_codigo_ni_unidad() throws Exception {
        int id = id(habilitar("GASOLINA_REGULAR").andExpect(status().isCreated()));

        editar(id, "{\"nombre\":\"Otro nombre\",\"activo\":true}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Los datos de un combustible salen del catálogo"));
        editar(id, "{\"nombre\":\"Gasolina Regular\",\"codigo\":\"999\",\"activo\":true}")
                .andExpect(status().isConflict());
        editar(id, "{\"nombre\":\"Gasolina Regular\",\"unidad\":\"M3\",\"activo\":true}")
                .andExpect(status().isConflict());
        editar(id, "{\"nombre\":\"Gasolina Regular\",\"activo\":false}").andExpect(status().isOk())
                .andExpect(jsonPath("$.activo").value(false))
                .andExpect(jsonPath("$.nombre").value("Gasolina Regular"));
    }

    @Test
    void un_combustible_sin_clave_se_enlaza_y_conserva_codigo_y_letra() throws Exception {
        int id = combustibleLibre("T-G90", "Gasohol 90", "Q", "GAL");

        editar(id, "{\"nombre\":\"Gasohol 90\",\"combustible\":\"GASOHOL_REGULAR\",\"activo\":true}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nombre").value("Gasohol Regular"))
                .andExpect(jsonPath("$.nombreCorto").value("Regular"))
                .andExpect(jsonPath("$.combustible").value("GASOHOL_REGULAR"))
                .andExpect(jsonPath("$.codigo").value("T-G90"))
                .andExpect(jsonPath("$.letraRamal").value("Q"));
        mvc.perform(get("/api/v1/combustibles/catalogo").header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$[1].habilitado").value(true))
                .andExpect(jsonPath("$[1].productoId").value(id));
    }

    @Test
    void enlazar_exige_la_misma_unidad_y_clave_libre() throws Exception {
        // La base solo admite GAL, M3 y UND: el combustible en M3 hace de «unidad distinta» frente a un GAL.
        int enM3 = combustibleLibre("T-M3", "Gas natural", "Q", "M3");
        editar(enM3, "{\"nombre\":\"Gas natural\",\"combustible\":\"GASOHOL_REGULAR\",\"activo\":true}")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("La unidad de Gas natural no coincide con la de Gasohol Regular"));

        habilitar("GASOHOL_PREMIUM").andExpect(status().isCreated());
        int libre = combustibleLibre("T-G95", "Gasohol 95", "W", "GAL");
        editar(libre, "{\"nombre\":\"Gasohol 95\",\"combustible\":\"GASOHOL_PREMIUM\",\"activo\":true}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Gasohol Premium ya está habilitado"));
        editar(libre, "{\"nombre\":\"Gasohol 95\",\"combustible\":\"KEROSENE\",\"activo\":true}")
                .andExpect(status().isBadRequest());
    }

    @Test
    void un_combustible_sin_clave_sigue_vendiendose() throws Exception {
        Escenario e = Escenario.preparar(jdbc, passwordEncoder);
        String token = Escenario.entrar(mvc, "v.operador");
        mvc.perform(post("/api/v1/cajas").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"montoInicial\":0}"))
                .andExpect(status().isCreated());

        mvc.perform(post("/api/v1/ventas").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VentaJson.boleta().galones(e.manguera, "1").pago("EFECTIVO", "16.50").json()))
                .andExpect(status().isCreated());
    }

    @Test
    void solo_admin_y_dueno_ven_el_catalogo() throws Exception {
        mvc.perform(get("/api/v1/combustibles/catalogo").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/combustibles/catalogo").header("Authorization", "Bearer " + operador))
                .andExpect(status().isForbidden());
    }

    // ---------- utilidades ----------

    private void crearUsuario(String username, String rol) {
        usuarios.save(new Usuario(username, null, passwordEncoder.encode(CLAVE),
                roles.findByCodigo(rol).orElseThrow()));
    }

    private ResultActions habilitar(String clave) throws Exception {
        return mvc.perform(post(BASE).header("Authorization", "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"tipo\":\"COMBUSTIBLE\",\"combustible\":\"" + clave + "\"}"));
    }

    private ResultActions editar(int id, String cuerpo) throws Exception {
        return mvc.perform(put(BASE + "/" + id).header("Authorization", "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo));
    }

    /** Un combustible anterior al catálogo, creado por el repositorio (la API ya no lo permite). */
    private int combustibleLibre(String codigo, String nombre, String letra, String unidad) {
        Producto producto = new Producto(codigo, nombre, "COMBUSTIBLE", unidad);
        producto.asignarLetraRamal(letra);
        return productos.saveAndFlush(producto).getId();
    }

    private static int id(ResultActions respuesta) throws Exception {
        return JsonPath.read(respuesta.andReturn().getResponse().getContentAsString(), "$.id");
    }
}
