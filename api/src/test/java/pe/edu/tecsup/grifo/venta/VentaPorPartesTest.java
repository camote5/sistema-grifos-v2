package pe.edu.tecsup.grifo.venta;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.ArrayList;
import java.util.List;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.prueba.Escenario;
import pe.edu.tecsup.grifo.prueba.VentaJson;

/** GET /ventas por partes (cursor) y sin una consulta por cada venta (spec React, secciones 7 y 8). */
@SpringBootTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@AutoConfigureMockMvc
@Transactional
class VentaPorPartesTest {

    private static final String BASE = "/api/v1/ventas";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @PersistenceContext
    private EntityManager em;

    private String operador;
    private final List<Long> ids = new ArrayList<>();

    @BeforeEach
    void preparar() throws Exception {
        Escenario e = Escenario.preparar(jdbc, passwordEncoder);
        operador = Escenario.entrar(mvc, "v.operador");
        mvc.perform(post("/api/v1/cajas").header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON).content("{\"montoInicial\":100.00}"))
                .andExpect(status().isCreated());
        for (int i = 0; i < 7; i++) {
            MvcResult r = mvc.perform(post(BASE).header("Authorization", "Bearer " + operador)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(VentaJson.boleta().galones(e.manguera, "1").pago("EFECTIVO", "16.50").json()))
                    .andExpect(status().isCreated()).andReturn();
            ids.add(((Number) JsonPath.read(r.getResponse().getContentAsString(), "$.id")).longValue());
        }
    }

    private MvcResult pedir(String... parametros) throws Exception {
        var peticion = get(BASE).header("Authorization", "Bearer " + operador);
        for (int i = 0; i < parametros.length; i += 2) {
            peticion.param(parametros[i], parametros[i + 1]);
        }
        return mvc.perform(peticion).andReturn();
    }

    private static List<Integer> idsDe(MvcResult r) throws Exception {
        return JsonPath.read(r.getResponse().getContentAsString(), "$[*].id");
    }

    @Test
    void conLimiteDevuelveLasMasNuevasYUnaCabeceraParaSeguir() throws Exception {
        List<Long> masNuevasPrimero = new ArrayList<>(ids);
        java.util.Collections.reverse(masNuevasPrimero);

        MvcResult p1 = pedir("limite", "3");
        assertThat(p1.getResponse().getStatus()).isEqualTo(200);
        assertThat(idsDe(p1)).containsExactlyElementsOf(masNuevasPrimero.subList(0, 3).stream().map(Long::intValue).toList());
        String cursor1 = p1.getResponse().getHeader("X-Siguiente");
        assertThat(cursor1).isNotBlank();

        MvcResult p2 = pedir("limite", "3", "antesDe", cursor1);
        assertThat(idsDe(p2)).containsExactlyElementsOf(masNuevasPrimero.subList(3, 6).stream().map(Long::intValue).toList());
        String cursor2 = p2.getResponse().getHeader("X-Siguiente");
        assertThat(cursor2).isNotBlank();

        MvcResult p3 = pedir("limite", "3", "antesDe", cursor2);
        assertThat(idsDe(p3)).containsExactly(masNuevasPrimero.get(6).intValue());
        assertThat(p3.getResponse().getHeader("X-Siguiente")).isNull();
    }

    @Test
    void sinLimiteDevuelveTodasYSinCabecera() throws Exception {
        MvcResult r = pedir();
        assertThat(idsDe(r)).hasSize(7);
        assertThat(r.getResponse().getHeader("X-Siguiente")).isNull();
    }

    @Test
    void unLimiteFueraDeRangoEsUnPedidoMalHecho() throws Exception {
        assertThat(pedir("limite", "0").getResponse().getStatus()).isEqualTo(400);
        assertThat(pedir("limite", "201").getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    void unCursorIlegibleEsUnaReglaDeNegocio() throws Exception {
        assertThat(pedir("limite", "3", "antesDe", "xyz").getResponse().getStatus()).isEqualTo(422);
    }

    @Test
    void listarSieteVentasNoConsultaPorCadaVenta() throws Exception {
        em.flush();
        em.clear();
        var estadisticas = em.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        estadisticas.clear();
        assertThat(idsDe(pedir())).hasSize(7);
        assertThat(estadisticas.getPrepareStatementCount()).as("sentencias").isLessThanOrEqualTo(5);
    }

    @Test
    void unCursorConFechaRotaOFueraDelDiaEsUnaReglaDeNegocio() throws Exception {
        for (String clave : new String[] {"no-es-fecha", "+999999999-12-31T00:00:00Z", "2020-01-01T00:00:00+18:00",
                "2000-01-01T00:00:00-05:00"}) {
            String cursor = new pe.edu.tecsup.grifo.comun.Cursor(clave, 1).codificar();
            assertThat(pedir("limite", "3", "antesDe", cursor).getResponse().getStatus()).as(clave).isEqualTo(422);
        }
    }

    @Test
    void conVentasDeLaMismaHoraElCursorDesempataPorIdSinPerderNiRepetir() throws Exception {
        // Las 7 ventas quedan con la misma fecha y hora: solo el id las ordena.
        jdbc.update("UPDATE venta SET fecha_hora = (SELECT min(fecha_hora) FROM venta) WHERE id IN ("
                + ids.stream().map(String::valueOf).collect(java.util.stream.Collectors.joining(",")) + ")");
        em.flush();
        em.clear();
        List<Integer> vistas = new ArrayList<>();
        String cursor = null;
        do {
            MvcResult r = cursor == null ? pedir("limite", "2") : pedir("limite", "2", "antesDe", cursor);
            assertThat(r.getResponse().getStatus()).isEqualTo(200);
            vistas.addAll(idsDe(r));
            cursor = r.getResponse().getHeader("X-Siguiente");
        } while (cursor != null);
        List<Integer> esperadas = new ArrayList<>(ids.stream().map(Long::intValue).toList());
        java.util.Collections.reverse(esperadas);
        assertThat(vistas).containsExactlyElementsOf(esperadas);
    }

    /** Un cursor de ayer sin fecha (la lista quedó abierta pasada la medianoche) sigue con el día del cursor. */
    @Test
    void sinFechaElCursorSigueEnSuDiaAunqueYaSeaOtroDia() throws Exception {
        jdbc.update("UPDATE venta SET fecha_hora = fecha_hora - interval '1 day' WHERE id IN ("
                + ids.stream().map(String::valueOf).collect(java.util.stream.Collectors.joining(",")) + ")");
        em.flush();
        em.clear();
        String ayer = java.time.LocalDate.now(pe.edu.tecsup.grifo.comun.Fechas.ZONA).minusDays(1).toString();
        List<Integer> esperadas = new ArrayList<>(ids.stream().map(Long::intValue).toList());
        java.util.Collections.reverse(esperadas);

        MvcResult p1 = pedir("fecha", ayer, "limite", "3");
        assertThat(idsDe(p1)).containsExactlyElementsOf(esperadas.subList(0, 3));
        MvcResult p2 = pedir("limite", "3", "antesDe", p1.getResponse().getHeader("X-Siguiente"));
        assertThat(p2.getResponse().getStatus()).isEqualTo(200);
        assertThat(idsDe(p2)).containsExactlyElementsOf(esperadas.subList(3, 6));
    }
}
