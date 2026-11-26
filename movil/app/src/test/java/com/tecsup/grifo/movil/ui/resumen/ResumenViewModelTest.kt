package com.tecsup.grifo.movil.ui.resumen

import com.tecsup.grifo.movil.datos.AuthRepository
import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.datos.MonitoreoRepository
import com.tecsup.grifo.movil.datos.ResumenCompartido
import com.tecsup.grifo.movil.datos.Sesion
import com.tecsup.grifo.movil.prueba.AlmacenEnMemoria
import com.tecsup.grifo.movil.prueba.AuthApiFalsa
import com.tecsup.grifo.movil.prueba.MonitoreoApiFalsa
import com.tecsup.grifo.movil.prueba.ReglaDispatcherPrincipal
import com.tecsup.grifo.movil.prueba.errorHttp
import java.io.IOException
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Resumen ejecutivo: carga, conserva el último dato si falla la red y detecta la sesión vencida. */
class ResumenViewModelTest {

    @get:Rule
    val principal = ReglaDispatcherPrincipal()

    private val api = MonitoreoApiFalsa()
    private val almacen = AlmacenEnMemoria(Sesion("t", "maria.vargas", "DUENO", Long.MAX_VALUE, "María Vargas"))
    private val viewModel by lazy {
        ResumenViewModel(ResumenCompartido(MonitoreoRepository(api, com.tecsup.grifo.movil.prueba.EstacionesApiFalsa(), almacen)),
            AuthRepository(AuthApiFalsa(), almacen))
    }

    @Test
    fun cargaElResumenYQuienInicioSesion() {
        val estado = viewModel.estado.value
        assertFalse(estado.cargando)
        assertEquals(BigDecimal("18450.00"), estado.resumen?.total)
        assertEquals("María Vargas", estado.nombre)
        assertEquals("DUENO", estado.rol)
    }

    @Test
    fun siSeCaeLaRedConservaElUltimoResumen() {
        viewModel.estado.value
        api.resumen = { throw IOException() }
        viewModel.refrescar()
        val estado = viewModel.estado.value
        assertEquals(ErrorCarga.SIN_CONEXION, estado.error)
        assertEquals(BigDecimal("18450.00"), estado.resumen?.total)
    }

    @Test
    fun unaSesionVencidaLlevaAlInicioDeSesion() {
        api.resumen = { throw errorHttp(401) }
        assertTrue(viewModel.estado.value.sesionVencida)
    }
}
