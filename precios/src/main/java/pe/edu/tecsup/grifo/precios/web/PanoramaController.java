package pe.edu.tecsup.grifo.precios.web;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.tecsup.grifo.precios.pronostico.Panorama;
import pe.edu.tecsup.grifo.precios.pronostico.ServicioDePanorama;

/** El panorama de precios: lo lee la API con su clave de servicio y el dueño con su token. Solo lectura. */
@RestController
class PanoramaController {

    private final ServicioDePanorama panorama;
    private final Consultas consultas;

    PanoramaController(ServicioDePanorama panorama, Consultas consultas) {
        this.panorama = panorama;
        this.consultas = consultas;
    }

    @GetMapping({"/api/v1/interno/panorama", "/api/v1/panorama"})
    Panorama panorama() {
        return panorama.panorama(consultas.intervencion());
    }
}
