package com.tecsup.grifo.movil.ui.asistente

import com.tecsup.grifo.movil.R
import com.tecsup.grifo.movil.prueba.panoramaDePrueba
import com.tecsup.grifo.movil.prueba.pronosticoDePrueba
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Qué texto se muestra en cada caso del panorama: la pantalla solo dibuja lo que estas funciones deciden. */
class TextosDePreciosTest {

    @Test
    fun conHistorialSeDiceElPorcentajeQueLlegaSinCerosDeMas() {
        val t = lineaDeHistorial(pronosticoDePrueba(aciertos = 9, repasadas = 12, aciertoPct = "75.0"))
        assertEquals(R.plurals.pronostico_acierto, t.id)
        assertEquals(12, t.cantidad)
        assertEquals(listOf<Any>(9, 12, "75"), t.args)
        assertEquals(listOf<Any>(12, 12, "100"), lineaDeHistorial(pronosticoDePrueba(12, 12, "100.0")).args)
    }

    @Test
    fun sinPorcentajeDeLaApiNuncaSeDibujaUnPorcentaje() {
        val sin = lineaDeHistorial(pronosticoDePrueba(aciertos = 2, repasadas = 3, aciertoPct = null))
        assertEquals(R.string.pronostico_sin_historial, sin.id)
        assertNull(sin.cantidad)
        assertEquals(emptyList<Any>(), sin.args)
        // Aunque llegue un porcentaje suelto, sin aciertos o sin repasadas no hay historial que contar.
        assertEquals(R.string.pronostico_sin_historial, lineaDeHistorial(pronosticoDePrueba(aciertos = null, repasadas = 12, aciertoPct = "75.0")).id)
        assertEquals(R.string.pronostico_sin_historial, lineaDeHistorial(pronosticoDePrueba(aciertos = 9, repasadas = null, aciertoPct = "75.0")).id)
    }

    @Test
    fun laGravedadSeDiceConTextoYLaDesconocidaEsNeutra() {
        assertEquals(R.string.alerta_etiqueta_alta, etiquetaDeGravedad("ALTA"))
        assertEquals(R.string.alerta_etiqueta_alta, etiquetaDeGravedad("alta"))
        assertEquals(R.string.alerta_etiqueta_media, etiquetaDeGravedad("MEDIA"))
        assertEquals(R.string.alerta_etiqueta_baja, etiquetaDeGravedad("BAJA"))
        assertEquals(R.string.alerta_etiqueta_neutra, etiquetaDeGravedad("CRITICA"))
        assertEquals(R.string.alerta_etiqueta_neutra, etiquetaDeGravedad(null))
    }

    @Test
    fun cadaCondicionDiceSiSeCumpleNoSeCumpleOSinDato() {
        assertEquals(R.string.pronostico_se_cumple, estadoDeCondicion(true))
        assertEquals(R.string.pronostico_no_se_cumple, estadoDeCondicion(false))
        assertEquals(R.string.pronostico_sin_dato, estadoDeCondicion(null))
    }

    @Test
    fun elAvisoDeDesactualizadoLlevaLaHoraOUnTextoDeRespaldo() {
        assertNull(avisoDeDesactualizado(panoramaDePrueba(desactualizado = false)))
        val conHora = avisoDeDesactualizado(panoramaDePrueba(desactualizado = true))!!
        assertEquals(R.string.precios_dato_de, conHora.id)
        assertEquals(listOf<Any>("09:29"), conHora.args)
        val sinHora = avisoDeDesactualizado(panoramaDePrueba(desactualizado = true).copy(generadoEn = null))!!
        assertEquals(R.string.precios_dato_desactualizado, sinHora.id)
        assertEquals(R.string.precios_dato_desactualizado, avisoDeDesactualizado(panoramaDePrueba(desactualizado = true).copy(generadoEn = "ayer"))!!.id)
    }

    @Test
    fun elRangoLlevaElProductoSoloSiLlega() {
        val con = textoDelRango(pronosticoDePrueba())!!
        assertEquals(R.string.pronostico_rango, con.id)
        assertEquals(listOf<Any>("Regular", "+ S/ 0.30", "+ S/ 0.60"), con.args)
        val sin = textoDelRango(pronosticoDePrueba().copy(productoDelRango = null))!!
        assertEquals(R.string.pronostico_rango_sin_producto, sin.id)
        assertEquals(listOf<Any>("+ S/ 0.30", "+ S/ 0.60"), sin.args)
        assertEquals(R.string.pronostico_rango_sin_producto, textoDelRango(pronosticoDePrueba().copy(productoDelRango = "  "))!!.id)
        assertNull(textoDelRango(pronosticoDePrueba().copy(rangoMin = null)))
    }

    @Test
    fun elSignoDelMontoEsSoloFormato() {
        assertEquals("+ S/ 0.30", conSigno(BigDecimal("0.30")))
        assertEquals("− S/ 0.30", conSigno(BigDecimal("-0.30")))
        assertEquals("S/ 0.00", conSigno(BigDecimal("0.00")))
    }
}
