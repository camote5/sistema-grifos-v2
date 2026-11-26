package pe.edu.tecsup.grifo.central;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

class IngresoDelDuenoTest extends PruebaCentral {

    private org.springframework.test.web.servlet.ResultActions ingresar(String usuario, String clave) throws Exception {
        return mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + usuario + "\",\"password\":\"" + clave + "\"}"));
    }

    @Test
    void elDuenoIngresaYRecibeUnTokenDelCentroConRolDueno() throws Exception {
        String cuerpo = ingresar("dueno", "clave-del-dueno").andExpect(status().isOk())
                .andExpect(jsonPath("$.usuario.username").value("dueno"))
                .andExpect(jsonPath("$.usuario.rol").value("DUENO"))
                .andExpect(jsonPath("$.expiraEn").isNumber())
                .andReturn().getResponse().getContentAsString();

        var claims = SignedJWT.parse(json(cuerpo).get("token").asString()).getJWTClaimsSet();
        assertThat(claims.getIssuer()).isEqualTo("grifo-central");
        assertThat(claims.getSubject()).isEqualTo("dueno");
        assertThat(claims.getStringClaim("rol")).isEqualTo("DUENO");
    }

    @Test
    void elNombreDeUsuarioNoDistingueMayusculasNiEspacios() throws Exception {
        ingresar("  DUENO ", "clave-del-dueno").andExpect(status().isOk());
    }

    @Test
    void unaContrasenaEquivocadaDa401YDiceCuantosIntentosQuedan() throws Exception {
        ingresar("dueno", "otra").andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("Usuario o contraseña incorrectos. Te quedan 4 intentos"));
    }

    @Test
    void unUsuarioQueNoExisteRecibeElMismoMensajeSinContarIntentos() throws Exception {
        ingresar("nadie", "otra").andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("Usuario o contraseña incorrectos"));
    }

    @Test
    void alQuintoFalloLaCuentaEsperaQuinceMinutosAunqueLaContrasenaSeaBuena() throws Exception {
        for (int i = 0; i < 5; i++) {
            ingresar("dueno", "otra");
        }
        ingresar("dueno", "clave-del-dueno").andExpect(status().isTooManyRequests());
    }

    @Test
    void losFallosSimultaneosSeCuentanTodos() throws Exception {
        // sin candado, cuatro fallos a la vez leerían el mismo contador y contarían como uno
        var hilos = java.util.concurrent.Executors.newFixedThreadPool(4);
        try {
            var tareas = new java.util.ArrayList<java.util.concurrent.Future<?>>();
            for (int i = 0; i < 4; i++) {
                tareas.add(hilos.submit(() -> ingresar("dueno", "otra").andReturn()));
            }
            for (var tarea : tareas) {
                tarea.get();
            }
        } finally {
            hilos.shutdown();
        }
        assertThat(jdbc.queryForObject("SELECT intentos_fallidos FROM dueno", Integer.class)).isEqualTo(4);
    }

    @Test
    void unaContrasenaDeMasDe72BytesSeRechazaConUn400() throws Exception {
        mvc.perform(post("/api/v1/auth/clave").header("Authorization", dueno()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"actual\":\"clave-del-dueno\",\"nueva\":\"" + "a".repeat(73) + "\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void unIngresoCorrectoReiniciaLosIntentos() throws Exception {
        ingresar("dueno", "otra");
        ingresar("dueno", "clave-del-dueno").andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT intentos_fallidos FROM dueno", Integer.class)).isZero();
    }

    @Test
    void unaCuentaDesactivadaNoIngresaNiSigueUsandoSuToken() throws Exception {
        String token = dueno();
        jdbc.update("UPDATE dueno SET activo = false");

        ingresar("dueno", "clave-del-dueno").andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/auth/yo").header("Authorization", token)).andExpect(status().isUnauthorized());
    }

    @Test
    void conSuTokenElDuenoVeQuienEsYLoRenueva() throws Exception {
        String token = dueno();
        mvc.perform(get("/api/v1/auth/yo").header("Authorization", token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("dueno")).andExpect(jsonPath("$.nombre").value("Dueño de prueba"));
        mvc.perform(post("/api/v1/auth/renovar").header("Authorization", token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isString());
    }

    @Test
    void sinTokenNoSeVeNadaPeroLaLlavePublicaSi() throws Exception {
        mvc.perform(get("/api/v1/auth/yo")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/sedes")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/auth/jwks")).andExpect(status().isOk())
                .andExpect(jsonPath("$.keys[0].kty").value("RSA"))
                .andExpect(jsonPath("$.keys[0].d").doesNotExist());
    }

    @Test
    void elDuenoCambiaSuContrasenaConLaActual() throws Exception {
        String token = dueno();
        mvc.perform(post("/api/v1/auth/clave").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"actual\":\"mala\",\"nueva\":\"otra-clave-larga\"}")).andExpect(status().isUnprocessableContent());
        mvc.perform(post("/api/v1/auth/clave").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"actual\":\"clave-del-dueno\",\"nueva\":\"corta\"}")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/auth/clave").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"actual\":\"clave-del-dueno\",\"nueva\":\"otra-clave-larga\"}")).andExpect(status().isNoContent());
        ingresar("dueno", "otra-clave-larga").andExpect(status().isOk());
    }
}
