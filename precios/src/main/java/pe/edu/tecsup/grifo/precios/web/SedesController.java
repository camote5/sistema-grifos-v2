package pe.edu.tecsup.grifo.precios.web;

import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.tecsup.grifo.precios.precio.Sede;
import pe.edu.tecsup.grifo.precios.precio.ServicioDeSedes;

@RestController
@RequestMapping("/api/v1/sedes")
class SedesController {

    private final ServicioDeSedes sedes;

    SedesController(ServicioDeSedes sedes) {
        this.sedes = sedes;
    }

    private static SedeDto dto(Sede s) {
        return new SedeDto(s.getCodigo(), s.getNombre(), s.getPlanta(), s.getActiva());
    }

    @GetMapping
    List<SedeDto> listar() {
        return sedes.listar().stream().map(SedesController::dto).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    SedeDto crear(@Valid @RequestBody SedeNueva peticion) {
        return dto(sedes.crear(peticion.codigo().trim(), peticion.nombre().trim(), peticion.planta().trim().toUpperCase()));
    }

    @PutMapping("/{codigo}")
    SedeDto cambiar(@PathVariable String codigo, @Valid @RequestBody SedeCambio peticion) {
        return dto(sedes.cambiar(codigo, peticion.nombre().trim(), peticion.planta().trim().toUpperCase(),
                peticion.activa()));
    }
}
