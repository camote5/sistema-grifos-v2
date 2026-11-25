package pe.edu.tecsup.grifo.precios.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * M12: el JSON REAL de {@code GET /precios/vigentes}, tal como lo arma este servicio, se guarda como fixture y la API
 * lo consume en su propia prueba (api/src/test/resources/precios/vigentes.json). Si cambia un campo aquí, esta prueba
 * falla hasta regenerar los dos archivos (-Dregenerar=true) y entonces la prueba de la API dice si todavía lo entiende.
 * Las versiones se normalizan a 1..n (la secuencia de la base no se reinicia entre pruebas).
 */
class ContratoConLaApiTest extends PruebaWeb {

    static final Path AQUI = Path.of("src/test/resources/contrato/vigentes.json");
    static final Path EN_LA_API = Path.of("../api/src/test/resources/precios/vigentes.json");

    @Test
    void el_json_de_vigentes_es_el_que_la_api_consume() throws Exception {
        String crudo = mvc.perform(get("/api/v1/precios/vigentes").param("desdeVersion", "0").header(SERVICIO, CLAVE))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        String normalizado = bonito(renumerar(crudo));

        if (System.getProperty("regenerar") != null) {
            Files.createDirectories(AQUI.getParent());
            Files.writeString(AQUI, normalizado);
            Files.createDirectories(EN_LA_API.getParent());
            Files.writeString(EN_LA_API, normalizado);
        }
        assertThat(Files.readString(AQUI)).isEqualTo(normalizado);
        assertThat(Files.readString(EN_LA_API)).as("la copia de la API").isEqualTo(normalizado);
    }

    /** Las versiones reales dependen de la secuencia; se cambian por su orden (1..n) y el total por n. */
    private static String renumerar(String json) {
        Matcher m = Pattern.compile("\"version\":(\\d+)").matcher(json);
        java.util.List<Long> vistas = new java.util.ArrayList<>();
        while (m.find()) {
            vistas.add(Long.parseLong(m.group(1)));
        }
        java.util.List<Long> orden = vistas.stream().distinct().sorted().toList();
        Matcher r = Pattern.compile("\"version\":(\\d+)").matcher(json);
        StringBuilder salida = new StringBuilder();
        while (r.find()) {
            r.appendReplacement(salida, "\"version\":" + (orden.indexOf(Long.parseLong(r.group(1))) + 1));
        }
        r.appendTail(salida);
        return salida.toString();
    }

    private static String bonito(String json) {
        JsonMapper mapa = JsonMapper.builder().build();
        return mapa.writerWithDefaultPrettyPrinter().writeValueAsString(mapa.readTree(json)) + "\n";
    }
}
