package pe.edu.tecsup.grifo.producto;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Al arrancar avisa, con un error claro, si ms-precios está configurado y falta la clave de servicio: el cambio manual
 * de precio queda cerrado (409) y la API no podría leer los precios, así que se quedarían congelados sin otra señal.
 */
@Component
public class VigilanteDePrecios {

    private static final Logger log = LoggerFactory.getLogger(VigilanteDePrecios.class);

    private final String url;
    private final String clave;

    public VigilanteDePrecios(@Value("${grifo.precios.url:}") String url,
            @Value("${grifo.precios.clave-servicio:}") String clave) {
        this.url = url;
        this.clave = clave;
    }

    @EventListener(ApplicationReadyEvent.class)
    public boolean revisar() {
        boolean hayUrl = url != null && !url.isBlank();
        boolean hayClave = clave != null && !clave.isBlank();
        if (hayUrl && !hayClave) {
            log.error("GRIFO_PRECIOS_URL está definida pero GRIFO_PRECIOS_CLAVE_SERVICIO está vacía: la API no leerá "
                    + "los precios de ms-precios y el cambio manual de precio queda cerrado. Define la misma clave en "
                    + "la API y en ms-precios.");
            return false;
        }
        return true;
    }
}
