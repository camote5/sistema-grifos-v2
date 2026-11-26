package com.tecsup.grifo.movil.ui.estacion

import com.tecsup.grifo.movil.datos.MonitoreoRepository
import com.tecsup.grifo.movil.datos.Sesion
import com.tecsup.grifo.movil.prueba.AlmacenEnMemoria
import com.tecsup.grifo.movil.prueba.EstacionesApiFalsa
import com.tecsup.grifo.movil.prueba.MonitoreoApiFalsa
import com.tecsup.grifo.movil.prueba.ReglaDispatcherPrincipal
import com.tecsup.grifo.movil.prueba.errorHttp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Monitor de estación (control remoto). Criterios: bloquear exige motivo; el mensaje de la API se muestra tal cual.
 */
class EstacionViewModelTest {

    @get:Rule
    val principal = ReglaDispatcherPrincipal()

    private val api = MonitoreoApiFalsa()
    private val estaciones = EstacionesApiFalsa()
    private val almacen = AlmacenEnMemoria(Sesion("t", "maria", "DUENO", Long.MAX_VALUE))
    private val viewModel by lazy { EstacionViewModel(MonitoreoRepository(api, estaciones, almacen), 1) }

    @Test
    fun cargaLaEstacion() {
        assertEquals("Los Olivos", viewModel.estado.value.datos!!.nombre)
    }

    @Test
    fun bloquearExigeMotivoYDesbloquearNo() {
        viewModel.cambiarBloqueo(true, "  ")
        assertEquals("Indica el motivo del bloqueo.", viewModel.estado.value.mensaje)
        assertTrue(estaciones.bloqueos.isEmpty())

        viewModel.cambiarBloqueo(true, "Fuga en el tanque 2")
        viewModel.cambiarBloqueo(false, "")
        assertEquals(listOf(true to "Fuga en el tanque 2", false to null),
            estaciones.bloqueos.map { it.second.bloquear to it.second.motivo })
    }

    @Test
    fun elMensajeDeLaApiSeMuestraTalCual() {
        estaciones.bloqueo = { _, _ -> throw errorHttp(403, "Tu rol no tiene permiso para esta operación") }
        viewModel.cambiarBloqueo(true, "Fuga")
        assertEquals("Tu rol no tiene permiso para esta operación", viewModel.estado.value.mensaje)
    }
}
