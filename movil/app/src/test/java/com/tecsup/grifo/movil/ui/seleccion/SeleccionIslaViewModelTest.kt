package com.tecsup.grifo.movil.ui.seleccion

import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.datos.PuestoRepository
import com.tecsup.grifo.movil.datos.PuestoTrabajo
import com.tecsup.grifo.movil.prueba.AlmacenEnMemoria
import com.tecsup.grifo.movil.prueba.IslaApiFalsa
import com.tecsup.grifo.movil.prueba.Islas
import com.tecsup.grifo.movil.prueba.ReglaDispatcherPrincipal
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Pruebas de GRIFO-36 sobre la pantalla de selección de isla y surtidor. */
class SeleccionIslaViewModelTest {

    @get:Rule
    val dispatcher = ReglaDispatcherPrincipal()

    private val api = IslaApiFalsa { Islas.grifo }
    private val almacen = AlmacenEnMemoria(puesto = PuestoTrabajo(1, "I1", "Isla 1", 10, "S1"))

    @Test
    fun muestraLasIslasYMarcaElPuestoActual() {
        val viewModel = SeleccionIslaViewModel(PuestoRepository(api, almacen))

        assertFalse(viewModel.estado.value.cargando)
        assertEquals(2, viewModel.estado.value.islas.size)
        assertEquals(10, viewModel.estado.value.surtidorElegidoId)
    }

    @Test
    fun alElegirUnSurtidorLoGuardaYTermina() {
        val viewModel = SeleccionIslaViewModel(PuestoRepository(api, almacen))
        val isla2 = viewModel.estado.value.islas[1]

        viewModel.elegir(isla2, isla2.surtidores[0])

        assertTrue(viewModel.estado.value.eleccionGuardada)
        assertEquals("S2", almacen.puesto?.surtidorCodigo)
    }

    @Test
    fun sinConexionMuestraElErrorYPermiteReintentar() {
        api.responder = { throw IOException("sin red") }
        val viewModel = SeleccionIslaViewModel(PuestoRepository(api, almacen))
        assertEquals(ErrorCarga.SIN_CONEXION, viewModel.estado.value.error)

        api.responder = { Islas.grifo }
        viewModel.cargar()

        assertEquals(null, viewModel.estado.value.error)
        assertEquals(2, viewModel.estado.value.islas.size)
    }
}
