package pe.edu.tecsup.grifo.precios.fuentes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE;
import static org.springframework.http.MediaType.APPLICATION_PDF;
import static org.springframework.http.MediaType.TEXT_HTML;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import pe.edu.tecsup.grifo.precios.BaseDePruebas;
import pe.edu.tecsup.grifo.precios.Recursos;
import pe.edu.tecsup.grifo.precios.lista.LectorListaPetroperu;
import pe.edu.tecsup.grifo.precios.precio.ListaPetroperuRepository;
import pe.edu.tecsup.grifo.precios.precio.ValorListaRepository;

@SpringBootTest
class RecolectorPetroperuTest {

    static final String PAGINA = "https://www.petroperu.com.pe/productos/lista-de-precios-en-nuestras-plantas/";
    static final String PDF_1750 = "https://www.petroperu.com.pe/Storage/tbl_listas_de_precio/fld_1177_Archivo_file/"
            + "1750-d1Tu5Jm6Cq0Xg0B.pdf";

    @Autowired JdbcTemplate jdbc;
    @Autowired ListaPetroperuRepository listas;
    @Autowired ValorListaRepository valores;
    @Autowired LectorListaPetroperu lector;
    @Autowired org.springframework.transaction.PlatformTransactionManager tx;

    MockRestServiceServer servidor;
    RecolectorPetroperu recolector;
    String html;
    byte[] pdf84;

    @BeforeEach
    void preparar() throws IOException {
        BaseDePruebas.limpiar(jdbc);
        RestClient.Builder constructor = RestClient.builder();
        servidor = MockRestServiceServer.bindTo(constructor).build();
        recolector = new RecolectorPetroperu(new ClienteFuentes(constructor), lector, listas, valores, PAGINA);
        html = new String(Recursos.leerRecurso("/fuentes/pagina-listas.html"), StandardCharsets.UTF_8);
        pdf84 = Recursos.leerRecurso("/fuentes/comb-84-2026.pdf");
    }

    private ResultadoRevision revisar() {
        return new org.springframework.transaction.support.TransactionTemplate(tx).execute(s -> recolector.revisar());
    }

    @Test
    void una_lista_nueva_se_guarda_con_sus_valores() {
        servidor.expect(requestTo(PAGINA)).andRespond(withSuccess(html, TEXT_HTML));
        servidor.expect(requestTo(PDF_1750)).andRespond(withSuccess(pdf84, APPLICATION_PDF));
        var r = revisar();
        assertThat(r.revision()).isEqualTo(Revision.NUEVA);
        var lista = listas.findById(r.listaId()).orElseThrow();
        assertThat(lista.getNumero()).isEqualTo("COMB-84-2026");
        assertThat(lista.getEstado()).isEqualTo("LEIDA");
        assertThat(lista.getUrl()).isEqualTo(PDF_1750);
        assertThat(lista.getHuella()).hasSize(64);
        assertThat(lista.getVigenteDesde().toInstant())
                .isEqualTo(OffsetDateTime.parse("2026-11-25T00:00:00-05:00").toInstant());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM valor_lista", Integer.class)).isGreaterThan(50);
        servidor.verify();
    }

    @Test
    void la_misma_url_no_se_procesa_dos_veces() {
        servidor.expect(requestTo(PAGINA)).andRespond(withSuccess(html, TEXT_HTML));
        servidor.expect(requestTo(PDF_1750)).andRespond(withSuccess(pdf84, APPLICATION_PDF));
        servidor.expect(requestTo(PAGINA)).andRespond(withSuccess(html, TEXT_HTML));   // sin segunda descarga del PDF
        assertThat(revisar().revision()).isEqualTo(Revision.NUEVA);
        var segunda = revisar();
        assertThat(segunda.revision()).isEqualTo(Revision.SIN_CAMBIOS);
        assertThat(segunda.listaId()).isNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM lista_petroperu", Integer.class)).isEqualTo(1);
        servidor.verify();
    }

    @Test
    void un_pdf_ilegible_queda_registrado_y_no_da_valores() {
        servidor.expect(requestTo(PAGINA)).andRespond(withSuccess(html, TEXT_HTML));
        servidor.expect(requestTo(PDF_1750))
                .andRespond(withSuccess(Recursos.pdfConTexto("Hola"), APPLICATION_PDF));
        var resultado = revisar();
        assertThat(resultado.revision()).isEqualTo(Revision.ILEGIBLE);
        // la lista ilegible sí quedó guardada: su id viaja para que la revisión cuente como hecha
        assertThat(resultado.listaId()).isEqualTo(jdbc.queryForObject("SELECT id FROM lista_petroperu", Long.class));
        assertThat(jdbc.queryForObject("SELECT estado FROM lista_petroperu", String.class)).isEqualTo("ILEGIBLE");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM valor_lista", Integer.class)).isZero();
    }

