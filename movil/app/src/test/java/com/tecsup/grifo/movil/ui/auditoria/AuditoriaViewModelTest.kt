package com.tecsup.grifo.movil.ui.auditoria

import com.tecsup.grifo.movil.datos.MonitoreoRepository
import com.tecsup.grifo.movil.datos.ResumenCompartido
import com.tecsup.grifo.movil.datos.Sesion
import com.tecsup.grifo.movil.prueba.AlmacenEnMemoria
import com.tecsup.grifo.movil.prueba.EstacionesApiFalsa
import com.tecsup.grifo.movil.prueba.MonitoreoApiFalsa
import com.tecsup.grifo.movil.prueba.ReglaDispatcherPrincipal
import com.tecsup.grifo.movil.prueba.estacionConVentas
import com.tecsup.grifo.movil.prueba.resumenConDosSedes
import com.tecsup.grifo.movil.prueba.ventaReciente
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** Auditoría: las últimas ventas de todas las estaciones, la más reciente primero y con su estación. */
class AuditoriaViewModelTest {

    @get:Rule
    val principal = ReglaDispatcherPrincipal()

    private val api = MonitoreoApiFalsa().apply {
        resumen = {
            resumenConDosSedes(
                estacionConVentas(1, "E01", "9000.00", ventasRecientes = listOf(ventaReciente(1, "10:30:00", "50.00"), ventaReciente(2, "10:10:00", "30.00"))),
                estacionConVentas(2, "E02", "4000.00", ventasRecientes = listOf(ventaReciente(3, "10:40:00", "80.00"))),
            )
        }
    }
    private val almacen = AlmacenEnMemoria(Sesion("t", "maria", "DUENO", Long.MAX_VALUE))
    private val viewModel by lazy { AuditoriaViewModel(ResumenCompartido(MonitoreoRepository(api, EstacionesApiFalsa(), almacen))) }

    @Test
    fun mezclaLasVentasDeTodasLasEstacionesLaMasRecientePrimero() {
        assertEquals(listOf("E02" to 3L, "E01" to 1L, "E01" to 2L), viewModel.estado.value.ventas.map { it.first to it.second.ventaId })
    }
}
