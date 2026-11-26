package com.tecsup.grifo.movil.ui.ventas

import androidx.lifecycle.SavedStateHandle
import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.datos.MonitoreoRepository
import com.tecsup.grifo.movil.datos.PeriodoDeVentas
import com.tecsup.grifo.movil.datos.ReportesRepository
import com.tecsup.grifo.movil.datos.ResumenCompartido
import com.tecsup.grifo.movil.datos.Sesion
import com.tecsup.grifo.movil.datos.remoto.dto.VolumenDto
import com.tecsup.grifo.movil.prueba.AlmacenEnMemoria
import com.tecsup.grifo.movil.prueba.EstacionesApiFalsa
import com.tecsup.grifo.movil.prueba.MonitoreoApiFalsa
import com.tecsup.grifo.movil.prueba.ReglaDispatcherPrincipal
import com.tecsup.grifo.movil.prueba.ReportesApiFalsa
import com.tecsup.grifo.movil.prueba.estacionConVentas
import com.tecsup.grifo.movil.prueba.puntoDeSerie
import com.tecsup.grifo.movil.prueba.reporteDePrueba
import com.tecsup.grifo.movil.prueba.resumenConDosSedes
import java.io.IOException
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Estadísticas de ventas por período: totales y comparación de la API, serie por día y sede, estados sin ventas,
 * el último pedido gana al cambiar rápido, semanas que cruzan de mes o de año y datos anteriores sin conexión.
 */
class EstadisticasViewModelTest {

    @get:Rule
    val principal = ReglaDispatcherPrincipal()

    private var hoy = LocalDate.of(2026, 11, 26) // jueves, semana 48
    private var ahora = Instant.parse("2026-11-26T20:00:00Z")
    private val monitoreo = MonitoreoApiFalsa().apply { resumen = { resumenConDosSedes() } }
    private val reportes = ReportesApiFalsa()
    private val almacen = AlmacenEnMemoria(Sesion("t", "maria", "DUENO", Long.MAX_VALUE))
    private val guardado = SavedStateHandle()
    private val compartido by lazy { ResumenCompartido(MonitoreoRepository(monitoreo, EstacionesApiFalsa(), almacen)) }
    private val viewModel by lazy { crear(guardado) }

    private fun crear(guardado: SavedStateHandle) =
        VentasViewModel(compartido, ReportesRepository(reportes, almacen), guardado, { hoy }, { ahora })

    private fun estado() = viewModel.estado.value

    private val semanaActual = listOf(
        puntoDeSerie("2026-11-23", 1, "E01", 10, "100.00"), puntoDeSerie("2026-11-23", 2, "E02", 5, "50.00"),
        puntoDeSerie("2026-11-25", 1, "E01", 20, "300.00"), puntoDeSerie("2026-11-25", 2, "E02", 8, "120.00"),
        puntoDeSerie("2026-11-26", 1, "E01", 4, "40.00"),
    )

    // ---- Estado inicial y totales ----

    @Test
    fun alEntrarMuestraHoyEnVivoYPideElReporteDiario() {
        assertEquals(PeriodoDeVentas.Dia(hoy), estado().periodo)
        assertTrue(estado().enVivo)
        assertEquals(TipoDePeriodo.HOY, estado().tipo)
        assertEquals(com.tecsup.grifo.movil.datos.RotuloDePeriodo.Hoy, estado().rotulo)
        assertTrue("diario|2026-11-26|null" in reportes.consultas)
        assertEquals(BigDecimal("13000.00"), estado().indicadores!!.total)
    }

    @Test
    fun laSemanaPideSuReporteYSuSerieConElRangoDeLaApi() {
        reportes.serie = { _, _, _ -> semanaActual }
        viewModel.elegirTipo(TipoDePeriodo.SEMANA)
        assertEquals(PeriodoDeVentas.Semana(2026, 48), estado().periodo)
        assertFalse(estado().enVivo)
        assertTrue("semanal|2026-W48|null" in reportes.consultas)
        assertTrue("serie|2026-11-23|2026-11-29|null" in reportes.consultas)
        assertEquals(com.tecsup.grifo.movil.datos.RotuloDePeriodo.DeSemana(LocalDate.of(2026, 11, 23), LocalDate.of(2026, 11, 29)), estado().rotuloDeDatos)
    }

