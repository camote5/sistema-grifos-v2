package pe.edu.tecsup.grifo.documento;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Parámetros de la verificación de documentos (grifo.documentos.*).
 *
 * @param url dirección base del proveedor
 * @param token token del proveedor; solo por variable de entorno, nunca en el código
 * @param vigenciaDni cuánto vale una verificación de DNI: el nombre casi nunca cambia
 * @param vigenciaRuc cuánto vale una de RUC: estado, condición y dirección sí cambian
 * @param tiempoEspera cuánto se espera al proveedor antes de seguir sin él
 */
@ConfigurationProperties(prefix = "grifo.documentos")
public record ConfiguracionDocumentos(String url, String token, Duration vigenciaDni, Duration vigenciaRuc,
        Duration tiempoEspera) {

    public ConfiguracionDocumentos {
        url = url != null && !url.isBlank() ? url : "https://api.decolecta.com";
        vigenciaDni = vigenciaDni != null ? vigenciaDni : Duration.ofDays(365);
        vigenciaRuc = vigenciaRuc != null ? vigenciaRuc : Duration.ofDays(30);
        tiempoEspera = tiempoEspera != null ? tiempoEspera : Duration.ofSeconds(3);
    }
}
