package com.tecsup.grifo.movil.ui.estaciones

import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.datos.MonitoreoRepository
import com.tecsup.grifo.movil.datos.ResumenCompartido
import com.tecsup.grifo.movil.datos.Sesion
import com.tecsup.grifo.movil.prueba.AlmacenEnMemoria
import com.tecsup.grifo.movil.prueba.EstacionesApiFalsa
import com.tecsup.grifo.movil.prueba.MonitoreoApiFalsa
import com.tecsup.grifo.movil.prueba.ReglaDispatcherPrincipal
import com.tecsup.grifo.movil.prueba.resumenConDosSedes
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Estaciones: todas las sedes del resumen compartido; sin red, error con reintento. */
class EstacionesViewModelTest {

    @get:Rule
    val principal = ReglaDispatcherPrincipal()

    private val api = MonitoreoApiFalsa().apply { resumen = { resumenConDosSedes() } }
    private val almacen = AlmacenEnMemoria(Sesion("t", "maria", "DUENO", Long.MAX_VALUE))
    private val viewModel by lazy { EstacionesViewModel(ResumenCompartido(MonitoreoRepository(api, EstacionesApiFalsa(), almacen))) }

    @Test
    fun listaTodasLasEstaciones() {
        assertEquals(listOf("E01", "E02"), viewModel.estado.value.estaciones.map { it.codigo })
    }

    @Test
    fun sinRedMuestraErrorYAlRecuperarseCarga() {
        api.resumen = { throw IOException() }
        assertEquals(ErrorCarga.SIN_CONEXION, viewModel.estado.value.error)
        assertTrue(viewModel.estado.value.estaciones.isEmpty())
        api.resumen = { resumenConDosSedes() }
        viewModel.actualizar()
        assertEquals(2, viewModel.estado.value.estaciones.size)
    }
}
