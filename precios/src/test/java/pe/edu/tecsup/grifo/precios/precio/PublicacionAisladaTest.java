package pe.edu.tecsup.grifo.precios.precio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import pe.edu.tecsup.grifo.precios.BaseDePruebas;
import pe.edu.tecsup.grifo.precios.ListaDePrueba;
import pe.edu.tecsup.grifo.precios.calculo.Revisor;
import pe.edu.tecsup.grifo.precios.lista.LectorListaPetroperu;

/** m6: un cálculo que falla al publicar no revierte ni frena a los demás de la misma tanda. */
@SpringBootTest
class PublicacionAisladaTest {

    static final OffsetDateTime VIGENCIA = OffsetDateTime.parse("2026-11-25T00:00:00-05:00");

    @Autowired JdbcTemplate jdbc;
    @Autowired ServicioDePrecios servicio;
    @Autowired LectorListaPetroperu lector;
    @Autowired ListaPetroperuRepository listas;
    @Autowired ValorListaRepository valores;
    @Autowired PlatformTransactionManager tx;
    @MockitoSpyBean Revisor revisor;

    Long listaId;

    @BeforeEach
    void preparar() {
        BaseDePruebas.limpiar(jdbc);
        listaId = ListaDePrueba.cargarComb84(lector, listas, valores, tx);
        servicio.calcularLista(listaId);
    }

    @Test
    void un_calculo_que_falla_no_revierte_la_tanda_y_los_demas_se_publican() {
        // el Gasohol Premium (18.05) revienta al revisarse: las dos sedes
        doThrow(new IllegalStateException("falla de prueba")).when(revisor)
                .revisar(argThat(e -> e != null && e.precio() != null && e.precio().compareTo(new BigDecimal("18.05")) == 0));
        assertThat(servicio.publicarPendientes(VIGENCIA)).isEqualTo(12);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM precio_publicado", Integer.class)).isEqualTo(12);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM calculo WHERE resultado = 'PENDIENTE'", Integer.class))
                .isEqualTo(2);
    }
}
