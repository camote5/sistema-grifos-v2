package pe.edu.tecsup.grifo.precios.fuentes;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import pe.edu.tecsup.grifo.precios.comun.Fechas;
import pe.edu.tecsup.grifo.precios.precio.ServicioDePrecios;

/**
 * Una pasada completa: busca la lista de Petroperú, calcula lo que falte y publica al instante lo aprobado cuya
 * vigencia ya llegó. La usan la programación (cada 30 min) y el botón «revisar ya» del dueño.
 */
@Component
public class RevisionDeLista {

    /** Qué pasó con la lista y cuántos precios salieron en esta pasada. */
    public record Resultado(Revision revision, int preciosPublicados) {
    }

    private final RecolectorPetroperu petroperu;
    private final ServicioDePrecios precios;

    private final JdbcTemplate jdbc;

    public RevisionDeLista(RecolectorPetroperu petroperu, ServicioDePrecios precios, JdbcTemplate jdbc) {
        this.petroperu = petroperu;
        this.precios = precios;
        this.jdbc = jdbc;
    }

    public Resultado revisar() {
        ResultadoRevision r = petroperu.revisar();
        anotarRevision(r);
        if (r.revision() == Revision.NUEVA) {
            precios.calcularLista(r.listaId());
        }
        precios.calcularUltimaLista();   // completa una lista que quedó a medias
        return new Resultado(r.revision(), precios.publicarPendientes());
    }

    /**
     * Anota cuándo se pudo revisar la fuente (el panorama avisa si pasan más de 24 h): solo con una lista NUEVA, sin
     * cambios, o ilegible pero guardada. Sin conexión o con una página sin enlace a PDF no cuenta.
     */
    private void anotarRevision(ResultadoRevision r) {
        boolean revisada = r.revision() == Revision.NUEVA || r.revision() == Revision.SIN_CAMBIOS
                || (r.revision() == Revision.ILEGIBLE && r.listaId() != null);
        if (!revisada) {
            return;
        }
        try {
            jdbc.update("INSERT INTO revision_fuente (fuente, revisada_en) VALUES ('PETROPERU', ?)"
                    + " ON CONFLICT (fuente) DO UPDATE SET revisada_en = EXCLUDED.revisada_en", Fechas.ahora());
        } catch (RuntimeException e) {
            // solo es un dato para avisar: nunca frena la revisión
        }
    }
}
