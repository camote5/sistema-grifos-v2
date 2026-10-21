package com.tecsup.grifo.movil.datos

import com.tecsup.grifo.movil.prueba.AlmacenEnMemoria
import com.tecsup.grifo.movil.prueba.AuthApiFalsa
import com.tecsup.grifo.movil.prueba.errorHttp
import com.tecsup.grifo.movil.prueba.token
import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pruebas de GRIFO-21 sobre AuthRepository. Criterios de aceptación:
 * 1. El playero inicia sesión con sus credenciales de la API.
 * 2. La sesión queda guardada en el dispositivo y vence junto con el token.
 * 3. Al cerrar sesión se borra.
 */
class AuthRepositoryTest {

    private val ahora = 1_000_000L
    private val api = AuthApiFalsa()
    private val almacen = AlmacenEnMemoria()
    private val repositorio = AuthRepository(api, almacen) { ahora }

    @Test
    fun conCredencialesCorrectasGuardaLaSesionQueVenceConElToken() = runTest {
        val resultado = repositorio.iniciarSesion("  juan.isla ", "clave-segura-123")

        assertEquals(ResultadoAcceso.Exito(almacen.sesion!!), resultado)
        assertEquals("token-de-maria.vargas", almacen.sesion!!.token)
        assertEquals("María Vargas", almacen.sesion!!.nombre)
        assertEquals(ahora + 28_800_000, almacen.sesion!!.expiraEnMillis)
        assertEquals("juan.isla", api.recibidas.single().username)
    }

    @Test
    fun conCredencialesIncorrectasNoGuardaNada() = runTest {
        api.responder = { throw errorHttp(401) }

        val resultado = repositorio.iniciarSesion("juan.isla", "mala")

        assertEquals(ResultadoAcceso.Fallo(ErrorAcceso.CREDENCIALES), resultado)
        assertNull(almacen.sesion)
    }

    @Test
    fun sinConexionLoIndica() = runTest {
        api.responder = { throw IOException("sin red") }

        assertEquals(ResultadoAcceso.Fallo(ErrorAcceso.SIN_CONEXION), repositorio.iniciarSesion("juan.isla", "x"))
    }

    @Test
    fun otroErrorDeLaApiEsDesconocido() = runTest {
        api.responder = { throw errorHttp(500) }

        assertEquals(ResultadoAcceso.Fallo(ErrorAcceso.DESCONOCIDO), repositorio.iniciarSesion("juan.isla", "x"))
    }

    @Test
    fun soloElDuenoYElAdministradorEntranALaApp() = runTest {
        for (rol in listOf("OPERADOR", "REPORTES")) {
            api.responder = { token(rol) }

            assertEquals(ResultadoAcceso.Fallo(ErrorAcceso.ROL_NO_PERMITIDO), repositorio.iniciarSesion("u", "x"))
            assertNull(almacen.sesion)
        }
        api.responder = { token("ADMIN") }
        assertTrue(repositorio.iniciarSesion("u", "x") is ResultadoAcceso.Exito)
    }

    /** Valores límite del vencimiento: un milisegundo antes sigue vigente; justo al vencer, no. */
    @Test
    fun laSesionGuardadaSoloSirveMientrasEsteVigente() = runTest {
        almacen.sesion = Sesion("t", "juan.isla", "DUENO", expiraEnMillis = ahora + 1)
        assertEquals("juan.isla", repositorio.sesionVigente()?.username)

        almacen.sesion = Sesion("t", "juan.isla", "DUENO", expiraEnMillis = ahora)
        assertNull(repositorio.sesionVigente())
        assertNull("la sesión vencida se borra", almacen.sesion)
    }

    @Test
    fun alCerrarSesionSeBorraDelDispositivo() = runTest {
        repositorio.iniciarSesion("juan.isla", "clave-segura-123")

        repositorio.cerrarSesion()

        assertNull(almacen.sesion)
        assertNull(repositorio.sesionVigente())
    }
}
