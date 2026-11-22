package pe.edu.tecsup.grifo.cliente;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.comun.Cursor;
import pe.edu.tecsup.grifo.prueba.Escenario;

/** GET /clientes por partes (cursor), spec React sección 7. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ClientesPorPartesTest {

    private static final String BASE = "/api/v1/clientes";
    /** Prefijo propio: el filtro q aísla estas filas de las que ya haya en la base. */
    private static final String MARCA = "ZZPARTES";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @PersistenceContext
    private EntityManager em;

    private String admin;
    /** Ids en el orden esperado: razón social ascendente y, a igual razón, id ascendente. */
    private final List<Integer> esperados = new ArrayList<>();

    private int cliente(String ruc, String razon) {
        int id = jdbc.queryForObject("INSERT INTO cliente (ruc, razon_social, limite_credito) VALUES (?, ?, 1000) "
                + "RETURNING id", Integer.class, ruc, razon);
        return id;
    }

    @BeforeEach
    void preparar() throws Exception {
        Escenario.preparar(jdbc, passwordEncoder);
        admin = Escenario.entrar(mvc, "v.admin");
        // Tres con la misma razón social (empate), uno antes y dos después por orden alfabético.
        esperados.add(cliente("20900000001", MARCA + " A"));
        esperados.add(cliente("20900000002", MARCA + " B"));
        esperados.add(cliente("20900000003", MARCA + " B"));
        esperados.add(cliente("20900000004", MARCA + " B"));
        esperados.add(cliente("20900000005", MARCA + " C"));
        esperados.add(cliente("20900000006", MARCA + " D"));
        em.flush();
        em.clear();
    }

    private MvcResult pedir(String... parametros) throws Exception {
        var peticion = get(BASE).header("Authorization", "Bearer " + admin);
        for (int i = 0; i < parametros.length; i += 2) {
            peticion.param(parametros[i], parametros[i + 1]);
        }
        return mvc.perform(peticion).andReturn();
    }

    private static List<Integer> idsDe(MvcResult r) throws Exception {
        return JsonPath.read(r.getResponse().getContentAsString(), "$[*].id");
    }

    @Test
    void conLimiteDevuelveLasPartesEnOrdenYUnaCabeceraParaSeguir() throws Exception {
        List<Integer> vistos = new ArrayList<>();
        String cursor = null;
        int partes = 0;
        do {
            MvcResult r = cursor == null ? pedir("q", MARCA.toLowerCase(), "limite", "4")
                    : pedir("q", MARCA.toLowerCase(), "limite", "4", "antesDe", cursor);
            assertThat(r.getResponse().getStatus()).isEqualTo(200);
            vistos.addAll(idsDe(r));
            cursor = r.getResponse().getHeader("X-Siguiente");
            partes++;
        } while (cursor != null);
        assertThat(partes).isEqualTo(2);
        assertThat(vistos).containsExactlyElementsOf(esperados);
    }

    @Test
    void conLaMismaRazonSocialElCursorDesempataPorIdSinPerderNiRepetir() throws Exception {
        List<Integer> vistos = new ArrayList<>();
        String cursor = null;
        do {
            MvcResult r = cursor == null ? pedir("q", MARCA, "limite", "1")
                    : pedir("q", MARCA, "limite", "1", "antesDe", cursor);
            assertThat(r.getResponse().getStatus()).isEqualTo(200);
            vistos.addAll(idsDe(r));
            cursor = r.getResponse().getHeader("X-Siguiente");
        } while (cursor != null);
        assertThat(vistos).containsExactlyElementsOf(esperados);
    }

    @Test
    void elFiltroSeCombinaConElCursor() throws Exception {
        // "b" por razón social (sin distinguir mayúsculas): solo los tres B.
        MvcResult p1 = pedir("q", MARCA + " b", "limite", "2");
        assertThat(idsDe(p1)).containsExactlyElementsOf(esperados.subList(1, 3));
        String cursor = p1.getResponse().getHeader("X-Siguiente");
        assertThat(cursor).isNotBlank();
        MvcResult p2 = pedir("q", MARCA + " b", "limite", "2", "antesDe", cursor);
        assertThat(idsDe(p2)).containsExactly(esperados.get(3));
        assertThat(p2.getResponse().getHeader("X-Siguiente")).isNull();
        // Por prefijo de RUC.
        assertThat(idsDe(pedir("q", "2090000000", "limite", "2"))).containsExactlyElementsOf(esperados.subList(0, 2));
        // La razón social solo coincide si la contiene, no por el RUC en medio.
        assertThat(idsDe(pedir("q", "0900000002"))).isEmpty();
    }

    @Test
    void sinLimiteDevuelveTodosYSinCabecera() throws Exception {
        MvcResult r = pedir("q", MARCA);
        assertThat(idsDe(r)).containsExactlyElementsOf(esperados);
        assertThat(r.getResponse().getHeader("X-Siguiente")).isNull();
    }

    @Test
    void unLimiteFueraDeRangoEsUnPedidoMalHecho() throws Exception {
        assertThat(pedir("limite", "0").getResponse().getStatus()).isEqualTo(400);
        assertThat(pedir("limite", "201").getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    void unCursorRotoEsUnaReglaDeNegocioNuncaUnError() throws Exception {
        assertThat(pedir("limite", "3", "antesDe", "xyz").getResponse().getStatus()).isEqualTo(422);
        // Base64 válido pero con basura: id fuera del rango de un cliente y texto con NUL (Postgres lo rechaza).
        for (Cursor c : new Cursor[] {new Cursor(MARCA, Long.MAX_VALUE), new Cursor(MARCA, -5),
                new Cursor("ab\u0000cd", 1)}) {
            assertThat(pedir("limite", "3", "antesDe", c.codificar()).getResponse().getStatus())
                    .as(c.toString()).isEqualTo(422);
        }
    }
}
