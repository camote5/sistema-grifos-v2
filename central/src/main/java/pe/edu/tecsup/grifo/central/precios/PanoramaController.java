package pe.edu.tecsup.grifo.central.precios;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/** El panorama de precios (alertas y pronóstico) para la app del dueño. Solo lectura; solo el rol DUENO. */
@RestController
public class PanoramaController {

    private final PanoramaDePrecios panorama;

    public PanoramaController(PanoramaDePrecios panorama) {
        this.panorama = panorama;
    }

    @GetMapping("/api/v1/precios/panorama")
    public JsonNode panorama() {
        return panorama.consultar();
    }
}
