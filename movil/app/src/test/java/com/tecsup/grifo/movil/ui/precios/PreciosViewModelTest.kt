package com.tecsup.grifo.movil.ui.precios

import androidx.lifecycle.SavedStateHandle
import com.tecsup.grifo.movil.R
import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.datos.PreciosRepository
import com.tecsup.grifo.movil.datos.Sesion
import com.tecsup.grifo.movil.datos.remoto.dto.ProductoDto
import com.tecsup.grifo.movil.prueba.AlmacenEnMemoria
import com.tecsup.grifo.movil.prueba.ProductosApiFalsa
import com.tecsup.grifo.movil.prueba.ReglaDispatcherPrincipal
import com.tecsup.grifo.movil.prueba.errorHttp
import com.tecsup.grifo.movil.prueba.precioDeEstacion
import com.tecsup.grifo.movil.prueba.precioHistorico
import java.io.IOException
import java.math.BigDecimal
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Precios: vigentes por sede, movimientos de 30 días, y el cambio de precio con validación y el 409 de ms-precios. */
class PreciosViewModelTest {

    @get:Rule
    val principal = ReglaDispatcherPrincipal()

    private val api = ProductosApiFalsa().apply {
        productos = { listOf(ProductoDto(1, "REG", "Regular", null), ProductoDto(2, "DB5", "Diésel B5", null)) }
        porEstacion = { id ->
            listOf(precioDeEstacion(1, "E01", if (id == 1) "17.33" else "21.81"),
                precioDeEstacion(2, "E02", if (id == 1) "17.10" else "21.50", "EMPRESA"))
        }
    }
    private val almacen = AlmacenEnMemoria(Sesion("t", "maria", "DUENO", Long.MAX_VALUE))
    private val guardado = SavedStateHandle()
    private val ahora = Instant.parse("2026-11-25T20:00:00Z")
    private val viewModel by lazy { PreciosViewModel(PreciosRepository(api, almacen), guardado) { ahora } }

    @Test
    fun muestraLosPreciosVigentesDeLaPrimeraSedeConSuOrigen() {
        val estado = viewModel.estado.value
        assertFalse(estado.cargando)
        assertEquals(listOf("E01", "E02"), estado.sedes.map { it.codigo })
        assertEquals(listOf("Regular" to "17.33", "Diésel B5" to "21.81"), estado.vigentes.map { it.producto to it.precio.toPlainString() })
        viewModel.elegirSede(2)
        assertEquals(listOf("EMPRESA", "EMPRESA"), viewModel.estado.value.vigentes.map { it.origen })
        assertEquals(listOf("17.10", "21.50"), viewModel.estado.value.vigentes.map { it.precio.toPlainString() })
    }

    @Test
    fun elHistorialSePideDeLaSedeYElCombustibleElegidos() {
        viewModel.estado.value
        viewModel.elegirSede(2)
        viewModel.elegirProducto(2)
        assertEquals(listOf(1 to 1, 1 to 2, 2 to 2), api.historiales)
    }

    @Test
    fun unHistorialVacioEsSinCambiosEnTreintaDias() {
        val movimientos = viewModel.estado.value.movimientos
        assertNotNull(movimientos)
        assertTrue(movimientos!!.sinCambios)
        assertNull(movimientos.minimo)
    }

    @Test
    fun losMovimientosSalenDeDosPreciosConsecutivosDeLaApi() {
        api.deHistorial = { _, _ ->
            listOf(
                precioHistorico("17.33", "2026-11-19T06:10:00-05:00", vigente = true),
                precioHistorico("16.89", "2026-11-08T06:10:00-05:00"),
                precioHistorico("17.12", "2026-11-01T06:10:00-05:00"),
                precioHistorico("16.98", "2026-09-10T06:10:00-05:00"),
            )
        }
        val m = viewModel.estado.value.movimientos!!
        assertFalse(m.sinCambios)
        assertEquals(listOf("0.14", "-0.23", "0.44"), m.cambios.map { it.diferencia.toPlainString() })
        assertEquals("0.35", m.variacion!!.toPlainString())
        assertEquals("2.1", m.variacionPorcentaje!!.toPlainString())
        assertEquals("16.89", m.minimo!!.toPlainString())
        assertEquals("17.33", m.maximo!!.toPlainString())
        assertEquals(2, m.subidas)
        assertEquals(1, m.bajadas)
    }

