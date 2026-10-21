package com.tecsup.grifo.movil.ui.estacion

import com.tecsup.grifo.movil.datos.MonitoreoRepository
import com.tecsup.grifo.movil.datos.Sesion
import com.tecsup.grifo.movil.datos.remoto.ProductoDto
import com.tecsup.grifo.movil.prueba.AlmacenEnMemoria
import com.tecsup.grifo.movil.prueba.MonitoreoApiFalsa
import com.tecsup.grifo.movil.prueba.ReglaDispatcherPrincipal
import com.tecsup.grifo.movil.prueba.errorHttp
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Monitor de estación (control remoto). Criterios: cambiar el precio valida el número antes de
 * enviarlo; bloquear exige motivo; el mensaje de la API se muestra tal cual.
 */
class EstacionViewModelTest {

    @get:Rule
    val principal = ReglaDispatcherPrincipal()

    private val api = MonitoreoApiFalsa()
    private val almacen = AlmacenEnMemoria(Sesion("t", "maria", "DUENO", Long.MAX_VALUE))
    private val viewModel by lazy { EstacionViewModel(MonitoreoRepository(api, almacen), 1) }
    private val g90 = ProductoDto(1, "G90", "Gasohol 90", BigDecimal("16.90"))

    @Test
    fun cargaLaEstacionConSusPrecios() {
        val datos = viewModel.estado.value.datos!!
        assertEquals("Los Olivos", datos.estacion.nombre)
        assertEquals(BigDecimal("16.90"), datos.precios["Gasohol 90"]?.precioVigente)
    }

    /** Valores límite del precio: cero, negativo, tres decimales y texto no llegan a la API. */
    @Test
    fun unPrecioInvalidoNoSeEnvia() {
        for (texto in listOf("0", "-1", "16.905", "abc", "")) {
            viewModel.cambiarPrecio(g90, texto)
            assertEquals("Escribe un precio válido, por ejemplo 16.90.", viewModel.estado.value.mensaje)
            viewModel.mensajeMostrado()
        }
        assertTrue(api.precios.isEmpty())
    }

    @Test
    fun unPrecioValidoSeEnviaConComaODecimal() {
        viewModel.cambiarPrecio(g90, "17,1")
        assertEquals(BigDecimal("17.1"), api.precios.single().second.precio)
        assertEquals("Gasohol 90: nuevo precio S/ 17.10 por galón.", viewModel.estado.value.mensaje)
    }

    @Test
    fun bloquearExigeMotivoYDesbloquearNo() {
        viewModel.cambiarBloqueo(true, "  ")
        assertEquals("Indica el motivo del bloqueo.", viewModel.estado.value.mensaje)
        assertTrue(api.bloqueos.isEmpty())

        viewModel.cambiarBloqueo(true, "Fuga en el tanque 2")
        viewModel.cambiarBloqueo(false, "")
        assertEquals(listOf(true to "Fuga en el tanque 2", false to null),
            api.bloqueos.map { it.second.bloquear to it.second.motivo })
    }

    @Test
    fun elMensajeDeLaApiSeMuestraTalCual() {
        api.precio = { _, _ -> throw errorHttp(403, "Tu rol no tiene permiso para esta operación") }
        viewModel.cambiarPrecio(g90, "17.10")
        assertEquals("Tu rol no tiene permiso para esta operación", viewModel.estado.value.mensaje)
    }
}
