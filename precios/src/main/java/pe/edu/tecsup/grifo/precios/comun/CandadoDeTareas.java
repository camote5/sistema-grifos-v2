package pe.edu.tecsup.grifo.precios.comun;

import javax.sql.DataSource;
import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.provider.jdbctemplate.JdbcTemplateLockProvider;
import net.javacrumbs.shedlock.spring.annotation.EnableSchedulerLock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Candado de las tareas programadas en la tabla {@code shedlock} (V8): con app-a y app-b programando, cada pasada la
 * corre solo la máquina que toma el candado. Se usa la hora de la base, no la de cada máquina, para que un reloj
 * adelantado no deje correr la misma tarea dos veces.
 */
@Configuration
@EnableSchedulerLock(defaultLockAtMostFor = "PT10M")
public class CandadoDeTareas {

    @Bean
    LockProvider candados(DataSource base) {
        return new JdbcTemplateLockProvider(JdbcTemplateLockProvider.Configuration.builder()
                .withJdbcTemplate(new JdbcTemplate(base))
                .usingDbTime()
                .build());
    }
}
