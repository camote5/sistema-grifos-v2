package com.tecsup.grifo.movil.ui.precios

import androidx.lifecycle.SavedStateHandle
import com.tecsup.grifo.movil.R
import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.datos.PreciosRepository
import com.tecsup.grifo.movil.datos.Sesion
import com.tecsup.grifo.movil.datos.remoto.dto.PrecioDeEmergenciaDto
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
        productos = { listOf(ProductoDto(1, "REG", "Regular", null, clave = "GASOHOL_REGULAR"), ProductoDto(2, "DB5", "Diésel B5", null, clave = "DIESEL_B5")) }
        porEstacion = { id ->
            listOf(precioDeEstacion(1, "E01", if (id == 1) "17.33" else "21.81"),
                precioDeEstacion(2, "E02", if (id == 1) "17.10" else "21.50", "EMPRESA"))
        }
    }
    private companion object {
        const val MOTIVO = "Petroperú sin lista por el feriado"
    }

    private val almacen = AlmacenEnMemoria(Sesion("t", "maria", "DUENO", Long.MAX_VALUE))
    private val guardado = SavedStateHandle()
    private var ahora = Instant.parse("2026-11-25T20:00:00Z")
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
        // E01 cobra su propio precio (se pide el suyo y el de la empresa para el valor anterior); E02 cobra el de la empresa.
        assertEquals(listOf(1 to 1, 1 to null, 1 to null, 2 to null), api.historiales)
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
        viewModel.cambiarPrecio("12,5", MOTIVO)
        assertEquals(BigDecimal("12.50"), api.precios.single().precio)
        assertNull(viewModel.estado.value.dialogo)
        assertEquals(R.string.precios_cambiado, viewModel.estado.value.mensaje)
    }

    @Test
    fun unPrecioInvalidoNoSeEnviaYDiceQueEsInvalido() {
        viewModel.abrirDialogo(1)
        for (texto in listOf("abc", "12.345", "0", "-1", "", "100000000")) {
            viewModel.cambiarPrecio(texto, MOTIVO)
            assertEquals(R.string.precios_invalido, viewModel.estado.value.dialogo?.error)
        }
        assertTrue(api.precios.isEmpty())
    }

    @Test
    fun unPrecioEnNotacionCientificaOConFormaRaraNoSeEnvia() {
        viewModel.abrirDialogo(1)
        for (texto in listOf("1e1", "1E2", "+5", "5.", ".5", "1,2,3", "１２")) {
            viewModel.cambiarPrecio(texto, MOTIVO)
            assertEquals(texto, R.string.precios_invalido, viewModel.estado.value.dialogo?.error)
        }
        assertTrue(api.precios.isEmpty())
    }

    @Test
    fun unPrecioConUnDecimalOEnteroSeEnvia() {
        viewModel.abrirDialogo(1)
        viewModel.cambiarPrecio("13", MOTIVO)
        assertEquals(BigDecimal("13.00"), api.precios.single().precio)
    }

    @Test
    fun unaSedeQueCobraElPrecioDeLaEmpresaMuestraElHistorialDeLaEmpresa() {
        api.deHistorial = { _, estacion ->
            if (estacion == null) listOf(precioHistorico("17.33", "2026-11-19T06:10:00-05:00", true), precioHistorico("16.89", "2026-09-01T06:10:00-05:00"))
            else emptyList()
        }
        viewModel.elegirSede(2)
        val estado = viewModel.estado.value
        assertTrue(estado.historialDeEmpresa)
        assertFalse(estado.movimientos!!.sinCambios)
        assertEquals(listOf("0.44"), estado.movimientos!!.cambios.map { it.diferencia.toPlainString() })
        assertEquals(1 to null, api.historiales.last())
    }

    @Test
    fun unPrecioPropioRecienEstrenadoMuestraElCambioContraElPrecioDeLaEmpresaAnterior() {
        // E01 tiene precio propio desde el 25/11; antes cobraba el de la empresa (7.00).
        api.deHistorial = { _, estacion ->
            if (estacion == 1) listOf(precioHistorico("7.50", "2026-11-25T06:10:00-05:00", true))
            else listOf(precioHistorico("7.00", "2026-10-01T06:10:00-05:00", true))
        }
        val estado = viewModel.estado.value
        assertFalse(estado.historialDeEmpresa)
        assertEquals(listOf("0.50"), estado.movimientos!!.cambios.map { it.diferencia.toPlainString() })
        assertNull(estado.precioPropioDesde)
    }

    @Test
    fun siLaApiNoDaElPrecioAnteriorDiceDesdeCuandoEsPropio() {
        api.deHistorial = { _, estacion ->
            if (estacion == 1) listOf(precioHistorico("7.50", "2026-11-25T06:10:00-05:00", true)) else emptyList()
        }
        val estado = viewModel.estado.value
        assertTrue(estado.movimientos!!.sinCambios)
        assertEquals("25/11", estado.precioPropioDesde)
    }

    @Test
    fun unPrecioPropioAntiguoSigueDiciendoSinCambios() {
        api.deHistorial = { _, estacion ->
            if (estacion == 1) listOf(precioHistorico("7.50", "2026-08-01T06:10:00-05:00", true)) else emptyList()
        }
        assertNull(viewModel.estado.value.precioPropioDesde)
    }

    @Test
    fun alCambiarDeEleccionNoSeVeElGraficoAnteriorSiElHistorialFalla() {
        api.deHistorial = { _, _ -> listOf(precioHistorico("17.33", "2026-11-19T06:10:00-05:00", true), precioHistorico("16.89", "2026-11-01T06:10:00-05:00")) }
        assertNotNull(viewModel.estado.value.movimientos)
        api.deHistorial = { _, _ -> throw IOException() }
        viewModel.elegirProducto(2)
        assertNull(viewModel.estado.value.movimientos)
        assertEquals(ErrorCarga.SIN_CONEXION, viewModel.estado.value.historialError)
    }

    @Test
    fun losPreciosSeMarcanConLaHoraDeLaCarga() {
        assertEquals(Instant.parse("2026-11-25T20:00:00Z"), viewModel.estado.value.actualizadoEn)
    }

    @Test
    fun alVolverALaPestanaDespuesDeUnMinutoRecargaYAntesNo() {
        viewModel.estado.value
        val consultas = { api.consultasDePrecios }
        val antes = consultas()
        ahora = ahora.plusSeconds(30)
        viewModel.refrescarSiViejo()
        assertEquals(antes, consultas())
        ahora = ahora.plusSeconds(31)
        viewModel.refrescarSiViejo()
        assertTrue(consultas() > antes)
        assertEquals(ahora, viewModel.estado.value.actualizadoEn)
    }

    @Test
    fun siFallaLaActualizacionConservaLosPreciosYLosMarca() {
        viewModel.estado.value
        val antes = viewModel.estado.value.actualizadoEn
        ahora = ahora.plusSeconds(120)
        api.porEstacion = { throw IOException() }
        viewModel.actualizar()
        val estado = viewModel.estado.value
        assertNull(estado.error)
        assertEquals(ErrorCarga.SIN_CONEXION, estado.errorDeActualizacion)
        assertEquals(2, estado.vigentes.size)
        assertEquals(antes, estado.actualizadoEn)
        assertFalse(estado.actualizando)

        api.porEstacion = { listOf(precioDeEstacion(1, "E01")) }
        viewModel.actualizar()
        assertNull(viewModel.estado.value.errorDeActualizacion)
    }

    @Test
    fun elPrecioSeFijaEnLaSedeElegidaConLaClaveDelCombustibleYSuMotivo() {
        viewModel.abrirDialogo(1)
        assertEquals("E01", viewModel.estado.value.dialogo?.sede)
        viewModel.cambiarPrecio("17.80", "  $MOTIVO  ")
        val enviado = api.precios.single()
        assertEquals(listOf("E01", "GASOHOL_REGULAR", MOTIVO), listOf(enviado.sede, enviado.producto, enviado.motivo))
        assertNull(enviado.confirmado)
        assertNull(enviado.precioRepetido)
    }

    @Test
    fun sinMotivoSuficienteNoSeEnvia() {
        viewModel.abrirDialogo(1)
        viewModel.cambiarPrecio("17.80", "corto")
        assertEquals(R.string.precios_motivo_invalido, viewModel.estado.value.dialogo?.error)
        assertTrue(api.precios.isEmpty())
    }

    @Test
    fun siElPrecioPasaDelMaximoPideConfirmarYAlConfirmarSeEnviaConfirmado() {
        val salto = "Vas a subir GASOHOL_REGULAR en E01 de S/ 17.33 a S/ 19.00 (+9.6 %). ¿Confirmas?"
        api.precio = { if (it.confirmado == true) PrecioDeEmergenciaDto(it.precio) else throw errorHttp(409, salto, "CONFIRMAR") }
        viewModel.abrirDialogo(1)
        viewModel.cambiarPrecio("19", MOTIVO)
        val dialogo = viewModel.estado.value.dialogo!!
        assertEquals(PasoDePrecio.CONFIRMAR, dialogo.paso)
        assertEquals(salto, dialogo.mensajeApi)
        assertFalse(dialogo.enviando)

        viewModel.cambiarPrecio("19", MOTIVO)
        assertEquals(listOf(null, true), api.precios.map { it.confirmado })
        assertNull(viewModel.estado.value.dialogo)
        assertEquals(R.string.precios_cambiado, viewModel.estado.value.mensaje)
    }

    @Test
    fun unCambioGrandeExigeEscribirElPrecioDosVecesYUnErrorDeDedoNoSale() {
        api.precio = {
            if (it.precioRepetido != null) PrecioDeEmergenciaDto(it.precio)
            else throw errorHttp(409, "Es un cambio grande: escribe el precio otra vez para confirmarlo", "REPETIR")
        }
        viewModel.abrirDialogo(1)
        viewModel.cambiarPrecio("1.73", MOTIVO)   // quería 17.30
        assertEquals(PasoDePrecio.REPETIR, viewModel.estado.value.dialogo?.paso)

        // la segunda escritura no coincide: no se envía
        viewModel.cambiarPrecio("1.73", MOTIVO, "17.30")
        assertEquals(R.string.precios_no_coinciden, viewModel.estado.value.dialogo?.error)
        assertEquals(1, api.precios.size)

        // «Corregir» vuelve a los datos; si de verdad es ese precio, escrito dos veces igual se publica
        viewModel.corregirPrecio()
        assertEquals(PasoDePrecio.DATOS, viewModel.estado.value.dialogo?.paso)
        viewModel.cambiarPrecio("10", MOTIVO)
        viewModel.cambiarPrecio("10", MOTIVO, "10,00")
        val ultimo = api.precios.last()
        assertEquals(BigDecimal("10.00"), ultimo.precioRepetido)
        assertEquals(true, ultimo.confirmado)
        assertNull(viewModel.estado.value.dialogo)
    }

    @Test
    fun unCombustibleSinClaveNoSePuedeCambiarDesdeLaApp() {
        api.productos = { listOf(ProductoDto(1, "REG", "Regular", null)) }
        viewModel.abrirDialogo(1)
        viewModel.cambiarPrecio("17.80", MOTIVO)
        assertEquals(R.string.precios_no_se_puede_cambiar, viewModel.estado.value.dialogo?.error)
        assertTrue(api.precios.isEmpty())
    }

    @Test
    fun otroErrorDeLaApiSeMuestraYAdmiteReintento() {
        api.precio = { throw errorHttp(409, "El dato cambió. Actualiza y vuelve a intentarlo") }
        viewModel.abrirDialogo(1)
        viewModel.cambiarPrecio("17.10", MOTIVO)
        assertEquals("El dato cambió. Actualiza y vuelve a intentarlo", viewModel.estado.value.dialogo?.mensajeApi)
        assertEquals(PasoDePrecio.DATOS, viewModel.estado.value.dialogo?.paso)
        viewModel.cambiarPrecio("17.10", MOTIVO)
        assertEquals(2, api.precios.size)
    }

    @Test
    fun unDobleToqueEnviaUnaSolaPeticion() {
        api.compuerta = CompletableDeferred()
        viewModel.abrirDialogo(1)
        viewModel.cambiarPrecio("17.10", MOTIVO)
        viewModel.cambiarPrecio("17.10", MOTIVO)
        assertEquals(1, api.precios.size)
        assertTrue(viewModel.estado.value.dialogo!!.enviando)
        api.compuerta!!.complete(Unit)
        assertNull(viewModel.estado.value.dialogo)
    }

    @Test
    fun sinRedAlCambiarElPrecioElDialogoSigueAbiertoParaReintentar() {
        api.precio = { throw IOException() }
        viewModel.abrirDialogo(1)
        viewModel.cambiarPrecio("17.10", MOTIVO)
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
