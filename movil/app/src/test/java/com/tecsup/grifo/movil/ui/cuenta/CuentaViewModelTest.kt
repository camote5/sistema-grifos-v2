package com.tecsup.grifo.movil.ui.cuenta

import com.tecsup.grifo.movil.datos.AuthRepository
import com.tecsup.grifo.movil.datos.Sesion
import com.tecsup.grifo.movil.prueba.AlmacenEnMemoria
import com.tecsup.grifo.movil.prueba.AuthApiFalsa
import com.tecsup.grifo.movil.prueba.ReglaDispatcherPrincipal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Pruebas de GRIFO-35 sobre la sección Cuenta. */
class CuentaViewModelTest {

    @get:Rule
    val dispatcher = ReglaDispatcherPrincipal()

    private val almacen = AlmacenEnMemoria(Sesion("t", "juan.isla", "DUENO", expiraEnMillis = 10, nombre = "Juan Isla"))

    @Test
    fun muestraElUsuarioYElRolDeLaSesion() {
        val viewModel = CuentaViewModel(AuthRepository(AuthApiFalsa(), almacen) { 0L })

        assertEquals("juan.isla", viewModel.estado.value.username)
        assertEquals("DUENO", viewModel.estado.value.rol)
        assertEquals("Juan Isla", viewModel.estado.value.nombre)
        assertFalse(viewModel.estado.value.sesionCerrada)
    }

    @Test
    fun alCerrarSesionLaBorraYAvisaALaNavegacion() {
        val viewModel = CuentaViewModel(AuthRepository(AuthApiFalsa(), almacen) { 0L })

        viewModel.cerrarSesion()

        assertTrue(viewModel.estado.value.sesionCerrada)
        assertNull(almacen.sesion)
    }

    @Test
    fun siLaSesionVencioMandaAlAcceso() {
        val viewModel = CuentaViewModel(AuthRepository(AuthApiFalsa(), almacen) { 10L })

        assertTrue(viewModel.estado.value.sesionCerrada)
    }
}
