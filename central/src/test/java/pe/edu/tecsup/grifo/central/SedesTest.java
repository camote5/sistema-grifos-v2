package pe.edu.tecsup.grifo.central;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

class SedesTest extends PruebaCentral {

    private ResultActions registrar(String cuerpo) throws Exception {
        return mvc.perform(post("/api/v1/sedes").header("Authorization", dueno())
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo));
    }

    @Test
    void alRegistrarUnaSedeElCentroLeAsignaElSiguienteNumeroDeSerieYEntregaSuClaveUnaSolaVez() throws Exception {
        registrar("{\"codigo\":\"E01\",\"nombre\":\"Estación principal\",\"direccion\":\"Av. Uno 123\",\"anexo\":\"0000\","
                + "\"urlPublica\":\"https://e01.ejemplo.pe\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.sede.codigo").value("E01"))
                .andExpect(jsonPath("$.sede.numeroSerie").value(1))
                .andExpect(jsonPath("$.sede.series[0]").value("F001"))
                .andExpect(jsonPath("$.sede.series[3]").value("BC01"))
                .andExpect(jsonPath("$.clave").isString());
        registrar("{\"codigo\":\"E02\",\"nombre\":\"Sede Norte\"}").andExpect(status().isCreated())
                .andExpect(jsonPath("$.sede.numeroSerie").value(2));

        // la clave no se guarda ni se vuelve a mostrar
        mvc.perform(get("/api/v1/sedes").header("Authorization", dueno())).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].codigo").value("E01"))
                .andExpect(jsonPath("$[0].clave").doesNotExist())
                .andExpect(jsonPath("$[0].enLinea").value(false));
        String guardada = jdbc.queryForObject("SELECT clave_hash FROM sede WHERE codigo = 'E01'", String.class);
        assertThat(guardada).hasSize(64).matches("[0-9a-f]+");
    }

    @Test
    void elDuenoPuedeElegirElNumeroDeSerieSiEstaLibre() throws Exception {
        registrar("{\"codigo\":\"E01\",\"nombre\":\"Uno\",\"numeroSerie\":5}").andExpect(status().isCreated())
                .andExpect(jsonPath("$.sede.numeroSerie").value(5));
        registrar("{\"codigo\":\"E02\",\"nombre\":\"Dos\",\"numeroSerie\":5}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("El número de serie 5 ya es de la sede E01"));
        // el siguiente libre salta el que ya se usó
        registrar("{\"codigo\":\"E03\",\"nombre\":\"Tres\"}").andExpect(jsonPath("$.sede.numeroSerie").value(1));
        registrar("{\"codigo\":\"E04\",\"nombre\":\"Cuatro\",\"numeroSerie\":100}").andExpect(status().isBadRequest());
    }

    @Test
    void noSeRepiteElCodigoYDebeTenerLaFormaDeUnCodigoDeSede() throws Exception {
        registrar("{\"codigo\":\"E01\",\"nombre\":\"Uno\"}").andExpect(status().isCreated());
        registrar("{\"codigo\":\"e01\",\"nombre\":\"Otra\"}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Ya existe la sede E01"));
        registrar("{\"codigo\":\"sede uno\",\"nombre\":\"Otra\"}").andExpect(status().isBadRequest());
        registrar("{\"codigo\":\"E05\",\"nombre\":\" \"}").andExpect(status().isBadRequest());
    }

    @Test
    void elDuenoCorrigeLosDatosDeUnaSedeSinCambiarSuCodigoNiSuSerie() throws Exception {
        sede("E01");
        mvc.perform(put("/api/v1/sedes/E01").header("Authorization", dueno()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"nombre\":\"Grifo Centro\",\"direccion\":\"Jr. Dos 456\",\"anexo\":\"0003\","
                        + "\"urlPublica\":\"https://centro.ejemplo.pe\",\"activa\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nombre").value("Grifo Centro"))
                .andExpect(jsonPath("$.anexo").value("0003"))
                .andExpect(jsonPath("$.activa").value(false))
                .andExpect(jsonPath("$.numeroSerie").value(1));
        mvc.perform(put("/api/v1/sedes/E99").header("Authorization", dueno()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"nombre\":\"x\"}")).andExpect(status().isNotFound());
    }

    @Test
    void darDeBajaUnaSedeNoBorraSusOtrosDatos() throws Exception {
        mvc.perform(post("/api/v1/sedes").header("Authorization", dueno()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"codigo\":\"E07\",\"nombre\":\"Siete\",\"direccion\":\"Av. Siete 7\",\"anexo\":\"0007\","
                        + "\"urlPublica\":\"https://siete.ejemplo.pe\"}")).andExpect(status().isCreated());

        mvc.perform(put("/api/v1/sedes/E07").header("Authorization", dueno()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"activa\":false}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.activa").value(false))
                .andExpect(jsonPath("$.nombre").value("Siete"))
                .andExpect(jsonPath("$.direccion").value("Av. Siete 7"))
                .andExpect(jsonPath("$.anexo").value("0007"))
                .andExpect(jsonPath("$.urlPublica").value("https://siete.ejemplo.pe"));
    }

    @Test
    void alRenovarLaClaveLaAnteriorDejaDeServir() throws Exception {
        String vieja = sede("E01");
        String cuerpo = mvc.perform(post("/api/v1/sedes/E01/clave").header("Authorization", dueno()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String nueva = json(cuerpo).get("clave").asString();
        assertThat(nueva).isNotEqualTo(vieja).hasSizeGreaterThanOrEqualTo(40);

        mvc.perform(post("/api/v1/celdas/latido").header(CELDA, "E01").header(CLAVE, vieja)
                .contentType(MediaType.APPLICATION_JSON).content("{\"version\":1}")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/celdas/latido").header(CELDA, "E01").header(CLAVE, nueva)
                .contentType(MediaType.APPLICATION_JSON).content("{\"version\":1}")).andExpect(status().isOk());
    }

    @Test
    void unaCeldaNoPuedeUsarLasRutasDelDueno() throws Exception {
        String clave = sede("E01");
        mvc.perform(get("/api/v1/sedes").header(CELDA, "E01").header(CLAVE, clave)).andExpect(status().isForbidden());
    }
}
