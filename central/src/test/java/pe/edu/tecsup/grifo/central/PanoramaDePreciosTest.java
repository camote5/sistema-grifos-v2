package pe.edu.tecsup.grifo.central;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withNoContent;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.client.MockRestServiceServer;
import pe.edu.tecsup.grifo.central.precios.ClienteDePrecios;
import pe.edu.tecsup.grifo.central.precios.PanoramaDePrecios;

/**
 * El panorama de precios que el centro retransmite al dueño: solo DUENO, con caché de 60 s, el último bueno de menos
 * de 10 minutos si ms-precios falla y, si no hay, «no disponible»; nunca un error del servidor.
 */
@TestPropertySource(properties = {"grifo.central.precios.url=http://precios.prueba:8082",
        "grifo.central.precios.clave-servicio=clave-de-prueba", "grifo.central.precios.espera=700ms"})
class PanoramaDePreciosTest extends PruebaCentral {

    private static final String RUTA = "http://precios.prueba:8082/api/v1/interno/panorama";
    private static final String PANORAMA = """
            {"generadoEn":"2026-11-26T10:00:00-05:00",
             "senales":[{"tipo":"BRENT","valor":95.40,"unidad":"USD","fechaDato":"2026-11-26T09:55:00-05:00",
                         "variacionPct":6.10,"dias":3,"vigente":true,"campoNuevo":1}],
             "pronostico":{"resultado":"SUBIDA_PROBABLE","titulo":"Próxima lista: probable subida",
                           "condiciones":[{"texto":"Brent en 3 días > 4 %","valorHoy":"+6.1 %","cumple":true}],
                           "aciertos":4,"repasadas":6,"aciertoPct":null,"rangoMin":0.20,"rangoMax":0.35,
                           "productoDelRango":"Gasohol Regular"},
             "alertas":[{"tipo":"SENAL_BRUSCA","gravedad":"MEDIA","titulo":"El Brent se movió bruscamente",
                         "detalle":"El Brent subió 6.1 % en 3 días","sede":null,"producto":null,
                         "desde":"2026-11-26T09:55:00-05:00"}]}""";

    @Autowired private ClienteDePrecios cliente;
    @Autowired private PanoramaDePrecios panorama;
    @Autowired private JwtEncoder codificador;

    private MockRestServiceServer precios;
    private Reloj reloj;

    /** Un reloj que la prueba adelanta a su gusto. */
    static final class Reloj extends Clock {
        Instant ahora = Instant.parse("2026-11-26T15:00:00Z");

        void avanzar(Duration d) {
            ahora = ahora.plus(d);
        }

