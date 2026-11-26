package com.tecsup.grifo.movil.ui.componentes

import com.tecsup.grifo.movil.datos.remoto.dto.VolumenDto
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Test

/** Las ventas de días anteriores se mezclan con las de hoy: cada marca de tiempo lleva su fecha. */
class FormatoTest {

    @Test
    fun laFechaHoraMuestraElDiaYLaHoraDeLima() {
        assertEquals("20/10/2026 22:12:54", Formato.fechaHora("2026-10-20T22:12:54-05:00"))
    }

    @Test
    fun losVolumenesSeMuestranPorUnidadSinSumarse() {
        val lista = listOf(VolumenDto("GAL", BigDecimal("1024.8")), VolumenDto("M3", BigDecimal("35.2")))
        assertEquals("1,024.80 gal · 35.20 m³", Formato.volumenes(lista, BigDecimal("1060.0")))
    }

    @Test
    fun sinDesgloseMuestraLosGalonesComoAntes() {
        assertEquals("300.00 gal", Formato.volumenes(null, BigDecimal("300")))
        assertEquals("m³", Formato.unidad("M3"))
        assertEquals("gal", Formato.unidad(null))
        assertEquals("litro", Formato.nombreDeUnidad("L"))
    }

    @Test
    fun sinFechaNoMuestraNada() {
        assertEquals("", Formato.fechaHora(null))
        assertEquals("", Formato.fechaHora("2026-10-20"))
    }

    @Test
    fun elPrecioSinSimboloLlevaDosDecimalesYSeparadorDeMiles() {
        assertEquals("17.30", Formato.precio(BigDecimal("17.3")))
        assertEquals("1,017.30", Formato.precio(BigDecimal("1017.3")))
        assertEquals("0.00", Formato.precio(null))
    }
}
