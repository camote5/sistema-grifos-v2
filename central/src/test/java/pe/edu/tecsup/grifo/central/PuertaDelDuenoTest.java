package pe.edu.tecsup.grifo.central;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.client.MockRestServiceServer;
import pe.edu.tecsup.grifo.central.puerta.ClienteDeCeldas;

/**
 * La puerta del dueño: las mismas rutas que la app ya usa contra una sede, respondidas por el centro reuniendo todas
 * las sedes. En el centro «la estación» es la sede: su id es el de la sede.
 */
@TestPropertySource(properties = "grifo.central.celdas=E01=http://e01.prueba:8081,E02=http://e02.prueba:8081")
class PuertaDelDuenoTest extends PruebaCentral {

    @Autowired
    private ClienteDeCeldas cliente;

    private MockRestServiceServer celdas;
    private String clave1;
    private int e01;
    private int e02;
    private String dueno;

    @BeforeEach
    void dosSedes() throws Exception {
        clave1 = sede("E01");
        sede("E02");
        e01 = jdbc.queryForObject("SELECT id FROM sede WHERE codigo = 'E01'", Integer.class);
        e02 = jdbc.queryForObject("SELECT id FROM sede WHERE codigo = 'E02'", Integer.class);
        dueno = dueno();
        celdas = MockRestServiceServer.bindTo(cliente.constructor()).ignoreExpectOrder(true).build();
        cliente.reconstruir();
    }

    private static String resumen(String codigo, String total, String efectivo, String galones, String ayer, boolean bloqueada) {
        return "{\"fecha\":\"2026-11-26\",\"estaciones\":1,\"estacionesBloqueadas\":" + (bloqueada ? 1 : 0)
                + ",\"islasActivas\":5,\"islas\":6,\"ventas\":3,\"total\":" + total + ",\"galones\":" + galones
                + ",\"porMedioDePago\":{\"EFECTIVO\":" + efectivo + ",\"TARJETA\":0},\"ayerMismaHora\":" + ayer
                + ",\"variacion\":null,\"alertas\":2,\"detalle\":[{\"estacionId\":1,\"codigo\":\"" + codigo + "\",\"nombre\":\"Sede "
                + codigo + "\",\"bloqueada\":" + bloqueada + ",\"bloqueoMotivo\":null,\"hoy\":{\"ventas\":3,\"total\":" + total
                + ",\"galones\":" + galones + ",\"porMedioDePago\":{\"EFECTIVO\":" + efectivo + "},\"ayerMismaHora\":" + ayer
                + ",\"variacion\":null,\"ultimaVenta\":null,\"volumenes\":[{\"unidad\":\"GAL\",\"cantidad\":" + galones + "}]},"
                + "\"islas\":[{\"islaId\":1}],\"cajasAbiertas\":[],\"cajasPorCerrar\":0,\"tanques\":[],\"ultimasVentas\":[],"
                + "\"comprobantes\":{\"enCola\":0,\"rechazadosHoy\":0},\"alertas\":[\"Tanque bajo\"],\"campoNuevo\":7,"
                + "\"actualizadoEn\":\"2026-11-26T10:00:00-05:00\"}],\"actualizadoEn\":\"2026-11-26T10:00:00-05:00\","
                + "\"volumenes\":[{\"unidad\":\"GAL\",\"cantidad\":" + galones + "}]}";
    }

    @Test
    void elResumenReuneLasSedesConElTokenDelDuenoYLaEstacionEsLaSede() throws Exception {
        celdas.expect(requestTo("http://e01.prueba:8081/api/v1/monitoreo/resumen")).andExpect(header("Authorization", dueno))
                .andRespond(withSuccess(resumen("E01", "100.50", "60.50", "10.000", "50.00", false), MediaType.APPLICATION_JSON));
        celdas.expect(requestTo("http://e02.prueba:8081/api/v1/monitoreo/resumen")).andExpect(header("Authorization", dueno))
                .andRespond(withSuccess(resumen("E02", "99.50", "99.50", "5.500", "50.00", true), MediaType.APPLICATION_JSON));

        mvc.perform(get("/api/v1/monitoreo/resumen").header("Authorization", dueno)).andExpect(status().isOk())
                .andExpect(jsonPath("$.estaciones").value(2))
                .andExpect(jsonPath("$.estacionesBloqueadas").value(1))
                .andExpect(jsonPath("$.islas").value(12)).andExpect(jsonPath("$.islasActivas").value(10))
                .andExpect(jsonPath("$.ventas").value(6))
                .andExpect(jsonPath("$.total").value(200.00))
                .andExpect(jsonPath("$.galones").value(15.5))
                .andExpect(jsonPath("$.porMedioDePago.EFECTIVO").value(160.00))
                .andExpect(jsonPath("$.ayerMismaHora").value(100.00))
                .andExpect(jsonPath("$.variacion").value(100.0))
                .andExpect(jsonPath("$.alertas").value(4))
                .andExpect(jsonPath("$.volumenes[0].unidad").value("GAL")).andExpect(jsonPath("$.volumenes[0].cantidad").value(15.5))
                .andExpect(jsonPath("$.detalle.length()").value(2))
                .andExpect(jsonPath("$.detalle[0].estacionId").value(e01)).andExpect(jsonPath("$.detalle[0].codigo").value("E01"))
                .andExpect(jsonPath("$.detalle[1].estacionId").value(e02)).andExpect(jsonPath("$.detalle[1].bloqueada").value(true))
                .andExpect(jsonPath("$.detalle[0].campoNuevo").value(7));   // lo que el centro no conoce pasa tal cual
        celdas.verify();
    }

