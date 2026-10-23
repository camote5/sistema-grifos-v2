package com.tecsup.grifo.movil.ui.componentes

import org.junit.Assert.assertEquals
import org.junit.Test

/** Las ventas de días anteriores se mezclan con las de hoy: cada marca de tiempo lleva su fecha. */
class FormatoTest {

    @Test
    fun laFechaHoraMuestraElDiaYLaHoraDeLima() {
        assertEquals("20/10/2026 22:12:54", Formato.fechaHora("2026-10-20T22:12:54-05:00"))
    }

    @Test
    fun sinFechaNoMuestraNada() {
        assertEquals("", Formato.fechaHora(null))
        assertEquals("", Formato.fechaHora("2026-10-20"))
    }
}
