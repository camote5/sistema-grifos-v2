package com.tecsup.grifo.movil.ui.acceso

import com.tecsup.grifo.movil.datos.AuthRepository
import com.tecsup.grifo.movil.datos.ErrorAcceso
import com.tecsup.grifo.movil.prueba.AlmacenEnMemoria
import com.tecsup.grifo.movil.prueba.AuthApiFalsa
import com.tecsup.grifo.movil.prueba.ReglaDispatcherPrincipal
import com.tecsup.grifo.movil.prueba.errorHttp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Pruebas de GRIFO-21 sobre la pantalla de inicio de sesión: estados que dibuja la UI. */
class LoginViewModelTest {

    @get:Rule
    val dispatcher = ReglaDispatcherPrincipal()

    private val api = AuthApiFalsa()
    private val viewModel = LoginViewModel(AuthRepository(api, AlmacenEnMemoria()) { 0L })

    @Test
    fun conCredencialesCorrectasLaSesionQuedaIniciada() {
        viewModel.cambiarUsuario("juan.isla")
        viewModel.cambiarContrasena("clave-segura-123")

        viewModel.iniciarSesion()

        assertTrue(viewModel.estado.value.sesionIniciada)
        assertFalse(viewModel.estado.value.cargando)
    }

    @Test
    fun conCamposVaciosNoLlamaALaApi() {
        viewModel.cambiarUsuario("juan.isla")

        viewModel.iniciarSesion()

        assertTrue(viewModel.estado.value.faltanDatos)
        assertTrue(api.recibidas.isEmpty())
    }

    @Test
    fun conCredencialesIncorrectasMuestraElErrorYLimpiaLaContrasena() {
        api.responder = { throw errorHttp(401) }
        viewModel.cambiarUsuario("juan.isla")
        viewModel.cambiarContrasena("mala")

        viewModel.iniciarSesion()

        assertEquals(ErrorAcceso.CREDENCIALES, viewModel.estado.value.error)
        assertEquals("", viewModel.estado.value.password)
        assertFalse(viewModel.estado.value.sesionIniciada)
    }

    @Test
    fun alCorregirUnCampoSeQuitaElError() {
        api.responder = { throw errorHttp(401) }
        viewModel.cambiarUsuario("juan.isla")
        viewModel.cambiarContrasena("mala")
        viewModel.iniciarSesion()

        viewModel.cambiarContrasena("otra")

        assertEquals(null, viewModel.estado.value.error)
    }
}