    @Test
    void unaSedeQueNoRespondeApareceConLoUltimoQueSincronizoYSuAviso() throws Exception {
        mvc.perform(post("/api/v1/celdas/eventos").header(CELDA, "E01").header(CLAVE, clave1).contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":1,\"lote\":1,\"filas\":[{\"tabla\":\"turno_caja\",\"id\":1,\"datos\":{\"id\":1,\"estacion_id\":1}},"
                        + "{\"tabla\":\"producto\",\"id\":1,\"datos\":{\"id\":1,\"codigo\":\"002\",\"nombre\":\"Gasohol Regular\",\"unidad\":\"GAL\"}},"
                        + "{\"tabla\":\"tanque\",\"id\":1,\"datos\":{\"id\":1,\"codigo\":\"TQ1\",\"producto_id\":1,\"capacidad_gal\":10000,"
                        + "\"activo\":true,\"stock_gal\":4000,\"porcentaje\":40,\"nivel\":\"NORMAL\"}},"
                        + "{\"tabla\":\"venta\",\"id\":1,\"datos\":{\"id\":1,\"turno_caja_id\":1,\"fecha_hora\":\"" + java.time.OffsetDateTime.now()
                        + "\",\"estado\":\"EMITIDA\",\"total\":80.00,\"detalles\":[{\"producto_id\":1,\"cantidad\":5.000,\"importe\":80.00}],"
                        + "\"pagos\":[{\"medio_pago\":\"EFECTIVO\",\"monto\":80.00}]}}]}")).andExpect(status().isOk());
        celdas.expect(requestTo("http://e01.prueba:8081/api/v1/monitoreo/resumen")).andRespond(withServerError());
        celdas.expect(requestTo("http://e02.prueba:8081/api/v1/monitoreo/resumen"))
                .andRespond(withSuccess(resumen("E02", "20.00", "20.00", "1.000", "0", false), MediaType.APPLICATION_JSON));

