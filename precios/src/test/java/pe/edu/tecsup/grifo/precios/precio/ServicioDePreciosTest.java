package pe.edu.tecsup.grifo.precios.precio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.http.MediaType.APPLICATION_PDF;
import static org.springframework.http.MediaType.TEXT_HTML;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;
import pe.edu.tecsup.grifo.precios.BaseDePruebas;
import pe.edu.tecsup.grifo.precios.Recursos;
import pe.edu.tecsup.grifo.precios.comun.ReglaDeNegocioException;
import pe.edu.tecsup.grifo.precios.fuentes.ClienteFuentes;
import pe.edu.tecsup.grifo.precios.fuentes.RecolectorPetroperu;
import pe.edu.tecsup.grifo.precios.lista.LectorListaPetroperu;

@SpringBootTest
class ServicioDePreciosTest {

    static final String PAGINA = "https://www.petroperu.com.pe/productos/lista-de-precios-en-nuestras-plantas/";
    static final String PDF_1750 = "https://www.petroperu.com.pe/Storage/tbl_listas_de_precio/fld_1177_Archivo_file/"
            + "1750-d1Tu5Jm6Cq0Xg0B.pdf";
    static final OffsetDateTime VIGENCIA = OffsetDateTime.parse("2026-11-25T00:00:00-05:00");

    @Autowired JdbcTemplate jdbc;
    @Autowired ServicioDePrecios servicio;
    @Autowired LectorListaPetroperu lector;
    @Autowired ListaPetroperuRepository listas;
    @Autowired ValorListaRepository valores;
    @Autowired PlatformTransactionManager tx;

    Long listaId;

    @BeforeEach
    void cargarLaListaComb84() {
        BaseDePruebas.limpiar(jdbc);
        RestClient.Builder constructor = RestClient.builder();
        MockRestServiceServer servidor = MockRestServiceServer.bindTo(constructor).build();
        servidor.expect(requestTo(PAGINA)).andRespond(withSuccess(
                new String(Recursos.leerRecurso("/fuentes/pagina-listas.html"), StandardCharsets.UTF_8), TEXT_HTML));
        servidor.expect(requestTo(PDF_1750))
                .andRespond(withSuccess(Recursos.leerRecurso("/fuentes/comb-84-2026.pdf"), APPLICATION_PDF));
        var recolector = new RecolectorPetroperu(new ClienteFuentes(constructor), lector, listas, valores, PAGINA);
        listaId = new TransactionTemplate(tx).execute(s -> recolector.revisar()).listaId();
    }

    private int contar(String sql) {
        return jdbc.queryForObject(sql, Integer.class);
    }

    private BigDecimal precioDe(String tabla, String sede, String producto) {
        return jdbc.queryForObject("SELECT precio FROM " + tabla + " t JOIN sede s ON s.id = t.sede_id"
                + " JOIN producto p ON p.id = t.producto_id WHERE s.codigo = ? AND p.codigo = ?"
                + " ORDER BY t.id DESC LIMIT 1", BigDecimal.class, sede, producto);
    }

    private void publicadoAntes(String sede, String producto, String precio, String vigenteDesde) {
        jdbc.update("INSERT INTO precio_publicado (sede_id, producto_id, precio, version, vigente_desde, origen)"
                + " SELECT s.id, p.id, ?, nextval('version_precios'), ?::timestamptz, 'MANUAL'"
                + " FROM sede s, producto p WHERE s.codigo = ? AND p.codigo = ?",
                new BigDecimal(precio), vigenteDesde, sede, producto);
    }

    @Test
    void calcula_cada_sede_y_producto_automatico() {
        servicio.calcularLista(listaId);
        assertThat(contar("SELECT count(*) FROM calculo WHERE resultado = 'PENDIENTE'")).isEqualTo(8);
        assertThat(contar("SELECT count(*) FROM calculo c JOIN producto p ON p.id = c.producto_id"
                + " WHERE p.codigo = '004'")).isZero();
        assertThat(precioDe("calculo", "E01", "002")).isEqualByComparingTo("17.33");
        assertThat(precioDe("calculo", "E02", "002")).isEqualByComparingTo("17.33");
        assertThat(precioDe("calculo", "E01", "003")).isEqualByComparingTo("18.05");   // 16.3458 + 1.70
        assertThat(precioDe("calculo", "E01", "005")).isEqualByComparingTo("21.81");   // 20.1072 + 1.70
        assertThat(precioDe("calculo", "E01", "001")).isEqualByComparingTo("7.72");    // 2.95 kg × 2.04 = 6.0180 + 1.70
        assertThat(jdbc.queryForObject("SELECT vigente_desde FROM calculo LIMIT 1", OffsetDateTime.class).toInstant())
                .isEqualTo(VIGENCIA.toInstant());
    }