    @Test
    fun unPrecioAnteriorALaVentanaNoEsUnCambio() {
        api.deHistorial = { _, _ -> listOf(precioHistorico("17.33", "2026-08-01T06:10:00-05:00", vigente = true)) }
        assertTrue(viewModel.estado.value.movimientos!!.sinCambios)
    }

    @Test
    fun sinRedAlAbrirMuestraErrorYReintentarCarga() {
        api.porEstacion = { throw IOException() }
        assertEquals(ErrorCarga.SIN_CONEXION, viewModel.estado.value.error)
        api.porEstacion = { listOf(precioDeEstacion(1, "E01")) }
        viewModel.reintentar()
        assertNull(viewModel.estado.value.error)
        assertEquals(1, viewModel.estado.value.vigentes.size.coerceAtMost(1))
    }

    @Test
    fun unPrecioConComaSeEnviaConDosDecimales() {
        viewModel.abrirDialogo(1)
        viewModel.cambiarPrecio("12,5")
        assertEquals(BigDecimal("12.50"), api.precios.single().second.precio)
        assertNull(viewModel.estado.value.dialogo)
        assertEquals(R.string.precios_cambiado, viewModel.estado.value.mensaje)
    }

    @Test
    fun unPrecioInvalidoNoSeEnviaYDiceQueEsInvalido() {
        viewModel.abrirDialogo(1)
        for (texto in listOf("abc", "12.345", "0", "-1", "", "100000000")) {
            viewModel.cambiarPrecio(texto)
            assertEquals(R.string.precios_invalido, viewModel.estado.value.dialogo?.error)
        }
        assertTrue(api.precios.isEmpty())
    }

    @Test
    fun un409MuestraElMensajeDeLaApiYNoSeReintenta() {
        api.precio = { _, _ -> throw errorHttp(409, "Los precios los publica ms-precios") }
        viewModel.abrirDialogo(1)
        viewModel.cambiarPrecio("17.10")
        val estado = viewModel.estado.value
        assertEquals("Los precios los publica ms-precios", estado.dialogo?.mensajeApi)
        assertTrue(estado.cambioBloqueado)

        viewModel.cambiarPrecio("17.20")
        viewModel.abrirDialogo(2)
        viewModel.cambiarPrecio("17.30")
        assertEquals(1, api.precios.size)
    }

    @Test
    fun unDobleToqueEnviaUnaSolaPeticion() {
        api.compuerta = CompletableDeferred()
        viewModel.abrirDialogo(1)
        viewModel.cambiarPrecio("17.10")
        viewModel.cambiarPrecio("17.10")
        assertEquals(1, api.precios.size)
        assertTrue(viewModel.estado.value.dialogo!!.enviando)
        api.compuerta!!.complete(Unit)
        assertNull(viewModel.estado.value.dialogo)
    }

    @Test
    fun sinRedAlCambiarElPrecioElDialogoSigueAbiertoParaReintentar() {
        api.precio = { _, _ -> throw IOException() }
        viewModel.abrirDialogo(1)
        viewModel.cambiarPrecio("17.10")
        assertEquals(R.string.error_sin_conexion, viewModel.estado.value.dialogo?.error)
        assertFalse(viewModel.estado.value.dialogo!!.enviando)
        assertFalse(viewModel.estado.value.cambioBloqueado)
    }

    @Test
    fun laSedeYElCombustibleElegidosSobrevivenAlRecrearElViewModel() {
        viewModel.elegirSede(2)
        viewModel.elegirProducto(2)
        val nuevo = PreciosViewModel(PreciosRepository(api, almacen), guardado) { ahora }
        assertEquals(2, nuevo.estado.value.sedeId)
        assertEquals(2, nuevo.estado.value.productoGraficoId)
    }
}
