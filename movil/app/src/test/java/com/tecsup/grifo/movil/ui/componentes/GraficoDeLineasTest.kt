package com.tecsup.grifo.movil.ui.componentes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** El trazo de las líneas por día: proporciones de dibujo, nunca NaN ni fuera del cuadro. */
class GraficoDeLineasTest {

    @Test
    fun losPuntosSeRepartenDePuntaAPuntaConLaAlturaInvertida() {
        val puntos = puntosDeLinea(listOf(0f, 0.5f, 1f))
        assertEquals(listOf(0f to 1f, 0.5f to 0.5f, 1f to 0f), puntos)
    }

    @Test
    fun unSoloDiaVaAlCentro() {
        assertEquals(listOf(0.5f to 0f), puntosDeLinea(listOf(1f)))
    }

    @Test
    fun sinValoresNoHayPuntos() {
        assertTrue(puntosDeLinea(emptyList()).isEmpty())
    }

    @Test
    fun unaProporcionFueraDeRangoSeAcotaAlCuadro() {
        assertEquals(listOf(0f to 0f, 1f to 1f), puntosDeLinea(listOf(1.7f, -0.2f)))
    }

    @Test
    fun unNaNSeTomaComoCero() {
        assertEquals(1f, puntosDeLinea(listOf(Float.NaN, 0f)).first().second, 0f)
    }
}