    @Test
    void no_publica_antes_de_la_vigencia() {
        servicio.calcularLista(listaId);
        assertThat(servicio.publicarPendientes(OffsetDateTime.parse("2026-11-24T23:59:00-05:00"))).isZero();
        assertThat(contar("SELECT count(*) FROM precio_publicado")).isZero();
        assertThat(servicio.publicarPendientes(OffsetDateTime.parse("2026-11-25T00:00:00-05:00"))).isEqualTo(8);
        assertThat(contar("SELECT count(*) FROM calculo WHERE resultado = 'PUBLICADO'")).isEqualTo(8);
    }

    @Test
    void publicar_dos_veces_no_duplica_versiones() {
        servicio.calcularLista(listaId);
        assertThat(servicio.publicarPendientes(VIGENCIA)).isEqualTo(8);
        assertThat(servicio.publicarPendientes(VIGENCIA.plusHours(1))).isZero();
        List<Long> versiones = jdbc.queryForList("SELECT version FROM precio_publicado ORDER BY version", Long.class);
        assertThat(versiones).hasSize(8).doesNotHaveDuplicates();
        assertThat(versiones.get(7) - versiones.get(0)).isEqualTo(7);   // correlativas
    }

    @Test
    void calcular_la_misma_lista_dos_veces_no_duplica() {
        servicio.calcularLista(listaId);
        servicio.calcularLista(listaId);
        assertThat(contar("SELECT count(*) FROM calculo")).isEqualTo(8);
    }

    @Test
    void cada_publicacion_deja_su_evento_de_salida() {
        servicio.calcularLista(listaId);
        servicio.publicarPendientes(VIGENCIA);
        assertThat(contar("SELECT count(*) FROM evento_salida WHERE enviado_en IS NULL AND tipo = 'PRECIO_PUBLICADO'"))
                .isEqualTo(8);
        Map<String, Object> e = jdbc.queryForMap("SELECT e.version, e.datos->>'sede' AS sede,"
                + " e.datos->>'producto' AS producto, (e.datos->>'precio')::numeric AS precio,"
                + " (e.datos->>'version')::bigint AS vdato, e.datos->>'origen' AS origen,"
                + " e.datos->>'vigenteDesde' AS desde FROM evento_salida e"
                + " WHERE e.datos->>'sede' = 'E01' AND e.datos->>'producto' = '002'");
        assertThat(e.get("precio")).isEqualTo(new BigDecimal("17.33"));
        assertThat(e.get("vdato")).isEqualTo(e.get("version"));
        assertThat(e.get("origen")).isEqualTo("AUTOMATICO");
        assertThat(OffsetDateTime.parse((String) e.get("desde")).toInstant()).isEqualTo(VIGENCIA.toInstant());
        // el evento y el precio comparten versión
        assertThat(contar("SELECT count(*) FROM evento_salida e JOIN precio_publicado p ON p.version = e.version"))
                .isEqualTo(8);
    }

    @Test
    void un_retenido_no_se_publica_y_se_puede_forzar() {
        publicadoAntes("E01", "002", "15.00", "2026-11-20T00:00:00-05:00");
        servicio.calcularLista(listaId);
        Long retenido = jdbc.queryForObject("SELECT c.id FROM calculo c JOIN sede s ON s.id = c.sede_id"
                + " JOIN producto p ON p.id = c.producto_id WHERE s.codigo = 'E01' AND p.codigo = '002'"
                + " AND c.resultado = 'RETENIDO'", Long.class);
        assertThat(jdbc.queryForObject("SELECT motivo FROM calculo WHERE id = ?", String.class, retenido))
                .startsWith("Cambio por publicación");
        assertThat(servicio.publicarPendientes(VIGENCIA)).isEqualTo(7);   // el retenido no entra
        assertThat(servicio.vigente("E01", "002", VIGENCIA.plusDays(1)).orElseThrow().getPrecio())
                .isEqualByComparingTo("15.00");                                 // sigue el vigente
    }

