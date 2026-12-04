package pe.edu.tecsup.grifo.central.puerta;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.tecsup.grifo.central.sede.Dtos.Bloqueo;
import tools.jackson.databind.JsonNode;

/**
 * Las rutas de la app del dueño, con la misma forma que en una sede (docs/v2/backend.md 4.23). Solo el rol DUENO.
 * Los reportes diario, semanal y mensual no están aquí: son de la analítica del centro, con la misma ruta.
 */
@RestController
public class PuertaController {

    private final PuertaDelDueno puerta;
    private final VentasPorMes ventasPorMes;

    public PuertaController(PuertaDelDueno puerta, VentasPorMes ventasPorMes) {
        this.puerta = puerta;
        this.ventasPorMes = ventasPorMes;
    }

    @GetMapping("/api/v1/monitoreo/resumen")
    public JsonNode resumen(@RequestHeader("Authorization") String autorizacion) {
        return puerta.resumen(autorizacion);
    }

    @GetMapping("/api/v1/monitoreo/estaciones/{id}")
    public JsonNode estacion(@PathVariable int id, @RequestHeader("Authorization") String autorizacion) {
        return puerta.estacion(id, autorizacion);
    }

    @PostMapping("/api/v1/estaciones/{id}/bloqueo")
    public JsonNode bloqueo(@PathVariable int id, @Valid @RequestBody Bloqueo bloqueo, @AuthenticationPrincipal Jwt token,
            @RequestHeader("Authorization") String autorizacion) {
        return puerta.bloqueo(id, bloqueo.bloquear(), bloqueo.motivo(), token.getSubject(), autorizacion);
    }

    @GetMapping("/api/v1/reportes/serie/dias")
    public JsonNode serieDeDias(@RequestParam(required = false) String desde, @RequestParam(required = false) String hasta,
            @RequestParam(required = false) Integer estacionId) {
        return puerta.serieDeDias(desde, hasta, estacionId);
    }

    @GetMapping("/api/v1/reportes/serie")
    public JsonNode serie(@RequestParam(required = false) String desde, @RequestParam(required = false) String hasta,
            @RequestParam(required = false) Integer estacionId) {
        return puerta.serie(desde, hasta, estacionId);
    }

    /** Ventas por mes y sede, con una fila por cada mes y sede del rango (hasta 24 meses), para comparar. */
    @GetMapping("/api/v1/reportes/meses")
    public VentasPorMes.Respuesta meses(@RequestParam String desde, @RequestParam String hasta,
            @RequestParam(required = false) String sede) {
        return ventasPorMes.meses(desde, hasta, sede);
    }

    @GetMapping("/api/v1/productos")
    public JsonNode combustibles() {
        return puerta.combustibles();
    }

    @GetMapping("/api/v1/productos/{id}/precios-por-estacion")
    public JsonNode preciosPorSede(@PathVariable int id, @RequestHeader("Authorization") String autorizacion) {
        return puerta.preciosPorSede(id, autorizacion);
    }

    /** El historial de precios de un combustible es de ms-precios; aquí, vacío para que la app no falle. */
    @GetMapping("/api/v1/productos/{id}/precios")
    public JsonNode historial(@PathVariable int id) {
        return tools.jackson.databind.node.JsonNodeFactory.instance.arrayNode();
    }

    /** Igual que una sede con ms-precios activo: los precios no se cambian aquí. */
    @PutMapping("/api/v1/productos/{id}/precio")
    public ResponseEntity<ProblemDetail> cambiarPrecio(@PathVariable int id) {
        ProblemDetail problema = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                "Los precios los publica ms-precios para cada sede: cámbialos desde la sección de precios del centro");
        problema.setTitle("Operación bloqueada");
        return ResponseEntity.status(HttpStatus.CONFLICT).body(problema);
    }
}
