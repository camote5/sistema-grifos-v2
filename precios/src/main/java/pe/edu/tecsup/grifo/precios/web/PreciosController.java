package pe.edu.tecsup.grifo.precios.web;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.tecsup.grifo.precios.precio.ServicioDePrecios;

@RestController
@RequestMapping("/api/v1/precios")
class PreciosController {

    private final ServicioDePrecios servicio;
    private final Consultas consultas;

    PreciosController(ServicioDePrecios servicio, Consultas consultas) {
        this.servicio = servicio;
        this.consultas = consultas;
    }

    /** La API pide con {@code desdeVersion}; las personas, con {@code sede}. */
    @GetMapping("/vigentes")
    PreciosVigentes vigentes(@RequestParam(required = false) Long desdeVersion,
            @RequestParam(required = false) String sede) {
        return consultas.vigentes(desdeVersion, sede);
    }

    /** Precio manual (el GNV) de una sede. */
    @PostMapping("/manual")
    @ResponseStatus(HttpStatus.CREATED)
    PrecioVigente manual(@Valid @RequestBody PrecioManual peticion, @AuthenticationPrincipal Jwt jwt) {
        return consultas.aPrecio(servicio.publicarManual(peticion.sede(), peticion.producto(), peticion.precio(),
                Usuarios.id(jwt)));
    }
}
