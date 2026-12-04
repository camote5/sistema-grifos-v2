package com.tecsup.grifo.movil.ui.precios

import androidx.lifecycle.SavedStateHandle
import com.google.gson.JsonParseException
import com.tecsup.grifo.movil.datos.PanoramaRepository
import com.tecsup.grifo.movil.datos.PreciosRepository
import com.tecsup.grifo.movil.datos.Sesion
import com.tecsup.grifo.movil.datos.remoto.dto.ProductoDto
import com.tecsup.grifo.movil.datos.remoto.dto.SenalDto
import com.tecsup.grifo.movil.prueba.AlmacenEnMemoria
import com.tecsup.grifo.movil.prueba.PanoramaApiFalsa
import com.tecsup.grifo.movil.prueba.ProductosApiFalsa
import com.tecsup.grifo.movil.prueba.ReglaDispatcherPrincipal
import com.tecsup.grifo.movil.prueba.calculoDePrueba
import com.tecsup.grifo.movil.prueba.errorHttp
import com.tecsup.grifo.movil.prueba.panoramaDeJson
import com.tecsup.grifo.movil.prueba.panoramaDePrueba
import com.tecsup.grifo.movil.prueba.precioDeEstacion
import java.io.IOException
import java.math.BigDecimal
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Precios: lo que propone ms-precios frente al vigente, sus errores (nunca rompen la pantalla) y «Mercado hoy». */
class PropuestaDePreciosTest {

    @get:Rule
    val principal = ReglaDispatcherPrincipal()

    private val api = ProductosApiFalsa().apply {
        productos = { listOf(ProductoDto(1, "REG", "Regular", null, clave = "GASOHOL_REGULAR"), ProductoDto(2, "DB5", "Diésel B5", null, clave = "DIESEL_B5_S50"),
            ProductoDto(3, "GNV", "GNV", null, clave = null)) }
        porEstacion = { id ->
            val precio = when (id) { 1 -> "17.33"; 2 -> "21.81"; else -> "3.10" }
            listOf(precioDeEstacion(1, "E01", precio), precioDeEstacion(2, "E02", precio, "EMPRESA"))
        }
    }
    private val panoramaApi = PanoramaApiFalsa()
    private val almacen = AlmacenEnMemoria(Sesion("t", "maria", "DUENO", Long.MAX_VALUE))
    private val viewModel by lazy {
        PreciosViewModel(PreciosRepository(api, almacen), SavedStateHandle(), PanoramaRepository(panoramaApi, almacen)) { Instant.parse("2026-12-04T15:00:00Z") }
    }

    private fun estado() = viewModel.estado.value
    private fun fila(nombre: String) = estado().vigentes.first { it.producto == nombre }

    @Test
    fun cuandoCoincidenLoDiceYTraeCostoYLista() {
        api.calculos = { sede, _ -> listOf(calculoDePrueba(10, sede, "GASOHOL_REGULAR", "17.330", costo = "14.10", lista = "2026-118")) }
        val propuesta = estado().propuestaDe(fila("Regular"))!!
        assertTrue(propuesta.coincide)
        assertEquals(0, propuesta.diferencia.signum())
        assertEquals("PUBLICADO", propuesta.resultado)
        assertEquals(BigDecimal("14.10"), propuesta.costo)
        assertEquals("2026-118", propuesta.lista)
        assertEquals(listOf("E01|60"), api.consultasDeCalculos)
    }

    @Test
    fun tomaElCalculoMasRecienteYSiQuedoRetenidoTraeSuMotivoYLaDiferencia() {
        api.calculos = { sede, _ ->
            listOf(
                calculoDePrueba(12, sede, "GASOHOL_REGULAR", "17.90", "RETENIDO", motivo = "Sube más del 5 % permitido"),
                calculoDePrueba(11, sede, "DIESEL_B5_S50", "21.81"),
                calculoDePrueba(9, sede, "GASOHOL_REGULAR", "17.33"),
            )
        }
        val propuesta = estado().propuestaDe(fila("Regular"))!!
        assertTrue(propuesta.retenido)
        assertEquals("Sube más del 5 % permitido", propuesta.motivo)
        assertEquals(BigDecimal("17.90"), propuesta.precio)
        // vigente − propuesto: la sede cobra 0.57 menos de lo que propone ms-precios.
        assertEquals(BigDecimal("-0.57"), propuesta.diferencia)
        assertFalse(propuesta.coincide)
        assertTrue(estado().propuestaDe(fila("Diésel B5"))!!.coincide)
    }

    @Test
    fun sinCalculoOSinClaveOSinPrecioNoHayPropuestaPeroLaListaEstaLista() {
        api.calculos = { sede, _ -> listOf(calculoDePrueba(5, sede, "DIESEL_B5_S50", null)) }
        assertEquals(EstadoDePropuesta.LISTA, estado().propuestasDeLaSede!!.estado)
        assertNull(estado().propuestaDe(fila("Regular")))   // sin cálculo
        assertNull(estado().propuestaDe(fila("Diésel B5"))) // cálculo sin precio (sin costo en la lista)
        assertNull(estado().propuestaDe(fila("GNV")))       // sin clave del catálogo
    }

    @Test
    fun conUn404De_msPreciosLosPreciosSiguenYLaPropuestaNoEstaDisponible() {
        api.calculos = { _, _ -> throw errorHttp(404) }
        assertNull(estado().error)
        assertEquals(3, estado().vigentes.size)
        assertEquals(EstadoDePropuesta.NO_DISPONIBLE, estado().propuestasDeLaSede!!.estado)
        assertNull(estado().propuestaDe(fila("Regular")))
    }