    @Test
    fun losTotalesVienenDeLaApiConSuComparacionYSuTicket() {
        reportes.reporte = { t, c, e -> reporteDePrueba(t, c, e, cantidad = 120, total = "5320.50", variacion = "6.2", anuladas = 2, ticket = "44.34") }
        viewModel.elegirTipo(TipoDePeriodo.SEMANA)
        val totales = estado().totales!!
        assertEquals(BigDecimal("5320.50"), totales.total)
        assertNull(totales.variacion)
        assertEquals(BigDecimal("248.00"), totales.anteriorCompleto)
        assertEquals(listOf(VolumenDto("GAL", BigDecimal("15.000"))), totales.volumenesAnteriorCompleto)
        assertEquals(120L, totales.comprobantes)
        assertEquals(2L, totales.anuladas)
        assertEquals(BigDecimal("44.34"), totales.ticketPromedio)
        assertTrue(totales.variacionesPorUnidad.isEmpty())
    }

    @Test
    fun enUnPeriodoTerminadoSiHayFlechaConLaVariacionDeLaApi() {
        reportes.reporte = { t, c, e -> reporteDePrueba(t, c, e, variacion = "6.2", variacionGalones = "3.1") }
        viewModel.elegirTipo(TipoDePeriodo.SEMANA)
        viewModel.anterior()
        val totales = estado().totales!!
        assertEquals(BigDecimal("6.2"), totales.variacion)
        assertEquals(listOf("GAL" to BigDecimal("3.1")), totales.variacionesPorUnidad.map { it.unidad to it.variacion })
        assertNull(totales.anteriorCompleto)
    }

    @Test
    fun enCursoSinVentasEnElAnteriorNoHayTotalAnteriorQueMostrar() {
        reportes.reporte = { t, c, e -> reporteDePrueba(t, c, e, variacion = null).let { r -> r.copy(comparacion = r.comparacion.copy(ventasAnterior = 0, totalAnterior = BigDecimal.ZERO)) } }
        viewModel.elegirTipo(TipoDePeriodo.SEMANA)
        assertNull(estado().totales!!.anteriorCompleto)
        assertNull(estado().totales!!.variacion)
    }

    @Test
    fun elUltimoPuntoDeUnPeriodoEnCursoSeMarcaYElDeUnoTerminadoNo() {
        reportes.serie = { _, _, _ -> semanaActual }
        viewModel.elegirTipo(TipoDePeriodo.SEMANA)
        assertTrue(estado().lineas!!.ultimoEnCurso)
        reportes.serie = { _, _, _ -> listOf(puntoDeSerie("2026-11-17", 1, "E01", 1, "10.00")) }
        viewModel.anterior()
        assertFalse(estado().lineas!!.ultimoEnCurso)
    }

    @Test
    fun colorYTrazoDeCadaSedeSonEstablesYNoSeRepitenJuntos() {
        reportes.serie = { _, _, _ -> (1..6).map { puntoDeSerie("2026-11-24", it, "E0$it", 1, "10.00") } }
        viewModel.elegirTipo(TipoDePeriodo.SEMANA)
        val series = estado().lineas!!.series
        assertEquals(6, series.map { it.color to it.punteado }.distinct().size)
    }

    @Test
    fun unRefrescoEnSegundoPlanoNoMuestraLaBarraDeOtroPeriodo() {
        viewModel.elegirTipo(TipoDePeriodo.SEMANA)
        val compuerta = CompletableDeferred<Unit>()
        reportes.compuertas["semanal|2026-W48|null"] = compuerta
        ahora = ahora.plusSeconds(61)
        viewModel.refrescar()
        assertTrue(estado().cargandoPeriodo)
        assertFalse(estado().cargandoOtroPeriodo)
        compuerta.complete(Unit)
    }

    @Test
    fun alCambiarDePeriodoSiSeMuestraLaBarraConLasCifrasAnteriores() {
        viewModel.elegirTipo(TipoDePeriodo.SEMANA)
        reportes.compuertas["semanal|2026-W47|null"] = CompletableDeferred()
        viewModel.anterior()
        assertTrue(estado().cargandoOtroPeriodo)
        assertNotNull(estado().totales)
    }

    @Test
    fun lasCifrasLlevanElNombreDeLaSedeElegida() {
        viewModel.elegirSede(2)
        assertEquals("Sede E02", estado().nombreDeSedeElegida)
        viewModel.elegirSede(null)
        assertNull(estado().nombreDeSedeElegida)
    }