    @Test
    void forzar_publica_con_origen_forzado_y_deja_evento() {
        publicadoAntes("E01", "002", "15.00", "2026-11-20T00:00:00-05:00");
        servicio.calcularLista(listaId);
        Long retenido = jdbc.queryForObject("SELECT id FROM calculo WHERE resultado = 'RETENIDO'", Long.class);
        PrecioPublicado p = servicio.forzar(retenido, "Autorizado por el dueño", 7);
        assertThat(p.getOrigen()).isEqualTo("FORZADO");
        assertThat(p.getPrecio()).isEqualByComparingTo("17.33");
        assertThat(p.getPublicadoPor()).isEqualTo(7);
        assertThat(p.getMotivo()).isEqualTo("Autorizado por el dueño");
        assertThat(jdbc.queryForObject("SELECT resultado FROM calculo WHERE id = ?", String.class, retenido))
                .isEqualTo("FORZADO");
        assertThat(contar("SELECT count(*) FROM evento_salida WHERE version = " + p.getVersion())).isEqualTo(1);
        assertThat(servicio.vigente("E01", "002", OffsetDateTime.now()).orElseThrow().getPrecio())
                .isEqualByComparingTo("17.33");
    }

    @Test
    void solo_se_fuerza_un_retenido() {
        servicio.calcularLista(listaId);
        Long pendiente = jdbc.queryForObject("SELECT id FROM calculo LIMIT 1", Long.class);
        assertThatThrownBy(() -> servicio.forzar(pendiente, "No debería poder", 1))
                .isInstanceOf(ReglaDeNegocioException.class);
    }

    @Test
    void el_gnv_es_manual() {
        servicio.calcularLista(listaId);
        assertThat(contar("SELECT count(*) FROM calculo c JOIN producto p ON p.id = c.producto_id"
                + " WHERE p.codigo = '004'")).isZero();
        PrecioPublicado p = servicio.publicarManual("E01", "004", new BigDecimal("2.10"), 1);
        assertThat(p.getOrigen()).isEqualTo("MANUAL");
        assertThat(p.getPrecio()).isEqualByComparingTo("2.10");
        assertThat(p.getVersion()).isPositive();
        assertThat(contar("SELECT count(*) FROM evento_salida WHERE version = " + p.getVersion())).isEqualTo(1);
        assertThat(servicio.vigente("E01", "004", OffsetDateTime.now()).orElseThrow().getVersion())
                .isEqualTo(p.getVersion());
        assertThat(servicio.vigente("E02", "004", OffsetDateTime.now())).isEmpty();
    }

    @Test
    void lo_automatico_no_se_publica_a_mano() {
        assertThatThrownBy(() -> servicio.publicarManual("E01", "002", new BigDecimal("17.00"), 1))
                .isInstanceOf(ReglaDeNegocioException.class);
    }

    @Test
    void una_columna_ausente_retiene_con_motivo() {
        jdbc.update("UPDATE fuente_producto SET columna = 'DIESEL INEXISTENTE'"
                + " WHERE producto_id = (SELECT id FROM producto WHERE codigo = '005')");
        servicio.calcularLista(listaId);
        assertThat(jdbc.queryForObject("SELECT motivo FROM calculo c JOIN producto p ON p.id = c.producto_id"
                + " JOIN sede s ON s.id = c.sede_id WHERE p.codigo = '005' AND s.codigo = 'E01'", String.class))
                .startsWith("Dato presente");
        assertThat(contar("SELECT count(*) FROM calculo WHERE resultado = 'RETENIDO'")).isEqualTo(2);
        assertThat(servicio.publicarPendientes(VIGENCIA)).isEqualTo(6);
        assertThat(servicio.vigente("E01", "005", VIGENCIA.plusDays(1))).isEmpty();
    }

