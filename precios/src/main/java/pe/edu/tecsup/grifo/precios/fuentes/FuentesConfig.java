package pe.edu.tecsup.grifo.precios.fuentes;

import java.time.Duration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class FuentesConfig {

    @Bean
    ClienteFuentes clienteFuentes() {
        return ClienteFuentes.conTiempos(Duration.ofSeconds(5), Duration.ofSeconds(20));
    }
}
