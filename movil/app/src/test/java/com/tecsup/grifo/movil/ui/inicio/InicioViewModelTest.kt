package com.tecsup.grifo.movil.ui.inicio

import androidx.lifecycle.SavedStateHandle
import com.tecsup.grifo.movil.datos.AuthRepository
import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.datos.MonitoreoRepository
import com.tecsup.grifo.movil.datos.PreciosRepository
import com.tecsup.grifo.movil.datos.ResumenCompartido
import com.tecsup.grifo.movil.datos.Sesion
import com.tecsup.grifo.movil.datos.remoto.dto.ProductoDto
import com.tecsup.grifo.movil.prueba.AlmacenEnMemoria
import com.tecsup.grifo.movil.prueba.AuthApiFalsa
import com.tecsup.grifo.movil.prueba.EstacionesApiFalsa
import com.tecsup.grifo.movil.prueba.MonitoreoApiFalsa
import com.tecsup.grifo.movil.prueba.ProductosApiFalsa
import com.tecsup.grifo.movil.prueba.ReglaDispatcherPrincipal
import com.tecsup.grifo.movil.prueba.estacionConVentas
import com.tecsup.grifo.movil.prueba.precioDeEstacion
import com.tecsup.grifo.movil.prueba.resumenConDosSedes
import com.tecsup.grifo.movil.ui.componentes.variacionDe
import java.io.IOException
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Inicio: indicadores de hoy por sede, aviso solo si hay algo real, precios de la sede y errores con reintento. */
class InicioViewModelTest {

    @get:Rule
    val principal = ReglaDispatcherPrincipal()

    private val monitoreo = MonitoreoApiFalsa().apply { resumen = { resumenConDosSedes() } }
    private val productos = ProductosApiFalsa().apply {
        this.productos = { listOf(ProductoDto(1, "G90", "Gasohol 90", null), ProductoDto(2, "DB5", "Diésel B5", null)) }
        porEstacion = { id ->
            listOf(precioDeEstacion(1, "E01", if (id == 1) "17.33" else "21.81"),
                precioDeEstacion(2, "E02", if (id == 1) "17.10" else "21.50", "EMPRESA"))
        }
    }
    private val almacen = AlmacenEnMemoria(Sesion("t", "maria.vargas", "DUENO", Long.MAX_VALUE, "María Vargas"))
    private var guardado = SavedStateHandle()
    private var ahora = java.time.Instant.parse("2026-11-25T20:00:00Z")
    private val compartido by lazy { ResumenCompartido(MonitoreoRepository(monitoreo, EstacionesApiFalsa(), almacen)) }
    private val viewModel by lazy {
        InicioViewModel(compartido, PreciosRepository(productos, almacen), AuthRepository(AuthApiFalsa(), almacen), guardado) { ahora }
    }

    @Test
    fun todasMuestraLosTotalesDeLaEmpresaYElNombreDeQuienEntro() {
        val estado = viewModel.estado.value
        assertFalse(estado.cargando)
        assertEquals("María Vargas", estado.nombre)
        assertEquals(BigDecimal("13000.00"), estado.indicadores!!.total)
        assertEquals(42L, estado.indicadores!!.comprobantes)
        assertEquals(5, estado.indicadores!!.cajasAbiertas)
        assertEquals(listOf("E01" to 3, "E02" to 2), estado.indicadores!!.cajasPorSede)
        assertEquals(listOf("Todas", "E01", "E02"), listOf("Todas") + estado.sedes.map { it.codigo })
    }

    @Test
    fun filtraPorSede() {
        viewModel.elegirSede(2)
        val indicadores = viewModel.estado.value.indicadores!!
        assertEquals(BigDecimal("4000.00"), indicadores.total)
        assertEquals(12L, indicadores.comprobantes)
        assertEquals(2, indicadores.cajasAbiertas)
        assertEquals(listOf(2), viewModel.estado.value.estaciones.map { it.estacionId })
        viewModel.elegirSede(null)
        assertEquals(BigDecimal("13000.00"), viewModel.estado.value.indicadores!!.total)
    }

    @Test
    fun laSedeElegidaSeConservaAlRecrearElViewModel() {
        viewModel.elegirSede(2)
        val nuevo = InicioViewModel(compartido, PreciosRepository(productos, almacen), AuthRepository(AuthApiFalsa(), almacen), guardado)
        assertEquals(2, nuevo.estado.value.sedeId)
    }

    @Test
    fun unaVariacionNulaNoMuestraFlecha() {
        monitoreo.resumen = { resumenConDosSedes(variacion = null) }
        val variacion = viewModel.estado.value.indicadores!!.variacion
        assertNull(variacion)
        assertNull(variacionDe(variacion))
    }

