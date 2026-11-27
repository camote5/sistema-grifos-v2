package pe.edu.tecsup.grifo.precios.pronostico;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import pe.edu.tecsup.grifo.precios.web.IntervencionDto;

/** Cada tipo de alerta del panorama, su gravedad y su orden. */
class AlertasTest extends PruebaDePanorama {

    /** Señales frescas y tranquilas: no generan alertas de fuente ni de señal. */
    void senalesTranquilas() {
        senal("BRENT", "90", AHORA.minusDays(3));
        senal("BRENT", "91", AHORA.minusHours(1));
        senal("TC_VENTA", "3.700", AHORA.minusDays(7));
        senal("TC_VENTA", "3.705", AHORA.minusHours(1));
        jdbc.update("INSERT INTO revision_fuente (fuente, revisada_en) VALUES ('PETROPERU', ?)",
                AHORA.minusHours(1));
    }

    Panorama con(IntervencionDto intervencion) {
        return panorama.panorama(intervencion, AHORA);
    }

    @Test
    void con_todo_tranquilo_no_hay_alertas() {
        senalesTranquilas();
        assertThat(hoy().alertas()).isEmpty();
    }

    @Test
    void un_calculo_retenido_y_una_lista_ilegible_vienen_de_la_intervencion_con_gravedad_alta() {
        senalesTranquilas();
        OffsetDateTime desde = AHORA.minusHours(5);
        var retenido = new IntervencionDto.Requiere("CALCULO_RETENIDO", "E02", "GASOHOL_PREMIUM", "Gasohol Premium", 9L,
                new BigDecimal("20.60"), new BigDecimal("18.05"), "Salto de la lista: Premium sube 14 %, sobre el límite de 12 %",
                desde, "COMB-85-2026", null);
        var ilegible = new IntervencionDto.Requiere("LISTA_ILEGIBLE", null, null, null, null, null, null,
                "La lista de Petroperú no se pudo leer y los reintentos automáticos siguen fallando",
                AHORA.minusHours(3), null, "https://prueba/rota.pdf");
        Panorama p = con(new IntervencionDto(List.of(retenido, ilegible), List.of()));
        Panorama.Alerta a = alerta(p, "CALCULO_RETENIDO");
        assertThat(a.gravedad()).isEqualTo("ALTA");
        assertThat(a.sede()).isEqualTo("E02");
        assertThat(a.producto()).isEqualTo("GASOHOL_PREMIUM");
        assertThat(a.titulo()).isEqualTo("Precio retenido: Gasohol Premium en E02");
        assertThat(a.detalle()).contains("sobre el límite de 12 %").contains("Se sigue cobrando S/ 18.05");
        assertThat(a.desde().toInstant()).isEqualTo(desde.toInstant());
        Panorama.Alerta b = alerta(p, "LISTA_ILEGIBLE");
        assertThat(b.gravedad()).isEqualTo("ALTA");
        assertThat(b.sede()).isNull();
        assertThat(b.titulo()).isEqualTo("Lista de Petroperú sin poder leerse");
    }

    @Test
    void un_precio_de_emergencia_en_vigor_es_media() {
        senalesTranquilas();
        var emergencia = new IntervencionDto.EmergenciaVigente("E01", "GASOHOL_REGULAR", "Gasohol Regular", new BigDecimal("17.50"),
                new BigDecimal("17.33"), "Petroperú sin lista por el feriado", AHORA.minusDays(1), 7, null);
        Panorama.Alerta a = alerta(con(new IntervencionDto(List.of(), List.of(emergencia))), "EMERGENCIA_VIGENTE");
        assertThat(a.gravedad()).isEqualTo("MEDIA");
        assertThat(a.titulo()).isEqualTo("Precio de emergencia en vigor: Gasohol Regular en E01");
        assertThat(a.detalle()).contains("S/ 17.50").contains("antes S/ 17.33").contains("Petroperú sin lista");
        assertThat(a.sede()).isEqualTo("E01");
    }

    @Test
    void una_senal_brusca_del_brent_o_del_dolar_es_media() {
        senal("BRENT", "88.9", AHORA.minusDays(3));
        senal("BRENT", "94.3", AHORA.minusHours(1));               // +6.1 %
        senal("TC_VENTA", "3.800", AHORA.minusDays(7));
        senal("TC_VENTA", "3.700", AHORA.minusHours(1));           // -2.6 %
        jdbc.update("INSERT INTO revision_fuente (fuente, revisada_en) VALUES ('PETROPERU', ?)", AHORA);
        List<Panorama.Alerta> brusca = hoy().alertas().stream().filter(a -> a.tipo().equals("SENAL_BRUSCA")).toList();
        assertThat(brusca).hasSize(2).allSatisfy(a -> assertThat(a.gravedad()).isEqualTo("MEDIA"));
        assertThat(brusca.stream().map(Panorama.Alerta::detalle)).anySatisfy(d -> assertThat(d)
                .contains("Brent subió 6.1 % en 3 días").contains("US$ 94.30"))
                .anySatisfy(d -> assertThat(d).contains("dólar bajó 2.6 % en 7 días").contains("S/ 3.7000"));
    }

