package pe.edu.tecsup.grifo.analisis;

import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.tecsup.grifo.analisis.dto.AnalisisDtos.AnalisisRequest;
import pe.edu.tecsup.grifo.analisis.dto.AnalisisDtos.AnalisisResponse;
import pe.edu.tecsup.grifo.comun.Sesion;

/** Análisis de IA. Registrar: la cuenta de servicio REPORTES. Consultar: ADMIN y DUENO. */
@RestController
@RequestMapping("/api/v1/analisis-ia")
public class AnalisisIaController {

    private final AnalisisIaService servicio;

    public AnalisisIaController(AnalisisIaService servicio) {
        this.servicio = servicio;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AnalisisResponse registrar(@Valid @RequestBody AnalisisRequest solicitud,
            @AuthenticationPrincipal Jwt token) {
        return servicio.registrar(solicitud, Sesion.de(token));
    }

    @GetMapping
    public List<AnalisisResponse> listar(@RequestParam(required = false) String tipoPeriodo,
            @RequestParam(required = false) String periodo, @RequestParam(required = false) Short estacionId) {
        return servicio.listar(tipoPeriodo, periodo, estacionId);
    }

    @GetMapping("/{id}")
    public AnalisisResponse buscar(@PathVariable Long id) {
        return servicio.buscar(id);
    }
}