    @Test
    fun conGalonesYMetrosCubicosEnCursoSeMuestraElAnteriorCompletoDeCadaUnidad() {
        reportes.reporte = { t, c, e ->
            reporteDePrueba(t, c, e, volumenes = listOf(VolumenDto("GAL", BigDecimal("16.000")), VolumenDto("M3", BigDecimal("5.000"))),
                volumenesAnterior = listOf(VolumenDto("GAL", BigDecimal("15.000")), VolumenDto("M3", BigDecimal("4.000"))))
        }
        viewModel.elegirTipo(TipoDePeriodo.MES)
        val totales = estado().totales!!
        assertEquals(2, totales.volumenes.size)
        assertEquals(listOf(VolumenDto("GAL", BigDecimal("15.000")), VolumenDto("M3", BigDecimal("4.000"))), totales.volumenesAnteriorCompleto)
        assertTrue(totales.variacionesPorUnidad.isEmpty())
    }

    @Test
    fun conGalonesYMetrosCubicosTerminadoCadaUnidadTieneSuPropiaVariacion() {
        reportes.reporte = { t, c, e ->
            reporteDePrueba(t, c, e, volumenes = listOf(VolumenDto("GAL", BigDecimal("16.000")), VolumenDto("M3", BigDecimal("5.000"))),
                variacionPorUnidad = listOf(com.tecsup.grifo.movil.datos.remoto.dto.VariacionDeVolumenDto("GAL", BigDecimal("3.1")),
                    com.tecsup.grifo.movil.datos.remoto.dto.VariacionDeVolumenDto("M3", BigDecimal("-2.0"))))
        }
        viewModel.elegirTipo(TipoDePeriodo.MES)
        viewModel.anterior()
        val totales = estado().totales!!
        assertEquals(listOf("GAL" to BigDecimal("3.1"), "M3" to BigDecimal("-2.0")), totales.variacionesPorUnidad.map { it.unidad to it.variacion })
        assertTrue(totales.volumenesAnteriorCompleto.isEmpty())
    }

    @Test
    fun elMejorDiaEsElTotalQueDaLaApiPorDiaSinSumarFilas() {
        reportes.serie = { _, _, _ -> semanaActual }
        reportes.dias = { _, _, _ -> listOf(
            com.tecsup.grifo.movil.datos.remoto.dto.TotalDeDiaDto("2026-11-24", 1, BigDecimal("777.00"), emptyList()),
            com.tecsup.grifo.movil.datos.remoto.dto.TotalDeDiaDto("2026-11-25", 1, BigDecimal("999.50"), emptyList())) }
        viewModel.elegirTipo(TipoDePeriodo.SEMANA)
        assertTrue("dias|2026-11-23|2026-11-29|null" in reportes.consultas)
        assertEquals(MejorDia(LocalDate.of(2026, 11, 25), BigDecimal("999.50")), estado().mejorDia)
    }

    @Test
    fun conUnaSedePideLosTotalesPorDiaDeEsaSedeYUnDiaSueltoNoLosPide() {
        viewModel.elegirSede(2)
        viewModel.elegirTipo(TipoDePeriodo.SEMANA)
        assertTrue("dias|2026-11-23|2026-11-29|2" in reportes.consultas)
        reportes.consultas.clear()
        viewModel.elegirTipo(TipoDePeriodo.HOY)
        viewModel.anterior()
        assertTrue(reportes.consultas.none { it.startsWith("dias|") })
    }

    // ---- Serie por día y sede ----

    @Test
    fun lasLineasTienenUnaSeriePorSedeYUnValorPorDiaConCeroSiNoHuboVentas() {
        reportes.serie = { _, _, _ -> semanaActual }
        viewModel.elegirTipo(TipoDePeriodo.SEMANA)
        val lineas = estado().lineas!!
        // Lunes a jueves (hoy): los días que faltan hasta el domingo todavía no llegaron y no se dibujan.
        assertEquals((23..26).map { LocalDate.of(2026, 11, it) }, lineas.dias)
        assertEquals(listOf("E01", "E02"), lineas.series.map { it.nombre.takeLast(3) })
        val e01 = lineas.series[0]
        assertEquals(listOf("100.00", "0", "300.00", "40.00").map(::BigDecimal), e01.montos)
        assertEquals(BigDecimal("300.00"), lineas.maximo)
        listOf(1f / 3f, 0f, 1f, 40f / 300f).forEachIndexed { i, esperada -> assertEquals(esperada, e01.proporciones[i], 0.0001f) }
        assertTrue(lineas.series[0].punteado != lineas.series[1].punteado)
    }