    @Test
    void una_variacion_justo_en_el_umbral_no_es_una_senal_brusca() {
        senal("BRENT", "100", AHORA.minusDays(3));
        senal("BRENT", "104", AHORA.minusHours(1));                // exactamente 4.0 %
        senal("TC_VENTA", "3.700", AHORA.minusDays(7));
        senal("TC_VENTA", "3.700", AHORA.minusHours(1));
        jdbc.update("INSERT INTO revision_fuente (fuente, revisada_en) VALUES ('PETROPERU', ?)", AHORA);
        assertThat(hoy().alertas()).isEmpty();
    }

    @Test
    void una_senal_vencida_o_ausente_alerta_de_fuente_con_gravedad_alta() {
        senal("BRENT", "99", AHORA.minusHours(60));                // vencida
        senal("WTI", "95", AHORA.minusHours(60));                  // vencida, y WTI cuenta
        jdbc.update("INSERT INTO revision_fuente (fuente, revisada_en) VALUES ('PETROPERU', ?)", AHORA);
        // TC_VENTA ausente por completo
        List<Panorama.Alerta> fuente = hoy().alertas().stream().filter(a -> a.tipo().equals("FUENTE_VENCIDA")).toList();
        assertThat(fuente).hasSize(3);
        // el pronóstico no depende del WTI: su fuente vencida es MEDIA; la del Brent y la del dólar, ALTA
        assertThat(fuente).filteredOn(a -> a.titulo().contains("WTI")).allSatisfy(a -> assertThat(a.gravedad()).isEqualTo("MEDIA"));
        assertThat(fuente).filteredOn(a -> !a.titulo().contains("WTI")).hasSize(2)
                .allSatisfy(a -> assertThat(a.gravedad()).isEqualTo("ALTA"));
        assertThat(fuente.stream().map(Panorama.Alerta::titulo)).containsExactlyInAnyOrder(
                "Sin datos recientes del Brent", "Sin datos recientes del WTI", "Sin datos recientes del dólar");
    }

    @Test
    void sin_wti_registrado_nunca_no_se_alerta_por_el_wti() {
        senalesTranquilas();
        assertThat(hoy().alertas()).extracting(Panorama.Alerta::titulo).doesNotContain("Sin datos recientes del WTI");
    }

    @Test
    void sin_revisar_petroperu_hace_mas_de_24_horas_es_alerta_de_fuente() {
        senalesTranquilas();
        jdbc.update("UPDATE revision_fuente SET revisada_en = ?", AHORA.minusHours(25));
        Panorama.Alerta a = alerta(hoy(), "FUENTE_VENCIDA");
        assertThat(a.gravedad()).isEqualTo("ALTA");
        assertThat(a.titulo()).isEqualTo("Petroperú sin revisar");
        jdbc.update("UPDATE revision_fuente SET revisada_en = ?", AHORA.minusHours(23));
        assertThat(hoy().alertas()).isEmpty();
    }

    @Test
    void un_precio_publicado_que_cambio_mas_de_5_por_ciento_en_7_dias_es_salto_de_precio() {
        senalesTranquilas();
        publicar("E02", "GASOHOL_PREMIUM", "15.00", AHORA.minusDays(20));
        publicar("E02", "GASOHOL_PREMIUM", "17.15", AHORA.minusDays(2));       // +14.3 %
        publicar("E01", "GASOHOL_REGULAR", "17.00", AHORA.minusDays(20));
        publicar("E01", "GASOHOL_REGULAR", "17.50", AHORA.minusDays(1));       // +2.9 %: no
        publicar("E01", "DIESEL_B5_S50", "16.00", AHORA.minusDays(30));
        publicar("E01", "DIESEL_B5_S50", "19.00", AHORA.minusDays(10));      // salto viejo: fuera de los 7 días
        List<Panorama.Alerta> saltos = hoy().alertas().stream().filter(a -> a.tipo().equals("SALTO_DE_PRECIO")).toList();
        assertThat(saltos).hasSize(1);
        Panorama.Alerta a = saltos.get(0);
        assertThat(a.gravedad()).isEqualTo("MEDIA");
        assertThat(a.sede()).isEqualTo("E02");
        assertThat(a.producto()).isEqualTo("GASOHOL_PREMIUM");
        assertThat(a.titulo()).isEqualTo("Salto de precio: Gasohol Premium en E02");
        assertThat(a.detalle()).contains("Subió 14.3 %").contains("de S/ 15.00 a S/ 17.15");
    }

