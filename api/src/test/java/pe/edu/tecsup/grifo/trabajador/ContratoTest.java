package pe.edu.tecsup.grifo.trabajador;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import org.hamcrest.Matchers;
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
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.prueba.Escenario;

/**
 * Contratos del personal y su historial laboral (docs/v2/backend.md 4.24). Criterios:
 * 1. El administrador registra contratos sucesivos que no se cruzan; la planilla se deduce del tipo.
 * 2. Cada tipo exige o prohíbe la fecha de fin; un plazo fijo dura hasta 5 años.
 * 3. La fecha de ingreso es el inicio del primer contrato. 4. Un contrato se puede terminar antes.
 * 5. El historial laboral cuenta días programados, trabajados y faltados desde el ingreso, sin el límite de 93 días.
 * 6. El dueño ve los contratos pero no la asistencia; el operador no ve nada.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ContratoTest {

    // Se calcula en cada prueba (no al cargar la clase): una corrida que cruza la medianoche no falla.
    private LocalDate HOY;

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;

    private Escenario e;
    private int rosa;
    private String admin;
    private String dueno;

    @BeforeEach
    void preparar() throws Exception {
        HOY = LocalDate.now(Fechas.ZONA);
        e = Escenario.preparar(jdbc, passwordEncoder);
        rosa = jdbc.queryForObject("SELECT trabajador_id FROM usuario WHERE id = ?", Integer.class, e.operador);
        admin = token("v.admin");
        dueno = Escenario.entrar(mvc, "v.dueno");
    }

    // ---------- 1 y 2: registrar ----------

    @Test
    void registraUnPlazoFijoEnPlanillaConSuDuracion() throws Exception {
        // Desde un día 1: «más 6 meses» nunca se recorta a fin de febrero.
        LocalDate inicio = HOY.withDayOfMonth(1).minusMonths(1);
        LocalDate fin = inicio.plusMonths(6).minusDays(1);
        registrar(rosa, "PLAZO_FIJO", inicio, fin).andExpect(status().isCreated())
                .andExpect(jsonPath("$.tipo").value("PLAZO_FIJO"))
                .andExpect(jsonPath("$.planilla").value("PLANILLA"))
                .andExpect(jsonPath("$.cargo").value("Operador de playa"))
                .andExpect(jsonPath("$.fechaInicio").value(inicio.toString()))
                .andExpect(jsonPath("$.fechaFin").value(fin.toString()))
                .andExpect(jsonPath("$.finEfectivo").value(fin.toString()))
                .andExpect(jsonPath("$.duracionMeses").value(6))
                .andExpect(jsonPath("$.estado").value("VIGENTE"))
                .andExpect(jsonPath("$.venceEnDias").value((int) ChronoUnit.DAYS.between(HOY, fin)))
                .andExpect(jsonPath("$.vencePronto").value(false))
                .andExpect(jsonPath("$.registradoPor").value("v.admin"));
    }

    @Test
    void laPlanillaSaleDelTipo() throws Exception {
        registrar(rosa, "LOCACION_SERVICIOS", HOY.minusDays(60), HOY.minusDays(31)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.planilla").value("RECIBO_HONORARIOS"))
                .andExpect(jsonPath("$.estado").value("VENCIDO"));
        registrar(rosa, "PRACTICAS", HOY.minusDays(30), HOY.plusDays(60)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.planilla").value("CONVENIO_FORMATIVO"));
        registrar(rosa, "TIEMPO_PARCIAL", HOY.plusDays(61), null).andExpect(status().isCreated())
                .andExpect(jsonPath("$.planilla").value("PLANILLA"))
                .andExpect(jsonPath("$.estado").value("FUTURO"))
                .andExpect(jsonPath("$.duracionMeses").doesNotExist())
                .andExpect(jsonPath("$.venceEnDias").doesNotExist());
    }

    @Test
    void unContratoDeMenosDeUnMesDiceSusDias() throws Exception {
        registrar(rosa, "LOCACION_SERVICIOS", HOY, HOY.plusDays(14)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.duracionMeses").value(0))
                .andExpect(jsonPath("$.duracionDias").value(15));
    }

    @Test
    void cadaTipoExigeOProhibeLaFechaDeFin() throws Exception {
        registrar(rosa, "INDETERMINADO", HOY, HOY.plusMonths(3)).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Un contrato de plazo indeterminado no lleva fecha de fin"));
        for (String tipo : new String[] {"PLAZO_FIJO", "LOCACION_SERVICIOS", "PRACTICAS"}) {
            registrar(rosa, tipo, HOY, null).andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.detail").value("Indica la fecha de fin del contrato"));
        }
        registrar(rosa, "PLAZO_FIJO", HOY, HOY.minusDays(1)).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("La fecha de fin no puede ser anterior a la de inicio"));
        registrar(rosa, "PLAZO_FIJO", HOY, HOY.plusYears(5)).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Un contrato de plazo fijo dura hasta 5 años"));
        registrar(rosa, "PLAZO_FIJO", HOY, HOY.plusYears(5).minusDays(1)).andExpect(status().isCreated());
    }

    @Test
    void unTipoDesconocidoOUnCargoVacioNoSeAceptan() throws Exception {
        registrar(rosa, "VERBAL", HOY, null).andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/trabajadores/" + rosa + "/contratos").header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tipo\":\"INDETERMINADO\",\"cargo\":\" \",\"fechaInicio\":\"" + HOY + "\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void dosContratosNoSeCruzanPeroUnaRenovacionContiguaSi() throws Exception {
        LocalDate inicio = HOY.minusMonths(3);
        registrar(rosa, "PLAZO_FIJO", inicio, inicio.plusMonths(3).minusDays(1)).andExpect(status().isCreated());
        registrar(rosa, "PLAZO_FIJO", inicio.plusMonths(2), inicio.plusMonths(5)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(Matchers.startsWith("Se cruza con el contrato del ")));
        registrar(rosa, "INDETERMINADO", inicio.plusMonths(3), null).andExpect(status().isCreated());
        registrar(rosa, "PLAZO_FIJO", HOY.plusYears(1), HOY.plusYears(2)).andExpect(status().isConflict());
        mvc.perform(get("/api/v1/trabajadores/" + rosa + "/contratos").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].tipo").value("INDETERMINADO"))
                .andExpect(jsonPath("$[1].tipo").value("PLAZO_FIJO"));
    }

    @Test
    void unContratoQueVenceEnMenosDe30DiasSeAvisa() throws Exception {
        registrar(rosa, "PLAZO_FIJO", HOY.minusMonths(5), HOY.plusDays(10)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.vencePronto").value(true))
                .andExpect(jsonPath("$.venceEnDias").value(10));
    }

    // ---------- 3: fecha de ingreso ----------

    @Test
    void laFechaDeIngresoEsElInicioDelPrimerContrato() throws Exception {
        LocalDate primero = HOY.minusYears(1);
        registrar(rosa, "PLAZO_FIJO", primero.plusMonths(6), HOY.plusMonths(6)).andExpect(status().isCreated());
        registrar(rosa, "PRACTICAS", primero, primero.plusMonths(6).minusDays(1)).andExpect(status().isCreated());
        mvc.perform(get("/api/v1/trabajadores/" + rosa).header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.fechaIngreso").value(primero.toString()))
                .andExpect(jsonPath("$.contratoVigente.tipo").value("PLAZO_FIJO"));
        mvc.perform(get("/api/v1/trabajadores").header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$[?(@.id == " + rosa + ")].contratoVigente.planilla").value(Matchers.contains("PLANILLA")));
    }

    @Test
    void laFechaDeIngresoNuncaSeAtrasaNiQuedaEnElFuturo() throws Exception {
        LocalDate antigua = HOY.minusYears(3);
        jdbc.update("UPDATE trabajador SET fecha_ingreso = ? WHERE id = ?", antigua, rosa);
        registrar(rosa, "PLAZO_FIJO", HOY.minusMonths(1), HOY.plusMonths(5)).andExpect(status().isCreated());
        registrar(rosa, "INDETERMINADO", HOY.plusMonths(5).plusDays(1), null).andExpect(status().isCreated());
        mvc.perform(get("/api/v1/trabajadores/" + rosa).header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.fechaIngreso").value(antigua.toString()));
    }

    @Test
    void siUnContratoEmpiezaAntesQueSuIngresoElIngresoSeAdelantaYQuedaEnElHistorial() throws Exception {
        registrar(rosa, "PLAZO_FIJO", HOY.minusYears(2), HOY.minusYears(1)).andExpect(status().isCreated());
        mvc.perform(get("/api/v1/trabajadores/" + rosa).header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.fechaIngreso").value(HOY.minusYears(2).toString()));
        Integer cambios = jdbc.queryForObject("SELECT count(*) FROM historial_configuracion WHERE entidad = 'CONTRATO' "
                + "AND descripcion LIKE 'Fecha de ingreso%'", Integer.class);
        org.assertj.core.api.Assertions.assertThat(cambios).isEqualTo(1);
    }

    // ---------- anular un contrato mal registrado ----------

    @Test
    void unContratoMalRegistradoSeAnulaYDejaDeContar() throws Exception {
        int malo = idDe(registrar(rosa, "INDETERMINADO", HOY.minusDays(3), null));
        anular(malo, "Era de plazo fijo").andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("ANULADO"))
                .andExpect(jsonPath("$.motivoAnulacion").value("Era de plazo fijo"));
        registrar(rosa, "PLAZO_FIJO", HOY.minusDays(3), HOY.plusMonths(6)).andExpect(status().isCreated());
        mvc.perform(get("/api/v1/trabajadores/" + rosa).header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.contratoVigente.tipo").value("PLAZO_FIJO"));
        mvc.perform(get("/api/v1/personal/" + rosa + "/historial-laboral").header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.porContrato.length()").value(1));
        anular(malo, "Otra vez").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("El contrato ya está anulado"));
        terminar(malo, HOY, "No").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("El contrato está anulado"));
        anular(malo, " ").andExpect(status().isBadRequest());
    }

    // ---------- tope de 5 años de los plazos fijos seguidos ----------

    @Test
    void losPlazosFijosSeguidosNoPasanDe5Anos() throws Exception {
        LocalDate inicio = HOY.minusYears(4).withDayOfMonth(1);
        registrar(rosa, "PLAZO_FIJO", inicio, inicio.plusYears(2).minusDays(1)).andExpect(status().isCreated());
        registrar(rosa, "PLAZO_FIJO", inicio.plusYears(2), inicio.plusYears(4).minusDays(1)).andExpect(status().isCreated());
        registrar(rosa, "PLAZO_FIJO", inicio.plusYears(4), inicio.plusYears(5).plusDays(10))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Los contratos de plazo fijo seguidos sumarían más de 5 años: pasado "
                        + "ese tope el contrato es de plazo indeterminado (art. 74 del D. Leg. 728)"));
        registrar(rosa, "PLAZO_FIJO", inicio.plusYears(4), inicio.plusYears(5).minusDays(1)).andExpect(status().isCreated());
    }

    // ---------- 4: terminar antes ----------

    @Test
    void unContratoSeTerminaAntesConSuMotivo() throws Exception {
        int id = idDe(registrar(rosa, "PLAZO_FIJO", HOY.minusMonths(2), HOY.plusMonths(4)));
        terminar(id, HOY.minusDays(1), "Renuncia voluntaria").andExpect(status().isOk())
                .andExpect(jsonPath("$.termino").value(HOY.minusDays(1).toString()))
                .andExpect(jsonPath("$.motivoTermino").value("Renuncia voluntaria"))
                .andExpect(jsonPath("$.finEfectivo").value(HOY.minusDays(1).toString()))
                .andExpect(jsonPath("$.estado").value("TERMINADO"));
        terminar(id, HOY, "Otra vez").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("El contrato ya se terminó"));
        Integer historial = jdbc.queryForObject("SELECT count(*) FROM historial_configuracion WHERE entidad = 'CONTRATO' "
                + "AND entidad_id = ? AND descripcion NOT LIKE 'Fecha de ingreso%'", Integer.class, id);
        org.assertj.core.api.Assertions.assertThat(historial).isEqualTo(2);
    }

    @Test
    void elTerminoDebeCaerDentroDelContrato() throws Exception {
        int id = idDe(registrar(rosa, "PLAZO_FIJO", HOY.minusMonths(2), HOY.plusMonths(4)));
        terminar(id, HOY.minusMonths(3), "Error").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("El término debe caer dentro del contrato"));
        terminar(id, HOY.plusMonths(5), "Error").andExpect(status().isUnprocessableContent());
        terminar(id, HOY, " ").andExpect(status().isBadRequest());
    }

    // ---------- 5: historial laboral ----------

    @Test
    void elHistorialLaboralCuentaDesdeElIngresoYPorContrato() throws Exception {
        LocalDate a = HOY.minusMonths(8).withDayOfMonth(1);
        LocalDate b = a.plusMonths(4);
        registrar(rosa, "PLAZO_FIJO", a, b.minusDays(1)).andExpect(status().isCreated());
        registrar(rosa, "INDETERMINADO", b, null).andExpect(status().isCreated());
        // en el primer contrato: dos días programados, uno trabajado (con tardanza); en el segundo, uno y trabajado
        programar(rosa, a.plusDays(4));
        programar(rosa, a.plusDays(60));
        programar(rosa, b.plusDays(30));
        jornada(rosa, a.plusDays(4), 25);
        jornada(rosa, b.plusDays(30), 0);

        mvc.perform(get("/api/v1/personal/" + rosa + "/historial-laboral").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fechaIngreso").value(a.toString()))
                .andExpect(jsonPath("$.desde").value(a.toString()))
                .andExpect(jsonPath("$.hasta").value(HOY.toString()))
                .andExpect(jsonPath("$.diasComoEmpleado").value((int) ChronoUnit.DAYS.between(a, HOY) + 1))
                .andExpect(jsonPath("$.contratoVigente.tipo").value("INDETERMINADO"))
                .andExpect(jsonPath("$.total.diasProgramados").value(3))
                .andExpect(jsonPath("$.total.diasTrabajados").value(2))
                .andExpect(jsonPath("$.total.diasFaltados").value(1))
                .andExpect(jsonPath("$.total.tardanzas").value(1))
                .andExpect(jsonPath("$.porContrato.length()").value(2))
                .andExpect(jsonPath("$.porContrato[0].contrato.tipo").value("INDETERMINADO"))
                .andExpect(jsonPath("$.porContrato[0].resumen.diasProgramados").value(1))
                .andExpect(jsonPath("$.porContrato[0].resumen.diasFaltados").value(0))
                .andExpect(jsonPath("$.porContrato[1].contrato.tipo").value("PLAZO_FIJO"))
                .andExpect(jsonPath("$.porContrato[1].resumen.diasProgramados").value(2))
                .andExpect(jsonPath("$.porContrato[1].resumen.diasTrabajados").value(1))
                .andExpect(jsonPath("$.porContrato[1].resumen.diasFaltados").value(1))
                .andExpect(jsonPath("$.porContrato[1].resumen.minutosTardanza").value(25));
    }

    @Test
    void losHuecosEntreContratosNoCuentanComoDiasDeEmpleado() throws Exception {
        LocalDate a = HOY.withDayOfMonth(1).minusMonths(10);
        LocalDate finA = a.plusMonths(3).minusDays(1);
        LocalDate b = a.plusMonths(6);   // tres meses sin contrato entre los dos
        registrar(rosa, "PLAZO_FIJO", a, finA).andExpect(status().isCreated());
        registrar(rosa, "INDETERMINADO", b, null).andExpect(status().isCreated());
        programar(rosa, a.plusDays(4));
        programar(rosa, a.plusMonths(4));   // en el hueco: no es de ningún contrato
        programar(rosa, b.plusDays(1));
        jornada(rosa, a.plusDays(4), 0);
        int conContrato = (int) ChronoUnit.DAYS.between(a, finA) + 1 + (int) ChronoUnit.DAYS.between(b, HOY) + 1;
        mvc.perform(get("/api/v1/personal/" + rosa + "/historial-laboral").header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.diasComoEmpleado").value(conContrato))
                .andExpect(jsonPath("$.total.diasProgramados").value(2))
                .andExpect(jsonPath("$.total.diasFaltados").value(1))
                .andExpect(jsonPath("$.huecos.length()").value(1))
                .andExpect(jsonPath("$.huecos[0].desde").value(finA.plusDays(1).toString()))
                .andExpect(jsonPath("$.huecos[0].hasta").value(b.minusDays(1).toString()))
                .andExpect(jsonPath("$.huecos[0].dias").value((int) ChronoUnit.DAYS.between(finA, b) - 1));
    }

    @Test
    void conUnContratoVencidoYOtroFuturoElHistorialNoCuentaHastaHoy() throws Exception {
        LocalDate inicio = HOY.minusMonths(6);
        registrar(rosa, "PLAZO_FIJO", inicio, HOY.minusMonths(1)).andExpect(status().isCreated());
        registrar(rosa, "INDETERMINADO", HOY.plusMonths(1), null).andExpect(status().isCreated());
        mvc.perform(get("/api/v1/personal/" + rosa + "/historial-laboral").header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.hasta").value(HOY.minusMonths(1).toString()))
                .andExpect(jsonPath("$.contratoVigente").doesNotExist())
                .andExpect(jsonPath("$.diasComoEmpleado").value((int) ChronoUnit.DAYS.between(inicio, HOY.minusMonths(1)) + 1));
    }

    @Test
    void conUnContratoQueYaTerminoElHistorialLlegaHastaSuFin() throws Exception {
        LocalDate inicio = HOY.minusMonths(6);
        registrar(rosa, "PLAZO_FIJO", inicio, HOY.minusMonths(1)).andExpect(status().isCreated());
        mvc.perform(get("/api/v1/personal/" + rosa + "/historial-laboral").header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.hasta").value(HOY.minusMonths(1).toString()))
                .andExpect(jsonPath("$.contratoVigente").doesNotExist())
                .andExpect(jsonPath("$.diasComoEmpleado").value((int) ChronoUnit.DAYS.between(inicio, HOY.minusMonths(1)) + 1));
    }

    @Test
    void sinContratosElHistorialVaDesdeSuFechaDeIngreso() throws Exception {
        jdbc.update("UPDATE trabajador SET fecha_ingreso = ? WHERE id = ?", HOY.minusDays(9), rosa);
        mvc.perform(get("/api/v1/personal/" + rosa + "/historial-laboral").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.desde").value(HOY.minusDays(9).toString()))
                .andExpect(jsonPath("$.diasComoEmpleado").value(10))
                .andExpect(jsonPath("$.porContrato.length()").value(0))
                .andExpect(jsonPath("$.contratoVigente").doesNotExist());
        mvc.perform(get("/api/v1/personal/999999/historial-laboral").header("Authorization", "Bearer " + admin))
                .andExpect(status().isNotFound());
    }

    // ---------- 6: permisos ----------

    @Test
    void elDuenoVeLosContratosPeroNoLaAsistenciaYElOperadorNada() throws Exception {
        registrar(rosa, "INDETERMINADO", HOY, null).andExpect(status().isCreated());
        mvc.perform(get("/api/v1/trabajadores/" + rosa + "/contratos").header("Authorization", "Bearer " + dueno))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/trabajadores/" + rosa + "/contratos").header("Authorization", "Bearer " + dueno)
                        .contentType(MediaType.APPLICATION_JSON).content(cuerpo("INDETERMINADO", HOY.plusYears(3), null)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/personal/" + rosa + "/historial-laboral").header("Authorization", "Bearer " + dueno))
                .andExpect(status().isForbidden());
        String operador = Escenario.entrar(mvc, "v.operador");
        mvc.perform(get("/api/v1/trabajadores/" + rosa + "/contratos").header("Authorization", "Bearer " + operador))
                .andExpect(status().isForbidden());
    }

    // ---------- ayudas ----------

    private String token(String usuario) throws Exception {
        return JsonPath.read(mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + usuario + "\",\"password\":\"" + Escenario.CLAVE + "\"}"))
                .andReturn().getResponse().getContentAsString(), "$.token");
    }

    private static String cuerpo(String tipo, LocalDate inicio, LocalDate fin) {
        return "{\"tipo\":\"" + tipo + "\",\"cargo\":\"Operador de playa\",\"fechaInicio\":\"" + inicio + "\""
                + (fin == null ? "" : ",\"fechaFin\":\"" + fin + "\"") + ",\"observacion\":\"Contrato de prueba\"}";
    }

    private ResultActions registrar(int trabajador, String tipo, LocalDate inicio, LocalDate fin) throws Exception {
        return mvc.perform(post("/api/v1/trabajadores/" + trabajador + "/contratos").header("Authorization", "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo(tipo, inicio, fin)));
    }

    private ResultActions terminar(int contrato, LocalDate fecha, String motivo) throws Exception {
        return mvc.perform(post("/api/v1/trabajadores/" + rosa + "/contratos/" + contrato + "/termino")
                .header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                .content("{\"fecha\":\"" + fecha + "\",\"motivo\":\"" + motivo + "\"}"));
    }

    private ResultActions anular(int contrato, String motivo) throws Exception {
        return mvc.perform(post("/api/v1/trabajadores/" + rosa + "/contratos/" + contrato + "/anulacion")
                .header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                .content("{\"motivo\":\"" + motivo + "\"}"));
    }

    private static int idDe(ResultActions resultado) throws Exception {
        return JsonPath.read(resultado.andReturn().getResponse().getContentAsString(), "$.id");
    }

    private void programar(int trabajador, LocalDate fecha) {
        jdbc.update("INSERT INTO programacion_turno (trabajador_id, fecha, turno_id, registrado_por) VALUES (?, ?, 1, ?)",
                trabajador, fecha, e.admin);
    }

    private void jornada(int trabajador, LocalDate fecha, int tarde) {
        OffsetDateTime inicio = fecha.atTime(6, 0).atZone(Fechas.ZONA).toOffsetDateTime();
        jdbc.update("""
                INSERT INTO asistencia (trabajador_id, fecha, turno_id, hora_entrada, hora_salida, programada,
                    programado_inicio, programado_fin, estado, cierre, minutos_trabajados, minutos_extra,
                    minutos_falta, minutos_tardanza)
                VALUES (?, ?, 1, ?, ?, true, ?, ?, 'CERRADA', 'TRABAJADOR', ?, 0, ?, ?)""", trabajador, fecha,
                inicio.plusMinutes(tarde), inicio.plusHours(8), inicio, inicio.plusHours(8), 480 - tarde,
                tarde > 15 ? tarde : 0, tarde > 15 ? tarde : 0);
    }
}
