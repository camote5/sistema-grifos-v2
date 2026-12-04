package com.tecsup.grifo.movil.ui.ventas

import androidx.lifecycle.SavedStateHandle
import com.google.gson.Gson
import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.datos.ReportesRepository
import com.tecsup.grifo.movil.datos.Resultado
import com.tecsup.grifo.movil.datos.Sesion
import com.tecsup.grifo.movil.datos.normalizado
import com.tecsup.grifo.movil.datos.remoto.dto.MesesDto
import com.tecsup.grifo.movil.prueba.AlmacenEnMemoria
import com.tecsup.grifo.movil.prueba.ReglaDispatcherPrincipal
import com.tecsup.grifo.movil.prueba.ReportesApiFalsa
import com.tecsup.grifo.movil.prueba.SEDES_DE_PRUEBA
import com.tecsup.grifo.movil.prueba.errorHttp
import com.tecsup.grifo.movil.prueba.mesDeSede
import com.tecsup.grifo.movil.prueba.totalDeSede
import java.io.IOException
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Comparar: dos meses, dos años y el ranking de sedes con `reportes/meses`; la app no suma y nunca se rompe. */
class CompararViewModelTest {

    @get:Rule
    val principal = ReglaDispatcherPrincipal()

    private val api = ReportesApiFalsa()
    private val almacen = AlmacenEnMemoria(Sesion("t", "maria", "DUENO", Long.MAX_VALUE))
    private val guardado = SavedStateHandle()
    private val viewModel by lazy { CompararViewModel(ReportesRepository(api, almacen), guardado) { LocalDate.of(2026, 12, 4) } }
    private fun estado() = viewModel.estado.value

    /** Un mes suelto: E01 y E02 con sus cifras. */
    private fun unMes(mes: String, e1: String, v1: Long, t1: String?, e2: String, v2: Long, t2: String?) = MesesDto(mes, mes, SEDES_DE_PRUEBA,
        listOf(mesDeSede(mes, 1, e1, v1, t1), mesDeSede(mes, 2, e2, v2, t2)),
        listOf(totalDeSede(1, e1, v1, t1), totalDeSede(2, e2, v2, t2)))

    @Test
    fun noPideNadaHastaAbrirYLuegoPideCadaMesPorSeparado() {
        estado()
        assertTrue(api.consultas.isEmpty())
        viewModel.abrir()
        // Por defecto: los dos últimos meses cerrados.
        assertEquals(setOf("meses|2026-10|2026-10|null", "meses|2026-11|2026-11|null"), api.consultas.toSet())
    }

    @Test
    fun dosMesesDanLaVariacionPorSedeDeTotalVentasYTicket() {
        api.meses = { d, _, _ ->
            if (d == "2026-10") unMes(d, "1000.00", 10, "100.00", "0.00", 0, null)
            else unMes(d, "1250.00", 12, "104.17", "300.00", 3, "100.00")
        }
        viewModel.abrir()
        val filas = estado().filasDeMeses
        assertEquals(listOf("E01", "E02"), filas.map { it.codigo })
        assertEquals("Estación principal", filas[0].nombre)
        assertEquals(BigDecimal("25.0"), filas[0].variacionTotal)
        assertEquals(BigDecimal("20.0"), filas[0].variacionVentas)
        assertEquals(BigDecimal("4.2"), filas[0].variacionTicket)
        // Sin ventas en el primer mes no hay base: no se inventa un porcentaje.
        assertNull(filas[1].variacionTotal)
        assertEquals(BigDecimal("300.00"), filas[1].b!!.total)
    }

    @Test
    fun laVariacionEsUnaRestaYUnaDivisionDeDosCifrasDelServidor() {
        assertEquals(BigDecimal("-12.5"), variacionPorcentual(BigDecimal("800.00"), BigDecimal("700.00")))
        assertEquals(BigDecimal("0.0"), variacionPorcentual(BigDecimal("5"), BigDecimal("5.00")))
        assertNull(variacionPorcentual(BigDecimal.ZERO, BigDecimal("10")))
        assertNull(variacionPorcentual(null, BigDecimal("10")))
    }

