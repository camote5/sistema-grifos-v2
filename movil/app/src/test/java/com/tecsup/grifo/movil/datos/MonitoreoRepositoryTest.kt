package com.tecsup.grifo.movil.datos

import com.tecsup.grifo.movil.prueba.AlmacenEnMemoria
import com.tecsup.grifo.movil.prueba.MonitoreoApiFalsa
import com.tecsup.grifo.movil.prueba.errorHttp
import java.io.IOException
import java.math.BigDecimal
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Monitoreo de la app del dueño. Criterios: el resumen y la estación llegan con los precios; un
 * 401 borra la sesión; sin red se informa; una regla de la API trae su mensaje.
 */
class MonitoreoRepositoryTest {

    private val api = MonitoreoApiFalsa()
    private val almacen = AlmacenEnMemoria(com.tecsup.grifo.movil.datos.Sesion("t", "maria", "DUENO", Long.MAX_VALUE))
    private val repositorio = MonitoreoRepository(api, almacen)

    @Test
    fun laEstacionLlegaConElPrecioDeCadaCombustible() = runTest {
        val resultado = repositorio.estacion(1) as Resultado.Exito
        assertEquals("Los Olivos", resultado.dato.estacion.nombre)
        assertEquals(BigDecimal("16.90"), resultado.dato.precios["Gasohol 90"]?.precioVigente)
    }

    @Test
    fun unaSesionVencidaSeBorraDelDispositivo() = runTest {
        api.resumen = { throw errorHttp(401) }
        assertEquals(Resultado.Fallo(ErrorCarga.SESION_VENCIDA), repositorio.resumen())
        assertNull(almacen.sesion)
    }

    @Test
    fun sinRedSeInformaSinConexion() = runTest {
        api.resumen = { throw IOException("sin red") }
        assertEquals(Resultado.Fallo(ErrorCarga.SIN_CONEXION), repositorio.resumen())
    }

    @Test
    fun unaReglaDeLaApiTraeSuMensaje() = runTest {
        api.bloqueo = { _, _ -> throw errorHttp(422, "Indica el motivo del bloqueo") }
        val resultado = repositorio.cambiarBloqueo(1, true, null)
        assertEquals(Resultado.Fallo(ErrorCarga.REGLA, "Indica el motivo del bloqueo"), resultado)
    }

    @Test
    fun elPrecioYElBloqueoLleganALaApi() = runTest {
        assertTrue(repositorio.cambiarPrecio(1, BigDecimal("17.10")) is Resultado.Exito)
        assertTrue(repositorio.cambiarBloqueo(1, true, "Fuga") is Resultado.Exito)
        assertEquals(BigDecimal("17.10"), api.precios.single().second.precio)
        assertEquals("Fuga", api.bloqueos.single().second.motivo)
    }
}
