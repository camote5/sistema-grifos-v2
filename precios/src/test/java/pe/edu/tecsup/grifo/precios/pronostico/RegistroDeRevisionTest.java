package pe.edu.tecsup.grifo.precios.pronostico;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.OffsetDateTime;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import pe.edu.tecsup.grifo.precios.fuentes.RecolectorPetroperu;
import pe.edu.tecsup.grifo.precios.fuentes.Revision;
import pe.edu.tecsup.grifo.precios.fuentes.RevisionDeLista;
import pe.edu.tecsup.grifo.precios.fuentes.ResultadoRevision;
import pe.edu.tecsup.grifo.precios.precio.ServicioDePrecios;

/** La revisión de Petroperú anota cuándo pudo leer la fuente; una pasada sin conexión no la renueva. */
class RegistroDeRevisionTest extends PruebaDePanorama {

    @Autowired ServicioDePrecios precios;

    private OffsetDateTime anotada() {
        return jdbc.query("SELECT revisada_en FROM revision_fuente WHERE fuente = 'PETROPERU'",
                (rs, n) -> rs.getObject(1, OffsetDateTime.class)).stream().findFirst().orElse(null);
    }

    @Test
    void una_revision_con_conexion_anota_la_hora_y_sin_conexion_no_la_cambia() {
        RecolectorPetroperu recolector = mock(RecolectorPetroperu.class);
        when(recolector.revisar()).thenReturn(new ResultadoRevision(Revision.SIN_CONEXION, null));
        var revision = new RevisionDeLista(recolector, precios, jdbc);
        revision.revisar();
        assertThat(anotada()).isNull();

        when(recolector.revisar()).thenReturn(new ResultadoRevision(Revision.SIN_CAMBIOS, null));
        revision.revisar();
        OffsetDateTime primera = anotada();
        assertThat(primera).isNotNull();

        when(recolector.revisar()).thenReturn(new ResultadoRevision(Revision.SIN_CONEXION, null));
        revision.revisar();
        assertThat(anotada()).isEqualTo(primera);
    }

    private void revisarCon(Revision revision, Long listaId) {
        RecolectorPetroperu recolector = mock(RecolectorPetroperu.class);
        when(recolector.revisar()).thenReturn(new ResultadoRevision(revision, listaId));
        new RevisionDeLista(recolector, precios, jdbc).revisar();
    }

    @Test
    void una_ilegible_que_no_guardo_lista_no_cuenta_como_revisada_y_la_que_si_guardo_si() {
        revisarCon(Revision.ILEGIBLE, null);   // la página ni siquiera traía un enlace a PDF
        assertThat(anotada()).isNull();
        revisarCon(Revision.ILEGIBLE, 123L);   // se leyó la página y se guardó la lista (que no se pudo leer)
        assertThat(anotada()).isNotNull();
    }

    @Test
    void una_lista_nueva_tambien_anota_la_revision() {
        long lista = lista("COMB-90-2026", AHORA);
        revisarCon(Revision.NUEVA, lista);
        assertThat(anotada()).isNotNull();
    }
}
