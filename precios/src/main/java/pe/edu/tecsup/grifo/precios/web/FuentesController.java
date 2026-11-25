package pe.edu.tecsup.grifo.precios.web;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.tecsup.grifo.precios.fuentes.RevisionDeLista;

@RestController
@RequestMapping("/api/v1/fuentes")
class FuentesController {

    private final Consultas consultas;
    private final RevisionDeLista revision;

    FuentesController(Consultas consultas, RevisionDeLista revision) {
        this.consultas = consultas;
        this.revision = revision;
    }

    /** La última lista leída y la última señal de cada tipo, con su antigüedad. */
    @GetMapping
    FuentesDto fuentes() {
        return consultas.fuentes();
    }

    /** Revisa la lista de Petroperú ya, sin esperar los 30 minutos. */
    @PostMapping("/petroperu/revisar")
    RevisionDto revisar() {
        RevisionDeLista.Resultado r = revision.revisar();
        return new RevisionDto(r.revision().name(), r.preciosPublicados());
    }
}
