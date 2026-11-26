package com.tecsup.grifo.movil.navegacion

import com.tecsup.grifo.movil.datos.ControlDeSesion
import com.tecsup.grifo.movil.datos.PreciosRepository
import com.tecsup.grifo.movil.datos.MonitoreoRepository
import com.tecsup.grifo.movil.prueba.AlmacenEnMemoria
import com.tecsup.grifo.movil.prueba.EstacionesApiFalsa
import com.tecsup.grifo.movil.prueba.MonitoreoApiFalsa
import com.tecsup.grifo.movil.prueba.ProductosApiFalsa
import com.tecsup.grifo.movil.prueba.errorHttp
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** Sesión vencida (401) en cualquier pantalla: la navegación vuelve al ingreso una sola vez. */
@OptIn(ExperimentalCoroutinesApi::class)
class ControlDeSesionTest {

    private val control = ControlDeSesion()

    @Test
    fun variosErrores401AvisanUnaSolaVez() = runTest {
        val avisos = mutableListOf<Unit>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { control.vencida.toList(avisos) }

        val monitoreo = MonitoreoApiFalsa().apply { resumen = { throw errorHttp(401) }; estacion = { throw errorHttp(401) } }
        val productos = ProductosApiFalsa().apply { porEstacion = { throw errorHttp(401) } }
        val almacen = AlmacenEnMemoria()
        val repoMonitoreo = MonitoreoRepository(monitoreo, EstacionesApiFalsa(), almacen, control)
        val repoPrecios = PreciosRepository(productos, almacen, control)
        repoMonitoreo.resumen()
        repoMonitoreo.estacion(1)
        repoPrecios.preciosPorEstacion(1)

        assertEquals(1, avisos.size)
    }

    @Test
    fun conUnaSesionNuevaUnNuevo401VuelveAAvisar() = runTest {
        val avisos = mutableListOf<Unit>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { control.vencida.toList(avisos) }
        control.alVencer()
        control.alVencer()
        control.alIniciarSesion()
        control.alVencer()
        assertEquals(2, avisos.size)
    }

    @Test
    fun trasCerrarSesionUnaLlamadaTardiaNoAvisa() = runTest {
        val avisos = mutableListOf<Unit>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { control.vencida.toList(avisos) }
        control.alCerrarSesion()
        control.alVencer()
        assertEquals(0, avisos.size)
    }
}