    @Test
    fun sinAvisosNoHayAviso() {
        assertTrue(viewModel.estado.value.avisos.isEmpty())
    }

    @Test
    fun unaEstacionBloqueadaGeneraAvisoConSuMotivoHaciaEmergencia() {
        monitoreo.resumen = { resumenConDosSedes(e2 = estacionConVentas(2, "E02", "4000.00", bloqueada = true, motivo = "Fuga en tanque 2")) }
        val aviso = viewModel.estado.value.avisos.single()
        assertEquals(AvisoDeInicio.Bloqueo("E02", "Fuga en tanque 2"), aviso)
    }

    @Test
    fun lasAlertasGeneranAvisoConSuNumeroYLaEstacionSiEsUna() {
        monitoreo.resumen = { resumenConDosSedes(e1 = estacionConVentas(1, "E01", "9000.00", alertas = listOf("Stock crítico")), alertas = 1) }
        assertEquals(AvisoDeInicio.Alertas(1, estacionId = 1), viewModel.estado.value.avisos.single())
        assertEquals(1L, viewModel.estado.value.alertas)
    }

    @Test
    fun losPreciosSonLosDeLaSedeElegidaOLaPrimeraSiEsTodas() {
        assertEquals(listOf("Gasohol 90" to "17.33", "Diésel B5" to "21.81"),
            viewModel.estado.value.preciosDeHoy.map { it.producto to it.precio.toPlainString() })
        assertEquals(1, viewModel.estado.value.sedeDePrecios)
        viewModel.elegirSede(2)
        assertEquals(listOf("17.10", "21.50"), viewModel.estado.value.preciosDeHoy.map { it.precio.toPlainString() })
    }

    @Test
    fun sinRedAlAbrirMuestraErrorYReintentarLoCarga() {
        monitoreo.resumen = { throw IOException() }
        val estado = viewModel.estado.value
        assertEquals(ErrorCarga.SIN_CONEXION, estado.error)
        assertNull(estado.indicadores)
        assertFalse(estado.cargando)

        monitoreo.resumen = { resumenConDosSedes() }
        viewModel.actualizar()
        assertNull(viewModel.estado.value.error)
        assertNotNull(viewModel.estado.value.indicadores)
    }

    @Test
    fun siSeCaeLaRedDespuesConservaLosDatosPeroMarcaElError() {
        viewModel.estado.value
        monitoreo.resumen = { throw IOException() }
        viewModel.actualizar()
        val estado = viewModel.estado.value
        assertEquals(ErrorCarga.SIN_CONEXION, estado.error)
        assertEquals(BigDecimal("13000.00"), estado.indicadores!!.total)
        assertTrue(estado.datosDesactualizados)
    }

    @Test
    fun elSaludoDependeDeLaHora() {
        assertEquals(com.tecsup.grifo.movil.R.string.inicio_saludo_dias, saludoDe(8))
        assertEquals(com.tecsup.grifo.movil.R.string.inicio_saludo_tardes, saludoDe(15))
        assertEquals(com.tecsup.grifo.movil.R.string.inicio_saludo_noches, saludoDe(21))
    }

    @Test
    fun losPreciosSeRecarganJuntoConElResumenSiTienenMasDeUnMinuto() {
        viewModel.estado.value
        val antes = productos.consultasDePrecios
        ahora = ahora.plusSeconds(30)
        viewModel.refrescar()
        assertEquals(antes, productos.consultasDePrecios)
        ahora = ahora.plusSeconds(31)
        viewModel.refrescar()
        assertTrue(productos.consultasDePrecios > antes)
        assertEquals(ahora, viewModel.estado.value.preciosActualizadoEn)
    }

    @Test
    fun siFallaLaRecargaDePreciosConservaLosAnterioresYLosMarca() {
        viewModel.estado.value
        val antes = viewModel.estado.value.preciosActualizadoEn
        ahora = ahora.plusSeconds(120)
        productos.porEstacion = { throw IOException() }
        viewModel.actualizar()
        val estado = viewModel.estado.value
        assertEquals(ErrorCarga.SIN_CONEXION, estado.preciosError)
        assertEquals(2, estado.preciosDeHoy.size)
        assertEquals(antes, estado.preciosActualizadoEn)
    }

    @Test
    fun siLosPreciosFallanNoSeVuelvenAPedirCadaDiezSegundosSinoAlMinuto() {
        productos.porEstacion = { throw IOException() }
        viewModel.estado.value
        val antes = productos.consultasDePrecios
        repeat(3) {
            ahora = ahora.plusSeconds(10)
            viewModel.refrescar()
        }
        assertEquals(antes, productos.consultasDePrecios)
        ahora = ahora.plusSeconds(31)
        viewModel.refrescar()
        assertTrue(productos.consultasDePrecios > antes)
    }
}
