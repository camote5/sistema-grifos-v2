package pe.edu.tecsup.grifo.precios.pronostico;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * El contrato del panorama tal como lo lee el centro y la app: se serializa un {@link Panorama} real con el mapper de
 * la aplicación. Nombres de campo, {@code valorHoy} como texto, fechas con el desfase de Lima y decimales sin notación
 * científica.
 */
class ContratoDelPanoramaTest extends PruebaDePanorama {

    @Autowired JsonMapper mapper;

    @Test
    void el_json_del_panorama_tiene_la_forma_que_la_app_ya_lee() throws Exception {
        senal("BRENT", "0.0001", AHORA.minusDays(3));
        senal("BRENT", "0.0002", AHORA.minusHours(1));
        senal("TC_VENTA", "3.700", AHORA.minusDays(7));
        senal("TC_VENTA", "3.705", AHORA.minusHours(1));
        Panorama original = hoy();
        String texto = mapper.writeValueAsString(new Panorama(original.generadoEn(), original.senales(),
                new Panorama.Pronostico("SUBIDA_PROBABLE", "t", List.of(new Panorama.Condicion("c", "+6.1 %", true),
                        new Panorama.Condicion("d", null, null)), 4, 6, new BigDecimal("83"),
                        new BigDecimal("0.0001"), new BigDecimal("0.35"), "Gasohol Regular"),
                List.of(new Panorama.Alerta("SENAL_BRUSCA", "MEDIA", "t", "d", null, "GASOHOL_REGULAR",
                        OffsetDateTime.parse("2026-11-26T09:55:00-05:00")))));
        JsonNode json = mapper.readTree(texto);
        assertThat(json.propertyNames()).containsExactlyInAnyOrder("generadoEn", "senales", "pronostico", "alertas");
        assertThat(json.get("senales").get(0).propertyNames()).containsExactlyInAnyOrder("tipo", "valor", "unidad",
                "fechaDato", "variacionPct", "dias", "vigente");
        JsonNode p = json.get("pronostico");
        assertThat(p.propertyNames()).containsExactlyInAnyOrder("resultado", "titulo", "condiciones", "aciertos",
                "repasadas", "aciertoPct", "rangoMin", "rangoMax", "productoDelRango");
        assertThat(p.get("condiciones").get(0).propertyNames()).containsExactlyInAnyOrder("texto", "valorHoy", "cumple");
        assertThat(p.get("condiciones").get(0).get("valorHoy").isString()).isTrue();
        assertThat(p.get("condiciones").get(1).get("valorHoy").isNull()).isTrue();
        assertThat(p.get("condiciones").get(1).get("cumple").isNull()).isTrue();
        assertThat(json.get("alertas").get(0).propertyNames()).containsExactlyInAnyOrder("tipo", "gravedad", "titulo",
                "detalle", "sede", "producto", "desde");
        // fechas con el desfase de Lima (-05:00), no en UTC ni en segundos desde 1970
        assertThat(json.get("alertas").get(0).get("desde").asString()).isEqualTo("2026-11-26T09:55:00-05:00");
        assertThat(json.get("generadoEn").asString()).endsWith("-05:00");
        assertThat(json.get("senales").get(0).get("fechaDato").asString()).endsWith("-05:00");
        // decimales exactos, sin notación científica
        assertThat(texto).doesNotContain("E-").doesNotContain("e-").contains("0.0001");
    }
}
