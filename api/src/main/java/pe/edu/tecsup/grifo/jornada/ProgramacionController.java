package pe.edu.tecsup.grifo.jornada;

import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.tecsup.grifo.comun.Sesion;
import pe.edu.tecsup.grifo.jornada.dto.PersonalDtos.CopiaDeSemanaRequest;
import pe.edu.tecsup.grifo.jornada.dto.PersonalDtos.ProgramacionDeTrabajador;
import pe.edu.tecsup.grifo.jornada.dto.PersonalDtos.ProgramacionRequest;
import pe.edu.tecsup.grifo.jornada.dto.PersonalDtos.TurnoResponse;

/** Programación de turnos del personal (docs/v2/backend.md 4.14). Solo ADMIN. */
@RestController
@RequestMapping("/api/v1/programacion")
public class ProgramacionController {

    private final ProgramacionService servicio;

    public ProgramacionController(ProgramacionService servicio) {
        this.servicio = servicio;
    }

    @GetMapping
    public List<ProgramacionDeTrabajador> listar(@RequestParam(required = false) LocalDate desde,
            @RequestParam(required = false) LocalDate hasta) {
        return servicio.listar(desde, hasta);
    }

    @GetMapping("/turnos")
    public List<TurnoResponse> turnos() {
        return servicio.turnos();
    }

    @PutMapping
    @ResponseStatus(HttpStatus.OK)
    public void asignar(@Valid @RequestBody ProgramacionRequest cambio, @AuthenticationPrincipal Jwt token) {
        servicio.asignar(cambio, Sesion.de(token));
    }

    @PostMapping("/copiar-semana")
    public List<ProgramacionDeTrabajador> copiarSemana(@Valid @RequestBody CopiaDeSemanaRequest solicitud,
            @AuthenticationPrincipal Jwt token) {
        return servicio.copiarSemana(solicitud.desde(), Sesion.de(token));
    }
}
