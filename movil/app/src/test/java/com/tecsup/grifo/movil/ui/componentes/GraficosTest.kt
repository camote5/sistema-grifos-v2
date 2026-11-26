package com.tecsup.grifo.movil.ui.componentes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GraficosTest {

    @Test
    fun elTrazoEsEscalonadoYTerminaEnElBordeDerecho() {
        val puntos = listOf(PuntoDeEscalon(0, 10f), PuntoDeEscalon(50, 20f))
        val trazo = trazoDeEscalones(puntos, 0, 100, 10f, 20f)
        assertEquals(listOf(0f to 1f, 0.5f to 1f, 0.5f to 0f, 1f to 0f), trazo)
    }

    @Test
    fun sinPuntosNoHayTrazo() {
        assertTrue(trazoDeEscalones(emptyList(), 0, 100, 0f, 1f).isEmpty())
    }

    @Test
    fun unPrecioUnicoEsUnaLineaRecta() {
        val trazo = trazoDeEscalones(listOf(PuntoDeEscalon(0, 5f)), 0, 100, 5f, 5f)
        assertEquals(2, trazo.size)
        assertEquals(trazo[0].second, trazo[1].second)
    }
}
