package com.tecsup.grifo.movil.datos

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Los períodos de las estadísticas: el parámetro de cada endpoint, los límites (semana de lunes a domingo, como la
 * API), los rótulos, el paso al anterior y al siguiente, y que no se pueda avanzar al futuro.
 */
class PeriodoDeVentasTest {

    private val hoy = LocalDate.of(2026, 11, 26) // jueves, semana 48

    @Test
    fun cadaPeriodoPideSuEndpointConSuParametroExacto() {
        assertEquals("2026-11-26", PeriodoDeVentas.Dia(hoy).parametro())
        assertEquals("2026-W48", PeriodoDeVentas.Semana.de(hoy).parametro())
        assertEquals("2026-11", PeriodoDeVentas.Mes(2026, 11).parametro())
        assertEquals("2026-01", PeriodoDeVentas.Mes(2026, 1).parametro())
        assertEquals("2026-W05", PeriodoDeVentas.Semana(2026, 5).parametro())
    }

    @Test
    fun laSemanaVaDeLunesADomingo() {
        val semana = PeriodoDeVentas.Semana.de(hoy)
        assertEquals(LocalDate.of(2026, 11, 23), semana.desde())
        assertEquals(LocalDate.of(2026, 11, 29), semana.hasta())
        assertEquals(PeriodoDeVentas.Semana.de(LocalDate.of(2026, 11, 23)), PeriodoDeVentas.Semana.de(LocalDate.of(2026, 11, 29)))
    }

    @Test
    fun laSemanaQueCruzaDeAnioUsaElAnioISO() {
        // 2026 tiene 53 semanas: la 53 va del 28 de diciembre de 2026 al 3 de enero de 2027.
        val w53 = PeriodoDeVentas.Semana.de(LocalDate.of(2027, 1, 1))
        assertEquals(PeriodoDeVentas.Semana(2026, 53), w53)
        assertEquals("2026-W53", w53.parametro())
        assertEquals(LocalDate.of(2026, 12, 28), w53.desde())
        assertEquals(LocalDate.of(2027, 1, 3), w53.hasta())
        assertEquals(PeriodoDeVentas.Semana(2027, 1), w53.siguiente())
        assertEquals("2027-W01", w53.siguiente().parametro())
        assertEquals(PeriodoDeVentas.Semana(2026, 53), w53.siguiente().anterior())
        assertEquals(PeriodoDeVentas.Semana(2026, 52), w53.anterior())
        assertEquals(LocalDate.of(2027, 1, 4), PeriodoDeVentas.Semana(2027, 1).desde())
    }

    @Test
    fun elMesVaDelPrimeroAlUltimoDia() {
        assertEquals(LocalDate.of(2026, 2, 1), PeriodoDeVentas.Mes(2026, 2).desde())
        assertEquals(LocalDate.of(2026, 2, 28), PeriodoDeVentas.Mes(2026, 2).hasta())
        assertEquals(LocalDate.of(2028, 2, 29), PeriodoDeVentas.Mes(2028, 2).hasta())
        assertEquals(PeriodoDeVentas.Mes(2025, 12), PeriodoDeVentas.Mes(2026, 1).anterior())
        assertEquals(PeriodoDeVentas.Mes(2027, 1), PeriodoDeVentas.Mes(2026, 12).siguiente())
    }

    @Test
    fun elDiaPasaAlAnteriorYAlSiguiente() {
        assertEquals(PeriodoDeVentas.Dia(LocalDate.of(2026, 11, 25)), PeriodoDeVentas.Dia(hoy).anterior())
        assertEquals(PeriodoDeVentas.Dia(LocalDate.of(2026, 12, 1)), PeriodoDeVentas.Dia(LocalDate.of(2026, 11, 30)).siguiente())
        assertEquals(hoy, PeriodoDeVentas.Dia(hoy).desde())
        assertEquals(hoy, PeriodoDeVentas.Dia(hoy).hasta())
    }

    @Test
    fun losRotulosSonPartesQueLaPantallaEscribeConSusRecursos() {
        assertEquals(RotuloDePeriodo.Hoy, PeriodoDeVentas.Dia(hoy).rotulo(hoy))
        assertEquals(RotuloDePeriodo.Ayer, PeriodoDeVentas.Dia(hoy.minusDays(1)).rotulo(hoy))
        assertEquals(RotuloDePeriodo.DiaSuelto(LocalDate.of(2026, 10, 20)), PeriodoDeVentas.Dia(LocalDate.of(2026, 10, 20)).rotulo(hoy))
        assertEquals(RotuloDePeriodo.DeSemana(LocalDate.of(2026, 11, 23), LocalDate.of(2026, 11, 29)), PeriodoDeVentas.Semana.de(hoy).rotulo(hoy))
        assertEquals(RotuloDePeriodo.DeMes(2026, 11), PeriodoDeVentas.Mes(2026, 11).rotulo(hoy))
    }

    @Test
    fun laSemanaQueCruzaDeMesOdeAnioLlevaSusDosExtremos() {
        assertEquals(RotuloDePeriodo.DeSemana(LocalDate.of(2026, 11, 30), LocalDate.of(2026, 12, 6)),
            PeriodoDeVentas.Semana.de(LocalDate.of(2026, 12, 2)).rotulo(hoy))
        assertEquals(RotuloDePeriodo.DeSemana(LocalDate.of(2026, 12, 28), LocalDate.of(2027, 1, 3)), PeriodoDeVentas.Semana(2026, 53).rotulo(hoy))
    }

    @Test
    fun noDejaPasarAlFuturo() {
        assertFalse(PeriodoDeVentas.Dia(hoy).esFuturo(hoy))
        assertTrue(PeriodoDeVentas.Dia(hoy).siguiente().esFuturo(hoy))
        assertFalse(PeriodoDeVentas.Dia(hoy).puedeAvanzar(hoy))
        assertTrue(PeriodoDeVentas.Dia(hoy.minusDays(1)).puedeAvanzar(hoy))
        // La semana y el mes en curso son del presente, no del futuro; los siguientes sí.
        assertFalse(PeriodoDeVentas.Semana.de(hoy).esFuturo(hoy))
        assertFalse(PeriodoDeVentas.Semana.de(hoy).puedeAvanzar(hoy))
        assertTrue(PeriodoDeVentas.Semana.de(hoy).anterior().puedeAvanzar(hoy))
        assertFalse(PeriodoDeVentas.Mes(2026, 11).puedeAvanzar(hoy))
        assertTrue(PeriodoDeVentas.Mes(2026, 10).puedeAvanzar(hoy))
        // Una semana que empieza mañana ya es futura; también el primer día de un mes que aún no llegó.
        assertTrue(PeriodoDeVentas.Semana.de(hoy).siguiente().esFuturo(hoy))
        assertTrue(PeriodoDeVentas.Mes(2026, 12).esFuturo(hoy))
        assertFalse(PeriodoDeVentas.Mes(2026, 12).esFuturo(LocalDate.of(2026, 12, 1)))
    }

    @Test
    fun seGuardaYSeRecuperaPorSuCodigo() {
        listOf(PeriodoDeVentas.Dia(hoy), PeriodoDeVentas.Semana(2026, 53), PeriodoDeVentas.Mes(2026, 11)).forEach {
            assertEquals(it, PeriodoDeVentas.deCodigo(it.codigo()))
        }
        assertEquals(null, PeriodoDeVentas.deCodigo("basura"))
        assertEquals(null, PeriodoDeVentas.deCodigo(null))
    }
}
