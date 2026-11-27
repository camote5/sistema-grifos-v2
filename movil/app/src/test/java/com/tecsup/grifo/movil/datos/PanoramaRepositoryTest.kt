package com.tecsup.grifo.movil.datos

import com.google.gson.JsonSyntaxException
import com.tecsup.grifo.movil.prueba.AlmacenEnMemoria
import com.tecsup.grifo.movil.prueba.PanoramaApiFalsa
import com.tecsup.grifo.movil.prueba.errorHttp
import com.tecsup.grifo.movil.prueba.panoramaDeJson
import java.io.IOException
import java.math.BigDecimal
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Panorama de precios: llega tal cual; todo lo que no sea un panorama legible es un Fallo, y el 401 cierra la sesión. */
class PanoramaRepositoryTest {

    private val api = PanoramaApiFalsa()
    private val almacen = AlmacenEnMemoria(Sesion("t", "maria", "DUENO", Long.MAX_VALUE))
    private val control = ControlDeSesion()
    private val repositorio = PanoramaRepository(api, almacen, control)

    private val completo = """
        {"disponible":true,"consultadoEn":"2026-11-26T09:30:00-05:00","desactualizado":false,"generadoEn":"2026-11-26T09:29:00-05:00",
         "campoNuevo":{"x":1},
         "senales":[{"tipo":"BRENT","valor":94.36,"unidad":"USD","fechaDato":"2026-11-26","variacionPct":6.1,"dias":3,"vigente":true}],
         "pronostico":{"resultado":"SUBIDA_PROBABLE","titulo":"Próxima lista: probable subida",
           "condiciones":[{"texto":"Brent en 3 días > 4 %","valorHoy":"6.1","cumple":true},{"texto":"Sin dato","valorHoy":null,"cumple":null}],
           "aciertos":9,"repasadas":12,"aciertoPct":75.0,"rangoMin":0.30,"rangoMax":0.60,"productoDelRango":"Regular"},
         "alertas":[{"tipo":"CALCULO_RETENIDO","gravedad":"ALTA","titulo":"Retenido","detalle":"d","sede":"E02","producto":"PREMIUM","productoDelRango":"Premium","desde":"2026-11-26T06:10:00-05:00"}]}
    """

    @Test
    fun elPanoramaLlegaConSusCifrasExactasYSeIgnoranLosCamposDesconocidos() = runTest {
        api.respuesta = { panoramaDeJson(completo) }
        val panorama = (repositorio.panorama() as Resultado.Exito).dato
        assertTrue(panorama.disponible)
        assertFalse(panorama.desactualizado)
        assertEquals(BigDecimal("75.0"), panorama.pronostico!!.aciertoPct)
        assertEquals(BigDecimal("0.30"), panorama.pronostico!!.rangoMin)
        assertEquals(listOf(true, null), panorama.pronostico!!.condiciones.map { it.cumple })
        assertEquals("ALTA", panorama.alertas.single().gravedad)
        assertEquals("PREMIUM", panorama.alertas.single().producto)
    }

    @Test
    fun loQueFaltaSeTomaComoNuloOListaVacia() = runTest {
        api.respuesta = { panoramaDeJson("""{"disponible":true,"alertas":null}""") }
        val panorama = (repositorio.panorama() as Resultado.Exito).dato
        assertNull(panorama.pronostico)
        assertTrue(panorama.alertas.isEmpty())
        assertTrue(panorama.senales.isEmpty())
        assertFalse(panorama.desactualizado)
    }

    @Test
    fun conLaRutaAusenteOSinImplementarEsUnFalloSinMensaje() = runTest {
        for (codigo in listOf(404, 501, 500)) {
            api.respuesta = { throw errorHttp(codigo) }
            val fallo = repositorio.panorama() as Resultado.Fallo
            assertEquals(ErrorCarga.DESCONOCIDO, fallo.error)
            assertNull(fallo.mensaje)
        }
        assertEquals("t", almacen.sesion!!.token)
    }

    @Test
    fun unCuerpoVacioONuloEsUnFalloYNoCierraLaApp() = runTest {
        api.respuesta = { null }
        assertEquals(ErrorCarga.DESCONOCIDO, (repositorio.panorama() as Resultado.Fallo).error)
    }

    /** Visto en el teléfono con un 204: Retrofit no entrega null, lanza esta excepción aunque el tipo admita nulo. */
    @Test
    fun el204DeRetrofitEsUnFalloYNoCierraLaApp() = runTest {
        api.respuesta = { throw KotlinNullPointerException("Response from PanoramaApi.panorama was null") }
        assertEquals(ErrorCarga.DESCONOCIDO, (repositorio.panorama() as Resultado.Fallo).error)
    }

    @Test
    fun unCuerpoIlegibleEsUnFallo() = runTest {
        api.respuesta = { throw JsonSyntaxException("no es JSON") }
        assertEquals(ErrorCarga.DESCONOCIDO, (repositorio.panorama() as Resultado.Fallo).error)
    }

    @Test
    fun sinRedEsUnFallo() = runTest {
        api.respuesta = { throw IOException("sin red") }
        assertEquals(ErrorCarga.SIN_CONEXION, (repositorio.panorama() as Resultado.Fallo).error)
    }

    @Test
    fun con401LaSesionSeBorraYSeAvisaUnaVez() = runTest {
        api.respuesta = { throw errorHttp(401) }
        assertEquals(ErrorCarga.SESION_VENCIDA, (repositorio.panorama() as Resultado.Fallo).error)
        assertNull(almacen.sesion)
    }

    private fun leer(json: String) = runBlocking {
        api.respuesta = { panoramaDeJson(json) }
        (repositorio.panorama() as Resultado.Exito).dato
    }

    @Test
    fun losElementosNulosDentroDeLasListasSeDescartan() {
        val p = leer("""{"disponible":true,"alertas":[null,{"tipo":"X","gravedad":"ALTA"}],"senales":[null],
            "pronostico":{"condiciones":[null,{"texto":"a","cumple":true}]}}""")
        assertEquals(1, p.alertas.size)
        assertTrue(p.senales.isEmpty())
        assertEquals(1, p.pronostico!!.condiciones.size)
    }

    @Test
    fun laListaDeAlertasSoloConNulosQuedaVacia() {
        assertTrue(leer("""{"disponible":true,"alertas":[null]}""").alertas.isEmpty())
    }

    @Test
    fun senalesNulasYCondicionesNulasQuedanVacias() {
        val p = leer("""{"disponible":true,"senales":null,"pronostico":{"condiciones":null}}""")
        assertTrue(p.senales.isEmpty())
        assertTrue(p.pronostico!!.condiciones.isEmpty())
    }
}
