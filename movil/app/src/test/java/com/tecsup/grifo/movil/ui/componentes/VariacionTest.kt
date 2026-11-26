package com.tecsup.grifo.movil.ui.componentes

import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** La variación se dibuja con flecha y signo, no solo con color; sin dato, no se dibuja. */
class VariacionTest {

    @Test
    fun positivaSubeConFlechaVerde() {
        assertEquals(VariacionVista("▲", "4.8 %", Tono.EXITO), variacionDe(BigDecimal("4.8")))
    }

    @Test
    fun negativaBajaConFlechaNaranja() {
        assertEquals(VariacionVista("▼", "1.2 %", Tono.BAJA), variacionDe(BigDecimal("-1.2")))
    }

    @Test
    fun ceroNoLlevaFlecha() {
        assertEquals(VariacionVista("", "0.0 %", Tono.NEUTRO), variacionDe(BigDecimal.ZERO))
    }

    @Test
    fun unCambioQueRedondeaACeroNoLlevaFlecha() {
        assertEquals("", variacionDe(BigDecimal("0.04"))?.flecha)
    }

    @Test
    fun sinDatoNoSeDibuja() {
        assertNull(variacionDe(null))
    }
}