    @Test
    void las_alertas_salen_por_gravedad_y_luego_la_mas_reciente_primero() {
        senal("BRENT", "88.9", AHORA.minusDays(3));
        senal("BRENT", "94.3", AHORA.minusHours(1));               // brusca MEDIA
        senal("TC_VENTA", "3.700", AHORA.minusDays(7));
        senal("TC_VENTA", "3.705", AHORA.minusHours(1));
        jdbc.update("INSERT INTO revision_fuente (fuente, revisada_en) VALUES ('PETROPERU', ?)", AHORA);
        var emergencia = new IntervencionDto.EmergenciaVigente("E01", "GASOHOL_REGULAR", "Gasohol Regular", new BigDecimal("17.50"),
                null, "Sin lista", AHORA.minusDays(2), 7, null);
        var antiguo = new IntervencionDto.Requiere("CALCULO_RETENIDO", "E01", "GASOHOL_PREMIUM", "Gasohol Premium", 1L,
                null, null, "Motivo uno", AHORA.minusHours(9), null, null);
        var nuevo = new IntervencionDto.Requiere("CALCULO_RETENIDO", "E02", "GASOHOL_PREMIUM", "Gasohol Premium", 2L,
                null, null, "Motivo dos", AHORA.minusHours(2), null, null);
        Panorama p = con(new IntervencionDto(List.of(antiguo, nuevo), List.of(emergencia)));
        assertThat(p.alertas()).extracting(Panorama.Alerta::gravedad).containsExactly("ALTA", "ALTA", "MEDIA", "MEDIA");
        assertThat(p.alertas().get(0).sede()).isEqualTo("E02");
        assertThat(p.alertas().get(1).sede()).isEqualTo("E01");
        assertThat(p.alertas().get(2).tipo()).isEqualTo("SENAL_BRUSCA");        // hace 1 h
        assertThat(p.alertas().get(3).tipo()).isEqualTo("EMERGENCIA_VIGENTE");  // hace 2 días
    }

    @Test
    void sin_ninguna_revision_anotada_de_petroperu_hay_alerta_de_fuente() {
        senalesTranquilas();
        jdbc.update("DELETE FROM revision_fuente");
        Panorama.Alerta a = alerta(hoy(), "FUENTE_VENCIDA");
        assertThat(a).isNotNull();
        assertThat(a.gravedad()).isEqualTo("ALTA");
        assertThat(a.titulo()).isEqualTo("Petroperú sin revisar");
    }

    @Test
    void un_wti_vencido_no_cambia_el_pronostico() {
        senalesTranquilas();
        senal("WTI", "99", AHORA.minusHours(60));
        assertThat(hoy().pronostico().resultado()).isEqualTo("SIN_CAMBIO");
    }

    @Test
    void un_retenido_sin_motivo_no_rompe_el_panorama() {
        senalesTranquilas();
        var sinMotivo = new IntervencionDto.Requiere("CALCULO_RETENIDO", "E02", "GASOHOL_PREMIUM", "Gasohol Premium", 9L,
                null, null, null, AHORA.minusHours(5), null, null);
        Panorama p = con(new IntervencionDto(List.of(sinMotivo), List.of()));
        assertThat(alerta(p, "CALCULO_RETENIDO").detalle()).isNotNull();
    }

    @Test
    void un_salto_se_mide_contra_la_ultima_fila_anterior_aunque_sea_vieja() {
        senalesTranquilas();
        publicar("E02", "GASOHOL_PREMIUM", "10.00", AHORA.minusDays(90));
        publicar("E02", "GASOHOL_PREMIUM", "15.00", AHORA.minusDays(60));   // la última fila anterior a los 8 días
        publicar("E02", "GASOHOL_PREMIUM", "17.15", AHORA.minusDays(2));    // +14.3 % frente a la de hace 60 días
        List<Panorama.Alerta> saltos = hoy().alertas().stream().filter(a -> a.tipo().equals("SALTO_DE_PRECIO")).toList();
        assertThat(saltos).hasSize(1);
        assertThat(saltos.get(0).detalle()).contains("Subió 14.3 %").contains("de S/ 15.00 a S/ 17.15");
    }

    private void publicar(String sede, String producto, String precio, OffsetDateTime vigente) {
        jdbc.update("INSERT INTO precio_publicado (sede_id, producto_id, precio, version, vigente_desde, origen)"
                + " VALUES ((SELECT id FROM sede WHERE codigo = ?), (SELECT id FROM producto WHERE codigo = ?), ?,"
                + " nextval('version_precios'), ?, 'AUTOMATICO')", sede, producto, new BigDecimal(precio), vigente);
    }
}
