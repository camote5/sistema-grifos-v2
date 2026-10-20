package com.tecsup.grifo.movil.ui.turno

import com.tecsup.grifo.movil.datos.PuestoRepository
import com.tecsup.grifo.movil.datos.PuestoTrabajo
import com.tecsup.grifo.movil.prueba.AlmacenEnMemoria
import com.tecsup.grifo.movil.prueba.IslaApiFalsa
import com.tecsup.grifo.movil.prueba.ReglaDispatcherPrincipal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

/** Pruebas de GRIFO-36 sobre la sección Turno. */
class TurnoViewModelTest {

    @get:Rule
    val dispatcher = ReglaDispatcherPrincipal()

    private val almacen = AlmacenEnMemoria()
    // Diferido: el init lanza una corrutina, y la regla instala el dispatcher recién al empezar cada prueba.
    private val viewModel by lazy { TurnoViewModel(PuestoRepository(IslaApiFalsa(), almacen)) }

    @Test
    fun sinPuestoLoIndica() {
        assertNull(viewModel.estado.value.puesto)
    }

    @Test
    fun alVolverDeLaSeleccionMuestraElPuestoElegido() {
        almacen.puesto = PuestoTrabajo(2, "I2", "Isla 2", 20, "S2")

        viewModel.recargar()

        assertEquals("S2", viewModel.estado.value.puesto?.surtidorCodigo)
    }
}
