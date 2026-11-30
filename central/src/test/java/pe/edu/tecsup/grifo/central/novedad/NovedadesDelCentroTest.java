package pe.edu.tecsup.grifo.central.novedad;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.node.ObjectNode;
import pe.edu.tecsup.grifo.central.PruebaCentral;
import pe.edu.tecsup.grifo.central.consolidado.Consolidado;
import pe.edu.tecsup.grifo.central.consolidado.Lote;

/** Las novedades de cada sede llegan al centro en los lotes de siempre y el dueño las lee de ahí (4.29). */
class NovedadesDelCentroTest extends PruebaCentral {

    @Autowired
    private Consolidado consolidado;
    @Autowired
    private NovedadesDelCentro novedades;
    /** El mismo JdbcTemplate que usa todo el contexto, para colar una novedad entre dos consultas. */
    @MockitoSpyBean
    private JdbcTemplate consultas;
    @Value("${spring.datasource.url}")
    private String url;
    @Value("${spring.datasource.username}")
    private String usuario;
    @Value("${spring.datasource.password}")
    private String contrasena;

    private String e01;
    private String e02;

    @BeforeEach
    void dosSedesSinNovedades() throws Exception {
        jdbc.execute("DELETE FROM novedad");
        e01 = sede("E01");
        e02 = sede("E02");
    }

    private static String novedad(long id, String tipo, String cuando) {
        return "{\"tabla\":\"novedad\",\"id\":" + id + ",\"datos\":{\"id\":" + id + ",\"tipo\":\"" + tipo
                + "\",\"cuando\":\"" + cuando + "\",\"autor\":\"r.admin\",\"clave\":null,"
                + "\"datos\":{\"comprobante\":\"B003-00047075\",\"motivo\":\"El RUC no existe\"}}}";
    }

    private static String novedad(long id) {
        return novedad(id, "comprobante_rechazado", "2026-11-29T10:15:00.123456-05:00");
    }