    @Test
    void un_salto_grande_de_la_lista_anterior_retiene() {
        // la lista anterior costaba 12.00 el Gasohol Regular: 15.6293 es +30 %
        Long anterior = jdbc.queryForObject("INSERT INTO lista_petroperu (numero, url, vigente_desde, huella, estado)"
                + " VALUES ('COMB-83-2026', 'https://x/83.pdf', '2026-11-24T00:00:00-05:00', 'h83', 'LEIDA')"
                + " RETURNING id", Long.class);
        jdbc.update("INSERT INTO calculo (sede_id, producto_id, lista_id, costo, precio, resultado, vigente_desde)"
                + " SELECT s.id, p.id, ?, 12.0000, 13.70, 'PUBLICADO', '2026-11-24T00:00:00-05:00'"
                + " FROM sede s, producto p WHERE s.codigo = 'E01' AND p.codigo = '002'", anterior);
        publicadoAntes("E01", "002", "13.70", "2026-11-24T00:00:00-05:00");   // sin vigente solo rigen Dato y Piso
        servicio.calcularLista(listaId);
        assertThat(jdbc.queryForObject("SELECT motivo FROM calculo c JOIN producto p ON p.id = c.producto_id"
                + " JOIN sede s ON s.id = c.sede_id WHERE p.codigo = '002' AND s.codigo = 'E01'"
                + " AND c.lista_id = ?", String.class, listaId)).startsWith("Salto de la lista");
    }

    @Test
    void lo_que_ya_cambio_en_el_dia_cuenta_para_el_limite_diario() {
        publicadoAntes("E01", "002", "15.80", "2026-11-24T10:00:00-05:00");
        publicadoAntes("E01", "002", "17.00", "2026-11-25T00:00:00-05:00");   // +1.20 hoy
        servicio.calcularLista(listaId);                                       // +0.33 más = 1.53 > 1.50
        assertThat(jdbc.queryForObject("SELECT motivo FROM calculo c JOIN producto p ON p.id = c.producto_id"
                + " JOIN sede s ON s.id = c.sede_id WHERE p.codigo = '002' AND s.codigo = 'E01'", String.class))
                .startsWith("Cambio en el día");
    }

    @Test
    void cambiar_un_parametro_recalcula_sin_duplicar_y_publica_al_instante() {
        servicio.calcularLista(listaId);
        servicio.publicarPendientes(VIGENCIA);
        jdbc.update("UPDATE parametro SET margen = 1.80 WHERE sede_id = (SELECT id FROM sede WHERE codigo = 'E01')"
                + " AND producto_id = (SELECT id FROM producto WHERE codigo = '002')");
        servicio.recalcular("E01", "002");
        assertThat(contar("SELECT count(*) FROM calculo")).isEqualTo(8);   // misma lista, mismo cálculo
        assertThat(precioDe("calculo", "E01", "002")).isEqualByComparingTo("17.63");
        assertThat(jdbc.queryForObject("SELECT resultado FROM calculo c JOIN producto p ON p.id = c.producto_id"
                + " JOIN sede s ON s.id = c.sede_id WHERE p.codigo = '002' AND s.codigo = 'E01'", String.class))
                .isEqualTo("PENDIENTE");
        assertThat(servicio.publicarPendientes(OffsetDateTime.now().plusSeconds(1))).isEqualTo(1);
        assertThat(servicio.vigente("E01", "002", OffsetDateTime.now().plusSeconds(1)).orElseThrow().getPrecio())
                .isEqualByComparingTo("17.63");
        assertThat(servicio.vigente("E02", "002", OffsetDateTime.now()).orElseThrow().getPrecio())
                .isEqualByComparingTo("17.33");
    }

    @Test
    void una_sede_inactiva_no_se_calcula() {
        jdbc.update("UPDATE sede SET activa = false WHERE codigo = 'E02'");
        servicio.calcularLista(listaId);
        assertThat(contar("SELECT count(*) FROM calculo")).isEqualTo(4);
    }

    @Test
    void una_lista_ilegible_no_se_calcula() {
        Long mala = jdbc.queryForObject("INSERT INTO lista_petroperu (url, huella, estado)"
                + " VALUES ('https://x/mala.pdf', 'hmala', 'ILEGIBLE') RETURNING id", Long.class);
        assertThatThrownBy(() -> servicio.calcularLista(mala)).isInstanceOf(ReglaDeNegocioException.class);
        assertThat(contar("SELECT count(*) FROM calculo")).isZero();
    }
}
