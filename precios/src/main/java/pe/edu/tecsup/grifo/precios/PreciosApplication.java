package pe.edu.tecsup.grifo.precios;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class PreciosApplication {

    public static void main(String[] args) {
        SpringApplication.run(PreciosApplication.class, args);
    }
}