        @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zona) { return this; }
        @Override public Instant instant() { return ahora; }
    }

    @BeforeEach
    void servidorFalso() {
        precios = MockRestServiceServer.bindTo(cliente.constructor()).build();
        cliente.reconstruir();
        reloj = new Reloj();
        panorama.usarReloj(reloj);
        panorama.olvidar();
    }

    private void respondera(org.springframework.test.web.client.ResponseCreator respuesta) {
        precios.reset();   // MockRestServiceServer no admite nuevas expectativas después de la primera petición
        precios.expect(once(), requestTo(RUTA)).andExpect(method(HttpMethod.GET))
                .andExpect(header("X-Grifo-Servicio", "clave-de-prueba")).andExpect(headerDoesNotExist("Authorization"))
                .andRespond(respuesta);
    }

    private String token(String rol) {
        Instant ahora = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder().issuer("grifo-central").subject("alguien").issuedAt(ahora)
                .expiresAt(ahora.plus(1, ChronoUnit.HOURS)).claim("rol", rol)
                .claim("did", jdbc.queryForObject("SELECT id FROM dueno LIMIT 1", Integer.class)).build();
        return "Bearer " + codificador.encode(JwtEncoderParameters.from(
                JwsHeader.with(SignatureAlgorithm.RS256).build(), claims)).getTokenValue();
    }

    @Test
    void sin_token_es_401_y_con_otro_rol_es_403() throws Exception {
        mvcGet(null).andExpect(status().isUnauthorized());
        mvcGet(token("OPERADOR")).andExpect(status().isForbidden());
        mvcGet(token("ADMIN")).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/precios/panorama").header(CELDA, "E01").header(CLAVE, "x"))
                .andExpect(status().is4xxClientError());
        precios.verify();   // ni siquiera se llamó a ms-precios
    }

    private org.springframework.test.web.servlet.ResultActions mvcGet(String autorizacion) throws Exception {
        var peticion = get("/api/v1/precios/panorama");
        return mvc.perform(autorizacion == null ? peticion : peticion.header("Authorization", autorizacion));
    }

    @Test
    void el_dueno_recibe_el_panorama_con_sus_cifras_exactas_y_los_campos_que_no_conoce() throws Exception {
        respondera(withSuccess(PANORAMA, MediaType.APPLICATION_JSON));
        mvcGet(dueno()).andExpect(status().isOk())
                .andExpect(jsonPath("$.disponible").value(true))
                .andExpect(jsonPath("$.desactualizado").value(false))
                .andExpect(jsonPath("$.consultadoEn").isNotEmpty())
                .andExpect(jsonPath("$.generadoEn").value("2026-11-26T10:00:00-05:00"))
                .andExpect(jsonPath("$.senales[0].variacionPct").value(6.10))
                .andExpect(jsonPath("$.senales[0].campoNuevo").value(1))
                .andExpect(jsonPath("$.pronostico.resultado").value("SUBIDA_PROBABLE"))
                .andExpect(jsonPath("$.pronostico.aciertoPct").value((Object) null))
                .andExpect(jsonPath("$.pronostico.rangoMin").value(0.20))
                .andExpect(jsonPath("$.pronostico.condiciones[0].valorHoy").value("+6.1 %"))
                .andExpect(jsonPath("$.alertas[0].tipo").value("SENAL_BRUSCA"));
        precios.verify();
    }

    @Test
    void los_decimales_llegan_sin_pasar_por_double() throws Exception {
        respondera(withSuccess(PANORAMA.replace("0.20", "0.2000000000000000001"), MediaType.APPLICATION_JSON));
        String cuerpo = mvcGet(dueno()).andReturn().getResponse().getContentAsString();
        assertThat(cuerpo).contains("0.2000000000000000001");
    }

    @Test
    void dentro_de_60_segundos_no_vuelve_a_llamar_a_ms_precios() throws Exception {
        respondera(withSuccess(PANORAMA, MediaType.APPLICATION_JSON));   // una sola respuesta esperada
        String dueno = dueno();
        mvcGet(dueno).andExpect(jsonPath("$.disponible").value(true));
        reloj.avanzar(Duration.ofSeconds(59));
        mvcGet(dueno).andExpect(jsonPath("$.disponible").value(true)).andExpect(jsonPath("$.desactualizado").value(false));
        precios.verify();
    }

    @Test
    void si_ms_precios_falla_pasados_60_segundos_sale_el_ultimo_bueno_marcado_desactualizado() throws Exception {
        respondera(withSuccess(PANORAMA, MediaType.APPLICATION_JSON));
        String dueno = dueno();
        String primero = mvcGet(dueno).andReturn().getResponse().getContentAsString();
        reloj.avanzar(Duration.ofSeconds(61));
        respondera(withServerError());
        String consultado = json(primero).get("consultadoEn").asString();
        mvcGet(dueno).andExpect(status().isOk())
                .andExpect(jsonPath("$.disponible").value(true))
                .andExpect(jsonPath("$.desactualizado").value(true))
                .andExpect(jsonPath("$.consultadoEn").value(consultado))   // la hora del dato bueno, no la de ahora
                .andExpect(jsonPath("$.generadoEn").value("2026-11-26T10:00:00-05:00"))
                .andExpect(jsonPath("$.pronostico.resultado").value("SUBIDA_PROBABLE"));
        precios.verify();
    }

    @Test
    void con_el_ultimo_bueno_de_mas_de_10_minutos_ya_no_esta_disponible() throws Exception {
        respondera(withSuccess(PANORAMA, MediaType.APPLICATION_JSON));
        String dueno = dueno();
        mvcGet(dueno);
        reloj.avanzar(Duration.ofMinutes(10).plusSeconds(1));
        respondera(withServerError());
        noDisponible(mvcGet(dueno));
    }

    @Test
    void sin_panorama_previo_y_ms_precios_caido_responde_200_no_disponible() throws Exception {
        respondera(withServerError());
        noDisponible(mvcGet(dueno()));
    }

    @Test
    void una_respuesta_ilegible_un_204_o_un_json_que_no_es_objeto_cuentan_como_falla() throws Exception {
        String dueno = dueno();
        for (var respuesta : new org.springframework.test.web.client.ResponseCreator[] {
                withSuccess("<html>no es json</html>", MediaType.TEXT_HTML), withNoContent(),
                withSuccess("[1,2,3]", MediaType.APPLICATION_JSON), withSuccess("", MediaType.APPLICATION_JSON)}) {
            panorama.olvidar();
            respondera(respuesta);
            noDisponible(mvcGet(dueno));
        }
    }

    @Test
    void un_ms_precios_lento_no_cuelga_al_dueno() throws Exception {
        precios.expect(once(), requestTo(RUTA)).andRespond(request -> {
            try {
                Thread.sleep(3000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return withSuccess(PANORAMA, MediaType.APPLICATION_JSON).createResponse(request);
        });
        long inicio = System.nanoTime();
        noDisponible(mvcGet(dueno()));
        assertThat(Duration.ofNanos(System.nanoTime() - inicio)).isLessThan(Duration.ofSeconds(2));
    }

    /** Un ms-precios que no contesta: cuenta las llamadas y tarda 3 s (más que la espera de estas pruebas). */
    private java.util.concurrent.atomic.AtomicInteger colgado() {
        var llamadas = new java.util.concurrent.atomic.AtomicInteger();
        precios.reset();
        precios.expect(org.springframework.test.web.client.ExpectedCount.manyTimes(), requestTo(RUTA)).andRespond(request -> {
            llamadas.incrementAndGet();
            try {
                Thread.sleep(3000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return withSuccess(PANORAMA, MediaType.APPLICATION_JSON).createResponse(request);
        });
        return llamadas;
    }

    /** Lanza n peticiones a la vez; devuelve cuánto tardó cada una (ms) y deja sus cuerpos en {@code cuerpos}. */
    private long[] enParalelo(int n, String dueno, java.util.List<String> cuerpos) throws Exception {
        long[] tiempos = new long[n];
        var hilos = new java.util.ArrayList<Thread>();
        for (int i = 0; i < n; i++) {
            int k = i;
            Thread t = Thread.ofVirtual().unstarted(() -> {
                long inicio = System.nanoTime();
                try {
                    String cuerpo = mvcGet(dueno).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
                    synchronized (cuerpos) {
                        cuerpos.add(cuerpo);
                    }
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
                tiempos[k] = (System.nanoTime() - inicio) / 1_000_000;
            });
            hilos.add(t);
        }
        hilos.forEach(Thread::start);
        for (Thread t : hilos) {
            t.join();
        }
        return tiempos;
    }

    @Test
    void con_ms_precios_colgado_las_peticiones_simultaneas_terminan_antes_de_6_s_con_una_sola_llamada() throws Exception {
        String dueno = dueno();
        var llamadas = colgado();
        var cuerpos = new java.util.ArrayList<String>();
        long[] tiempos = enParalelo(6, dueno, cuerpos);
        assertThat(llamadas.get()).isEqualTo(1);
        assertThat(java.util.Arrays.stream(tiempos).max().orElseThrow()).isLessThan(2500);   // no se encolan 5 s cada una
        assertThat(cuerpos).hasSize(6).allSatisfy(c -> assertThat(json(c).get("disponible").asBoolean()).isFalse());
    }

    @Test
    void la_espera_configurada_nunca_pasa_de_6_segundos() {
        assertThat(new PanoramaDePrecios(cliente, Duration.ofSeconds(30)).espera()).isEqualTo(Duration.ofSeconds(6));
        assertThat(new PanoramaDePrecios(cliente, Duration.ofSeconds(2)).espera()).isEqualTo(Duration.ofSeconds(2));
    }

    @Test
    void tras_una_falla_no_se_reintenta_durante_20_segundos() throws Exception {
        String dueno = dueno();
        respondera(withServerError());
        noDisponible(mvcGet(dueno));
        reloj.avanzar(Duration.ofSeconds(19));
        noDisponible(mvcGet(dueno));   // sin tocar a ms-precios: no hay otra expectativa y no falla
        precios.verify();
        reloj.avanzar(Duration.ofSeconds(2));   // ya pasaron 21 s: vuelve a intentar
        respondera(withSuccess(PANORAMA, MediaType.APPLICATION_JSON));
        mvcGet(dueno).andExpect(jsonPath("$.disponible").value(true));
        precios.verify();
    }

    @Test
    void mientras_se_refresca_los_demas_reciben_al_instante_el_ultimo_bueno_desactualizado() throws Exception {
        String dueno = dueno();
        respondera(withSuccess(PANORAMA, MediaType.APPLICATION_JSON));
        mvcGet(dueno);
        reloj.avanzar(Duration.ofSeconds(61));
        var llamadas = colgado();
        Thread refresca = Thread.ofVirtual().start(() -> {
            try {
                mvcGet(dueno);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        while (llamadas.get() == 0) {
            Thread.sleep(10);
        }
        long inicio = System.nanoTime();
        mvcGet(dueno).andExpect(jsonPath("$.disponible").value(true)).andExpect(jsonPath("$.desactualizado").value(true));
        assertThat(Duration.ofNanos(System.nanoTime() - inicio)).isLessThan(Duration.ofMillis(400));
        refresca.join();
        assertThat(llamadas.get()).isEqualTo(1);
    }

    private void noDisponible(org.springframework.test.web.servlet.ResultActions r) throws Exception {
        r.andExpect(status().isOk())
                .andExpect(jsonPath("$.disponible").value(false))
                .andExpect(jsonPath("$.desactualizado").value(false))
                .andExpect(jsonPath("$.consultadoEn").isNotEmpty())
                .andExpect(jsonPath("$.senales.length()").value(0))
                .andExpect(jsonPath("$.alertas.length()").value(0))
                .andExpect(jsonPath("$.pronostico").value((Object) null));
    }
}
