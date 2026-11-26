package com.tecsup.grifo.movil.ui.estacion

import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.datos.MonitoreoRepository
import com.tecsup.grifo.movil.datos.Sesion
import com.tecsup.grifo.movil.prueba.AlmacenEnMemoria
import com.tecsup.grifo.movil.prueba.EstacionesApiFalsa
import com.tecsup.grifo.movil.prueba.MonitoreoApiFalsa
import com.tecsup.grifo.movil.prueba.ReglaDispatcherPrincipal
import com.tecsup.grifo.movil.prueba.estacionDePrueba
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Monitor de estación: carga en vivo, error con reintento y datos anteriores marcados si se cae la red. */
class EstacionViewModelTest {

    @get:Rule
    val principal = ReglaDispatcherPrincipal()

    private val api = MonitoreoApiFalsa()
    private val almacen = AlmacenEnMemoria(Sesion("t", "maria", "DUENO", Long.MAX_VALUE))
    private val viewModel by lazy { EstacionViewModel(MonitoreoRepository(api, EstacionesApiFalsa(), almacen), 1) }

    @Test
    fun cargaLaEstacion() {
        val estado = viewModel.estado.value
        assertFalse(estado.cargando)
        assertEquals("Los Olivos", estado.datos!!.nombre)
        assertFalse(estado.datosDesactualizados)
    }

    @Test
    fun sinRedAlAbrirMuestraErrorYReintentarLaCarga() {
        api.estacion = { throw IOException() }
        assertEquals(ErrorCarga.SIN_CONEXION, viewModel.estado.value.error)
        assertNull(viewModel.estado.value.datos)

        api.estacion = { estacionDePrueba(it) }
        viewModel.refrescar()
        assertNull(viewModel.estado.value.error)
        assertNotNull(viewModel.estado.value.datos)
    }

    @Test
    fun siSeCaeLaRedDespuesConservaLosDatosPeroLosMarcaDesactualizados() {
        viewModel.estado.value
        api.estacion = { throw IOException() }
        viewModel.refrescar()
        val estado = viewModel.estado.value
        assertNotNull(estado.datos)
        assertTrue(estado.datosDesactualizados)
    }

    @Test
    fun noPideALaVezSiYaHayUnaConsultaEnCurso() {
        api.compuerta = kotlinx.coroutines.CompletableDeferred()
        viewModel.estado.value
        viewModel.refrescar()
        viewModel.refrescar()
        assertEquals(1, api.consultasDeEstacion)
        api.compuerta!!.complete(Unit)
        viewModel.refrescar()
        assertEquals(2, api.consultasDeEstacion)
    }
}
