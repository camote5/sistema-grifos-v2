package pe.edu.tecsup.grifo.precios.web;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import pe.edu.tecsup.grifo.precios.BaseDePruebas;
import pe.edu.tecsup.grifo.precios.ListaDePrueba;
import pe.edu.tecsup.grifo.precios.TokensDePrueba;
import pe.edu.tecsup.grifo.precios.lista.LectorListaPetroperu;
import pe.edu.tecsup.grifo.precios.precio.ListaPetroperuRepository;
import pe.edu.tecsup.grifo.precios.precio.ServicioDePrecios;
import pe.edu.tecsup.grifo.precios.precio.ValorListaRepository;

/** Base de las pruebas HTTP: la lista COMB-84-2026 ya calculada y publicada (8 precios) para E01 y E02. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TokensDePrueba.class)
abstract class PruebaWeb {

    static final String SERVICIO = "X-Grifo-Servicio";
    static final String CLAVE = "clave-de-servicio-de-pruebas";
    static final OffsetDateTime VIGENCIA = OffsetDateTime.parse("2026-11-25T00:00:00-05:00");

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ServicioDePrecios servicio;
    @Autowired LectorListaPetroperu lector;
    @Autowired ListaPetroperuRepository listas;
    @Autowired ValorListaRepository valores;
    @Autowired PlatformTransactionManager tx;

    Long listaId;

    @BeforeEach
    void listaPublicada() {
        BaseDePruebas.limpiar(jdbc);
        listaId = ListaDePrueba.cargarComb84(lector, listas, valores, tx);
        servicio.calcularLista(listaId);
        servicio.publicarPendientes(VIGENCIA);
    }

    BigDecimal publicado(String sede, String producto) {
        return jdbc.queryForObject("SELECT precio FROM precio_publicado t JOIN sede s ON s.id = t.sede_id"
                + " JOIN producto p ON p.id = t.producto_id WHERE s.codigo = ? AND p.codigo = ?"
                + " ORDER BY t.version DESC LIMIT 1", BigDecimal.class, sede, producto);
    }

    int contar(String sql) {
        return jdbc.queryForObject(sql, Integer.class);
    }

    static String dueno() {
        return TokensDePrueba.dueno();
    }

    static String admin() {
        return TokensDePrueba.admin();
    }
}