    @Test
    fun elMejorDiaSaleDeLaSerieSumandoLasFilasDeLaApiDeCadaDia() {
        reportes.serie = { _, _, _ -> semanaActual }
        viewModel.elegirTipo(TipoDePeriodo.SEMANA)
        assertEquals(MejorDia(LocalDate.of(2026, 11, 25), BigDecimal("420.00")), estado().mejorDia)
    }

    @Test
    fun conUnaSedeElegidaPideSoloEsaSedeYDibujaUnaLinea() {
        reportes.serie = { _, _, e -> semanaActual.filter { e == null || it.estacionId == e } }
        viewModel.elegirSede(2)
        viewModel.elegirTipo(TipoDePeriodo.SEMANA)
        assertTrue("semanal|2026-W48|2" in reportes.consultas)
        assertTrue("serie|2026-11-23|2026-11-29|2" in reportes.consultas)
        assertEquals(1, estado().lineas!!.series.size)
        assertEquals(MejorDia(LocalDate.of(2026, 11, 25), BigDecimal("120.00")), estado().mejorDia)
    }

    @Test
    fun unDiaSueltoNoDibujaLineasSinoBarrasPorSedeConLosMontosDeLaApi() {
        hoy = LocalDate.of(2026, 11, 26)
        reportes.serie = { _, _, _ -> listOf(puntoDeSerie("2026-11-25", 1, "E01", 20, "300.00"), puntoDeSerie("2026-11-25", 2, "E02", 8, "120.00")) }
        viewModel.anterior()
        assertEquals(com.tecsup.grifo.movil.datos.RotuloDePeriodo.Ayer, estado().rotulo)
        assertNull(estado().lineas)
        assertNull(estado().mejorDia)
        assertEquals(listOf("E01", "E02"), estado().barrasDelDia.map { it.codigo })
        assertEquals(BigDecimal("300.00"), estado().barrasDelDia[0].total)
        assertEquals(1f, estado().barrasDelDia[0].proporcion, 0.0001f)
        assertEquals(0.4f, estado().barrasDelDia[1].proporcion, 0.0001f)
    }

    // ---- Por combustible, medio de pago y comprobante ----

    @Test
    fun porCombustibleMuestraImporteYVolumenDeLaApiConBarrasRelativasAlMayor() {
        reportes.reporte = { t, c, e ->
            reporteDePrueba(t, c, e).let { r ->
                r.copy(combustible = r.combustible.copy(porProducto = listOf(
                    com.tecsup.grifo.movil.datos.remoto.dto.ProductoDelReporteDto("G90", "Gasohol 90", BigDecimal("100.000"), BigDecimal("1650.00"), "GAL"),
                    com.tecsup.grifo.movil.datos.remoto.dto.ProductoDelReporteDto("GNV", "GNV", BigDecimal("50.000"), BigDecimal("165.00"), "M3"))))
            }
        }
        viewModel.elegirTipo(TipoDePeriodo.MES)
        val filas = estado().combustible
        assertEquals(listOf("Gasohol 90", "GNV"), filas.map { it.nombre })
        assertEquals(BigDecimal("1650.00"), filas[0].importe)
        assertEquals("M3", filas[1].unidad)
        assertEquals(1f, filas[0].proporcion, 0.0001f)
        assertEquals(0.1f, filas[1].proporcion, 0.0001f)
    }

    @Test
    fun medioDePagoYComprobanteSeRepartenConLosMontosDelReporte() {
        viewModel.elegirTipo(TipoDePeriodo.SEMANA)
        assertEquals(listOf("EFECTIVO", "TARJETA"), estado().mediosDePago.map { it.medio })
        assertEquals(listOf(88, 13), estado().mediosDePago.map { it.porcentaje })
        assertEquals(listOf("BOLETA", "FACTURA"), estado().comprobantes.map { it.medio })
        assertEquals(BigDecimal("198.00"), estado().comprobantes[0].monto)
        assertEquals(listOf(75, 25), estado().comprobantes.map { it.porcentaje })
    }

    // ---- Review Focus 1: período sin ventas ----