    @Test
    void sin_conexion_no_lanza() {
        servidor.expect(requestTo(PAGINA)).andRespond(withStatus(SERVICE_UNAVAILABLE));
        assertThat(revisar().revision()).isEqualTo(Revision.SIN_CONEXION);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM lista_petroperu", Integer.class)).isZero();
    }

    @Test
    void falla_al_descargar_el_pdf_es_sin_conexion_y_no_guarda_nada() {
        servidor.expect(requestTo(PAGINA)).andRespond(withSuccess(html, TEXT_HTML));
        servidor.expect(method(GET)).andRespond(withStatus(SERVICE_UNAVAILABLE));
        assertThat(revisar().revision()).isEqualTo(Revision.SIN_CONEXION);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM lista_petroperu", Integer.class)).isZero();
    }

    @Test
    void una_pagina_sin_enlaces_a_pdf_es_ilegible_y_no_guarda_nada() {
        servidor.expect(requestTo(PAGINA)).andRespond(withSuccess("<html>nada</html>", TEXT_HTML));
        var resultado = revisar();
        assertThat(resultado.revision()).isEqualTo(Revision.ILEGIBLE);
        assertThat(resultado.listaId()).isNull();   // nada guardado: no cuenta como revisada
        assertThat(jdbc.queryForObject("SELECT count(*) FROM lista_petroperu", Integer.class)).isZero();
    }

    @Test
    void mismo_pdf_con_otra_url_no_duplica() {
        String otraPagina = html.replace("1750-d1Tu5Jm6Cq0Xg0B.pdf", "1751-OtraUrl.pdf");
        servidor.expect(requestTo(PAGINA)).andRespond(withSuccess(html, TEXT_HTML));
        servidor.expect(requestTo(PDF_1750)).andRespond(withSuccess(pdf84, APPLICATION_PDF));
        servidor.expect(requestTo(PAGINA)).andRespond(withSuccess(otraPagina, TEXT_HTML));
        servidor.expect(requestTo(PDF_1750.replace("1750-d1Tu5Jm6Cq0Xg0B", "1751-OtraUrl")))
                .andRespond(withSuccess(pdf84, APPLICATION_PDF));
        assertThat(revisar().revision()).isEqualTo(Revision.NUEVA);
        assertThat(revisar().revision()).isEqualTo(Revision.SIN_CAMBIOS);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM lista_petroperu", Integer.class)).isEqualTo(1);
    }

    // ---------- arreglos de la revisión final (I5, M5) ----------

    /** Un servidor nuevo con la página y el PDF dados (el anterior no admite más expectativas tras usarse). */
    private void paginaYPdf(byte[] pdf) {
        RestClient.Builder constructor = RestClient.builder();
        servidor = MockRestServiceServer.bindTo(constructor).build();
        recolector = new RecolectorPetroperu(new ClienteFuentes(constructor), lector, listas, valores, PAGINA);
        servidor.expect(requestTo(PAGINA)).andRespond(withSuccess(html, TEXT_HTML));
        servidor.expect(requestTo(PDF_1750)).andRespond(withSuccess(pdf, APPLICATION_PDF));
    }

    @Test
    void i5_una_lista_ilegible_se_vuelve_a_intentar_y_se_recupera() {
        paginaYPdf(Recursos.pdfConTexto("Hola"));
        assertThat(revisar().revision()).isEqualTo(Revision.ILEGIBLE);
        paginaYPdf(pdf84);   // misma URL: el PDF se corrigió
        var r = revisar();
        assertThat(r.revision()).isEqualTo(Revision.NUEVA);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM lista_petroperu", Integer.class)).isEqualTo(1);
        assertThat(listas.findById(r.listaId()).orElseThrow().getEstado()).isEqualTo("LEIDA");
        assertThat(listas.findById(r.listaId()).orElseThrow().getNumero()).isEqualTo("COMB-84-2026");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM valor_lista", Integer.class)).isGreaterThan(50);
        // ya LEIDA: no se vuelve a descargar
        RestClient.Builder otro = RestClient.builder();
        servidor = MockRestServiceServer.bindTo(otro).build();
        recolector = new RecolectorPetroperu(new ClienteFuentes(otro), lector, listas, valores, PAGINA);
        servidor.expect(requestTo(PAGINA)).andRespond(withSuccess(html, TEXT_HTML));
        assertThat(revisar().revision()).isEqualTo(Revision.SIN_CAMBIOS);
        servidor.verify();
    }

    @Test
    void i5_si_sigue_ilegible_no_se_duplica_la_fila() {
        paginaYPdf(Recursos.pdfConTexto("Hola"));
        assertThat(revisar().revision()).isEqualTo(Revision.ILEGIBLE);
        paginaYPdf(Recursos.pdfConTexto("Hola otra vez"));
        assertThat(revisar().revision()).isEqualTo(Revision.ILEGIBLE);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM lista_petroperu WHERE estado = 'ILEGIBLE'", Integer.class))
                .isEqualTo(1);
    }

