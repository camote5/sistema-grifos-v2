package com.tecsup.grifo.movil.datos

import com.tecsup.grifo.movil.prueba.AlmacenEnMemoria
import com.tecsup.grifo.movil.prueba.ProductosApiFalsa
import com.tecsup.grifo.movil.prueba.errorHttp
import com.tecsup.grifo.movil.prueba.precioDeEstacion
import com.tecsup.grifo.movil.prueba.precioHistorico
import java.io.IOException
import java.math.BigDecimal
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Precios del dueño: el precio de cada estación con su origen, el historial (de la empresa o de una
 * estación) y el cambio de precio; los errores de la API traen su mensaje y su código HTTP.
 */
class PreciosRepositoryTest {

    private val api = ProductosApiFalsa()
    private val almacen = AlmacenEnMemoria(Sesion("t", "maria", "DUENO", Long.MAX_VALUE))
    private val repositorio = PreciosRepository(api, almacen)

    @Test
    fun losCombustiblesLlegan() = runTest {
        val resultado = repositorio.productos() as Resultado.Exito
        assertEquals("Gasohol 90", resultado.dato.single().nombre)
    }

    @Test
    fun elPrecioDeCadaEstacionLlegaConSuOrigen() = runTest {
        api.porEstacion = { listOf(precioDeEstacion(1, "E01", "17.33"), precioDeEstacion(2, "E02", "17.10", "EMPRESA")) }
        val filas = (repositorio.preciosPorEstacion(1) as Resultado.Exito).dato
        assertEquals(listOf("E01", "E02"), filas.map { it.estacionCodigo })
        assertEquals(BigDecimal("17.33"), filas[0].precio)
        assertEquals(listOf("ESTACION", "EMPRESA"), filas.map { it.origen })
    }

    @Test
    fun elHistorialSePideDeLaEstacionElegida() = runTest {
        api.deHistorial = { _, estacion -> if (estacion == 2) listOf(precioHistorico("17.10", "2026-11-19T06:10:00-05:00", true)) else emptyList() }
        val deLaEstacion = (repositorio.historial(1, 2) as Resultado.Exito).dato
        val deLaEmpresa = (repositorio.historial(1, null) as Resultado.Exito).dato
        assertEquals(1, deLaEstacion.size)
        assertTrue(deLaEmpresa.isEmpty())
        assertEquals(listOf(1 to 2, 1 to null), api.historiales)
    }

    @Test
    fun elPrecioDelDuenoLlegaAMsPreciosConSedeClaveYMotivo() = runTest {
        assertTrue(repositorio.fijarPrecio("E01", "GASOHOL_REGULAR", BigDecimal("17.10"), "Sin lista por el feriado", false, null) is Resultado.Exito)
        val enviado = api.precios.single()
        assertEquals(listOf("E01", "GASOHOL_REGULAR", "Sin lista por el feriado"), listOf(enviado.sede, enviado.producto, enviado.motivo))
        assertEquals(BigDecimal("17.10"), enviado.precio)
        assertEquals(null, enviado.confirmado)   // sin confirmar no viaja el campo
    }

    @Test
    fun un409DePreciosTraeSuMensajeSuCodigoYQueComprobacionFalta() = runTest {
        api.precio = { throw errorHttp(409, "Vas a subir GASOHOL_REGULAR en E01 de S/ 17.33 a S/ 19.00 (+9.6 %). ¿Confirmas?", "CONFIRMAR") }
        val fallo = repositorio.fijarPrecio("E01", "GASOHOL_REGULAR", BigDecimal("19.00"), "Sin lista por el feriado", false, null) as Resultado.Fallo
        assertEquals(ErrorCarga.REGLA, fallo.error)
        assertEquals("Vas a subir GASOHOL_REGULAR en E01 de S/ 17.33 a S/ 19.00 (+9.6 %). ¿Confirmas?", fallo.mensaje)
        assertEquals(409, fallo.codigo)
        assertEquals("CONFIRMAR", fallo.confirmacion)
    }

    @Test
    fun unaSesionVencidaSeBorraDelDispositivo() = runTest {
        api.porEstacion = { throw errorHttp(401) }
        assertEquals(ErrorCarga.SESION_VENCIDA, (repositorio.preciosPorEstacion(1) as Resultado.Fallo).error)
        assertNull(almacen.sesion)
    }

    @Test
    fun sinRedSeInformaSinConexion() = runTest {
        api.deHistorial = { _, _ -> throw IOException("sin red") }
        assertEquals(ErrorCarga.SIN_CONEXION, (repositorio.historial(1, null) as Resultado.Fallo).error)
    }
}