    @Test
    fun ningunMesPasaDelEnCurso() {
        viewModel.abrir()
        viewModel.moverMesB(1)
        viewModel.moverMesB(1)
        assertEquals(YearMonth.of(2026, 12), estado().mesB)
        assertFalse(estado().puedeAvanzarMesB)
        viewModel.moverAnioB(1)
        assertEquals(2026, estado().anioB)
    }

    @Test
    fun dosAniosDanDosSeriesDeDoceMesesYElTotalDelAnioLoDaLaApi() {
        api.meses = { d, h, _ ->
            val anio = d.take(4).toInt()
            val filas = (1..12).flatMap { m ->
                val mes = YearMonth.of(anio, m).toString()
                listOf(mesDeSede(mes, 1, if (anio == 2026) "${m * 100}.00" else "${m * 50}.00"), mesDeSede(mes, 2, "10.00"))
            }
            // El total del año es el de la API (aquí, a propósito, distinto de la suma de los meses: la app no suma).
            MesesDto(d, h, SEDES_DE_PRUEBA, filas, listOf(totalDeSede(1, if (anio == 2026) "7777.77" else "3900.00"), totalDeSede(2, "120.00")))
        }
        viewModel.elegirTipo(TipoDeComparacion.ANIOS)
        assertTrue("meses|2025-01|2025-12|null" in api.consultas)
        assertTrue("meses|2026-01|2026-12|null" in api.consultas)
        val (a, b) = estado().barrasDeAnios!!
        assertEquals(2025, a.anio)
        assertEquals(12, a.totales.size)
        assertEquals(12, b.totales.size)
        assertEquals(BigDecimal("50.00"), a.totales[0])
        assertEquals(BigDecimal("1200.00"), b.totales[11])
        // Una sola escala para los dos años: diciembre de 2026 es la barra más alta.
        assertEquals(1f, b.proporciones[11])
        assertEquals(0.5f, a.proporciones[11])
        assertEquals(11, b.mejorMes)
        val totales = estado().totalesDeAnios
        assertEquals(BigDecimal("7777.77"), totales.first { it.sedeId == 1 }.b)
        assertEquals(BigDecimal("3900.00"), totales.first { it.sedeId == 1 }.a)
        assertEquals(BigDecimal("99.4"), totales.first { it.sedeId == 1 }.variacion)

        viewModel.elegirSedeDeAnios(2)
        assertEquals(BigDecimal("10.00"), estado().barrasDeAnios!!.second.totales[0])
        assertEquals(2, api.consultas.size) // elegir la sede no vuelve a pedir
    }

    @Test
    fun elRankingOrdenaLasSedesPorTotalYDiceLaQueMasYLaQueMenosVendio() {
        api.meses = { d, h, _ -> MesesDto(d, h, SEDES_DE_PRUEBA, emptyList(), listOf(totalDeSede(1, "180000.00", 1500, "120.00"), totalDeSede(2, "240000.00", 2000, "120.00"))) }
        viewModel.elegirTipo(TipoDeComparacion.SEDES)
        assertEquals("meses|2026-07|2026-12|null", api.consultas.last())
        val ranking = estado().ranking
        assertEquals(listOf("E02", "E01"), ranking.map { it.codigo })
        assertEquals(1f, ranking[0].proporcion)
        assertEquals(0.75f, ranking[1].proporcion)
        val (mas, menos) = estado().masYMenos!!
        assertEquals("Sede Norte", mas.nombre)
        assertEquals("Estación principal", menos.nombre)

        viewModel.elegirRango(3)
        assertEquals("meses|2026-10|2026-12|null", api.consultas.last())
        viewModel.elegirRango(5) // no es un rango válido
        assertEquals(3, estado().rango)
    }

