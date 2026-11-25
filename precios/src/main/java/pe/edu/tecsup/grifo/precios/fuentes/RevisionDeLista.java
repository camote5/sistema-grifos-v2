package pe.edu.tecsup.grifo.precios.fuentes;

import org.springframework.stereotype.Component;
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

    public RevisionDeLista(RecolectorPetroperu petroperu, ServicioDePrecios precios) {
        this.petroperu = petroperu;
        this.precios = precios;
    }

    public Resultado revisar() {
        ResultadoRevision r = petroperu.revisar();
        if (r.revision() == Revision.NUEVA) {
            precios.calcularLista(r.listaId());
        }
        precios.calcularUltimaLista();   // completa una lista que quedó a medias
        return new Resultado(r.revision(), precios.publicarPendientes());
    }
}
