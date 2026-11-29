package pe.edu.tecsup.grifo.precios.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

/**
 * I7: el revisor automatiza; el dueño es la última instancia. Un precio manual de emergencia para CUALQUIER
 * combustible (solo DUENO, con motivo), auditado, que se queda hasta que llegue una lista NUEVA que pase el revisor
 * (entonces el modo automático vuelve solo) o el dueño lo libere.
 */
class EmergenciaControllerTest extends PruebaWeb {

    static final String MOTIVO = "Petroperú sin lista por el feriado";

    /** Con las dos comprobaciones del salto ya hechas (confirmado y precio repetido): lo que envía la app al final. */
    private String cuerpo(String sede, String producto, String precio, String motivo) {
        return "{\"sede\":\"" + sede + "\",\"producto\":\"" + producto + "\",\"precio\":" + precio + ",\"motivo\":\""
                + motivo + "\",\"confirmado\":true,\"precioRepetido\":" + precio + "}";
    }

    /** Solo lo que escribe el dueño la primera vez, más lo que se indique en «extra». */
    private org.springframework.test.web.servlet.ResultActions pedir(String precio, String extra) throws Exception {
        return mvc.perform(post("/api/v1/precios/emergencia").header("Authorization", dueno())
                .contentType(MediaType.APPLICATION_JSON).content("{\"sede\":\"E01\",\"producto\":\"GASOHOL_REGULAR\","
                        + "\"precio\":" + precio + ",\"motivo\":\"" + MOTIVO + "\"" + extra + "}"));
    }

    // ---------- topes al subir y al bajar (el último publicado es 17.33 y el máximo configurado, S/ 1.00) ----------

    @Test
    void dentro_del_maximo_configurado_se_publica_sin_pedir_nada_al_subir_y_al_bajar() throws Exception {
        pedir("18.30", "").andExpect(status().isCreated());
        pedir("17.40", "").andExpect(status().isCreated());   // baja 0.90 desde 18.30
    }

    @Test
    void por_encima_del_maximo_pide_confirmar_y_no_publica_hasta_que_se_confirma() throws Exception {
        pedir("19.00", "").andExpect(status().isConflict())
                .andExpect(jsonPath("$.confirmacion").value("CONFIRMAR"))
                .andExpect(jsonPath("$.precioAnterior").value(17.33))
                .andExpect(jsonPath("$.precioNuevo").value(19.00))
                .andExpect(jsonPath("$.variacionPct").value(9.6))
                .andExpect(jsonPath("$.detail").value(
                        "Vas a subir GASOHOL_REGULAR en E01 de S/ 17.33 a S/ 19.00 (+9.6 %). ¿Confirmas?"));
        assertThat(publicado("E01", "GASOHOL_REGULAR")).isEqualByComparingTo("17.33");
        assertThat(contar("SELECT count(*) FROM precio_emergencia")).isZero();
        pedir("19.00", ",\"confirmado\":true").andExpect(status().isCreated());
        assertThat(publicado("E01", "GASOHOL_REGULAR")).isEqualByComparingTo("19.00");
    }