    @Test
    fun conUn404OUn403ElCentroAunNoTieneLaRutaYNoSeRompe() {
        listOf(404, 403).forEach { codigo ->
            api.meses = { _, _, _ -> throw errorHttp(codigo) }
            val vm = CompararViewModel(ReportesRepository(api, almacen)) { LocalDate.of(2026, 12, 4) }
            vm.abrir()
            assertTrue("$codigo", vm.estado.value.noDisponible)
            assertFalse(vm.estado.value.cargando)
            assertTrue(vm.estado.value.filasDeMeses.isEmpty())
        }
    }

    @Test
    fun conUn5xxOSinRedEsUnErrorConReintentarYAlReintentarSeRecupera() {
        api.meses = { _, _, _ -> throw errorHttp(500) }
        viewModel.abrir()
        assertFalse(estado().noDisponible)
        assertEquals(ErrorCarga.DESCONOCIDO, estado().error)

        api.meses = { _, _, _ -> throw IOException("sin red") }
        viewModel.reintentar()
        assertEquals(ErrorCarga.SIN_CONEXION, estado().error)

        api.meses = { d, _, _ -> unMes(d, "10.00", 1, "10.00", "20.00", 2, "10.00") }
        viewModel.reintentar()
        assertNull(estado().error)
        assertEquals(2, estado().filasDeMeses.size)
    }

    @Test
    fun unCuerpoVacioEsUnErrorYNoUnaExcepcion() = kotlinx.coroutines.test.runTest {
        api.meses = { _, _, _ -> null }
        val r = ReportesRepository(api, almacen).meses(YearMonth.of(2026, 1), YearMonth.of(2026, 1))
        assertTrue(r is Resultado.Fallo)
    }

    @Test
    fun elJsonDelContratoSeLeeConSusNombresDeCampo() {
        val json = """{"desde":"2025-12","hasta":"2026-11",
 "sedes":[{"id":1,"codigo":"E01","nombre":"Estación principal"}],
 "meses":[{"mes":"2025-12","sedeId":1,"sedeCodigo":"E01","ventas":123,"total":12345.67,"ticketPromedio":100.37,
           "volumenes":[{"unidad":"GAL","cantidad":1024.8}]}],
 "totalesPorSede":[{"sedeId":1,"sedeCodigo":"E01","ventas":1500,"total":180000.00,"ticketPromedio":120.00}]}"""
        val dto = Gson().fromJson(json, MesesDto::class.java).normalizado()
        assertEquals("E01", dto.sedes.single().codigo)
        assertEquals(BigDecimal("12345.67"), dto.meses.single().total)
        assertEquals(123L, dto.meses.single().ventas)
        assertEquals("GAL", dto.meses.single().volumenes!!.single().unidad)
        assertEquals(BigDecimal("180000.00"), dto.totalesPorSede.single().total)
        assertEquals(BigDecimal("120.00"), dto.totalesPorSede.single().ticketPromedio)

        // Sin listas o con filas incompletas no se cae: se descartan.
        val raro = Gson().fromJson("""{"desde":"2026-01","meses":[{"mes":"2026-01","sedeId":1},null]}""", MesesDto::class.java).normalizado()
        assertTrue(raro.sedes.isEmpty())
        assertTrue(raro.meses.isEmpty())
        assertTrue(raro.totalesPorSede.isEmpty())
    }

    @Test
    fun loElegidoSobreviveAlCierreDelProceso() {
        viewModel.elegirTipo(TipoDeComparacion.SEDES)
        viewModel.elegirRango(12)
        val otro = CompararViewModel(ReportesRepository(api, almacen), guardado) { LocalDate.of(2026, 12, 4) }
        assertEquals(TipoDeComparacion.SEDES, otro.estado.value.tipo)
        assertEquals(12, otro.estado.value.rango)
    }
}