        mvc.perform(get("/api/v1/monitoreo/resumen").header("Authorization", dueno)).andExpect(status().isOk())
                .andExpect(jsonPath("$.estaciones").value(2))
                .andExpect(jsonPath("$.total").value(100.00))
                .andExpect(jsonPath("$.detalle[0].estacionId").value(e01))
                .andExpect(jsonPath("$.detalle[0].hoy.ventas").value(1))
                .andExpect(jsonPath("$.detalle[0].hoy.total").value(80.00))
                .andExpect(jsonPath("$.detalle[0].hoy.porMedioDePago.EFECTIVO").value(80.00))
                .andExpect(jsonPath("$.detalle[0].tanques[0].tanque").value("TQ1"))
                .andExpect(jsonPath("$.detalle[0].tanques[0].producto").value("Gasohol Regular"))
                .andExpect(jsonPath("$.detalle[0].islas").isEmpty())
                .andExpect(jsonPath("$.detalle[0].comprobantes.enCola").value(0))
                .andExpect(jsonPath("$.detalle[0].alertas[0]").value(org.hamcrest.Matchers.startsWith("Sin conexión con la sede")))
                // la sede caída no sabe cuánto vendió ayer: comparar el total con un «ayer» incompleto daría una
                // variación falsa, así que el resumen no la da
                .andExpect(jsonPath("$.ayerMismaHora").doesNotExist())
                .andExpect(jsonPath("$.variacion").doesNotExist());
    }

    @Test
    void losMontosDeLasSedesPasanExactosSinPerderSusDecimales() throws Exception {
        celdas.expect(requestTo("http://e01.prueba:8081/api/v1/monitoreo/resumen"))
                .andRespond(withSuccess(resumen("E01", "100.50", "60.50", "10.000", "50.00", false), MediaType.APPLICATION_JSON));
        celdas.expect(requestTo("http://e02.prueba:8081/api/v1/monitoreo/resumen"))
                .andRespond(withSuccess(resumen("E02", "12345678.10", "99.50", "5.500", "50.00", false), MediaType.APPLICATION_JSON));

        String cuerpo = mvc.perform(get("/api/v1/monitoreo/resumen").header("Authorization", dueno)).andReturn()
                .getResponse().getContentAsString();

        assertThat(cuerpo).contains("\"total\":12345778.60");   // la suma, con sus dos decimales y sin notación científica
        assertThat(cuerpo).contains("\"total\":100.50").contains("\"total\":12345678.10").contains("\"cantidad\":10.000");
    }

    @Test
    void unaSedeQueRechazaAlDuenoNoSeConfundeConUnaSinConexion() throws Exception {
        celdas.expect(requestTo("http://e01.prueba:8081/api/v1/monitoreo/resumen"))
                .andRespond(org.springframework.test.web.client.response.MockRestResponseCreators.withUnauthorizedRequest());
        celdas.expect(requestTo("http://e02.prueba:8081/api/v1/monitoreo/resumen"))
                .andRespond(withSuccess(resumen("E02", "20.00", "20.00", "1.000", "0", false), MediaType.APPLICATION_JSON));

        mvc.perform(get("/api/v1/monitoreo/resumen").header("Authorization", dueno)).andExpect(status().isOk())
                .andExpect(jsonPath("$.detalle[0].alertas[0]").value(org.hamcrest.Matchers.startsWith("La sede no aceptó la consulta")));
    }

    @Test
    void unaEstacionIncompletaDeUnaSedeNoLlegaALaApp() throws Exception {
        celdas.expect(requestTo("http://e02.prueba:8081/api/v1/monitoreo/resumen")).andRespond(withSuccess(
                "{\"islas\":1,\"detalle\":[{\"estacionId\":1,\"codigo\":\"E02\"}]}", MediaType.APPLICATION_JSON));

        mvc.perform(get("/api/v1/monitoreo/estaciones/" + e02).header("Authorization", dueno)).andExpect(status().isOk())
                .andExpect(jsonPath("$.hoy.ventas").value(0))   // el respaldo: completa, con lo sincronizado
                .andExpect(jsonPath("$.comprobantes.enCola").value(0));
    }

    @Test
    void laEstacionEnVivoSePideConElIdDeLaSede() throws Exception {
        celdas.expect(requestTo("http://e02.prueba:8081/api/v1/monitoreo/resumen"))
                .andRespond(withSuccess(resumen("E02", "20.00", "20.00", "1.000", "0", false), MediaType.APPLICATION_JSON));

        mvc.perform(get("/api/v1/monitoreo/estaciones/" + e02).header("Authorization", dueno)).andExpect(status().isOk())
                .andExpect(jsonPath("$.estacionId").value(e02)).andExpect(jsonPath("$.codigo").value("E02"))
                .andExpect(jsonPath("$.hoy.total").value(20.00));
        mvc.perform(get("/api/v1/monitoreo/estaciones/9999").header("Authorization", dueno)).andExpect(status().isNotFound());
    }

    @Test
    void elBloqueoQuedaComoOrdenYAdemasSeIntentaEnElActoEnLaSede() throws Exception {
        celdas.expect(requestTo("http://e02.prueba:8081/api/v1/monitoreo/resumen"))
                .andRespond(withSuccess(resumen("E02", "20.00", "20.00", "1.000", "0", false), MediaType.APPLICATION_JSON));
        celdas.expect(requestTo("http://e02.prueba:8081/api/v1/estaciones/1/bloqueo")).andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", dueno))
                .andRespond(withSuccess("{\"id\":1,\"bloqueada\":true}", MediaType.APPLICATION_JSON));

        mvc.perform(post("/api/v1/estaciones/" + e02 + "/bloqueo").header("Authorization", dueno)
                .contentType(MediaType.APPLICATION_JSON).content("{\"bloquear\":true,\"motivo\":\"Fuga\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(e02)).andExpect(jsonPath("$.nombre").value("Sede E02"))
                .andExpect(jsonPath("$.bloqueada").value(true)).andExpect(jsonPath("$.bloqueoMotivo").value("Fuga"));

        celdas.verify();
        assertThat(jdbc.queryForObject("SELECT tipo FROM orden", String.class)).isEqualTo("BLOQUEAR");
    }

    @Test
    void siLaSedeNoRespondeElBloqueoIgualQuedaComoOrden() throws Exception {
        celdas.expect(requestTo("http://e01.prueba:8081/api/v1/monitoreo/resumen")).andRespond(withServerError());

        mvc.perform(post("/api/v1/estaciones/" + e01 + "/bloqueo").header("Authorization", dueno)
                .contentType(MediaType.APPLICATION_JSON).content("{\"bloquear\":true,\"motivo\":\"Fuga\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.bloqueada").value(true));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM orden", Integer.class)).isEqualTo(1);
        mvc.perform(post("/api/v1/estaciones/" + e01 + "/bloqueo").header("Authorization", dueno)
                .contentType(MediaType.APPLICATION_JSON).content("{\"bloquear\":true}")).andExpect(status().isUnprocessableContent());
    }

    @Test
    void laSerieDeVentasSaleDelConsolidadoPorDiaYPorSede() throws Exception {
        for (String sede : new String[] {"E01", "E02"}) {
            String clave = "E01".equals(sede) ? clave1 : jdbc.queryForObject("SELECT 'x'", String.class);
            if ("E02".equals(sede)) {
                clave = json(mvc.perform(post("/api/v1/sedes/E02/clave").header("Authorization", dueno)).andReturn()
                        .getResponse().getContentAsString()).get("clave").asString();
            }
            mvc.perform(post("/api/v1/celdas/eventos").header(CELDA, sede).header(CLAVE, clave).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"version\":1,\"lote\":1,\"filas\":[{\"tabla\":\"turno_caja\",\"id\":1,\"datos\":{\"id\":1}},"
                            + "{\"tabla\":\"producto\",\"id\":1,\"datos\":{\"id\":1,\"codigo\":\"002\",\"nombre\":\"Regular\",\"unidad\":\"GAL\"}},"
                            + "{\"tabla\":\"venta\",\"id\":1,\"datos\":{\"id\":1,\"turno_caja_id\":1,\"fecha_hora\":\"2026-11-25T23:30:00-05:00\","
                            + "\"estado\":\"EMITIDA\",\"total\":50.00,\"detalles\":[{\"producto_id\":1,\"cantidad\":3.000,\"importe\":50.00}],\"pagos\":[]}},"
                            + "{\"tabla\":\"venta\",\"id\":2,\"datos\":{\"id\":2,\"turno_caja_id\":1,\"fecha_hora\":\"2026-11-26T08:00:00-05:00\","
                            + "\"estado\":\"ANULADA\",\"total\":999.00,\"detalles\":[],\"pagos\":[]}}]}")).andExpect(status().isOk());
        }

        mvc.perform(get("/api/v1/reportes/serie/dias").param("desde", "2026-11-24").param("hasta", "2026-11-26")
                .header("Authorization", dueno)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].fecha").value("2026-11-25"))   // el día es el de Lima
                .andExpect(jsonPath("$[0].ventas").value(2)).andExpect(jsonPath("$[0].total").value(100.00))
                .andExpect(jsonPath("$[0].volumenes[0].unidad").value("GAL")).andExpect(jsonPath("$[0].volumenes[0].cantidad").value(6.0));
        mvc.perform(get("/api/v1/reportes/serie").param("desde", "2026-11-24").param("hasta", "2026-11-26")
                .param("estacionId", String.valueOf(e02)).header("Authorization", dueno)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].estacionId").value(e02)).andExpect(jsonPath("$[0].estacionCodigo").value("E02"))
                .andExpect(jsonPath("$[0].total").value(50.00));
        mvc.perform(get("/api/v1/reportes/serie").param("desde", "2026-01-01").param("hasta", "2026-11-26")
                .header("Authorization", dueno)).andExpect(status().isUnprocessableContent());
        mvc.perform(get("/api/v1/reportes/serie/dias").param("desde", "+99999-01-01").param("hasta", "+99999-01-02")
                .header("Authorization", dueno)).andExpect(status().isUnprocessableContent());
    }

    @Test
    void losCombustiblesSonLosDelCatalogoYSuPrecioEsElDeCadaSede() throws Exception {
        mvc.perform(post("/api/v1/celdas/eventos").header(CELDA, "E01").header(CLAVE, clave1).contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":1,\"lote\":1,\"filas\":[{\"tabla\":\"producto\",\"id\":14,\"datos\":{\"id\":14,\"codigo\":\"002\","
                        + "\"nombre\":\"Gasohol Regular\",\"unidad\":\"GAL\",\"combustible_clave\":\"GASOHOL_REGULAR\"}},"
                        + "{\"tabla\":\"producto\",\"id\":15,\"datos\":{\"id\":15,\"codigo\":\"ACE-1\",\"nombre\":\"Aceite\",\"unidad\":\"UND\"}}]}"));
        // otra sede con el mismo combustible sin nombre: no debe salir un nombre nulo ni un duplicado
        String clave2 = json(mvc.perform(post("/api/v1/sedes/E02/clave").header("Authorization", dueno)).andReturn()
                .getResponse().getContentAsString()).get("clave").asString();
        mvc.perform(post("/api/v1/celdas/eventos").header(CELDA, "E02").header(CLAVE, clave2).contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":1,\"lote\":1,\"filas\":[{\"tabla\":\"producto\",\"id\":3,\"datos\":{\"id\":3,\"codigo\":\"2\","
                        + "\"combustible_clave\":\"GASOHOL_REGULAR\"}},{\"tabla\":\"producto\",\"id\":4,\"datos\":{\"id\":4,"
                        + "\"codigo\":\"007\",\"combustible_clave\":\"GASOLINA_PREMIUM\"}}]}"));
        mvc.perform(get("/api/v1/productos").header("Authorization", dueno)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[1].id").value(7)).andExpect(jsonPath("$[1].nombre").value("007"))
                .andExpect(jsonPath("$[0].id").value(2)).andExpect(jsonPath("$[0].codigo").value("002"))
                .andExpect(jsonPath("$[0].nombre").value("Gasohol Regular")).andExpect(jsonPath("$[0].unidad").value("GAL"))
                // la clave del catálogo: con ella la app pide a ms-precios el precio de emergencia
                .andExpect(jsonPath("$[0].clave").value("GASOHOL_REGULAR"))
                .andExpect(jsonPath("$[1].clave").value("GASOLINA_PREMIUM"));

        String productos = "[{\"id\":14,\"codigo\":\"002\",\"combustible\":\"GASOHOL_REGULAR\"},{\"id\":9,\"codigo\":\"001\"}]";
        celdas.expect(requestTo("http://e01.prueba:8081/api/v1/productos?tipo=COMBUSTIBLE&soloActivos=false"))
                .andRespond(withSuccess(productos, MediaType.APPLICATION_JSON));
        celdas.expect(requestTo("http://e01.prueba:8081/api/v1/productos/14/precios-por-estacion")).andRespond(withSuccess(
                "[{\"estacionId\":1,\"estacionCodigo\":\"E01\",\"estacionNombre\":\"Principal\",\"precio\":17.33,\"vigenteDesde\":null,"
                        + "\"origen\":\"ESTACION\"}]", MediaType.APPLICATION_JSON));
        // en E02 el mismo combustible tiene el código escrito «2»: es el mismo
        celdas.expect(requestTo("http://e02.prueba:8081/api/v1/productos?tipo=COMBUSTIBLE&soloActivos=false"))
                .andRespond(withSuccess("[{\"id\":3,\"codigo\":\"2\"}]", MediaType.APPLICATION_JSON));
        celdas.expect(requestTo("http://e02.prueba:8081/api/v1/productos/3/precios-por-estacion")).andRespond(withServerError());

        mvc.perform(get("/api/v1/productos/2/precios-por-estacion").header("Authorization", dueno)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].estacionId").value(e01)).andExpect(jsonPath("$[0].precio").value(17.33));
        mvc.perform(put("/api/v1/productos/2/precio").header("Authorization", dueno).contentType(MediaType.APPLICATION_JSON)
                .content("{\"precio\":18.00}")).andExpect(status().isConflict());
    }

    @Test
    void elIngresoRespondeTambienConLosCamposQueLaAppYaLee() throws Exception {
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"dueno\",\"password\":\"clave-del-dueno\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.tipo").value("Bearer"))
                .andExpect(jsonPath("$.expiraEnSegundos").value(28800))
                .andExpect(jsonPath("$.usuario.activo").value(true));
    }

    @Test
    void laPuertaEsSoloDelDueno() throws Exception {
        mvc.perform(get("/api/v1/monitoreo/resumen")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/monitoreo/resumen").header(CELDA, "E01").header(CLAVE, clave1)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/productos").header(CELDA, "E01").header(CLAVE, clave1)).andExpect(status().isForbidden());
    }
}