    @Test
    void al_bajar_rigen_los_mismos_topes() throws Exception {
        pedir("15.80", "").andExpect(status().isConflict())
                .andExpect(jsonPath("$.confirmacion").value("CONFIRMAR"))
                .andExpect(jsonPath("$.variacionPct").value(-8.8))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.startsWith("Vas a bajar GASOHOL_REGULAR")));
        pedir("12.00", ",\"confirmado\":true").andExpect(status().isConflict())
                .andExpect(jsonPath("$.confirmacion").value("REPETIR"));
        assertThat(publicado("E01", "GASOHOL_REGULAR")).isEqualByComparingTo("17.33");
    }

    @Test
    void un_salto_grande_exige_escribir_el_precio_dos_veces_y_un_error_de_dedo_no_se_publica() throws Exception {
        // 16.50 escrito como 1.65: confirmar no basta
        pedir("1.65", ",\"confirmado\":true").andExpect(status().isConflict())
                .andExpect(jsonPath("$.confirmacion").value("REPETIR"))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("escribe el precio otra vez")));
        // la segunda escritura no coincide
        pedir("22.00", ",\"precioRepetido\":2.20").andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("no coinciden")));
        assertThat(publicado("E01", "GASOHOL_REGULAR")).isEqualByComparingTo("17.33");
        // escrito dos veces igual, se publica: el dueño es la última instancia
        pedir("22.00", ",\"precioRepetido\":22.00").andExpect(status().isCreated())
                .andExpect(jsonPath("$.advertencia").value(org.hamcrest.Matchers.containsString("máximo")));
        assertThat(publicado("E01", "GASOHOL_REGULAR")).isEqualByComparingTo("22.00");
    }

    private void emergencia(String precio) throws Exception {
        mvc.perform(post("/api/v1/precios/emergencia").header("Authorization", dueno())
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo("E01", "GASOHOL_REGULAR", precio, MOTIVO)))
                .andExpect(status().isCreated());
    }

    /** Una lista nueva y vigente desde hace un minuto: los valores de la anterior más {@code suma}. */
    private Long listaNueva(String numero, String suma, String factor) {
        Long id = jdbc.queryForObject("INSERT INTO lista_petroperu (numero, url, vigente_desde, huella, estado)"
                + " VALUES (?, ?, now() - interval '1 minute', ?, 'LEIDA') RETURNING id", Long.class, numero,
                "https://prueba/" + numero, numero + "-huella");
        jdbc.update("INSERT INTO valor_lista (lista_id, tabla, planta, columna, valor)"
                + " SELECT ?, tabla, planta, columna, round(valor * ?::numeric + ?::numeric, 4)"
                + " FROM valor_lista WHERE lista_id = ?", id, factor, suma, listaId);
        return id;
    }

    private Map<String, Object> estadoDeEmergencia() {
        return jdbc.queryForMap("SELECT estado, precio, precio_anterior, motivo, creado_por, terminado_motivo,"
                + " version_publicada, version_fin FROM precio_emergencia ORDER BY id DESC LIMIT 1");
    }

    @Test
    void el_dueno_fija_un_precio_de_emergencia_de_un_combustible_automatico_y_queda_auditado() throws Exception {
        mvc.perform(post("/api/v1/precios/emergencia").header("Authorization", dueno())
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo("E01", "GASOHOL_REGULAR", "25.00", MOTIVO)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.origen").value("MANUAL_EMERGENCIA"))
                .andExpect(jsonPath("$.precio").value(25.00))
                .andExpect(jsonPath("$.precioAnterior").value(17.33))
                .andExpect(jsonPath("$.advertencia").value(org.hamcrest.Matchers.containsString("máximo")));
        assertThat(publicado("E01", "GASOHOL_REGULAR")).isEqualByComparingTo("25.00");
        assertThat(jdbc.queryForMap("SELECT origen, motivo, publicado_por FROM precio_publicado ORDER BY version DESC LIMIT 1"))
                .containsEntry("origen", "MANUAL_EMERGENCIA").containsEntry("motivo", MOTIVO)
                .containsEntry("publicado_por", 7);
        // sale por la bandeja de salida como cualquier otro precio
        assertThat(contar("SELECT count(*) FROM evento_salida e JOIN precio_publicado p ON p.version = e.version"
                + " WHERE p.origen = 'MANUAL_EMERGENCIA' AND e.enviado_en IS NULL AND e.datos->>'origen' = 'MANUAL_EMERGENCIA'"))
                .isEqualTo(1);
        // y queda en la auditoría: quién, cuándo, motivo y el precio anterior
        Map<String, Object> auditoria = estadoDeEmergencia();
        assertThat(auditoria).containsEntry("estado", "VIGENTE").containsEntry("motivo", MOTIVO)
                .containsEntry("creado_por", 7);
        assertThat((BigDecimal) auditoria.get("precio_anterior")).isEqualByComparingTo("17.33");
    }

    @Test
    void sin_advertencia_si_el_precio_esta_dentro_del_limite_y_el_gnv_tambien_vale() throws Exception {
        mvc.perform(post("/api/v1/precios/emergencia").header("Authorization", dueno())
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo("E01", "GASOHOL_REGULAR", "17.80", MOTIVO)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.advertencia").doesNotExist());
        mvc.perform(post("/api/v1/precios/emergencia").header("Authorization", dueno())
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo("E02", "GNV", "2.30", MOTIVO)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.precioAnterior").doesNotExist());
    }

    @Test
    void se_valida_el_motivo_el_precio_y_quien_pide() throws Exception {
        for (String malo : new String[] {cuerpo("E01", "GASOHOL_REGULAR", "25.00", "corto"),
                cuerpo("E01", "GASOHOL_REGULAR", "25.00", "x".repeat(201)), cuerpo("E01", "GASOHOL_REGULAR", "0", MOTIVO),
                cuerpo("E01", "GASOHOL_REGULAR", "-3", MOTIVO), cuerpo("E01", "GASOHOL_REGULAR", "25.005", MOTIVO),
                "{\"sede\":\"E01\",\"producto\":\"GASOHOL_REGULAR\",\"precio\":25.00}"}) {
            mvc.perform(post("/api/v1/precios/emergencia").header("Authorization", dueno())
                    .contentType(MediaType.APPLICATION_JSON).content(malo))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        }
        mvc.perform(post("/api/v1/precios/emergencia").header("Authorization", admin())
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo("E01", "GASOHOL_REGULAR", "25.00", MOTIVO)))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/precios/emergencia").header("Authorization", dueno())
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo("E99", "GASOHOL_REGULAR", "25.00", MOTIVO)))
                .andExpect(status().isNotFound());
        assertThat(contar("SELECT count(*) FROM precio_emergencia")).isZero();
        assertThat(contar("SELECT count(*) FROM precio_publicado")).isEqualTo(14);
    }

    @Test
    void recalcular_la_misma_lista_no_pisa_el_precio_de_emergencia() throws Exception {
        emergencia("25.00");
        mvc.perform(put("/api/v1/parametros/E01/GASOHOL_REGULAR").header("Authorization", dueno())
                .contentType(MediaType.APPLICATION_JSON).content(ParametrosControllerTest.cuerpo("1.80")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.calculo.resultado").value("RETENIDO"))
                .andExpect(jsonPath("$.calculo.motivo").value(org.hamcrest.Matchers.containsString("emergencia")));
        servicio.publicarPendientes();
        assertThat(publicado("E01", "GASOHOL_REGULAR")).isEqualByComparingTo("25.00");
        assertThat(estadoDeEmergencia()).containsEntry("estado", "VIGENTE");
    }

    @Test
    void una_lista_nueva_que_pasa_el_revisor_reanuda_el_modo_automatico_sola() throws Exception {
        emergencia("25.00");
        Long nueva = listaNueva("COMB-85-2026", "0.1000", "1");   // sube S/ 0.10 el costo: pasa el revisor
        servicio.calcularLista(nueva);
        assertThat(servicio.publicarPendientes()).isGreaterThanOrEqualTo(1);

        // E01 GASOHOL_REGULAR volvió al cálculo de la lista nueva (17.43), sin intervención y sin tope de cambio frente a 25.00
        assertThat(publicado("E01", "GASOHOL_REGULAR")).isEqualByComparingTo("17.43");
        Map<String, Object> fila = jdbc.queryForMap("SELECT origen, motivo FROM precio_publicado"
                + " ORDER BY version DESC LIMIT 1");
        assertThat(jdbc.queryForMap("SELECT p.origen, p.motivo FROM precio_publicado p JOIN sede s ON s.id = p.sede_id"
                + " JOIN producto o ON o.id = p.producto_id WHERE s.codigo = 'E01' AND o.codigo = 'GASOHOL_REGULAR'"
                + " ORDER BY p.version DESC LIMIT 1")).containsEntry("origen", "AUTOMATICO")
                .extracting(m -> (String) m.get("motivo")).asString().contains("Reanuda").contains("COMB-85-2026");
        Map<String, Object> auditoria = estadoDeEmergencia();
        assertThat(auditoria).containsEntry("estado", "REANUDADO");
        assertThat((String) auditoria.get("terminado_motivo")).contains("COMB-85-2026");
        assertThat(auditoria.get("version_fin")).isNotNull();
        // el evento dice lo mismo
        assertThat(jdbc.queryForObject("SELECT count(*) FROM evento_salida WHERE datos->>'motivo' LIKE 'Reanuda%'",
                Integer.class)).isEqualTo(1);
        assertThat(fila).isNotEmpty();
    }

    @Test
    void una_lista_nueva_retenida_por_el_revisor_no_reanuda_y_el_precio_de_emergencia_sigue() throws Exception {
        emergencia("25.00");
        Long nueva = listaNueva("COMB-85-2026", "0", "1.5000");   // el costo sube 50 %: «Salto de la lista»
        servicio.calcularLista(nueva);
        servicio.publicarPendientes();
        assertThat(publicado("E01", "GASOHOL_REGULAR")).isEqualByComparingTo("25.00");
        assertThat(estadoDeEmergencia()).containsEntry("estado", "VIGENTE");
        assertThat(jdbc.queryForObject("SELECT c.motivo FROM calculo c JOIN sede s ON s.id = c.sede_id"
                + " JOIN producto p ON p.id = c.producto_id WHERE c.lista_id = ? AND s.codigo = 'E01'"
                + " AND p.codigo = 'GASOHOL_REGULAR'", String.class, nueva)).contains("Salto de la lista");
    }

    @Test
    void el_dueno_puede_liberar_la_emergencia_y_el_automatico_vuelve_por_el_revisor() throws Exception {
        emergencia("17.50");   // cerca del calculado (17.33): el revisor lo deja pasar al liberar
        mvc.perform(post("/api/v1/precios/emergencia/E01/GASOHOL_REGULAR/liberar").header("Authorization", dueno()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.liberada").value(true))
                .andExpect(jsonPath("$.calculo.resultado").value("PUBLICADO"));
        assertThat(publicado("E01", "GASOHOL_REGULAR")).isEqualByComparingTo("17.33");
        assertThat(estadoDeEmergencia()).containsEntry("estado", "LIBERADO");

        // sin emergencia en vigor no hay nada que liberar
        mvc.perform(post("/api/v1/precios/emergencia/E01/GASOHOL_REGULAR/liberar").header("Authorization", dueno()))
                .andExpect(status().isUnprocessableContent());
        mvc.perform(post("/api/v1/precios/emergencia/E01/GASOHOL_REGULAR/liberar").header("Authorization", admin()))
                .andExpect(status().isForbidden());
    }

    @Test
    void liberar_un_precio_lejano_deja_al_revisor_retener_y_la_pantalla_de_intervencion_lo_muestra() throws Exception {
        emergencia("25.00");
        mvc.perform(post("/api/v1/precios/emergencia/E01/GASOHOL_REGULAR/liberar").header("Authorization", dueno()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.calculo.resultado").value("RETENIDO"))
                .andExpect(jsonPath("$.calculo.motivo").value(org.hamcrest.Matchers.containsString("Cambio por publicación")));
        assertThat(publicado("E01", "GASOHOL_REGULAR")).isEqualByComparingTo("25.00");
    }

    @Test
    void con_una_emergencia_en_vigor_no_se_fuerza_un_calculo_de_la_misma_lista() throws Exception {
        jdbc.update("UPDATE parametro SET margen = 3.00 WHERE sede_id = (SELECT id FROM sede WHERE codigo = 'E01')"
                + " AND producto_id = (SELECT id FROM producto WHERE codigo = 'GASOHOL_REGULAR')");
        servicio.recalcular("E01", "GASOHOL_REGULAR");
        emergencia("25.00");
        servicio.publicarPendientes();
        Long retenido = jdbc.queryForObject("SELECT max(c.id) FROM calculo c WHERE c.resultado = 'RETENIDO'", Long.class);
        mvc.perform(post("/api/v1/calculos/{id}/forzar", retenido).header("Authorization", dueno())
                .contentType(MediaType.APPLICATION_JSON).content("{\"motivo\":\"Subida acordada con el dueño\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("emergencia")));
    }

    @Test
    void una_segunda_emergencia_reemplaza_a_la_primera() throws Exception {
        emergencia("25.00");
        emergencia("24.00");
        assertThat(contar("SELECT count(*) FROM precio_emergencia WHERE estado = 'VIGENTE'")).isEqualTo(1);
        assertThat(contar("SELECT count(*) FROM precio_emergencia WHERE estado = 'REEMPLAZADO'")).isEqualTo(1);
        assertThat(publicado("E01", "GASOHOL_REGULAR")).isEqualByComparingTo("24.00");
    }

    // ---------- N2: la reanudación sigue protegida por el revisor ----------

    /** Como {@link #listaNueva} pero con la vigencia de hace {@code minutos}, para ordenar varias listas nuevas. */
    private Long listaNuevaHace(String numero, int minutos, String factor) {
        Long id = listaNueva(numero, "0", factor);
        jdbc.update("UPDATE lista_petroperu SET vigente_desde = now() - make_interval(mins => ?) WHERE id = ?",
                minutos, id);
        return id;
    }

    private Map<String, Object> calculoDe(Long lista) {
        return jdbc.queryForMap("SELECT c.resultado, c.motivo FROM calculo c JOIN sede s ON s.id = c.sede_id"
                + " JOIN producto p ON p.id = c.producto_id WHERE c.lista_id = ? AND s.codigo = 'E01'"
                + " AND p.codigo = 'GASOHOL_REGULAR' ORDER BY c.id DESC LIMIT 1", lista);
    }

    @Test
    void n2_al_reanudar_los_topes_de_cambio_se_miden_contra_el_ultimo_automatico_y_no_contra_la_emergencia()
            throws Exception {
        emergencia("25.00");
        Long nueva = listaNueva("COMB-85-2026", "1.3000", "1");   // 17.33 -> 18.63: más del tope de S/ 1.00
        servicio.calcularLista(nueva);
        servicio.publicarPendientes();
        assertThat(calculoDe(nueva)).containsEntry("resultado", "RETENIDO");
        assertThat(publicado("E01", "GASOHOL_REGULAR")).isEqualByComparingTo("25.00");
        assertThat(estadoDeEmergencia()).containsEntry("estado", "VIGENTE");
    }

    @Test
    void n2_si_la_lista_anterior_no_traia_el_dato_el_salto_se_mide_contra_la_ultima_lista_que_si_lo_traia()
            throws Exception {
        emergencia("25.00");
        Long sinDato = listaNuevaHace("COMB-85-2026", 5, "1");
        jdbc.update("DELETE FROM valor_lista WHERE lista_id = ?", sinDato);
        servicio.calcularLista(sinDato);
        assertThat(calculoDe(sinDato)).containsEntry("resultado", "RETENIDO");
        Long absurda = listaNuevaHace("COMB-86-2026", 1, "1.4000");   // el costo sube 40 %
        servicio.calcularLista(absurda);
        servicio.publicarPendientes();
        assertThat(calculoDe(absurda)).containsEntry("resultado", "RETENIDO");
        assertThat((String) calculoDe(absurda).get("motivo")).contains("Salto de la lista");
        assertThat(publicado("E01", "GASOHOL_REGULAR")).isEqualByComparingTo("25.00");
        assertThat(estadoDeEmergencia()).containsEntry("estado", "VIGENTE");
    }

    @Test
    void n2_sin_precio_automatico_previo_pero_con_un_costo_conocido_se_aplica_el_salto_de_la_lista() throws Exception {
        emergencia("25.00");
        jdbc.update("UPDATE precio_publicado SET origen = 'MANUAL' WHERE origen = 'AUTOMATICO'"
                + " AND sede_id = (SELECT id FROM sede WHERE codigo = 'E01')"
                + " AND producto_id = (SELECT id FROM producto WHERE codigo = 'GASOHOL_REGULAR')");
        Long absurda = listaNueva("COMB-85-2026", "0", "1.4000");
        servicio.calcularLista(absurda);
        servicio.publicarPendientes();
        assertThat(calculoDe(absurda)).containsEntry("resultado", "RETENIDO");
        assertThat((String) calculoDe(absurda).get("motivo")).contains("Salto de la lista");
        assertThat(publicado("E01", "GASOHOL_REGULAR")).isEqualByComparingTo("25.00");
    }

    @Test
    void n2_sin_ninguna_referencia_se_retiene_con_su_motivo_y_la_emergencia_sigue() throws Exception {
        emergencia("25.00");
        jdbc.update("UPDATE precio_publicado SET origen = 'MANUAL' WHERE origen = 'AUTOMATICO'"
                + " AND sede_id = (SELECT id FROM sede WHERE codigo = 'E01')"
                + " AND producto_id = (SELECT id FROM producto WHERE codigo = 'GASOHOL_REGULAR')");
        jdbc.update("UPDATE precio_publicado SET calculo_id = NULL WHERE calculo_id IS NOT NULL");
        jdbc.update("DELETE FROM calculo WHERE sede_id = (SELECT id FROM sede WHERE codigo = 'E01')"
                + " AND producto_id = (SELECT id FROM producto WHERE codigo = 'GASOHOL_REGULAR')");
        Long nueva = listaNueva("COMB-85-2026", "0.1000", "1");
        servicio.calcularLista(nueva);
        servicio.publicarPendientes();
        assertThat(calculoDe(nueva)).containsEntry("resultado", "RETENIDO")
                .containsEntry("motivo", "Sin referencia para comparar tras una emergencia");
        assertThat(publicado("E01", "GASOHOL_REGULAR")).isEqualByComparingTo("25.00");
        assertThat(estadoDeEmergencia()).containsEntry("estado", "VIGENTE");
        // El dueño ve que la lista nueva quedó retenida y por qué, aunque su emergencia siga en vigor.
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/intervencion")
                        .header("Authorization", dueno()))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .jsonPath("$.requieren[?(@.motivo == 'Sin referencia para comparar tras una emergencia')]",
                                org.hamcrest.Matchers.hasSize(1)));
    }

    @Test
    void m4_el_motivo_se_valida_despues_de_recortar_los_espacios() throws Exception {
        for (String motivo : new String[] {"          x", "   corto    ", "                    "}) {
            mvc.perform(post("/api/v1/precios/emergencia").header("Authorization", dueno())
                    .contentType(MediaType.APPLICATION_JSON).content(cuerpo("E01", "GASOHOL_REGULAR", "25.00", motivo)))
                    .andExpect(status().isBadRequest());
        }
        assertThat(contar("SELECT count(*) FROM precio_emergencia")).isZero();
        mvc.perform(post("/api/v1/precios/emergencia").header("Authorization", dueno())
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo("E01", "GASOHOL_REGULAR", "25.00", "  " + MOTIVO + "  ")))
                .andExpect(status().isCreated());
        assertThat(estadoDeEmergencia()).containsEntry("motivo", MOTIVO);
    }
}
