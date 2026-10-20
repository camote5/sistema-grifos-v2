package com.tecsup.grifo.movil.datos

import com.tecsup.grifo.movil.datos.remoto.DespachoDto
import com.tecsup.grifo.movil.prueba.AlmacenEnMemoria
import com.tecsup.grifo.movil.prueba.DespachoApiFalsa
import com.tecsup.grifo.movil.prueba.errorConDetalle
import com.tecsup.grifo.movil.prueba.errorHttp
import java.io.IOException
import java.math.BigDecimal
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pruebas de GRIFO-38 (parte app) sobre DespachoRepository. Criterios de aceptación:
 * 1. El despacho se envía a la API y la app recibe la confirmación con precio y monto.
 * 2. Reenviar el mismo despacho no lo duplica.
 * 3. Si la API lo rechaza, la app muestra el motivo que da la API.
 */
class DespachoRepositoryTest {

    private val api = DespachoApiFalsa()
    private val almacen = AlmacenEnMemoria(sesion = Sesion("t", "juan.isla", "PLAYERO", Long.MAX_VALUE))
    private val repositorio = DespachoRepository(api, almacen)

    @Test
    fun alEnviarUnDespachoRecibeLaConfirmacionDeLaApi() = runTest {
        val resultado = repositorio.registrar("uuid-1", 7, BigDecimal("10.5"))

        val despacho = (resultado as ResultadoDespacho.Registrado).despacho
        assertEquals(BigDecimal("178.50"), despacho.monto)
        assertEquals("uuid-1", api.recibidos.single().uuidDispositivo)
        assertEquals(BigDecimal("10.5"), api.recibidos.single().galones)
    }

    @Test
    fun reenviarElMismoUuidNoDuplica() = runTest {
        repositorio.registrar("uuid-1", 7, BigDecimal("10.5"))
        repositorio.registrar("uuid-1", 7, BigDecimal("10.5"))

        assertEquals(2, api.recibidos.size)
        assertEquals(1, api.guardados.size)
    }

    @Test
    fun unRechazoDeLaApiTraeSuMotivo() = runTest {
        api.falla = { throw errorConDetalle(422, "Tu usuario no está vinculado a un trabajador") }

        val resultado = repositorio.registrar("uuid-1", 7, BigDecimal("10.5"))

        assertEquals(ResultadoDespacho.ReglaDeNegocio("Tu usuario no está vinculado a un trabajador"), resultado)
    }

    @Test
    fun unTokenVencidoCierraLaSesion() = runTest {
        api.falla = { throw errorHttp(401) }

        assertEquals(ResultadoDespacho.Fallo(ErrorCarga.SESION_VENCIDA), repositorio.registrar("u", 7, BigDecimal.ONE))
        assertNull(almacen.sesion)
    }

    @Test
    fun sinConexionLoIndica() = runTest {
        api.falla = { throw IOException("sin red") }

        assertEquals(ResultadoDespacho.Fallo(ErrorCarga.SIN_CONEXION), repositorio.registrar("u", 7, BigDecimal.ONE))
    }

    @Test
    fun losDespachosDeHoySoloSonLosDeLasManguerasDelPuesto() = runTest {
        repositorio.registrar("a", 7, BigDecimal.ONE)
        repositorio.registrar("b", 8, BigDecimal.ONE)
        repositorio.registrar("c", 9, BigDecimal.ONE)

        val deHoy = (repositorio.deHoy(setOf(7, 9)) as Resultado.Exito<List<DespachoDto>>).datos

        assertEquals(listOf("c", "a"), deHoy.map { it.uuidDispositivo })
        assertTrue(deHoy.none { it.mangueraId == 8 })
    }
}
