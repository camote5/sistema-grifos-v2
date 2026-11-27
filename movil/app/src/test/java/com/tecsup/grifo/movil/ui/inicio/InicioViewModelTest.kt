package com.tecsup.grifo.movil.ui.inicio

import androidx.lifecycle.SavedStateHandle
import com.tecsup.grifo.movil.datos.AuthRepository
import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.datos.MonitoreoRepository
import com.tecsup.grifo.movil.datos.PanoramaRepository
import com.tecsup.grifo.movil.datos.PreciosRepository
import com.tecsup.grifo.movil.datos.ReportesRepository
import com.tecsup.grifo.movil.datos.ResumenCompartido
import com.tecsup.grifo.movil.datos.Sesion
import com.tecsup.grifo.movil.datos.remoto.dto.ProductoDto
import com.tecsup.grifo.movil.prueba.AlmacenEnMemoria
import com.tecsup.grifo.movil.prueba.AuthApiFalsa
import com.tecsup.grifo.movil.prueba.EstacionesApiFalsa
import com.tecsup.grifo.movil.prueba.MonitoreoApiFalsa
import com.tecsup.grifo.movil.prueba.PanoramaApiFalsa
import com.tecsup.grifo.movil.prueba.ProductosApiFalsa
import com.tecsup.grifo.movil.prueba.alertaDePrueba
import com.tecsup.grifo.movil.prueba.panoramaDePrueba
import com.tecsup.grifo.movil.prueba.ReglaDispatcherPrincipal
import com.tecsup.grifo.movil.prueba.ReportesApiFalsa
import com.tecsup.grifo.movil.prueba.puntoDeSerie
import com.tecsup.grifo.movil.prueba.estacionConVentas
import com.tecsup.grifo.movil.prueba.precioDeEstacion
import com.tecsup.grifo.movil.prueba.resumenConDosSedes
import com.tecsup.grifo.movil.ui.componentes.variacionDe
import java.io.IOException
import java.math.BigDecimal
import java.time.LocalDate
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
    private val reportes = ReportesApiFalsa()
    // Por defecto el panorama no está disponible: Inicio se comporta como antes de las alertas de precios.
    private val panorama = PanoramaApiFalsa().apply { respuesta = { panoramaDePrueba(disponible = false) } }
    private val almacen = AlmacenEnMemoria(Sesion("t", "maria.vargas", "DUENO", Long.MAX_VALUE, "María Vargas"))
    private var guardado = SavedStateHandle()
    private var ahora = java.time.Instant.parse("2026-11-25T20:00:00Z")
    private val compartido by lazy { ResumenCompartido(MonitoreoRepository(monitoreo, EstacionesApiFalsa(), almacen)) }
    private val viewModel by lazy {
        InicioViewModel(compartido, PreciosRepository(productos, almacen), ReportesRepository(reportes, almacen), PanoramaRepository(panorama, almacen), AuthRepository(AuthApiFalsa(), almacen), guardado) { ahora }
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
        val nuevo = InicioViewModel(compartido, PreciosRepository(productos, almacen), ReportesRepository(reportes, almacen), PanoramaRepository(panorama, almacen), AuthRepository(AuthApiFalsa(), almacen), guardado)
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

    private val consultasDeSerie get() = reportes.consultas.filter { it.startsWith("serie|") }

    // ---- Ventas de la semana ----

    // hoy en Lima es el 25 de nov de 2026 (ahora = 20:00 UTC): los últimos 7 días van del 19 al 25.
    private val semana = listOf(
        puntoDeSerie("2026-11-19", 1, "E01", 10, "100.00"), puntoDeSerie("2026-11-19", 2, "E02", 5, "50.00"),
        puntoDeSerie("2026-11-21", 1, "E01", 12, "200.50"),
        puntoDeSerie("2026-11-24", 1, "E01", 8, "80.00"), puntoDeSerie("2026-11-24", 2, "E02", 8, "120.00"),
        puntoDeSerie("2026-11-25", 1, "E01", 4, "300.00"), puntoDeSerie("2026-11-25", 2, "E02", 2, "100.00"),
    )

    @Test
    fun pideLosUltimosSieteDiasDeTodasLasSedesUnaSolaVezAlEntrar() {
        reportes.serie = { _, _, _ -> semana }
        viewModel.estado.value
        assertEquals(listOf("serie|2026-11-19|2026-11-25|null"), consultasDeSerie)
    }

    @Test
    fun conTodasCadaDiaSumaLasFilasDeLaApiYLaDeHoyVaResaltada() {
        reportes.serie = { _, _, _ -> semana }
        val dias = viewModel.estado.value.ventasDeLaSemana!!
        assertEquals((19..25).map { LocalDate.of(2026, 11, it) }, dias.map { it.fecha })
        assertEquals(listOf("150.00", "0", "200.50", "0", "0", "200.00", "13000.00").map(::BigDecimal), dias.map { it.total })
        assertEquals(listOf(false, false, false, false, false, false, true), dias.map { it.esHoy })
        assertEquals(1f, dias[6].proporcion, 0.0001f)
        assertEquals(150f / 13000f, dias[0].proporcion, 0.0001f)
        assertEquals(0f, dias[1].proporcion, 0f)
    }

    @Test
    fun conUnaSedeElegidaMuestraLasFilasDeEsaSedeSinVolverAPedir() {
        reportes.serie = { _, _, _ -> semana }
        viewModel.estado.value
        viewModel.elegirSede(2)
        val dias = viewModel.estado.value.ventasDeLaSemana!!
        assertEquals(listOf("50.00", "0", "0", "0", "0", "120.00", "4000.00").map(::BigDecimal), dias.map { it.total })
        assertEquals(1f, dias[6].proporcion, 0.0001f)
        assertEquals(1, consultasDeSerie.size)
    }

    @Test
    fun siLaSedeElegidaNoVendioEnLaSemanaSoloDibujaLaBarraDeHoy() {
        reportes.serie = { _, _, _ -> semana.filter { it.estacionId == 1 } }
        viewModel.estado.value
        viewModel.elegirSede(2)
        assertTrue(viewModel.estado.value.ventasDeLaSemana!!.dropLast(1).all { it.total.signum() == 0 })
    }

    @Test
    fun sinPedidoExitosoNoHayTarjeta() {
        reportes.serie = { _, _, _ -> throw IOException() }
        assertNull(viewModel.estado.value.ventasDeLaSemana)
    }

    @Test
    fun siTodoEsCeroNoHayTarjetaNiDivisionPorCero() {
        monitoreo.resumen = { resumenConDosSedes(estacionConVentas(1, "E01", "0.00", 0), estacionConVentas(2, "E02", "0.00", 0)).copy(ventas = 0, total = BigDecimal.ZERO) }
        reportes.serie = { _, _, _ -> listOf(puntoDeSerie("2026-11-24", 1, "E01", 1, "0.00")) }
        assertNull(viewModel.estado.value.ventasDeLaSemana)
    }

    @Test
    fun siFallaLaTarjetaNoSeDibujaPeroElRestoDeInicioSi() {
        reportes.serie = { _, _, _ -> throw IOException() }
        val estado = viewModel.estado.value
        assertNull(estado.ventasDeLaSemana)
        assertNull(estado.error)
        assertEquals(BigDecimal("13000.00"), estado.indicadores!!.total)
        assertEquals(2, estado.preciosDeHoy.size)
    }

    @Test
    fun alDeslizarSeVuelveAPedirYElRefrescoDeDiezSegundosAntesDelMinutoNo() {
        reportes.serie = { _, _, _ -> semana }
        viewModel.estado.value
        ahora = ahora.plusSeconds(30)
        viewModel.refrescar()
        assertEquals(1, consultasDeSerie.size)
        viewModel.actualizar()
        assertEquals(2, consultasDeSerie.size)
    }

    @Test
    fun alDeslizarConRedConservaLaTarjetaYVuelveAActualizarse() {
        reportes.serie = { _, _, _ -> semana }
        viewModel.estado.value
        reportes.serie = { _, _, _ -> throw IOException() }
        viewModel.actualizar()
        assertNotNull(viewModel.estado.value.ventasDeLaSemana)
        reportes.serie = { _, _, _ -> semana }
        viewModel.actualizar()
        assertNotNull(viewModel.estado.value.ventasDeLaSemana)
    }

    @Test
    fun laSemanaQueCruzaDeMesPideDesdeElDiaCorrecto() {
        ahora = java.time.Instant.parse("2026-12-03T03:00:00Z") // 2 de dic, 22:00 en Lima
        reportes.serie = { _, _, _ -> listOf(puntoDeSerie("2026-11-30", 1, "E01", 1, "10.00")) }
        val dias = viewModel.estado.value.ventasDeLaSemana!!
        assertEquals("serie|2026-11-26|2026-12-02|null", consultasDeSerie.single())
        assertEquals(LocalDate.of(2026, 11, 26), dias.first().fecha)
        assertEquals(LocalDate.of(2026, 12, 2), dias.last().fecha)
        assertTrue(dias.last().esHoy)
        assertEquals(BigDecimal("10.00"), dias[4].total)
    }

    // ---- Ola de arreglos ----

    @Test
    fun laSerieDeLaSemanaSeVuelveAPedirPasadoUnMinutoConElResumen() {
        reportes.serie = { _, _, _ -> semana }
        viewModel.estado.value
        ahora = ahora.plusSeconds(30)
        viewModel.refrescar()
        assertEquals(1, consultasDeSerie.size)
        ahora = ahora.plusSeconds(31)
        viewModel.refrescar()
        assertEquals(2, consultasDeSerie.size)
    }

    @Test
    fun elRefrescoDeDiezSegundosNoCancelaUnaCargaEnCurso() {
        val compuerta = kotlinx.coroutines.CompletableDeferred<Unit>()
        reportes.compuertas["serie|2026-11-19|2026-11-25|null"] = compuerta
        reportes.serie = { _, _, _ -> semana }
        viewModel.estado.value
        ahora = ahora.plusSeconds(120)
        viewModel.refrescar()
        assertEquals(1, consultasDeSerie.size)
        compuerta.complete(Unit)
        assertNotNull(viewModel.estado.value.ventasDeLaSemana)
    }

    @Test
    fun despuesDeMedianocheHoyYLaSerieSigueLaFechaDeLima() {
        reportes.serie = { _, _, _ -> semana }
        viewModel.estado.value
        ahora = java.time.Instant.parse("2026-11-26T20:00:00Z")
        viewModel.refrescar()
        assertEquals(LocalDate.of(2026, 11, 26), viewModel.estado.value.hoy)
        assertEquals("serie|2026-11-20|2026-11-26|null", consultasDeSerie.last())
    }

    @Test
    fun siFallaUnaRecargaSeConservaLaSerieAnterior() {
        reportes.serie = { _, _, _ -> semana }
        viewModel.estado.value
        reportes.serie = { _, _, _ -> throw IOException() }
        viewModel.actualizar()
        assertNotNull(viewModel.estado.value.ventasDeLaSemana)
    }

    @Test
    fun elMontoDeHoyEnLaTarjetaEsElMismoDelIndicadorDeVentas() {
        reportes.serie = { _, _, _ -> semana }
        val estado = viewModel.estado.value
        assertEquals(estado.indicadores!!.total, estado.ventasDeLaSemana!!.last().total)
        viewModel.elegirSede(2)
        assertEquals(BigDecimal("4000.00"), viewModel.estado.value.ventasDeLaSemana!!.last().total)
    }

    // ---- Segunda ola ----

    @Test
    fun conTodasCadaDiaEsElTotalQueDaLaApiPorDiaSinSumarFilas() {
        reportes.serie = { _, _, _ -> semana }
        reportes.dias = { _, _, _ -> listOf(com.tecsup.grifo.movil.datos.remoto.dto.TotalDeDiaDto("2026-11-24", 2, BigDecimal("555.00"), emptyList())) }
        val dias = viewModel.estado.value.ventasDeLaSemana!!
        assertEquals(BigDecimal("555.00"), dias[5].total)
        assertEquals(listOf("dias|2026-11-19|2026-11-25|null"), reportes.consultas.filter { it.startsWith("dias|") })
    }

    @Test
    fun sinFilasPeroConVentasHoyEnElIndicadorSeDibujaLaTarjetaConLaBarraDeHoy() {
        reportes.serie = { _, _, _ -> emptyList() }
        val dias = viewModel.estado.value.ventasDeLaSemana!!
        assertEquals(BigDecimal("13000.00"), dias.last().total)
        assertTrue(dias.dropLast(1).all { it.total.signum() == 0 })
        assertEquals(1f, dias.last().proporcion, 0.0001f)
        viewModel.elegirSede(2)
        assertEquals(BigDecimal("4000.00"), viewModel.estado.value.ventasDeLaSemana!!.last().total)
    }

    // ---- Campana con las alertas de precios ----

    @Test
    fun laCampanaSumaLasAlertasAltasDelPanoramaALasDeLasEstaciones() {
        monitoreo.resumen = { resumenConDosSedes(e1 = estacionConVentas(1, "E01", "9000.00", alertas = listOf("Stock crítico")), alertas = 1) }
        panorama.respuesta = { panoramaDePrueba(alertas = listOf(alertaDePrueba("ALTA"), alertaDePrueba("alta"), alertaDePrueba("MEDIA"))) }
        val estado = viewModel.estado.value
        assertEquals(3L, estado.alertas)
        assertEquals(listOf(AvisoDeInicio.Alertas(1, estacionId = 1), AvisoDeInicio.Precios(2)), estado.avisos)
        assertFalse(estado.campanaLlevaAPrecios)
    }

    @Test
    fun sinPanoramaDisponibleLaCampanaQuedaComoHoy() {
        monitoreo.resumen = { resumenConDosSedes(alertas = 1) }
        for (falla in listOf<() -> com.tecsup.grifo.movil.datos.remoto.dto.PanoramaDto>(
            { panoramaDePrueba(disponible = false, alertas = listOf(alertaDePrueba("ALTA"))) },
            { throw com.tecsup.grifo.movil.prueba.errorHttp(404) },
            { throw IOException() })) {
            // Con un panorama bueno la campana suma su alerta ALTA; al fallar vuelve a lo de las estaciones.
            panorama.respuesta = { panoramaDePrueba() }
            ahora = ahora.plusSeconds(120)
            viewModel.actualizar()
            assertEquals(2L, viewModel.estado.value.alertas)
            panorama.respuesta = falla
            viewModel.actualizar()
            assertEquals(1L, viewModel.estado.value.alertas)
        }
    }

    @Test
    fun elPanoramaSePideAlEntrarYElRefrescoNoCancelaUnaCargaEnCurso() {
        val compuerta = kotlinx.coroutines.CompletableDeferred<Unit>()
        panorama.compuerta = compuerta
        panorama.respuesta = { panoramaDePrueba() }
        viewModel.estado.value
        assertEquals(1, panorama.consultas)
        ahora = ahora.plusSeconds(120)
        viewModel.refrescar()
        assertEquals(1, panorama.consultas)
        compuerta.complete(Unit)
        assertEquals(1L, viewModel.estado.value.alertas)
    }

    @Test
    fun conElPulsoDeDiezSegundosElPanoramaSeRepiteALosSesentaYNoALosSetenta() {
        viewModel.estado.value
        ahora = ahora.plusSeconds(50)
        viewModel.refrescar()
        assertEquals(1, panorama.consultas)
        ahora = ahora.plusSeconds(10)
        viewModel.refrescar()
        assertEquals(2, panorama.consultas)
    }

    @Test
    fun elPanoramaSeVuelveAPedirPasadoUnMinuto() {
        viewModel.estado.value
        ahora = ahora.plusSeconds(30)
        viewModel.refrescar()
        assertEquals(1, panorama.consultas)
        ahora = ahora.plusSeconds(31)
        viewModel.refrescar()
        assertEquals(2, panorama.consultas)
    }

    @Test
    fun conAlertasDePreciosAparecenComoAvisoYLaCampanaSoloCuentaEsas() {
        panorama.respuesta = { panoramaDePrueba(alertas = listOf(alertaDePrueba("ALTA"), alertaDePrueba("MEDIA"))) }
        val estado = viewModel.estado.value
        assertEquals(listOf<AvisoDeInicio>(AvisoDeInicio.Precios(1)), estado.avisos)
        assertEquals(1L, estado.alertas)
        assertTrue(estado.campanaLlevaAPrecios)
    }

    @Test
    fun sinAlertasDePreciosNoHayAvisoNiCampanaDePrecios() {
        val estado = viewModel.estado.value
        assertTrue(estado.avisos.isEmpty())
        assertFalse(estado.campanaLlevaAPrecios)
    }
}