    @Test
    fun conUn5xxUnCuerpoIlegibleOSinRedTampocoSeRompe() {
        listOf<() -> Nothing>({ throw errorHttp(503) }, { throw JsonParseException("basura") }, { throw IOException("sin red") }).forEach { falla ->
            api.calculos = { _, _ -> falla() }
            val vm = PreciosViewModel(PreciosRepository(api, almacen), SavedStateHandle()) { Instant.parse("2026-12-04T15:00:00Z") }
            assertNull(vm.estado.value.error)
            assertEquals(EstadoDePropuesta.NO_DISPONIBLE, vm.estado.value.propuestasDeLaSede!!.estado)
        }
    }

    @Test
    fun alCambiarDeSedeSePidenLosCalculosDeEsaSedeYNoSeMezclan() {
        api.calculos = { sede, _ -> listOf(calculoDePrueba(1, sede, "GASOHOL_REGULAR", if (sede == "E01") "17.33" else "17.50")) }
        estado()
        viewModel.elegirSede(2)
        assertEquals(listOf("E01|60", "E02|60"), api.consultasDeCalculos)
        assertEquals("E02", estado().propuestasDeLaSede!!.sede)
        assertEquals(BigDecimal("-0.17"), estado().propuestaDe(fila("Regular"))!!.diferencia)
    }

    @Test
    fun elUltimoCalculoPorProductoEsElDeMayorId() {
        val ultimos = ultimoCalculoPorProducto(listOf(
            calculoDePrueba(3, "E01", "A", "1.00"), calculoDePrueba(7, "E01", "A", "2.00"), calculoDePrueba(5, "E01", "B", "3.00")))
        assertEquals(BigDecimal("2.00"), ultimos["A"]!!.precio)
        assertEquals(BigDecimal("3.00"), ultimos["B"]!!.precio)
    }

    @Test
    fun mercadoHoyMuestraLasSenalesDelPanoramaYDesapareceSiFalla() {
        panoramaApi.respuesta = {
            panoramaDePrueba().copy(senales = listOf(SenalDto("BRENT", BigDecimal("72.10"), "USD", null, BigDecimal("4.2"), 3, true),
                SenalDto("TC_VENTA", BigDecimal("3.751"), "PEN", null, BigDecimal("-0.3"), 7, true)))
        }
        assertEquals(listOf("BRENT", "TC_VENTA"), estado().mercado!!.map { it.tipo })

        panoramaApi.respuesta = { throw errorHttp(404) }
        val sinPanorama = PreciosViewModel(PreciosRepository(api, almacen), SavedStateHandle(), PanoramaRepository(panoramaApi, almacen)) { Instant.EPOCH }
        assertNull(sinPanorama.estado.value.mercado)
        assertNotNull(sinPanorama.estado.value.vigentes.firstOrNull())

        panoramaApi.respuesta = { panoramaDePrueba(disponible = false) }
        val noDisponible = PreciosViewModel(PreciosRepository(api, almacen), SavedStateHandle(), PanoramaRepository(panoramaApi, almacen)) { Instant.EPOCH }
        assertNull(noDisponible.estado.value.mercado)
    }

    @Test
    fun elEstadoDelCalculoTieneTextoSoloSiLaAppLoConoce() {
        assertNotNull(textoDeResultado("PUBLICADO"))
        assertNotNull(textoDeResultado("RETENIDO"))
        assertNotNull(textoDeResultado("FORZADO"))
        assertNotNull(textoDeResultado("PENDIENTE"))
        assertNull(textoDeResultado("OTRO"))
    }

    /** El panorama tal como lo respondió el centro de la demo el 04/12/26 (señales del teléfono del supervisor). */
    @Test
    fun elPanoramaRealDelCentroDaLasTresSenalesDeMercadoHoy() {
        panoramaApi.respuesta = {
            panoramaDeJson("""{"disponible":true,"consultadoEn":"2026-12-04T08:30:00-05:00","desactualizado":false,
                "senales":[{"tipo":"BRENT","valor":90.56,"unidad":"USD","fechaDato":"2026-12-04T08:21:26-05:00","variacionPct":-1.4,"dias":3,"vigente":true},
                {"tipo":"WTI","valor":86.10,"unidad":"USD","fechaDato":"2026-12-04T08:21:26-05:00","variacionPct":-1.1,"dias":3,"vigente":true},
                {"tipo":"TC_VENTA","valor":3.477,"unidad":"PEN","fechaDato":"2026-12-04T08:00:00-05:00","variacionPct":0.2,"dias":7,"vigente":true}],
                "pronostico":null,"alertas":[]}""")
        }
        val mercado = estado().mercado!!
        assertEquals(listOf("BRENT", "WTI", "TC_VENTA"), mercado.map { it.tipo })
        assertEquals(BigDecimal("90.56"), mercado[0].valor)
        assertEquals(BigDecimal("3.477"), mercado[2].valor)
        // La tarjeta conoce los tres tipos: ninguno se descarta al dibujarla.
        assertTrue(mercado.all { nombreDeSenal(it.tipo) != null })
        assertNull(nombreDeSenal("OTRO"))
        // Llega después que los precios, que ya se ven.
        assertEquals(3, estado().vigentes.size)
    }
}