    @Test
    void i5_una_respuesta_200_que_no_es_un_pdf_no_se_guarda_y_se_reintenta() {
        servidor.expect(requestTo(PAGINA)).andRespond(withSuccess(html, TEXT_HTML));
        servidor.expect(requestTo(PDF_1750)).andRespond(withSuccess("<html>captcha</html>".getBytes(), TEXT_HTML));
        assertThat(revisar().revision()).isEqualTo(Revision.SIN_CONEXION);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM lista_petroperu", Integer.class)).isZero();
        paginaYPdf(pdf84);
        assertThat(revisar().revision()).isEqualTo(Revision.NUEVA);
    }

    @Test
    void m5_un_enlace_con_comillas_simples_se_lee_solo_hasta_su_pdf() {
        String simples = "<a href='/Storage/tbl_listas_de_precio/fld_1177_Archivo_file/1750-d1Tu5Jm6Cq0Xg0B.pdf'"
                + " title='x.pdf'>lista</a>";
        servidor.expect(requestTo(PAGINA)).andRespond(withSuccess(simples, TEXT_HTML));
        servidor.expect(requestTo(PDF_1750)).andRespond(withSuccess(pdf84, APPLICATION_PDF));
        assertThat(revisar().revision()).isEqualTo(Revision.NUEVA);
    }

    @Test
    void m5_un_enlace_con_caracteres_invalidos_no_lanza() {
        servidor.expect(requestTo(PAGINA)).andRespond(withSuccess(
                "<a href=\"/Storage/tbl_listas_de_precio/a{b|c.pdf\">x</a>", TEXT_HTML));
        assertThat(revisar().revision()).isEqualTo(Revision.ILEGIBLE);
    }

    @Test
    void m5_un_pdf_desmesurado_se_rechaza_sin_guardarlo() {
        servidor.expect(requestTo(PAGINA)).andRespond(withSuccess(html, TEXT_HTML));
        servidor.expect(requestTo(PDF_1750)).andRespond(withSuccess(new byte[RecolectorPetroperu.MAX_PDF + 10],
                APPLICATION_PDF));
        assertThat(revisar().revision()).isEqualTo(Revision.SIN_CONEXION);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM lista_petroperu", Integer.class)).isZero();
    }

    @Test
    void m5_con_su_propia_transaccion_guarda_la_lista_completa() {
        RestClient.Builder constructor = RestClient.builder();
        servidor = MockRestServiceServer.bindTo(constructor).build();
        servidor.expect(requestTo(PAGINA)).andRespond(withSuccess(html, TEXT_HTML));
        servidor.expect(requestTo(PDF_1750)).andRespond(withSuccess(pdf84, APPLICATION_PDF));
        var propio = new RecolectorPetroperu(new ClienteFuentes(constructor), lector, listas, valores, PAGINA, tx);
        assertThat(propio.revisar().revision()).isEqualTo(Revision.NUEVA);   // sin transacción del llamador
        assertThat(jdbc.queryForObject("SELECT count(*) FROM valor_lista", Integer.class)).isGreaterThan(50);
    }

    @Test
    void m6_la_base_admite_nombres_largos_de_planta_y_columna() {
        Long lista = jdbc.queryForObject("INSERT INTO lista_petroperu (url, huella, estado) VALUES ('https://x/l.pdf',"
                + " 'hl', 'ILEGIBLE') RETURNING id", Long.class);
        jdbc.update("INSERT INTO valor_lista (lista_id, tabla, planta, columna, valor) VALUES (?, 'ADENDA_1', ?, ?, 1)",
                lista, "P".repeat(200), "C".repeat(300));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM valor_lista", Integer.class)).isEqualTo(1);
    }

    @Test
    void m7_el_mismo_pdf_con_otra_url_se_lee_aunque_una_fila_ilegible_tenga_su_huella() throws Exception {
        String huella = java.util.HexFormat.of().formatHex(
                java.security.MessageDigest.getInstance("SHA-256").digest(pdf84));
        jdbc.update("INSERT INTO lista_petroperu (numero, url, vigente_desde, huella, estado, leida_en, ilegible_desde)"
                + " VALUES (NULL, 'https://x/vieja.pdf', NULL, ?, 'ILEGIBLE', now(), now())", huella);
        paginaYPdf(pdf84);   // la página ahora apunta a otra URL con el mismo PDF
        var r = revisar();
        assertThat(r.revision()).isEqualTo(Revision.NUEVA);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM lista_petroperu", Integer.class)).isEqualTo(1);
        assertThat(listas.findById(r.listaId()).orElseThrow().getEstado()).isEqualTo("LEIDA");
        assertThat(listas.findById(r.listaId()).orElseThrow().getUrl()).isEqualTo(PDF_1750);
    }
}
