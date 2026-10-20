package pe.edu.tecsup.grifo;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class GrifoApiApplication {

	public static void main(String[] args) {
		SpringApplication.run(GrifoApiApplication.class, args);
	}

}
