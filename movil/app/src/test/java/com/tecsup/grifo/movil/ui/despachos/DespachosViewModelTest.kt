package com.tecsup.grifo.movil.ui.despachos

import com.tecsup.grifo.movil.datos.DespachoRepository
import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.datos.PuestoRepository
import com.tecsup.grifo.movil.datos.PuestoTrabajo
import com.tecsup.grifo.movil.datos.Sesion
import com.tecsup.grifo.movil.prueba.AlmacenEnMemoria
import com.tecsup.grifo.movil.prueba.DespachoApiFalsa
import com.tecsup.grifo.movil.prueba.IslaApiFalsa
import com.tecsup.grifo.movil.prueba.Islas
import com.tecsup.grifo.movil.prueba.ReglaDispatcherPrincipal
import com.tecsup.grifo.movil.prueba.errorConDetalle
import java.io.IOException
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

/** Pruebas de GRIFO-38 (parte app) sobre la pantalla de despachos. */
class DespachosViewModelTest {

    @get:Rule
    val dispatcher = ReglaDispatcherPrincipal()

    private val api = DespachoApiFalsa()
    private val almacen = AlmacenEnMemoria(
        sesion = Sesion("t", "juan.isla", "PLAYERO", Long.MAX_VALUE),
        puesto = PuestoTrabajo(1, "I1", "Isla 1", 10, "S1"),
    )
    private var contador = 0
    private val viewModel by lazy {
        DespachosViewModel(PuestoRepository(IslaApiFalsa { Islas.grifo }, almacen), DespachoRepository(api, almacen)) {
            "uuid-${++contador}"
        }.also { it.cargar() }
    }

    @Test
    fun muestraLasManguerasActivasDelSurtidorElegido() {
        assertEquals(listOf(1, 2, 3), viewModel.estado.value.mangueras.map { it.numero })
    }

    @Test
    fun sinPuestoPideElegirloPrimero() {
        almacen.puesto = null

        assertNull(viewModel.estado.value.puesto)
        assertFalse(viewModel.estado.value.cargando)
    }

    @Test
    fun registraYMuestraLaConfirmacion() {
        viewModel.elegirManguera(101)
        viewModel.cambiarGalones("10,5")

        viewModel.registrar()

        val confirmacion = viewModel.estado.value.confirmacion!!
        assertEquals(BigDecimal("178.50"), confirmacion.monto)
        assertEquals("", viewModel.estado.value.galonesTexto)
        assertEquals(1, viewModel.estado.value.deHoy.size)
    }

    @Test
    fun alReintentarTrasUnFalloDeRedUsaElMismoUuid() {
        viewModel.elegirManguera(101)
        viewModel.cambiarGalones("10.5")
        api.falla = { throw IOException("sin red") }

        viewModel.registrar()
        assertEquals(ErrorCarga.SIN_CONEXION, viewModel.estado.value.error)
        assertEquals("uuid-1", viewModel.estado.value.uuidPendiente)

        viewModel.registrar()

        assertEquals(listOf("uuid-1", "uuid-1"), api.recibidos.map { it.uuidDispositivo })
        assertEquals(1, api.guardados.size)
        assertNull(viewModel.estado.value.uuidPendiente)
    }

    @Test
    fun cadaDespachoNuevoLlevaOtroUuid() {
        viewModel.elegirManguera(101)
        viewModel.cambiarGalones("5")
        viewModel.registrar()
        viewModel.cambiarGalones("6")
        viewModel.registrar()

        assertNotEquals(api.recibidos[0].uuidDispositivo, api.recibidos[1].uuidDispositivo)
        assertEquals(2, api.guardados.size)
    }

    @Test
    fun siCambianLosGalonesTrasUnFalloEsOtroDespacho() {
        viewModel.elegirManguera(101)
        viewModel.cambiarGalones("10.5")
        api.falla = { throw IOException("sin red") }
        viewModel.registrar()

        viewModel.cambiarGalones("11")

        assertNull(viewModel.estado.value.uuidPendiente)
    }

    @Test
    fun unRechazoDeLaApiSeMuestraConSuMotivo() {
        viewModel.elegirManguera(101)
        viewModel.cambiarGalones("10.5")
        api.falla = { throw errorConDetalle(422, "La manguera 1 del surtidor S1 está inactiva") }

        viewModel.registrar()

        assertEquals("La manguera 1 del surtidor S1 está inactiva", viewModel.estado.value.mensajeApi)
        assertNull("rechazado: el próximo intento es un despacho nuevo", viewModel.estado.value.uuidPendiente)
    }

    /** Valores límite de los galones, los mismos que acepta la API. */
    @Test
    fun valoresLimiteDeLosGalones() {
        val casos = mapOf("0" to false, "0.001" to true, "0.0001" to false, "99999.999" to true, "100000" to false,
            "-1" to false, "abc" to false, "12,5" to true)
        casos.forEach { (texto, valido) ->
            assertEquals("galones $texto", valido, DespachosUiState.galonesValidos(texto) != null)
        }
    }

    @Test
    fun sinMangueraOGalonesNoSePuedeRegistrar() {
        // S1 tiene varias mangueras: ninguna viene elegida y hay que tocar una.
        viewModel.cambiarGalones("10")
        assertNull(viewModel.estado.value.mangueraElegida)
        assertFalse(viewModel.estado.value.puedeRegistrar)

        viewModel.elegirManguera(101)
        viewModel.cambiarGalones("")

        assertFalse(viewModel.estado.value.puedeRegistrar)
    }
}
