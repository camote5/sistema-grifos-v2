package pe.edu.tecsup.grifo.precios.comun;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Al arrancar avisa, con un error claro, si la API está configurada y falta la clave de servicio: sin ella el servicio
 * falla cerrado (la API rechaza cada aviso con 401) y los precios dejarían de llegar sin ninguna otra señal.
 */
@Component
public class VigilanteDeConfiguracion {

    private static final Logger log = LoggerFactory.getLogger(VigilanteDeConfiguracion.class);

    private final String apiUrl;
    private final String clave;

    public VigilanteDeConfiguracion(@Value("${grifo.api.url:}") String apiUrl,
            @Value("${grifo.precios.clave-servicio:}") String clave) {
        this.apiUrl = apiUrl;
        this.clave = clave;
    }

    @EventListener(ApplicationReadyEvent.class)
    public boolean revisar() {
        boolean hayApi = apiUrl != null && !apiUrl.isBlank();
        boolean hayClave = clave != null && !clave.isBlank();
        if (hayApi && !hayClave) {
            log.error("GRIFO_API_URL está definida pero GRIFO_PRECIOS_CLAVE_SERVICIO está vacía: la API rechazará "
                    + "todos los avisos y no leerá los precios. Define la misma clave en ms-precios y en la API.");
            return false;
        }
        return true;
    }
}
