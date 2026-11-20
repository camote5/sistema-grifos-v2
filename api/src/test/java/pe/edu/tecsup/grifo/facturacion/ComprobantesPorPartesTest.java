package pe.edu.tecsup.grifo.facturacion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;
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
import pe.edu.tecsup.grifo.comun.Cursor;
import pe.edu.tecsup.grifo.prueba.Escenario;
import pe.edu.tecsup.grifo.prueba.VentaJson;

/** GET /comprobantes por partes (cursor), spec React sección 7. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ComprobantesPorPartesTest {

    private static final String BASE = "/api/v1/comprobantes";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @PersistenceContext
    private EntityManager em;

    private String operador;
    private String otroOperador;
    private final List<Long> ids = new ArrayList<>();

    @BeforeEach
    void preparar() throws Exception {
        Escenario e = Escenario.preparar(jdbc, passwordEncoder);
        operador = Escenario.entrar(mvc, "v.operador");
        otroOperador = Escenario.entrar(mvc, "v.operador2");
        mvc.perform(post("/api/v1/cajas").header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON).content("{\"montoInicial\":100.00}"))
                .andExpect(status().isCreated());
        for (int i = 0; i < 7; i++) {
            mvc.perform(post("/api/v1/ventas").header("Authorization", "Bearer " + operador)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(VentaJson.boleta().galones(e.manguera, "1").pago("EFECTIVO", "16.50").json()))
                    .andExpect(status().isCreated());
        }
        ids.addAll(jdbc.queryForList("SELECT id FROM comprobante ORDER BY id", Long.class));
        em.flush();
        em.clear();
    }

    private MvcResult pedirComo(String token, String... parametros) throws Exception {
        var peticion = get(BASE).header("Authorization", "Bearer " + token);
        for (int i = 0; i < parametros.length; i += 2) {
            peticion.param(parametros[i], parametros[i + 1]);
        }
        return mvc.perform(peticion).andReturn();
    }

    private MvcResult pedir(String... parametros) throws Exception {
        return pedirComo(operador, parametros);
    }

    private static List<Integer> idsDe(MvcResult r) throws Exception {
        return JsonPath.read(r.getResponse().getContentAsString(), "$[*].id");
    }

    private List<Integer> masNuevosPrimero() {
        List<Integer> l = new ArrayList<>(ids.stream().map(Long::intValue).toList());
        Collections.reverse(l);
        return l;
    }

    @Test
    void conLimiteDevuelveLosMasNuevosYUnaCabeceraParaSeguir() throws Exception {
        List<Integer> esperados = masNuevosPrimero();
        MvcResult p1 = pedir("limite", "3");
        assertThat(p1.getResponse().getStatus()).isEqualTo(200);
        assertThat(idsDe(p1)).containsExactlyElementsOf(esperados.subList(0, 3));
        String cursor1 = p1.getResponse().getHeader("X-Siguiente");
        assertThat(cursor1).isNotBlank();

        MvcResult p2 = pedir("limite", "3", "antesDe", cursor1);
        assertThat(idsDe(p2)).containsExactlyElementsOf(esperados.subList(3, 6));
        String cursor2 = p2.getResponse().getHeader("X-Siguiente");
        assertThat(cursor2).isNotBlank();

        MvcResult p3 = pedir("limite", "3", "antesDe", cursor2);
        assertThat(idsDe(p3)).containsExactly(esperados.get(6));
        assertThat(p3.getResponse().getHeader("X-Siguiente")).isNull();
    }

    @Test
    void sinLimiteDevuelveTodosYSinCabecera() throws Exception {
        MvcResult r = pedir();
        assertThat(idsDe(r)).containsExactlyElementsOf(masNuevosPrimero());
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
    void unCursorConFechaRotaOFueraDelDiaEsUnaReglaDeNegocio() throws Exception {
        for (String clave : new String[] {"no-es-fecha", "+999999999-12-31T00:00:00Z", "2020-01-01T00:00:00+18:00",
                "2000-01-01T00:00:00-05:00"}) {
            String cursor = new Cursor(clave, 1).codificar();
            assertThat(pedir("limite", "3", "antesDe", cursor).getResponse().getStatus()).as(clave).isEqualTo(422);
        }
    }

    @Test
    void conLaMismaFechaDeEmisionElCursorDesempataPorIdSinPerderNiRepetir() throws Exception {
        jdbc.update("UPDATE comprobante SET fecha_emision = (SELECT min(fecha_emision) FROM comprobante) WHERE id IN ("
                + ids.stream().map(String::valueOf).collect(Collectors.joining(",")) + ")");
        em.flush();
        em.clear();
        List<Integer> vistos = new ArrayList<>();
        String cursor = null;
        do {
            MvcResult r = cursor == null ? pedir("limite", "2") : pedir("limite", "2", "antesDe", cursor);
            assertThat(r.getResponse().getStatus()).isEqualTo(200);
            vistos.addAll(idsDe(r));
            cursor = r.getResponse().getHeader("X-Siguiente");
        } while (cursor != null);
        assertThat(vistos).containsExactlyElementsOf(masNuevosPrimero());
    }

    @Test
    void elOperadorSoloPaginaSusComprobantesYOtroOperadorNoVeNinguno() throws Exception {
        // El filtro por operador va en la consulta: cada parte llega llena aunque haya ajenos intercalados.
        MvcResult ajeno = pedirComo(otroOperador, "limite", "3");
        assertThat(idsDe(ajeno)).isEmpty();
        assertThat(ajeno.getResponse().getHeader("X-Siguiente")).isNull();
        MvcResult propio = pedir("limite", "7");
        assertThat(idsDe(propio)).hasSize(7);
        assertThat(propio.getResponse().getHeader("X-Siguiente")).isNull();
    }
}
