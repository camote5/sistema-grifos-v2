package pe.edu.tecsup.grifo.reporte;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.facturacion.PseSimulado;
import pe.edu.tecsup.grifo.prueba.Escenario;
import pe.edu.tecsup.grifo.prueba.Playa;
import pe.edu.tecsup.grifo.prueba.VentaJson;

/**
 * Serie de ventas por día y estación (docs/v2/backend.md 4.7): una fila por día y estación con
 * ventas, sin las anuladas, con el día en hora de Lima, volúmenes por unidad y un rango acotado.
 * Las ventas se fabrican por la API y luego se llevan a días y estaciones fijos de marzo de 2026.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class SerieDeVentasTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private PseSimulado pse;

    private Escenario e;
    private String dueno;
    private String operador;
    private short otraEstacion;
    private String otraEstacionCodigo;

    @BeforeEach
    void ventasEnTresDiasYDosEstaciones() throws Exception {
        pse.reiniciar();
        e = Escenario.preparar(jdbc, passwordEncoder);
        operador = Escenario.entrar(mvc, "v.operador");
        dueno = Escenario.entrar(mvc, "v.dueno");
        mvc.perform(post("/api/v1/cajas").header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON).content("{\"montoInicial\":0}"));
        otraEstacionCodigo = "V-EST2";
        otraEstacion = jdbc.queryForObject("INSERT INTO estacion (codigo, nombre, direccion, codigo_sunat) "
                + "VALUES (?, 'Segunda sede', 'Av. Prueba 2', '9998') RETURNING id", Short.class, otraEstacionCodigo);
        // La caja de la otra sede, de otro operador: así su unicidad de caja abierta no choca.
        int cajaOtraSede = jdbc.queryForObject("INSERT INTO turno_caja (operador_id, turno_id, fecha, monto_inicial, "
                + "estado, estacion_id) SELECT ?, turno_id, fecha, 0, 'ABIERTO', ? FROM turno_caja "
                + "WHERE operador_id = ? RETURNING id", Integer.class, e.otroOperador, otraEstacion, e.operador);

        // Mismo día, 12:00 y 23:30 de Lima (esta última ya es el día siguiente en UTC): ambas son del 10.
        mover(vender(VentaJson.boleta().galones(e.manguera, "10").pago("EFECTIVO", "165.00")), "2026-03-10T12:00:00-05:00", null);
        mover(vender(VentaJson.boleta().galones(e.manguera, "2").pago("EFECTIVO", "33.00")), "2026-03-10T23:30:00-05:00", null);
        mover(vender(VentaJson.boleta().galones(e.manguera, "6").pago("EFECTIVO", "99.00")), "2026-03-10T09:00:00-05:00", cajaOtraSede);
        mover(vender(VentaJson.boleta().galones(e.manguera, "4").pago("EFECTIVO", "66.00")), "2026-03-12T08:00:00-05:00", null);
        // Anulada: no cuenta (el 11 no debe aparecer).
        long anulada = mover(vender(VentaJson.boleta().galones(e.manguera, "1").pago("EFECTIVO", "16.50")), "2026-03-11T10:00:00-05:00", null);
        jdbc.update("UPDATE venta SET estado = 'ANULADA', anulada_en = now(), anulada_por = ?, "
                + "motivo_anulacion = 'prueba' WHERE id = ?", e.admin, anulada);
        // Gas natural el 12: su volumen va en m³, no se suma a los galones.
        int gnv = jdbc.queryForObject("INSERT INTO producto (codigo, nombre, tipo, unidad) "
                + "VALUES ('V-GNV', 'GNV', 'COMBUSTIBLE', 'M3') RETURNING id", Integer.class);
        jdbc.update("INSERT INTO precio_producto (producto_id, precio, vigente_desde, registrado_por) "
                + "VALUES (?, 2.00, now() - interval '1 day', ?)", gnv, e.admin);
        int tanque = jdbc.queryForObject("INSERT INTO tanque (estacion_id, codigo, producto_id, capacidad_gal, "
                + "nivel_minimo_gal, nivel_critico_gal) VALUES (?, 'V-TQ-GNV', ?, 3000, 600, 200) RETURNING id",
                Integer.class, e.estacion, gnv);
        int manguera = Playa.manguera(jdbc, jdbc.queryForObject("SELECT surtidor_id FROM manguera WHERE id = ?",
                Integer.class, e.manguera), tanque);
        mover(vender(VentaJson.boleta().galones(manguera, "5").pago("EFECTIVO", "10.00")), "2026-03-12T15:00:00-05:00", null);
    }

    @Test
    void devuelveUnaFilaPorDiaYEstacionConVentasEnOrden() throws Exception {
        serie("2026-03-09", "2026-03-13")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].fecha").value("2026-03-10"))
                .andExpect(jsonPath("$[0].estacionCodigo").value(e.estacionCodigo))
                .andExpect(jsonPath("$[0].estacionId").value((int) e.estacion))
                .andExpect(jsonPath("$[0].ventas").value(2))
                .andExpect(jsonPath("$[0].total").value(198.00))
                .andExpect(jsonPath("$[0].volumenes.length()").value(1))
                .andExpect(jsonPath("$[0].volumenes[0].unidad").value("GAL"))
                .andExpect(jsonPath("$[0].volumenes[0].cantidad").value(12.000))
                .andExpect(jsonPath("$[1].fecha").value("2026-03-10"))
                .andExpect(jsonPath("$[1].estacionCodigo").value(otraEstacionCodigo))
                .andExpect(jsonPath("$[1].ventas").value(1))
                .andExpect(jsonPath("$[1].total").value(99.00))
                .andExpect(jsonPath("$[1].volumenes[0].cantidad").value(6.000))
                .andExpect(jsonPath("$[2].fecha").value("2026-03-12"))
                .andExpect(jsonPath("$[2].ventas").value(2))
                .andExpect(jsonPath("$[2].total").value(76.00))
                .andExpect(jsonPath("$[2].volumenes.length()").value(2))
                .andExpect(jsonPath("$[2].volumenes[0].unidad").value("GAL"))
                .andExpect(jsonPath("$[2].volumenes[0].cantidad").value(4.000))
                .andExpect(jsonPath("$[2].volumenes[1].unidad").value("M3"))
                .andExpect(jsonPath("$[2].volumenes[1].cantidad").value(5.000));
    }

    @Test
    void losDiasSinVentasYLasAnuladasNoVienen() throws Exception {
        serie("2026-03-09", "2026-03-13")
                .andExpect(jsonPath("$[?(@.fecha == '2026-03-11')]").isEmpty())
                .andExpect(jsonPath("$[?(@.fecha == '2026-03-09')]").isEmpty());
    }

    @Test
    void unaVentaDeLas2330DeLimaCaeEnSuDia() throws Exception {
        // Solo el 10: sus dos ventas de la sede, incluida la de las 23:30, no pasan al 11.
        serie("2026-03-10", "2026-03-10")
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].ventas").value(2))
                .andExpect(jsonPath("$[0].total").value(198.00));
        serie("2026-03-11", "2026-03-11").andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void estacionIdFiltra() throws Exception {
        mvc.perform(get("/api/v1/reportes/serie").param("desde", "2026-03-09").param("hasta", "2026-03-13")
                        .param("estacionId", String.valueOf(otraEstacion)).header("Authorization", "Bearer " + dueno))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].estacionCodigo").value(otraEstacionCodigo));
    }

    @Test
    void unRangoDe92DiasSePermiteYElDe93NoDevuelve422() throws Exception {
        serie("2026-01-01", "2026-04-02").andExpect(status().isOk());
        serie("2026-01-01", "2026-04-03").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("El rango no puede pasar de 92 días"));
    }

    @Test
    void desdeMayorQueHastaOFechasMalEscritasODeFaltaDevuelven422() throws Exception {
        serie("2026-03-13", "2026-03-09").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("«desde» no puede ser posterior a «hasta»"));
        serie("10-03-2026", "2026-03-13").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("«desde» debe tener el formato 2026-10-20"));
        serie("2026-03-09", "mañana").andExpect(status().isUnprocessableContent());
        mvc.perform(get("/api/v1/reportes/serie").param("hasta", "2026-03-13")
                        .header("Authorization", "Bearer " + dueno))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("«desde» es obligatorio"));
    }

    @Test
    void elDuenoLaLeeYElOperadorNo() throws Exception {
        serie("2026-03-09", "2026-03-13").andExpect(status().isOk());
        mvc.perform(get("/api/v1/reportes/serie").param("desde", "2026-03-09").param("hasta", "2026-03-13")
                        .header("Authorization", "Bearer " + operador))
                .andExpect(status().isForbidden());
    }

    @Test
    void unaEstacionInexistenteDaElMismoErrorQueLosDemasReportes() throws Exception {
        mvc.perform(get("/api/v1/reportes/semanal").param("estacionId", "9999").header("Authorization", "Bearer " + dueno))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/reportes/serie").param("desde", "2026-03-09").param("hasta", "2026-03-13")
                        .param("estacionId", "9999").header("Authorization", "Bearer " + dueno))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/reportes/serie/dias").param("desde", "2026-03-09").param("hasta", "2026-03-13")
                        .param("estacionId", "9999").header("Authorization", "Bearer " + dueno))
                .andExpect(status().isNotFound());
    }

    @Test
    void unaEstacionInactivaDaElMismoErrorQueLosDemasReportes() throws Exception {
        jdbc.update("UPDATE estacion SET activo = false WHERE id = ?", otraEstacion);
        mvc.perform(get("/api/v1/reportes/semanal").param("estacionId", String.valueOf(otraEstacion))
                        .header("Authorization", "Bearer " + dueno))
                .andExpect(status().isUnprocessableContent());
        mvc.perform(get("/api/v1/reportes/serie").param("desde", "2026-03-09").param("hasta", "2026-03-13")
                        .param("estacionId", String.valueOf(otraEstacion)).header("Authorization", "Bearer " + dueno))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    void fechasExtremasDan422ConMensajeYNuncaUn500() throws Exception {
        for (String[] rango : new String[][] {{"0001-01-01", "0001-01-10"}, {"2026-03-09", "9999-12-31"},
                {"+999999999-01-01", "+999999999-12-31"}, {"2026-03-09", "2200-01-01"}}) {
            serie(rango[0], rango[1]).andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.detail").isNotEmpty());
            mvc.perform(get("/api/v1/reportes/serie/dias").param("desde", rango[0]).param("hasta", rango[1])
                            .header("Authorization", "Bearer " + dueno))
                    .andExpect(status().isUnprocessableContent());
        }
    }

    @Test
    void losTotalesPorDiaSumanTodasLasEstacionesYSusUnidades() throws Exception {
        dias("2026-03-09", "2026-03-13", null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].fecha").value("2026-03-10"))
                .andExpect(jsonPath("$[0].ventas").value(3))
                .andExpect(jsonPath("$[0].total").value(297.00))
                .andExpect(jsonPath("$[0].volumenes.length()").value(1))
                .andExpect(jsonPath("$[0].volumenes[0].unidad").value("GAL"))
                .andExpect(jsonPath("$[0].volumenes[0].cantidad").value(18.000))
                .andExpect(jsonPath("$[1].fecha").value("2026-03-12"))
                .andExpect(jsonPath("$[1].ventas").value(2))
                .andExpect(jsonPath("$[1].total").value(76.00))
                .andExpect(jsonPath("$[1].volumenes[1].unidad").value("M3"))
                .andExpect(jsonPath("$[1].volumenes[1].cantidad").value(5.000));
    }

    @Test
    void losTotalesPorDiaRespetanLaEstacionYNoCuentanAnuladas() throws Exception {
        dias("2026-03-09", "2026-03-13", otraEstacion)
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].total").value(99.00))
                .andExpect(jsonPath("$[0].ventas").value(1));
        dias("2026-03-11", "2026-03-11", null).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void losTotalesPorDiaPidenRangoValidoYSoloLoLeeElDueno() throws Exception {
        mvc.perform(get("/api/v1/reportes/serie/dias").param("desde", "2026-01-01").param("hasta", "2026-04-03")
                        .header("Authorization", "Bearer " + dueno))
                .andExpect(status().isUnprocessableContent());
        mvc.perform(get("/api/v1/reportes/serie/dias").param("desde", "2026-03-09").param("hasta", "2026-03-13")
                        .header("Authorization", "Bearer " + operador))
                .andExpect(status().isForbidden());
    }

    @Test
    void laComparacionTraeElVolumenAnteriorPorUnidadYSuVariacion() throws Exception {
        mover(vender(VentaJson.boleta().galones(e.manguera, "11").pago("EFECTIVO", "181.50")), "2026-04-05T10:00:00-05:00", null);
        mvc.perform(get("/api/v1/reportes/mensual").param("mes", "2026-04").param("estacionId", String.valueOf(e.estacion))
                        .header("Authorization", "Bearer " + dueno))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.comparacion.volumenesAnterior.length()").value(2))
                .andExpect(jsonPath("$.comparacion.volumenesAnterior[0].unidad").value("GAL"))
                .andExpect(jsonPath("$.comparacion.volumenesAnterior[0].cantidad").value(16.000))
                .andExpect(jsonPath("$.comparacion.volumenesAnterior[1].unidad").value("M3"))
                .andExpect(jsonPath("$.comparacion.volumenesAnterior[1].cantidad").value(5.000))
                .andExpect(jsonPath("$.comparacion.variacionPorUnidad.length()").value(1))
                .andExpect(jsonPath("$.comparacion.variacionPorUnidad[0].unidad").value("GAL"))
                .andExpect(jsonPath("$.comparacion.variacionPorUnidad[0].variacion").value(-31.3))
                .andExpect(jsonPath("$.comparacion.galonesAnterior").value(21.000));
    }

    private ResultActions dias(String desde, String hasta, Short estacion) throws Exception {
        var peticion = get("/api/v1/reportes/serie/dias").param("desde", desde).param("hasta", hasta)
                .header("Authorization", "Bearer " + dueno);
        if (estacion != null) {
            peticion.param("estacionId", String.valueOf(estacion));
        }
        return mvc.perform(peticion);
    }

    private ResultActions serie(String desde, String hasta) throws Exception {
        return mvc.perform(get("/api/v1/reportes/serie").param("desde", desde).param("hasta", hasta)
                .header("Authorization", "Bearer " + dueno));
    }

    private String vender(VentaJson venta) throws Exception {
        return mvc.perform(post("/api/v1/ventas").header("Authorization", "Bearer " + operador)
                        .contentType(MediaType.APPLICATION_JSON).content(venta.json()))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
    }

    /** Lleva la venta a un momento fijo y, si se pide, a la caja de otra sede. Devuelve su id. */
    private long mover(String respuesta, String momento, Integer caja) {
        long id = ((Number) JsonPath.read(respuesta, "$.id")).longValue();
        jdbc.update("UPDATE venta SET fecha_hora = ?::timestamptz WHERE id = ?", momento, id);
        if (caja != null) {
            jdbc.update("UPDATE venta SET turno_caja_id = ? WHERE id = ?", caja, id);
        }
        return id;
    }

}
