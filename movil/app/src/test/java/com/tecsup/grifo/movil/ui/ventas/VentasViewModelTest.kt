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
import com.tecsup.grifo.movil.prueba.estacionConVentas
import com.tecsup.grifo.movil.prueba.resumenConDosSedes
import com.tecsup.grifo.movil.prueba.ventaReciente
import java.io.IOException
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Ventas de hoy: barras por sede, reparto por medio de pago (proporciones de dibujo), últimas ventas y vacío. */
class VentasViewModelTest {

    @get:Rule
    val principal = ReglaDispatcherPrincipal()

    private val api = MonitoreoApiFalsa()
    private val almacen = AlmacenEnMemoria(Sesion("t", "maria", "DUENO", Long.MAX_VALUE))
    private val guardado = SavedStateHandle()
    private val viewModel by lazy {
        VentasViewModel(ResumenCompartido(MonitoreoRepository(api, EstacionesApiFalsa(), almacen)), ReportesRepository(ReportesApiFalsa(), almacen), guardado)
    }

    private val ventasE1 = listOf(ventaReciente(1, "10:30:00", "50.00"), ventaReciente(2, "10:10:00", "30.00"))
    private val ventasE2 = listOf(ventaReciente(3, "10:40:00", "80.00", "TARJETA"))

    init {
        api.resumen = {
            resumenConDosSedes(
                estacionConVentas(1, "E01", "9000.00", 30, 3, ventasRecientes = ventasE1),
                estacionConVentas(2, "E02", "4000.00", 12, 2, ventasRecientes = ventasE2),
            )
        }
    }

    @Test
    fun laProporcionDeCadaMedioDeSePagoSaleDeLosMontosDeLaApi() {
        val medios = viewModel.estado.value.mediosDePago
        assertEquals(listOf("EFECTIVO", "TARJETA", "BILLETERA"), medios.map { it.medio })
        assertEquals(listOf(50, 30, 20), medios.map { it.porcentaje })
        assertEquals(0.5f, medios[0].proporcion, 0.0001f)
        assertEquals(BigDecimal("6500.00"), medios[0].monto)
    }

    @Test
    fun siUnMedioNoTuvoVentasNoSeDibuja() {
        api.resumen = { resumenConDosSedes().copy(porMedioDePago = mapOf("EFECTIVO" to BigDecimal("100.00"), "TARJETA" to BigDecimal.ZERO)) }
        assertEquals(listOf("EFECTIVO"), viewModel.estado.value.mediosDePago.map { it.medio })
    }

    @Test
    fun sinMontosPorMedioNoHayDivisionPorCero() {
        api.resumen = { resumenConDosSedes().copy(porMedioDePago = emptyMap()) }
        assertTrue(viewModel.estado.value.mediosDePago.isEmpty())
    }

    @Test
    fun lasBarrasPorSedeSeDibujanRelativasALaMayor() {
        val barras = viewModel.estado.value.barrasPorSede
        assertEquals(listOf("E01", "E02"), barras.map { it.codigo })
        assertEquals(1f, barras[0].proporcion, 0.0001f)
        assertEquals(4000f / 9000f, barras[1].proporcion, 0.0001f)
        assertEquals(BigDecimal("9000.00"), barras[0].total)
    }

    @Test
    fun todasMuestraLasUltimasVentasDeTodasLasSedesLaMasRecientePrimero() {
        assertEquals(listOf(3L, 1L, 2L), viewModel.estado.value.ultimasVentas.map { it.second.ventaId })
    }

    @Test
    fun laSedeElegidaFiltraTotalYUltimasVentas() {
        viewModel.elegirSede(2)
        val estado = viewModel.estado.value
        assertEquals(listOf(3L), estado.ultimasVentas.map { it.second.ventaId })
        assertEquals(BigDecimal("4000.00"), estado.indicadores!!.total)
        assertEquals(2, estado.barrasPorSede.size)
    }

    @Test
    fun sinVentasHoyEsEstadoVacio() {
        api.resumen = { resumenConDosSedes(estacionConVentas(1, "E01", "0.00", 0), estacionConVentas(2, "E02", "0.00", 0)).copy(ventas = 0, total = BigDecimal.ZERO) }
        assertTrue(viewModel.estado.value.sinVentas)
    }

    @Test
    fun conVentasNoEsVacio() {
        assertFalse(viewModel.estado.value.sinVentas)
    }

    @Test
    fun sinRedMuestraErrorYSiYaHabiaDatosLosMarcaDesactualizados() {
        viewModel.estado.value
        api.resumen = { throw IOException() }
        viewModel.actualizar()
        val estado = viewModel.estado.value
        assertEquals(ErrorCarga.SIN_CONEXION, estado.error)
        assertTrue(estado.datosDesactualizados)
        assertEquals(BigDecimal("13000.00"), estado.indicadores!!.total)
    }

    @Test
    fun laSedeElegidaSobreviveAlRecrearElViewModel() {
        viewModel.elegirSede(2)
        val nuevo = VentasViewModel(ResumenCompartido(MonitoreoRepository(api, EstacionesApiFalsa(), almacen)), ReportesRepository(ReportesApiFalsa(), almacen), guardado)
        assertEquals(2, nuevo.estado.value.sedeId)
    }

    @Test
    fun elVacioNoOcultaQueLosDatosEstanDesactualizados() {
        api.resumen = { resumenConDosSedes(estacionConVentas(1, "E01", "0.00", 0), estacionConVentas(2, "E02", "0.00", 0)).copy(ventas = 0, total = BigDecimal.ZERO) }
        assertTrue(viewModel.estado.value.mostrarVacio)
        api.resumen = { throw IOException() }
        viewModel.actualizar()
        assertTrue(viewModel.estado.value.datosDesactualizados)
        assertFalse(viewModel.estado.value.mostrarVacio)
    }
}
