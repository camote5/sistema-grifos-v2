package pe.edu.tecsup.grifo.auth;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import java.time.LocalTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.prueba.Acceso;
import pe.edu.tecsup.grifo.prueba.Playa;

/**
 * Datos del equipo para la pantalla de ingreso de la terminal (POST /api/v1/auth/terminal/equipo). Criterios:
 * 1. Con la credencial de una terminal activa devuelve su código, isla, estación, las mangueras activas de su
 *    isla (ordenadas) y el turno del momento en hora de Lima (Noche cruza la medianoche). Un reloj fijo
 *    obligaría a otro contexto de Spring (otras 10 conexiones al servidor de pruebas): en su lugar la prueba
 *    mueve los horarios de los turnos alrededor de la hora real, dentro de la transacción que se deshace.
 * 2. Sin turno que contenga la hora, turno es null.
 * 3. Sin credencial, 400; terminal desactivada o equipo desvinculado, 403 con el mensaje de siempre.
 * 4. La cookie grifo_terminal sirve con la cabecera del navegador y se reemite; sin la cabecera no.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class EquipoDeTerminalTest {

    private static final String CLIENTE = "X-Grifo-Cliente";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void preparar() {
        int terminal = Acceso.terminal(jdbc);
        jdbc.update("UPDATE terminal SET isla_id = 1 WHERE id = ?", terminal);
        int producto = jdbc.queryForObject("INSERT INTO producto (codigo, nombre, tipo, unidad) "
                + "VALUES ('EQ-G90', 'Gasohol 90', 'COMBUSTIBLE', 'GAL') RETURNING id", Integer.class);
        int tanque = jdbc.queryForObject("INSERT INTO tanque (estacion_id, codigo, producto_id, capacidad_gal, "
                + "nivel_minimo_gal, nivel_critico_gal) VALUES (1, 'EQ-TQ', ?, 10000, 1500, 500) RETURNING id",
                Integer.class, producto);
        // El segundo surtidor arma su manguera primero: el orden de creación no es el de los números.
        int s1 = Playa.surtidor(jdbc, 1);
        int s2 = Playa.surtidor(jdbc, 1);
        Playa.manguera(jdbc, s2, tanque);
        Playa.manguera(jdbc, s1, tanque);
        Playa.manguera(jdbc, s1, tanque);
        int inactiva = Playa.manguera(jdbc, s1, tanque);
        jdbc.update("UPDATE manguera SET activo = false WHERE id = ?", inactiva);
        int otraIsla = Playa.surtidor(jdbc, 2);
        Playa.manguera(jdbc, otraIsla, tanque);
    }

    @Test
    void conLaCredencialDeUnaTerminalActivaDevuelveSuEquipo() throws Exception {
        // Noche es la que contiene la hora de ahora (de hace 2 h a dentro de 2 h); las otras, más adelante.
        turnos(5, 6, 7, 8, -2, 2);
        equipo(Acceso.CREDENCIAL)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.codigo").value("T-PRUEBA"))
                .andExpect(jsonPath("$.nombre").value("Terminal de prueba"))
                .andExpect(jsonPath("$.terminalId").isNumber())
                .andExpect(jsonPath("$.islaCodigo").value("I-01"))
                .andExpect(jsonPath("$.estacionCodigo").value("E01"))
                .andExpect(jsonPath("$.estacionNombre").isNotEmpty())
                // Las numera la base por isla; la del segundo surtidor se creó primero y aun así sale ordenada.
                .andExpect(jsonPath("$.mangueras[0]").value(7))
                .andExpect(jsonPath("$.mangueras[1]").value(8))
                .andExpect(jsonPath("$.mangueras[2]").value(13))
                .andExpect(jsonPath("$.mangueras.length()").value(3))
                .andExpect(jsonPath("$.turno.nombre").value("Noche"))
                .andExpect(jsonPath("$.turno.horaInicio").value(org.hamcrest.Matchers.matchesPattern("\\d\\d:\\d\\d:\\d\\d")))
                .andExpect(jsonPath("$.turno.horaFin").value(org.hamcrest.Matchers.matchesPattern("\\d\\d:\\d\\d:\\d\\d")));
    }

    @Test
    void sinTurnoQueContengaLaHoraElTurnoEsNull() throws Exception {
        turnos(5, 6, 7, 8, 9, 10);
        equipo(Acceso.CREDENCIAL)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.turno").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void sinIslaNoHayMangueras() throws Exception {
        jdbc.update("UPDATE terminal SET isla_id = NULL WHERE codigo = 'T-PRUEBA'");
        equipo(Acceso.CREDENCIAL)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.islaCodigo").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.mangueras.length()").value(0));
    }

    @Test
    void sinCredencialResponde400() throws Exception {
        mvc.perform(post("/api/v1/auth/terminal/equipo").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errores.terminal").value("La credencial de la terminal es obligatoria"));
    }

    @Test
    void terminalDesactivadaOEquipoDesvinculadoResponde403() throws Exception {
        String mensaje = "Este equipo no es una terminal activa; pide al administrador que lo active";
        equipo("credencial-inventada").andExpect(status().isForbidden()).andExpect(jsonPath("$.detail").value(mensaje));
        jdbc.update("UPDATE terminal SET activo = false WHERE codigo = 'T-PRUEBA'");
        equipo(Acceso.CREDENCIAL).andExpect(status().isForbidden()).andExpect(jsonPath("$.detail").value(mensaje));
        jdbc.update("UPDATE terminal SET activo = true, credencial_hash = NULL WHERE codigo = 'T-PRUEBA'");
        equipo(Acceso.CREDENCIAL).andExpect(status().isForbidden()).andExpect(jsonPath("$.detail").value(mensaje));
    }

    @Test
    void laCookieDelEquipoSirveConLaCabeceraDelNavegadorYSeReemite() throws Exception {
        mvc.perform(cookie(post("/api/v1/auth/terminal/equipo").header(CLIENTE, "navegador")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.codigo").value("T-PRUEBA"))
                .andExpect(header().string(HttpHeaders.SET_COOKIE,
                        org.hamcrest.Matchers.startsWith("grifo_terminal=" + Acceso.CREDENCIAL)));
        mvc.perform(cookie(post("/api/v1/auth/terminal/equipo")))
                .andExpect(status().isBadRequest());
    }

    /** Mueve los turnos (Mañana, Tarde, Noche) a ventanas de una hora que empiezan N horas después de ahora. */
    private void turnos(int... desdeHoras) {
        LocalTime ahora = LocalTime.now(Fechas.ZONA);
        String[] nombres = {"Mañana", "Tarde", "Noche"};
        for (int i = 0; i < nombres.length; i++) {
            jdbc.update("UPDATE turno SET hora_inicio = ?, hora_fin = ? WHERE nombre = ?",
                    java.sql.Time.valueOf(ahora.plusHours(desdeHoras[2 * i]).withNano(0)),
                    java.sql.Time.valueOf(ahora.plusHours(desdeHoras[2 * i + 1]).withNano(0)), nombres[i]);
        }
    }

    private MockHttpServletRequestBuilder cookie(MockHttpServletRequestBuilder peticion) {
        return peticion.cookie(new Cookie("grifo_terminal", Acceso.CREDENCIAL));
    }

    private ResultActions equipo(String credencial) throws Exception {
        return mvc.perform(post("/api/v1/auth/terminal/equipo").contentType(MediaType.APPLICATION_JSON)
                .content("{\"terminal\":\"" + credencial + "\"}"));
    }
}