    @Test
    fun unaSemanaSinVentasDiceSinVentasYNoDibujaGraficosNiFlechaNiDividePorCero() {
        reportes.reporte = { t, c, e ->
            reporteDePrueba(t, c, e, cantidad = 0, total = "0.00", variacion = null, ticket = null, volumenes = emptyList(), variacionGalones = null)
                .let { r -> r.copy(ventas = r.ventas.copy(porMedioDePago = emptyMap(), porComprobante = emptyMap()),
                    combustible = r.combustible.copy(porProducto = emptyList())) }
        }
        reportes.serie = { _, _, _ -> emptyList() }
        viewModel.elegirTipo(TipoDePeriodo.SEMANA)
        val estado = estado()
        assertTrue(estado.sinVentas)
        assertTrue(estado.mostrarVacio)
        assertNull(estado.lineas)
        assertNull(estado.mejorDia)
        assertTrue(estado.combustible.isEmpty())
        assertTrue(estado.mediosDePago.isEmpty())
        assertTrue(estado.comprobantes.isEmpty())
        assertNull(estado.totales!!.variacion)
        assertNull(estado.totales!!.ticketPromedio)
    }

    @Test
    fun unaSedeNuevaSinFilasEnLaSerieNoDibujaLineaVacia() {
        reportes.serie = { _, _, e -> semanaActual.filter { it.estacionId == 1 && (e == null || e == 1) } }
        viewModel.elegirTipo(TipoDePeriodo.SEMANA)
        assertEquals(1, estado().lineas!!.series.size)
        viewModel.elegirSede(2)
        assertNull(estado().lineas)
    }

    @Test
    fun siTodoLoDeLaSerieEsCeroLasProporcionesSonCeroYNoNaN() {
        reportes.serie = { _, _, _ -> listOf(puntoDeSerie("2026-11-24", 1, "E01", 1, "0.00")) }
        viewModel.elegirTipo(TipoDePeriodo.SEMANA)
        val e01 = estado().lineas!!.series.single()
        assertTrue(e01.proporciones.all { it == 0f })
    }

    @Test
    fun hoyConVentasCeroEnVivoEsVacioYNoMuestraFlecha() {
        monitoreo.resumen = { resumenConDosSedes(estacionConVentas(1, "E01", "0.00", 0, variacion = null), estacionConVentas(2, "E02", "0.00", 0, variacion = null))
            .copy(ventas = 0, total = BigDecimal.ZERO, variacion = null) }
        viewModel.actualizar()
        assertTrue(estado().sinVentas)
        assertTrue(estado().mostrarVacio)
        assertNull(estado().indicadores!!.variacion)
    }

    // ---- Review Focus 2: el último pedido gana ----

    @Test
    fun alCambiarRapidoDePeriodoSoloSeVeLaRespuestaDelUltimoPedido() {
        val semana = CompletableDeferred<Unit>()
        val mes = CompletableDeferred<Unit>()
        reportes.compuertas["semanal|2026-W48|null"] = semana
        reportes.compuertas["mensual|2026-11|null"] = mes
        reportes.reporte = { t, c, e -> reporteDePrueba(t, c, e, total = if (t == "mensual") "9999.00" else "111.00") }
        viewModel.elegirTipo(TipoDePeriodo.SEMANA)
        viewModel.elegirTipo(TipoDePeriodo.MES)
        // La del mes llega primero y la de la semana, después: la semana no debe pisar al mes.
        mes.complete(Unit)
        semana.complete(Unit)
        assertEquals(PeriodoDeVentas.Mes(2026, 11), estado().datos!!.periodo)
        assertEquals(BigDecimal("9999.00"), estado().totales!!.total)
        assertEquals(com.tecsup.grifo.movil.datos.RotuloDePeriodo.DeMes(2026, 11), estado().rotuloDeDatos)
        assertFalse(estado().cargandoPeriodo)
    }

    @Test
    fun alCambiarDeSedeConUnaRespuestaTardiaNoSeVenDatosDeLaSedeAnterior() {
        val todas = CompletableDeferred<Unit>()
        reportes.compuertas["semanal|2026-W48|null"] = todas
        reportes.reporte = { t, c, e -> reporteDePrueba(t, c, e, total = if (e == null) "9999.00" else "222.00") }
        viewModel.elegirTipo(TipoDePeriodo.SEMANA)
        viewModel.elegirSede(2)
        todas.complete(Unit)
        assertEquals(2, estado().datos!!.sedeId)
        assertEquals(BigDecimal("222.00"), estado().totales!!.total)
    }

