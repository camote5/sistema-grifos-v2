package com.tecsup.grifo.movil.ui.ventas

import androidx.lifecycle.SavedStateHandle
import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.datos.MonitoreoRepository
import com.tecsup.grifo.movil.datos.ReportesRepository
import com.tecsup.grifo.movil.datos.ResumenCompartido
import com.tecsup.grifo.movil.datos.Sesion
import com.tecsup.grifo.movil.prueba.AlmacenEnMemoria
import com.tecsup.grifo.movil.prueba.EstacionesApiFalsa
import com.tecsup.grifo.movil.prueba.MonitoreoApiFalsa
import com.tecsup.grifo.movil.prueba.ReglaDispatcherPrincipal
import com.tecsup.grifo.movil.prueba.ReportesApiFalsa
import com.tecsup.grifo.movil.prueba.errorHttp
import com.tecsup.grifo.movil.prueba.reporteDePrueba
import com.tecsup.grifo.movil.prueba.resumenConDosSedes
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Ventas: una tarjeta por sede del período elegido, con los reportes de cada sede (estacionId). */
class TarjetasPorSedeTest {

    @get:Rule
    val principal = ReglaDispatcherPrincipal()

    private val monitoreo = MonitoreoApiFalsa().apply { resumen = { resumenConDosSedes() } }
    private val reportes = ReportesApiFalsa().apply {
        reporte = { t, c, e ->
            when (e) {
                1 -> reporteDePrueba(t, c, e, cantidad = 30, total = "3000.00", variacion = "10.0", ticket = "100.00")
                2 -> reporteDePrueba(t, c, e, cantidad = 10, total = "800.00", variacion = "-5.5", ticket = "80.00")
                else -> reporteDePrueba(t, c, e)
            }
        }
    }
    private val almacen = AlmacenEnMemoria(Sesion("t", "maria", "DUENO", Long.MAX_VALUE))
    private val viewModel by lazy {
        VentasViewModel(ResumenCompartido(MonitoreoRepository(monitoreo, EstacionesApiFalsa(), almacen)), ReportesRepository(reportes, almacen),
            SavedStateHandle(), { LocalDate.of(2026, 11, 26) }, { Instant.parse("2026-11-26T20:00:00Z") })
    }

    private fun estado() = viewModel.estado.value

    @Test
    fun unaSemanaTerminadaDaUnaTarjetaPorSedeConSuVariacion() {
        viewModel.elegirTipo(TipoDePeriodo.SEMANA)
        viewModel.anterior()
        assertTrue("semanal|2026-W47|1" in reportes.consultas)
        assertTrue("semanal|2026-W47|2" in reportes.consultas)
        val tarjetas = estado().tarjetasPorSede
        assertEquals(listOf("E01", "E02"), tarjetas.map { it.codigo })
        assertEquals(BigDecimal("3000.00"), tarjetas[0].total)
        assertEquals(30L, tarjetas[0].ventas)
        assertEquals(BigDecimal("100.00"), tarjetas[0].ticketPromedio)
        assertEquals(BigDecimal("10.0"), tarjetas[0].variacion)
        assertEquals(BigDecimal("-5.5"), tarjetas[1].variacion)
    }

    @Test
    fun enUnPeriodoEnCursoNoHayFlechaSinoLoDelAnteriorCompleto() {
        viewModel.elegirTipo(TipoDePeriodo.MES)
        val tarjeta = estado().tarjetasPorSede.first()
        assertNull(tarjeta.variacion)
        assertEquals(BigDecimal("248.00"), tarjeta.anteriorCompleto)
    }

    @Test
    fun hoyTomaTotalVentasYVariacionDelResumenEnVivoYSoloElTicketDelReporteDiario() {
        val tarjetas = estado().tarjetasPorSede
        assertTrue("diario|2026-11-26|1" in reportes.consultas)
        assertEquals(listOf("E01", "E02"), tarjetas.map { it.codigo })
        // Del resumen en vivo (resumenConDosSedes): E01 vendió S/ 9,000.00 en 30 ventas, +5.0 % frente a ayer a esta hora.
        assertEquals(BigDecimal("9000.00"), tarjetas[0].total)
        assertEquals(30L, tarjetas[0].ventas)
        assertEquals(BigDecimal("5.0"), tarjetas[0].variacion)
        // Del reporte diario de la sede, solo el ticket.
        assertEquals(BigDecimal("100.00"), tarjetas[0].ticketPromedio)
        assertEquals(BigDecimal("80.00"), tarjetas[1].ticketPromedio)
    }

    @Test
    fun conUnaSedeElegidaNoHayTarjetasPorSede() {
        viewModel.elegirTipo(TipoDePeriodo.SEMANA)
        viewModel.elegirSede(1)
        assertTrue(estado().tarjetasPorSede.isEmpty())
    }

    @Test
    fun siFallanSoloLasTarjetasLoDicenYLoDemasSigue() {
        reportes.reporte = { t, c, e -> if (e == 2) throw errorHttp(500) else reporteDePrueba(t, c, e) }
        viewModel.elegirTipo(TipoDePeriodo.SEMANA)
        viewModel.anterior()
        assertTrue(estado().tarjetasPorSede.isEmpty())
        assertEquals(ErrorCarga.DESCONOCIDO, estado().errorPorSede)
        assertEquals(BigDecimal("264.00"), estado().totales!!.total)
    }
}
