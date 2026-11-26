package com.tecsup.grifo.movil.datos

import com.tecsup.grifo.movil.prueba.AlmacenEnMemoria
import com.tecsup.grifo.movil.prueba.EstacionesApiFalsa
import com.tecsup.grifo.movil.prueba.MonitoreoApiFalsa
import com.tecsup.grifo.movil.prueba.errorHttp
import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Monitoreo de la app del dueño. Criterios: el resumen y la estación llegan; un
 * 401 borra la sesión; sin red se informa; una regla de la API trae su mensaje.
 */
class MonitoreoRepositoryTest {

    private val api = MonitoreoApiFalsa()
    private val estaciones = EstacionesApiFalsa()
    private val almacen = AlmacenEnMemoria(com.tecsup.grifo.movil.datos.Sesion("t", "maria", "DUENO", Long.MAX_VALUE))
    private val repositorio = MonitoreoRepository(api, estaciones, almacen)

    @Test
    fun laEstacionLlega() = runTest {
        val resultado = repositorio.estacion(1) as Resultado.Exito
        assertEquals("Los Olivos", resultado.dato.nombre)
    }

    @Test
    fun unaSesionVencidaSeBorraDelDispositivo() = runTest {
        api.resumen = { throw errorHttp(401) }
        assertEquals(Resultado.Fallo(ErrorCarga.SESION_VENCIDA, codigo = 401), repositorio.resumen())
        assertNull(almacen.sesion)
    }

    @Test
    fun sinRedSeInformaSinConexion() = runTest {
        api.resumen = { throw IOException("sin red") }
        assertEquals(Resultado.Fallo(ErrorCarga.SIN_CONEXION), repositorio.resumen())
    }

    @Test
    fun unaReglaDeLaApiTraeSuMensaje() = runTest {
        estaciones.bloqueo = { _, _ -> throw errorHttp(422, "Indica el motivo del bloqueo") }
        val resultado = repositorio.cambiarBloqueo(1, true, null)
        assertEquals(Resultado.Fallo(ErrorCarga.REGLA, "Indica el motivo del bloqueo", 422), resultado)
    }

    @Test
    fun elBloqueoLlegaALaApi() = runTest {
        assertTrue(repositorio.cambiarBloqueo(1, true, "Fuga") is Resultado.Exito)
        assertEquals("Fuga", estaciones.bloqueos.single().second.motivo)
    }
}