    @Test
    fun mientrasCargaNuncaRotulaDatosDeUnPeriodoConElRotuloDeOtro() {
        viewModel.elegirTipo(TipoDePeriodo.SEMANA)
        val mes = CompletableDeferred<Unit>()
        reportes.compuertas["mensual|2026-11|null"] = mes
        viewModel.elegirTipo(TipoDePeriodo.MES)
        // El encabezado ya dice el mes que se pidió; las cifras que se ven dicen de qué semana son.
        assertEquals(com.tecsup.grifo.movil.datos.RotuloDePeriodo.DeMes(2026, 11), estado().rotulo)
        assertEquals(com.tecsup.grifo.movil.datos.RotuloDePeriodo.DeSemana(LocalDate.of(2026, 11, 23), LocalDate.of(2026, 11, 29)), estado().rotuloDeDatos)
        assertTrue(estado().cargandoPeriodo)
        assertFalse(estado().datosDesactualizados)
        mes.complete(Unit)
        assertEquals(com.tecsup.grifo.movil.datos.RotuloDePeriodo.DeMes(2026, 11), estado().rotuloDeDatos)
    }

    // ---- Review Focus 4: semanas que cruzan de mes o de año, primer día del mes ----

    @Test
    fun laSemanaQueCruzaDeAnioPideLaSemanaISOYSuRangoCompleto() {
        hoy = LocalDate.of(2027, 1, 6)
        reportes.serie = { _, _, _ -> listOf(puntoDeSerie("2027-01-02", 1, "E01", 1, "10.00")) }
        viewModel.elegirTipo(TipoDePeriodo.SEMANA) // 2027-W01 (4 al 10 de enero)
        viewModel.anterior() // 2026-W53
        assertTrue("semanal|2026-W53|null" in reportes.consultas)
        assertTrue("serie|2026-12-28|2027-01-03|null" in reportes.consultas)
        assertEquals(com.tecsup.grifo.movil.datos.RotuloDePeriodo.DeSemana(LocalDate.of(2026, 12, 28), LocalDate.of(2027, 1, 3)), estado().rotuloDeDatos)
        assertEquals((0..6).map { LocalDate.of(2026, 12, 28).plusDays(it.toLong()) }, estado().lineas!!.dias)
        assertEquals(BigDecimal("10.00"), estado().lineas!!.series.single().montos[5])
    }

    @Test
    fun laSemanaEnCursoQueCruzaDeAnioSoloDibujaHastaHoy() {
        hoy = LocalDate.of(2027, 1, 1)
        reportes.serie = { _, _, _ -> emptyList() }
        viewModel.elegirTipo(TipoDePeriodo.SEMANA)
        assertEquals(PeriodoDeVentas.Semana(2026, 53), estado().periodo)
        assertTrue("serie|2026-12-28|2027-01-03|null" in reportes.consultas)
    }

    @Test
    fun elPrimerDiaDelMesDibujaUnSoloDiaConLosLimitesDelMes() {
        hoy = LocalDate.of(2026, 12, 1)
        reportes.serie = { _, _, _ -> listOf(puntoDeSerie("2026-12-01", 1, "E01", 3, "75.00")) }
        viewModel.elegirTipo(TipoDePeriodo.MES)
        assertTrue("mensual|2026-12|null" in reportes.consultas)
        assertTrue("serie|2026-12-01|2026-12-31|null" in reportes.consultas)
        assertEquals(listOf(LocalDate.of(2026, 12, 1)), estado().lineas!!.dias)
        assertEquals(listOf(1f), estado().lineas!!.series.single().proporciones)
        assertEquals(com.tecsup.grifo.movil.datos.RotuloDePeriodo.DeMes(2026, 12), estado().rotuloDeDatos)
    }

    @Test
    fun ningunPeriodoPideMasDe92DiasALaSerie() {
        listOf(PeriodoDeVentas.Dia(hoy), PeriodoDeVentas.Semana.de(hoy), PeriodoDeVentas.Mes(2026, 12), PeriodoDeVentas.Mes(2028, 2)).forEach {
            assertTrue(java.time.temporal.ChronoUnit.DAYS.between(it.desde(), it.hasta()) + 1 <= 92)
        }
    }

    // ---- Navegación ----

