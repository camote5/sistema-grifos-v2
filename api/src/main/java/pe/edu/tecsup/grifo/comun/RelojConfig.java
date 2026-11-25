package pe.edu.tecsup.grifo.comun;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** El reloj de la aplicación, en hora de Perú; las pruebas lo reemplazan por uno fijo. */
@Configuration
class RelojConfig {

    @Bean
    Clock reloj() {
        return Clock.system(Fechas.ZONA);
    }
}
