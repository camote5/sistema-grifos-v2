package com.tecsup.grifo.movil.datos

import com.tecsup.grifo.movil.prueba.AlmacenEnMemoria
import com.tecsup.grifo.movil.prueba.ReportesApiFalsa
import com.tecsup.grifo.movil.prueba.errorHttp
import com.tecsup.grifo.movil.prueba.puntoDeSerie
import java.io.IOException
import java.math.BigDecimal
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Reportes del dueño: cada período pide su endpoint con el parámetro exacto, la serie por día y los errores de la API. */
class ReportesRepositoryTest {

    private val api = ReportesApiFalsa()
    private val almacen = AlmacenEnMemoria(Sesion("t", "maria", "DUENO", Long.MAX_VALUE))
    private val control = ControlDeSesion()
    private val repositorio = ReportesRepository(api, almacen, control)

    @Test
    fun cadaPeriodoPideSuEndpointConSuParametro() = runTest {
        repositorio.reporte(PeriodoDeVentas.Dia(LocalDate.of(2026, 11, 26)), null)
        repositorio.reporte(PeriodoDeVentas.Semana(2026, 53), 2)
        repositorio.reporte(PeriodoDeVentas.Semana(2027, 1), null)
        repositorio.reporte(PeriodoDeVentas.Mes(2026, 11), 1)
        assertEquals(listOf("diario|2026-11-26|null", "semanal|2026-W53|2", "semanal|2027-W01|null", "mensual|2026-11|1"), api.consultas)
    }

    @Test
    fun elReporteLlegaConSusMontosExactosYLaComparacion() = runTest {
        val reporte = (repositorio.reporte(PeriodoDeVentas.Semana(2026, 48), null) as Resultado.Exito).dato
        assertEquals(BigDecimal("264.00"), reporte.ventas.total)
        assertEquals(BigDecimal("88.00"), reporte.ventas.ticketPromedio)
        assertEquals(BigDecimal("6.2"), reporte.comparacion.variacionTotal)
        assertEquals("GAL", reporte.combustible.volumenes.single().unidad)
        assertEquals(BigDecimal("198.00"), reporte.ventas.porComprobante["BOLETA"])
    }

    @Test
    fun laSeriePideElRangoYLaEstacion() = runTest {
        api.serie = { _, _, _ -> listOf(puntoDeSerie("2026-11-24", 1, "E01", 3, "100.00")) }
        val filas = (repositorio.serie(LocalDate.of(2026, 11, 23), LocalDate.of(2026, 11, 29), 1) as Resultado.Exito).dato
        repositorio.serie(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30), null)
        assertEquals(listOf("serie|2026-11-23|2026-11-29|1", "serie|2026-11-01|2026-11-30|null"), api.consultas)
        assertEquals(BigDecimal("100.00"), filas.single().total)
        assertEquals("2026-11-24", filas.single().fecha)
    }

    @Test
    fun losTotalesPorDiaLleganDeLaApiConSuRangoYEstacion() = runTest {
        api.dias = { _, _, _ -> listOf(com.tecsup.grifo.movil.datos.remoto.dto.TotalDeDiaDto("2026-11-24", 3, BigDecimal("420.00"), emptyList())) }
        val filas = (repositorio.totalesPorDia(LocalDate.of(2026, 11, 23), LocalDate.of(2026, 11, 29), 2) as Resultado.Exito).dato
        assertEquals(listOf("dias|2026-11-23|2026-11-29|2"), api.consultas)
        assertEquals(BigDecimal("420.00"), filas.single().total)
    }

    @Test
    fun sinRedEsSinConexion() = runTest {
        api.reporte = { _, _, _ -> throw IOException() }
        val fallo = repositorio.reporte(PeriodoDeVentas.Mes(2026, 11), null) as Resultado.Fallo
        assertEquals(ErrorCarga.SIN_CONEXION, fallo.error)
    }

    @Test
    fun unRangoRechazadoTraeElMensajeDeLaApi() = runTest {
        api.serie = { _, _, _ -> throw errorHttp(422, "El rango no puede pasar de 92 días") }
        val fallo = repositorio.serie(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 6, 1), null) as Resultado.Fallo
        assertEquals(ErrorCarga.REGLA, fallo.error)
        assertEquals("El rango no puede pasar de 92 días", fallo.mensaje)
        assertEquals(422, fallo.codigo)
    }

    @Test
    fun conSesionVencidaSeBorraYSeAvisa() = runTest {
        api.reporte = { _, _, _ -> throw errorHttp(401) }
        val fallo = repositorio.reporte(PeriodoDeVentas.Dia(LocalDate.of(2026, 11, 26)), null) as Resultado.Fallo
        assertEquals(ErrorCarga.SESION_VENCIDA, fallo.error)
        assertNull(almacen.sesion)
        assertEquals(Unit, control.vencida.first())
        assertNull(fallo.mensaje)
    }
}