    @Test
    fun noDejaAvanzarMasAllaDelPeriodoEnCurso() {
        viewModel.elegirTipo(TipoDePeriodo.SEMANA)
        assertFalse(estado().puedeAvanzar)
        viewModel.siguiente()
        assertEquals(PeriodoDeVentas.Semana(2026, 48), estado().periodo)
        viewModel.anterior()
        assertTrue(estado().puedeAvanzar)
        assertEquals(PeriodoDeVentas.Semana(2026, 47), estado().periodo)
        viewModel.siguiente()
        assertEquals(PeriodoDeVentas.Semana(2026, 48), estado().periodo)
    }

    @Test
    fun hoyTambienTieneAnteriorYVuelveConElSelector() {
        viewModel.anterior()
        assertEquals(com.tecsup.grifo.movil.datos.RotuloDePeriodo.Ayer, estado().rotulo)
        assertFalse(estado().enVivo)
        assertTrue(estado().puedeAvanzar)
        viewModel.elegirTipo(TipoDePeriodo.HOY)
        assertEquals(com.tecsup.grifo.movil.datos.RotuloDePeriodo.Hoy, estado().rotulo)
        assertTrue(estado().enVivo)
    }

    @Test
    fun elPeriodoYLaSedeSobrevivenAlRecrearElViewModel() {
        viewModel.elegirTipo(TipoDePeriodo.SEMANA)
        viewModel.anterior()
        viewModel.elegirSede(2)
        val nuevo = crear(guardado)
        assertEquals(PeriodoDeVentas.Semana(2026, 47), nuevo.estado.value.periodo)
        assertEquals(2, nuevo.estado.value.sedeId)
        assertEquals("semanal|2026-W47|2", reportes.consultas.last { it.startsWith("semanal") })
    }

    @Test
    fun unPeriodoGuardadoQueYaEsFuturoOIlegibleVuelveAHoy() {
        guardado["periodo"] = "S:2027-30"
        assertEquals(PeriodoDeVentas.Dia(hoy), viewModel.estado.value.periodo)
        val otro = SavedStateHandle().also { it["periodo"] = "basura" }
        assertEquals(PeriodoDeVentas.Dia(hoy), crear(otro).estado.value.periodo)
    }

    // ---- Review Focus 5: sin conexión ----

    @Test
    fun sinConexionAlCambiarDePeriodoConservaLoAnteriorMarcadoYOfreceReintentar() {
        reportes.reporte = { t, c, e -> reporteDePrueba(t, c, e, total = "500.00") }
        viewModel.elegirTipo(TipoDePeriodo.SEMANA)
        reportes.reporte = { _, _, _ -> throw IOException() }
        viewModel.anterior()
        val estado = estado()
        assertEquals(ErrorCarga.SIN_CONEXION, estado.errorPeriodo)
        assertTrue(estado.datosDesactualizados)
        assertEquals(BigDecimal("500.00"), estado.totales!!.total)
        // Las cifras conservadas dicen de qué semana son, no la que se pidió.
        assertEquals(com.tecsup.grifo.movil.datos.RotuloDePeriodo.DeSemana(LocalDate.of(2026, 11, 23), LocalDate.of(2026, 11, 29)), estado.rotuloDeDatos)
        assertEquals(com.tecsup.grifo.movil.datos.RotuloDePeriodo.DeSemana(LocalDate.of(2026, 11, 16), LocalDate.of(2026, 11, 22)), estado.rotulo)
        reportes.reporte = { t, c, e -> reporteDePrueba(t, c, e, total = "480.00") }
        viewModel.actualizar()
        assertFalse(viewModel.estado.value.datosDesactualizados)
        assertEquals(BigDecimal("480.00"), viewModel.estado.value.totales!!.total)
        assertEquals(com.tecsup.grifo.movil.datos.RotuloDePeriodo.DeSemana(LocalDate.of(2026, 11, 16), LocalDate.of(2026, 11, 22)), viewModel.estado.value.rotuloDeDatos)
    }

    @Test
    fun sinConexionYSinDatosAnterioresMuestraErrorConReintentar() {
        reportes.reporte = { _, _, _ -> throw IOException() }
        viewModel.elegirTipo(TipoDePeriodo.MES)
        assertNull(estado().datos)
        assertEquals(ErrorCarga.SIN_CONEXION, estado().errorPeriodo)
        assertFalse(estado().cargandoPeriodo)
        reportes.reporte = { t, c, e -> reporteDePrueba(t, c, e) }
        viewModel.actualizar()
        assertNotNull(estado().datos)
        assertNull(estado().errorPeriodo)
    }