    private ResultActions enviar(String sede, String clave, long lote, String filas) throws Exception {
        return mvc.perform(post("/api/v1/celdas/eventos").header(CELDA, sede).header(CLAVE, clave)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":1,\"lote\":" + lote + ",\"filas\":[" + filas + "]}"));
    }

    private int contar() {
        return jdbc.queryForObject("SELECT count(*) FROM novedad", Integer.class);
    }

    /** Confirma una novedad de esa sede desde una conexión aparte, con autocommit, y devuelve su número. */
    private long insertarDesdeOtraConexion(short sede) throws Exception {
        try (Connection aparte = DriverManager.getConnection(url, usuario, contrasena);
                PreparedStatement insercion = aparte.prepareStatement("INSERT INTO novedad (sede_id, origen_id, tipo,"
                        + " cuando, datos) VALUES (?, 99, 'precio_cambiado', now(), '{}') RETURNING numero")) {
            insercion.setShort(1, sede);
            try (ResultSet fila = insercion.executeQuery()) {
                fila.next();
                return fila.getLong(1);
            }
        }
    }

    @Test
    void unaNovedadDelLoteQuedaEnElCentroConSuSedeYSusDatos() throws Exception {
        enviar("E01", e01, 1, novedad(7)).andExpect(status().isOk())
                .andExpect(jsonPath("$.recibidas").value(1)).andExpect(jsonPath("$.ignoradas").value(0));

        var fila = jdbc.queryForMap("SELECT s.codigo, n.origen_id, n.tipo, n.autor, n.datos->>'motivo' AS motivo,"
                + " to_char(n.cuando AT TIME ZONE 'America/Lima', 'YYYY-MM-DD HH24:MI:SS') AS cuando"
                + " FROM novedad n JOIN sede s ON s.id = n.sede_id");
        assertThat(fila.get("codigo")).isEqualTo("E01");
        assertThat(fila.get("origen_id")).isEqualTo(7L);
        assertThat(fila.get("tipo")).isEqualTo("comprobante_rechazado");
        assertThat(fila.get("autor")).isEqualTo("r.admin");
        assertThat(fila.get("motivo")).isEqualTo("El RUC no existe");
        assertThat(fila.get("cuando")).isEqualTo("2026-11-29 10:15:00");
        // no va al modelo consolidado
        assertThat(jdbc.queryForObject("SELECT count(*) FROM information_schema.tables WHERE table_schema = 'consolidado'"
                + " AND table_name = 'novedad'", Integer.class)).isZero();
    }

    @Test
    void elMismoLoteDosVecesDejaUnaSolaNovedad() throws Exception {
        enviar("E01", e01, 1, novedad(7)).andExpect(status().isOk());
        long numero = jdbc.queryForObject("SELECT numero FROM novedad", Long.class);
        enviar("E01", e01, 1, novedad(7)).andExpect(status().isOk());

        assertThat(contar()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT numero FROM novedad", Long.class)).isEqualTo(numero);
    }

    @Test
    void dosCopiasRecibiendoElMismoLoteALaVezDejanUnaSola() throws Exception {
        Lote lote = JSON.readValue("{\"version\":1,\"lote\":1,\"filas\":[" + novedad(7) + "," + novedad(8) + "]}",
                Lote.class);
        CountDownLatch salida = new CountDownLatch(1);
        try (var hilos = Executors.newFixedThreadPool(2)) {
            List<Future<Lote.Recibido>> copias = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                copias.add(hilos.submit(() -> {
                    salida.await();
                    return consolidado.recibir("E01", lote);
                }));
            }
            salida.countDown();
            for (var copia : copias) {
                assertThat(copia.get().recibidas()).isEqualTo(2);
            }
        }

        assertThat(contar()).isEqualTo(2);
    }

    @Test
    void dosSedesConElMismoNumeroDeOrigenNoChocan() throws Exception {
        enviar("E01", e01, 1, novedad(7)).andExpect(status().isOk());
        enviar("E02", e02, 1, novedad(7)).andExpect(status().isOk());

        assertThat(jdbc.queryForList("SELECT s.codigo FROM novedad n JOIN sede s ON s.id = n.sede_id ORDER BY n.numero",
                String.class)).containsExactly("E01", "E02");
    }

    @Test
    void unaFilaSinTipoOSinDatosSeIgnoraSinRomperElLote() throws Exception {
        String sinTipo = "{\"tabla\":\"novedad\",\"id\":20,\"datos\":{\"id\":20,\"tipo\":null,"
                + "\"cuando\":\"2026-11-29T10:15:00-05:00\",\"datos\":{}}}";
        String sinDatos = "{\"tabla\":\"novedad\",\"id\":21,\"datos\":{\"id\":21,\"tipo\":\"estacion_desbloqueada\","
                + "\"cuando\":\"2026-11-29T10:15:00-05:00\"}}";
        String sinCuando = "{\"tabla\":\"novedad\",\"id\":22,\"datos\":{\"id\":22,\"tipo\":\"estacion_desbloqueada\","
                + "\"datos\":{}}}";
        String cuandoQueNoEsFecha = "{\"tabla\":\"novedad\",\"id\":23,\"datos\":{\"id\":23,\"tipo\":\"estacion_desbloqueada\","
                + "\"cuando\":\"ayer\",\"datos\":{}}}";
        String vacia = "{\"tabla\":\"novedad\",\"id\":24}";

        enviar("E01", e01, 1, String.join(",", sinTipo, sinDatos, sinCuando, cuandoQueNoEsFecha, vacia, novedad(7)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recibidas").value(1)).andExpect(jsonPath("$.ignoradas").value(5));

        assertThat(jdbc.queryForList("SELECT origen_id FROM novedad", Long.class)).containsExactly(7L);
    }

    @Test
    void unaNovedadMarcadaBorradaNoBorraNada() throws Exception {
        enviar("E01", e01, 1, novedad(7)).andExpect(status().isOk());
        enviar("E01", e01, 2, "{\"tabla\":\"novedad\",\"id\":7,\"borrada\":true}").andExpect(status().isOk());

        assertThat(contar()).isEqualTo(1);
    }

    @Test
    void alInsertarSeBorranLasDeMasDeTreintaDias() throws Exception {
        Short sede = jdbc.queryForObject("SELECT id FROM sede WHERE codigo = 'E01'", Short.class);
        jdbc.update("INSERT INTO novedad (sede_id, origen_id, tipo, cuando, datos) VALUES (?, 1, 'precio_cambiado',"
                + " now() - interval '31 days', '{}')", sede);
        jdbc.update("INSERT INTO novedad (sede_id, origen_id, tipo, cuando, datos) VALUES (?, 2, 'precio_cambiado',"
                + " now() - interval '29 days', '{}')", sede);

        enviar("E01", e01, 1, novedad(7)).andExpect(status().isOk());

        assertThat(jdbc.queryForList("SELECT origen_id FROM novedad ORDER BY origen_id", Long.class))
                .containsExactly(2L, 7L);
    }

    @Test
    void elDuenoLasPideDespuesDeUnNumeroYFiltraPorSede() throws Exception {
        enviar("E01", e01, 1, novedad(7) + "," + novedad(8, "estacion_bloqueada", "2026-11-29T11:00:00-05:00"))
                .andExpect(status().isOk());
        enviar("E02", e02, 1, novedad(7, "precio_cambiado", "2026-11-29T12:00:00-05:00")).andExpect(status().isOk());
        List<Long> numeros = jdbc.queryForList("SELECT numero FROM novedad ORDER BY numero", Long.class);
        String dueno = dueno();

        mvc.perform(get("/api/v1/novedades").param("despuesDe", String.valueOf(numeros.get(0)))
                        .header("Authorization", dueno))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.novedades.length()").value(2))
                .andExpect(jsonPath("$.novedades[0].numero").value(numeros.get(1)))
                .andExpect(jsonPath("$.novedades[0].tipo").value("estacion_bloqueada"))
                .andExpect(jsonPath("$.novedades[0].sede").value("E01"))
                .andExpect(jsonPath("$.novedades[0].sedeNombre").value("Sede E01"))
                .andExpect(jsonPath("$.novedades[0].cuando").value("2026-11-29T11:00:00-05:00"))
                .andExpect(jsonPath("$.novedades[0].autor").value("r.admin"))
                .andExpect(jsonPath("$.novedades[0].datos.comprobante").value("B003-00047075"))
                .andExpect(jsonPath("$.novedades[1].numero").value(numeros.get(2)))
                .andExpect(jsonPath("$.novedades[1].sede").value("E02"))
                .andExpect(jsonPath("$.ultimo").value(numeros.get(2)))
                .andExpect(jsonPath("$.total").value(2));

        // sin despuesDe: las últimas «limite», en orden ascendente
        mvc.perform(get("/api/v1/novedades").param("limite", "2").header("Authorization", dueno))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.novedades[0].numero").value(numeros.get(1)))
                .andExpect(jsonPath("$.novedades[1].numero").value(numeros.get(2)))
                .andExpect(jsonPath("$.total").value(3));

        mvc.perform(get("/api/v1/novedades").param("sede", "e01").header("Authorization", dueno))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.novedades.length()").value(2))
                .andExpect(jsonPath("$.novedades[0].numero").value(numeros.get(0)))
                .andExpect(jsonPath("$.novedades[1].numero").value(numeros.get(1)))
                .andExpect(jsonPath("$.ultimo").value(numeros.get(1)))
                .andExpect(jsonPath("$.total").value(2));

        mvc.perform(get("/api/v1/novedades").param("limite", "101").header("Authorization", dueno))
                .andExpect(status().isBadRequest());
    }

    @Test
    void laListaUltimoYTotalSalenDeUnaSolaFotoAunqueOtraNovedadSeConfirmeEnMedio() throws Exception {
        enviar("E01", e01, 1, novedad(7)).andExpect(status().isOk());
        long primera = jdbc.queryForObject("SELECT numero FROM novedad", Long.class);
        short sede = jdbc.queryForObject("SELECT id FROM sede WHERE codigo = 'E01'", Short.class);
        String dueno = dueno();
        // justo antes de calcular «ultimo», otra conexión confirma una novedad nueva
        AtomicLong colada = new AtomicLong();
        doAnswer(invocacion -> {
            if (colada.get() == 0) {
                colada.set(insertarDesdeOtraConexion(sede));
            }
            return invocacion.callRealMethod();
        }).when(consultas).queryForObject(startsWith("SELECT COALESCE(max(n.numero), 0)"), eq(Long.class), any(), any());

        String cuerpo = mvc.perform(get("/api/v1/novedades").param("despuesDe", "0").header("Authorization", dueno))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(colada.get()).isGreaterThan(primera);
        assertThat(JsonPath.<List<Number>>read(cuerpo, "$.novedades[*].numero")).extracting(Number::longValue)
                .containsExactly(primera);
        // quien guarda «ultimo» no se salta la colada: la recibe en la siguiente consulta
        assertThat(((Number) JsonPath.read(cuerpo, "$.ultimo")).longValue()).isEqualTo(primera);
        assertThat(((Number) JsonPath.read(cuerpo, "$.total")).longValue()).isEqualTo(1);
    }

    @Test
    void mientrasOtroTieneElCandadoAnotarEsperaYAlSoltarloInserta() throws Exception {
        short sede = jdbc.queryForObject("SELECT id FROM sede WHERE codigo = 'E01'", Short.class);
        ObjectNode datos = (ObjectNode) JSON.readTree(
                "{\"tipo\":\"estacion_desbloqueada\",\"cuando\":\"2026-11-29T10:15:00-05:00\",\"datos\":{}}");
        try (var hilos = Executors.newSingleThreadExecutor();
                Connection otra = DriverManager.getConnection(url, usuario, contrasena)) {
            otra.setAutoCommit(false);
            try (PreparedStatement candado = otra.prepareStatement("SELECT pg_advisory_xact_lock(?)")) {
                candado.setLong(1, NovedadesDelCentro.CANDADO);
                candado.execute();
            }
            Future<Boolean> anotada = hilos.submit(() -> novedades.anotar(sede, 30, datos));

            long limite = System.nanoTime() + Duration.ofSeconds(10).toNanos();
            while (jdbc.queryForObject("SELECT count(*) FROM pg_locks WHERE locktype = 'advisory' AND NOT granted"
                    + " AND classid::bigint = ? AND objid::bigint = ?"
                    + " AND database = (SELECT oid FROM pg_database WHERE datname = current_database())", Integer.class,
                    NovedadesDelCentro.CANDADO >>> 32, NovedadesDelCentro.CANDADO & 0xFFFFFFFFL) == 0) {
                assertThat(System.nanoTime()).as("anotar no llegó a esperar el candado en 10 s").isLessThan(limite);
                Thread.sleep(20);
            }
            assertThat(anotada).isNotDone();
            assertThat(contar()).isZero();

            otra.commit();
            assertThat(anotada.get(10, TimeUnit.SECONDS)).isTrue();
        }
        assertThat(jdbc.queryForList("SELECT origen_id FROM novedad", Long.class)).containsExactly(30L);
    }

    @Test
    void unaNovedadConUnDatoQueLaBaseNoAceptaEsCuatrocientosYNoEntraNadaDelLote() throws Exception {
        // \u0000 es JSON válido, pero jsonb no lo admite
        String conNulo = "{\"tabla\":\"novedad\",\"id\":30,\"datos\":{\"id\":30,\"tipo\":\"estacion_bloqueada\","
                + "\"cuando\":\"2026-11-29T10:15:00-05:00\",\"datos\":{\"motivo\":\"Fuga\\u0000\"}}}";

        enviar("E01", e01, 1, novedad(7) + "," + conNulo).andExpect(status().isBadRequest());

        assertThat(contar()).isZero();
    }

    @Test
    void unaCeldaNoPuedeLeerLasNovedades() throws Exception {
        mvc.perform(get("/api/v1/novedades").header(CELDA, "E01").header(CLAVE, e01)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/novedades")).andExpect(status().isUnauthorized());
    }
}