    @Test
    fun siFallaSoloLaSerieTambienSeMarcaElError() {
        reportes.serie = { _, _, _ -> throw IOException() }
        viewModel.elegirTipo(TipoDePeriodo.SEMANA)
        assertEquals(ErrorCarga.SIN_CONEXION, estado().errorPeriodo)
        assertNull(estado().datos)
    }

    // ---- Hoy en vivo conserva lo de antes y suma lo del reporte ----

    @Test
    fun hoyConservaLasCifrasEnVivoYSumaElTicketYLoQueSoloTieneElReporte() {
        reportes.reporte = { t, c, e -> reporteDePrueba(t, c, e, ticket = "88.00", variacion = "-60.0") }
        viewModel.actualizar()
        // El total y su variación son los del resumen en vivo (contra ayer a esta hora), no los del reporte del día.
        assertEquals(BigDecimal("13000.00"), estado().indicadores!!.total)
        assertEquals(BigDecimal("4.8"), estado().indicadores!!.variacion)
        assertEquals(BigDecimal("88.00"), estado().ticketDeHoy)
        assertEquals(2, estado().barrasPorSede.size)
        assertEquals(listOf("BOLETA", "FACTURA"), estado().comprobantes.map { it.medio })
        assertEquals(1, estado().combustible.size)
    }

    @Test
    fun siFallaElReporteDeHoyLoEnVivoSigueSinError() {
        reportes.reporte = { _, _, _ -> throw IOException() }
        viewModel.actualizar()
        assertNull(estado().error)
        assertFalse(estado().mostrarVacio)
        assertNull(estado().ticketDeHoy)
        assertTrue(estado().comprobantes.isEmpty())
        assertEquals(BigDecimal("13000.00"), estado().indicadores!!.total)
    }

    @Test
    fun elPeriodoEnCursoSeVuelveAPedirPasadoUnMinutoYLosAnterioresNo() {
        viewModel.elegirTipo(TipoDePeriodo.SEMANA)
        val pedidos = reportes.consultas.size
        viewModel.refrescar()
        assertEquals(pedidos, reportes.consultas.size)
        ahora = ahora.plusSeconds(61)
        viewModel.refrescar()
        assertTrue(reportes.consultas.size > pedidos)
        viewModel.anterior()
        val conAnterior = reportes.consultas.size
        ahora = ahora.plusSeconds(600)
        viewModel.refrescar()
        assertEquals(conAnterior, reportes.consultas.size)
    }

    // ---- Ola de arreglos ----

    @Test
    fun alCambiarDeSedeNuncaSeVenLasCifrasDeLaSedeAnteriorMientrasLlegaLaRespuesta() {
        viewModel.elegirTipo(TipoDePeriodo.SEMANA)
        assertNotNull(estado().totales)
        val e2 = CompletableDeferred<Unit>()
        reportes.compuertas["semanal|2026-W48|2"] = e2
        viewModel.elegirSede(2)
        assertNull(estado().totales)
        assertNull(estado().lineas)
        assertTrue(estado().combustible.isEmpty())
        assertTrue(estado().cargandoSinDatos)
        e2.complete(Unit)
        assertEquals(2, estado().totales?.let { estado().datos!!.sedeId })
    }

    @Test
    fun siFallaAlCambiarDeSedeSeVeElErrorYNoLasCifrasDeLaSedeAnterior() {
        viewModel.elegirTipo(TipoDePeriodo.SEMANA)
        reportes.reporte = { _, _, _ -> throw IOException() }
        viewModel.elegirSede(2)
        assertNull(estado().totales)
        assertEquals(ErrorCarga.SIN_CONEXION, estado().errorSinDatos)
        assertFalse(estado().cargandoSinDatos)
    }

    @Test
    fun enUnPeriodoEnCursoNoHayFlechaSinoElTotalAnteriorCompleto() {
        reportes.reporte = { t, c, e -> reporteDePrueba(t, c, e, variacion = "-86.0") }
        viewModel.elegirTipo(TipoDePeriodo.SEMANA)
        assertNull(estado().totales!!.variacion)
        assertTrue(estado().totales!!.variacionesPorUnidad.isEmpty())
    }
}
